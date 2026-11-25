package app.trosic.playback

/**
 * Bounded retry policy for a transient stream failure.
 *
 * A CDN range can fail once and succeed on the next attempt - a signed URL expiring between
 * resolution and fetch, a radio handover, a momentary socket reset. Skipping to another track on
 * the first such error is what made songs "jump by themselves" while the same song played fine
 * when the user went back to it. Retry the same track in place, with a short doubling delay and
 * a total window, before giving up on it.
 */
internal const val RETRY_WINDOW_MS: Long = 45_000L
internal const val MAX_PLAYBACK_RETRIES: Int = 5

internal fun playbackRetryDelayMs(attempt: Int): Long {
    val exponent = attempt.coerceAtLeast(0).coerceAtMost(20)
    return minOf(500L * (1L shl exponent), 8_000L)
}
