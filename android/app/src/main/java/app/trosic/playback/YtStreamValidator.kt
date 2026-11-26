package app.trosic.playback

import app.trosic.youtube.YtStreamSpec
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Asks the CDN for one byte before trusting a URL.
 *
 * ## Why this exists
 *
 * A resolved stream URL is a *claim*, not a fact. It can be valid-looking and still be refused:
 * the signature may already be stale, the client that produced it may be rejected for this
 * video, or the headers may be the wrong set for that host. When that happens the failure
 * arrives inside the player, several layers down:
 *
 * ```
 * PlaybackException: ERROR_CODE_IO_BAD_HTTP_STATUS (403)
 * ```
 *
 * ...on a track the user has already tapped, often several seconds in, as a skip with no
 * explanation. The user experiences "it doesn't work" and nothing else.
 *
 * Asking for `Range: bytes=0-1` first costs one round trip and moves that failure to where it
 * can be handled properly: before playback starts, with a status code, on the resolve path that
 * already has an error model.
 *
 * ## What it is not
 *
 * Not a full download, not a duration probe, not a HEAD. A `HEAD` is unreliable against these
 * CDNs because several answer it with a different status than they answer `GET`, which is the
 * only method the player will actually use. One ranged `GET` of one byte is the cheapest request
 * that exercises the same code path playback will.
 *
 * ## Why the request lives here and not in the factory
 *
 * It used to be a private method on `YtMediaSourceFactory`, which made it untestable on a device:
 * the factory needs a `Context` and a route, and no instrumented test could reach the request
 * itself. Since this is the *only* code in the project that has ever asked a CDN whether a
 * resolved URL works, that was exactly backwards. The instrumented probe now calls
 * [probe] - the same function playback calls - so a device run measures the real thing rather
 * than a copy of it kept in sync by hope.
 *
 * Whether a refusal is worth retrying with another client is **not** decided here - that lives
 * on `YtResolveFailure.retryable`, so the table exists in one place.
 */
object YtStreamValidator {

    /**
     * Connect and read timeouts for the probe.
     *
     * Short on purpose. The probe exists to catch a refusal quickly; if the media host is slow,
     * waiting on it delays a track the player could already be buffering. A timeout is reported
     * as [Result.Unreachable], which is a different message from a refusal, and the player's own
     * timeouts still apply afterwards.
     */
    const val CONNECT_TIMEOUT_MS = 8_000
    const val READ_TIMEOUT_MS = 8_000

    /** What a probe found. */
    sealed interface Result {
        /**
         * The CDN served bytes. Play it.
         *
         * [bytes] is the number of bytes actually read - one, when the range was honoured. It is
         * carried rather than assumed because "the status was 206" and "a byte of media arrived"
         * are different claims, and only the second one is evidence that audio can play.
         */
        data class Playable(val status: Int, val bytes: Int) : Result

        /**
         * The CDN answered and refused. The status is the useful part:
         * 403 is usually a stale signature or a header mismatch, 410 is a gone stream,
         * 429 is rate limiting.
         */
        data class Refused(val status: Int) : Result

        /** The request itself failed - no network, DNS, timeout. Distinct from a refusal. */
        data class Unreachable(val reason: String) : Result
    }

    /**
     * The headers a probe should send.
     *
     * Identical to what playback will send, deliberately: a probe that sends a different set
     * proves something about a different request. The only addition is `Range`.
     */
    fun probeHeaders(spec: YtStreamSpec): Map<String, String> =
        spec.media.resolvedHeaders() + ("Range" to "bytes=0-1")

    /**
     * Classifies a response.
     *
     * `206` is the expected answer to a ranged read and means the CDN is willing to serve this
     * URL. `200` also means willing - some responses ignore the range and send the whole body,
     * which the player can still read, though it cannot seek efficiently.
     *
     * Everything else is a refusal and is reported with its code, because the code is what
     * distinguishes "try the next client" from "this video is gone". A redirect surviving to
     * here counts as a refusal: an unfollowed redirect is not content.
     */
    fun classify(status: Int): Result =
        when {
            status == 206 || status == 200 -> Result.Playable(status, bytes = 0)
            else -> Result.Refused(status)
        }

    /**
     * Performs the probe.
     *
     * Uses `HttpURLConnection` rather than a media3 data source on purpose: this asks whether the
     * *contract* - URL plus headers - works, independently of the class that will later read the
     * bytes. If the probe passes and playback still fails, the bug is in the data source, and
     * knowing that is worth the duplication.
     *
     * Blocking, so it is dispatched to IO. Reading one byte rather than none is deliberate: a
     * `200` with an empty body would otherwise look identical to a playable stream.
     */
    suspend fun probe(
        spec: YtStreamSpec,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): Result = withContext(Dispatchers.IO) { probeBlocking(spec, connectTimeoutMs, readTimeoutMs) }

    private fun probeBlocking(
        spec: YtStreamSpec,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): Result =
        runCatching {
            val connection = URL(spec.url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.instanceFollowRedirects = true
                probeHeaders(spec).forEach { (name, value) ->
                    connection.setRequestProperty(name, value)
                }
                when (val classified = classify(connection.responseCode)) {
                    is Result.Playable -> Result.Playable(classified.status, bytes = firstByte(connection))
                    else -> classified
                }
            } finally {
                connection.disconnect()
            }
        }.getOrElse { failure ->
            Result.Unreachable(failure.message ?: failure::class.simpleName.orEmpty())
        }

    /**
     * Reads at most one byte, and treats a failure to read as zero rather than as an exception.
     *
     * A 206 with a body that cannot be read is a strange answer, and it is more useful reported
     * as `Playable(206, bytes = 0)` - which a caller can inspect - than as `Unreachable`, which
     * would claim the request never happened.
     */
    private fun firstByte(connection: HttpURLConnection): Int =
        runCatching { connection.inputStream.use { it.read() } }.getOrDefault(-1)
            .let { if (it < 0) 0 else 1 }
}
