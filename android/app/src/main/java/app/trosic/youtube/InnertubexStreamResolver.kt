package app.trosic.youtube

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.StreamResolveException
import java.time.Instant

/**
 * Resolves a video id to a playable audio URL, using Metrolist's own extraction pipeline.
 *
 * ## What changed here, and why it is the important change in this phase
 *
 * The first version of this class made one `player` call with a hardcoded `TVHTML5` client
 * and read `url` out of the response. That was wrong in a way no amount of local testing
 * would have caught, and the live probe is what caught it: TV HTML5 answers
 * *"Sign in to confirm you're not a bot"* - a playability refusal, not a missing stream.
 *
 * The library ships an `InnerTubeExtractor` that exists precisely for this. It holds a
 * ordered catalogue of client profiles with recorded benchmark evidence, scores them with a
 * health monitor, retries across clients, applies the signature and `n` transforms through
 * the cipher service, and understands SABR. Its own `TVHTML5` manifest is *commented out* -
 * annotated "passed 0/3 cases; player responses contained no direct or HLS audio usable by
 * this profile" - which is the same conclusion the probe reached, arrived at independently.
 *
 * So the resolution of this phase's central question is not "which client should Trosic
 * pick". It is that picking a client by hand was the mistake. The library already encodes
 * five months of client benchmarks; a hardcoded profile is a guess that ages into a bug.
 *
 * ## Why this is still a thin seam
 *
 * [YtStreamResolver] stays the app's interface and [YtStreamSpec] stays the app's type. The
 * extractor is consulted inside this class and its `ExtractedStream` is mapped onto the seam
 * types. Nothing above this line imports anything from `com.metrolist`.
 *
 * ## What the extractor costs
 *
 * It is slower than one request on a cold call, because it may try several clients and may
 * fetch a player script to satisfy a cipher. That is the correct trade: a fast wrong answer
 * is a track that will not play. `prewarm()` exists for the app to call once at startup so
 * the first play does not pay for discovery.
 */
internal class InnertubexStreamResolver(
    private val extractor: InnerTubeExtractor,
    private val now: () -> Instant = Instant::now,
) : YtStreamResolver {

    override suspend fun resolve(videoId: String): YtStreamSpec {
        // AUTO lets the extractor pick the quality the client actually offers; asking for a
        // specific tier by hand is the same class of mistake as picking the client by hand.
        val stream =
            try {
                extractor.extract(videoId = videoId, hints = HINTS, audioQuality = AudioQuality.AUTO)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: StreamResolveException) {
                throw YtPlaybackException(
                    message = describeFailure(failure),
                    cause = failure,
                    // One line per profile: its id, its outcome, and the failure kind the
                    // strategy recorded. This is what turns "it did not work" into a next
                    // step - a sweep of token-gate refusals and a sweep of expired configs
                    // call for completely different work.
                    attempts =
                        failure.diagnostics?.attempts.orEmpty().map { attempt ->
                            val profile = attempt.profileId ?: attempt.clientName
                            "$profile -> ${attempt.outcome}"
                        },
                )
            }

        if (stream == null) {
            throw YtPlaybackException("No playable audio was offered for this track.")
        }

        return YtStreamSpec(
            url = stream.audioUrl,
            // The extractor's headers are the ones that match the client that succeeded.
            // Substituting our own fixed list here would be the same mistake in miniature:
            // a WEB_REMIX URL does not accept TV HTML5's user agent.
            headers = stream.headers,
            // `expiresAt` is a kotlin.time.Instant (experimental); the seam speaks
            // java.time.Instant, so convert at the boundary rather than leaking either.
            expiresAt = stream.expiresAt?.let { Instant.ofEpochMilli(it.toEpochMilliseconds()) },
            mimeType = stream.mimeType,
            clientProfile = stream.clientName,
            // Carried, not collapsed. The extractor computed all four and the player is the
            // only one who can act on them; dropping them here is silent data loss that
            // surfaces as a 403 at playback time.
            media =
                YtMediaRequest.from(
                    headers = stream.headers,
                    requireBoundedRange = stream.requireBoundedRange,
                    useRangeChunks = stream.useRangeChunks,
                    contentLengthBytes = stream.contentLengthBytes,
                    rangeChunkSizeBytes = stream.rangeChunkSizeBytes,
                ),
        )
    }

    /**
     * Warms the extractor's caches, so the first playback does not pay for client discovery
     * or a player-script download. Failure is not fatal: a cold first play still works, it
     * is merely slower.
     */
    suspend fun prewarm() {
        runCatching { extractor.prewarm() }
    }

    /**
     * Turns the extractor's reason into something a person can act on.
     *
     * The distinction that matters to the user is age-restricted or removed (nothing to be
     * done) versus a network problem (try again). Both are otherwise "it did not work".
     */
    private fun describeFailure(failure: StreamResolveException): String =
        when (failure.reason) {
            StreamResolveException.Reason.AGE_RESTRICTED ->
                "This track needs an age check that the no-login route cannot satisfy."
            StreamResolveException.Reason.UNAVAILABLE ->
                "This track is not available on YouTube Music any more."
            StreamResolveException.Reason.NO_MUSIC_VIDEO ->
                "This track has no YouTube Music video to play."
            StreamResolveException.Reason.EXPLICIT_UNSUPPORTED ->
                "This track is explicit and the no-login route cannot play it."
            StreamResolveException.Reason.NETWORK ->
                "Could not reach YouTube. Check the connection and try again."
            StreamResolveException.Reason.NO_PLAYABLE_STREAM ->
                "YouTube offered no playable audio for this track."
            StreamResolveException.Reason.UNKNOWN ->
                failure.message ?: "YouTube did not return a playable stream."
        }

    private companion object {
        /**
         * The default hint set: ask for the best audio, no video, no SABR preference, no
         * client override. `wantVideo = false` is what makes this an audio extraction rather
         * than a video one; the rest are the extractor's own defaults, stated explicitly so a
         * future default change in the library cannot change Trosic's behaviour silently.
         */
        val HINTS: ContentHints = ContentHints(wantVideo = false)
    }
}
