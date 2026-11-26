package app.trosic.playback

import app.trosic.youtube.YtStreamSpec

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
 * ## When it is skipped
 *
 * The probe always sends `Range: bytes=0-1`, which is what the extractor asks for anyway on
 * these streams. Whether a refusal is worth retrying with another client is **not** decided
 * here - that lives on `YtResolveFailure.retryable`, so the table exists in one place.
 */
object YtStreamValidator {

    /** What a probe found. */
    sealed interface Result {
        /** The CDN served bytes. Play it. */
        data class Playable(val status: Int) : Result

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
     * Everything in 400..599 is a refusal and is reported with its code, because the code is
     * what distinguishes "try the next client" from "this video is gone".
     */
    fun classify(status: Int): Result =
        when {
            status == 206 || status == 200 -> Result.Playable(status)
            status in 400..599 -> Result.Refused(status)
            // 1xx/3xx should never survive a followed redirect; treat as refused rather than
            // playable, because playing something that did not answer with content is a guess.
            else -> Result.Refused(status)
        }

}
