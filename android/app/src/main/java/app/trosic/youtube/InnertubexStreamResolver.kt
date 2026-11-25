package app.trosic.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.bodyAsTextLimited
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.response.PlayerResponse
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Resolves a video id to a playable audio URL.
 *
 * ## The client choice, stated once
 *
 * This asks **TV HTML5** for a stream, and that is the whole strategy. Of the 31 profiles in
 * the library's catalogue, TV HTML5 is the only one that is both `player not required` and
 * `gvs optional` - the only combination that works with no BotGuard WebView and no
 * attestation token of any kind. Every other profile, including the WEB_REMIX this app uses
 * for catalogue reads, is `gvsRequired` and will be rejected by the token gate without a
 * minting strategy. Confusing the two is the trap in the supplied rescue kit, which puts
 * WEB_REMIX first in a lineup it calls tokenless.
 *
 * The cost of this choice is honest and stated: if Google closes the plain TV HTML5 path,
 * there is no token-free profile left, and the answer is to add a minter - not to try
 * another profile and hope.
 *
 * ## What is deliberately not handled
 *
 * `serverAbrStreamingUrl` (SABR) is treated as a failure. Speaking SABR is a protocol, not a
 * flag, and half-implementing it would fail in a harder-to-diagnose way than declining.
 * When YouTube answers only with SABR, this reports a playback error the UI can show, which
 * is a better outcome than silence.
 */
internal class InnertubexStreamResolver(
    private val innerTube: InnerTube,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val now: () -> Instant = Instant::now,
) : YtStreamResolver {

    override suspend fun resolve(videoId: String): YtStreamSpec {
        val body = innerTube.player(client = TV_HTML5, videoId = videoId)
            .bodyAsTextLimited(MAX_RESPONSE_BYTES)

        val response = runCatching { json.decodeFromString(PlayerResponse.serializer(), body) }
            .getOrElse { throw YtPlaybackException("Could not read the player response early", it) }

        val streaming = response.streamingData
            ?: throw YtPlaybackException(
                // This is the "video is not available" family: removed, private, or
                // region-blocked. Worth surfacing verbatim rather than as a generic failure.
                response.playabilityReason() ?: "No stream was offered for this track.",
            )

        // Prefer an audio-only adaptive format. A progressive `formats` entry would carry
        // video too, which wastes bandwidth on a music player and drags in codecs the
        // device may not have.
        val audioFormats = streaming.adaptiveFormats.filter { it.isAudio }
        val audio = audioFormats.filter { it.url != null }.maxByOrNull { it.bitrate }
            // Naming SABR specifically: if the response offers only serverAbrStreamingUrl,
            // "no audio format" would misattribute a protocol gap as a content gap.
            ?: throw YtPlaybackException(
                when {
                    streaming.serverAbrStreamingUrl != null ->
                        "YouTube now requires the SABR protocol for this track, which this version cannot play yet."
                    audioFormats.isNotEmpty() ->
                        "This track's stream is ciphered and cannot be resolved without the signature transform."
                    else -> "No audio format was offered for this track."
                },
            )

        // Guaranteed non-null by the filter above. A ciphered format would have had no
        // `url` and been rejected above rather than handed to the player as a URL that
        // 403s or trickles at 50 KB/s.
        val url = requireNotNull(audio.url)

        return YtStreamSpec(
            url = url,
            headers = MEDIA_HEADERS,
            expiresAt = streaming.expiresInSeconds?.let { now().plusSeconds(it.toLong()) },
            mimeType = audio.mimeType.takeIf { it.isNotBlank() },
            clientProfile = TV_HTML5.clientName,
        )
    }

    /**
     * The human-readable reason, when the reason is more specific than "not playable".
     *
     * `playabilityStatus` is non-nullable in the model, but `reason` is not, and YouTube sets
     * it only for the failures it wants to explain - region blocks and age gates mostly.
     */
    private fun PlayerResponse.playabilityReason(): String? =
        playabilityStatus.reason?.takeIf { it.isNotBlank() }

    private companion object {
        /**
         * TV HTML5: the one profile in the catalogue that needs neither a player token nor a
         * GVS token. Slower than the web clients, and worth it for needing no attestation.
         */
        val TV_HTML5: YouTubeClient = YouTubeClient.TVHTML5

        /**
         * The complete set of headers the media CDN accepts. The deep-dive is explicit that
         * anything beyond these - cookies, visitor ids, extraction headers - gets the request
         * rejected, so this is an allowlist rather than a starting point.
         */
        val MEDIA_HEADERS: Map<String, String> = mapOf(
            "Accept" to "*/*",
            "Accept-Language" to "en-US,en;q=0.9",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "Range" to "bytes=0-",
        )

        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
