package app.trosic.playback

import app.trosic.core.stream.StreamTrouble

/**
 * Bounded retry policy for a transient stream failure, plus the queue policy that decides when a
 * failure is worth skipping over at all.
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

/**
 * The queue policy, from Sonora's `state/playback.rs`.
 *
 * These are the numbers that decide whether a failure is allowed to move the queue at all. The
 * retry ladder above only says how long *one* track keeps being asked for; it does not say what
 * happens afterwards, and the answer for a broken network is emphatically not "the next song".
 */

/** Different tracks failing in a row before the queue stops by itself, rather than skipping on. */
internal const val QUEUE_FAILURE_LIMIT: Int = 3

/** First wait when a *provider refusal* (busy / no network) is re-attempted; doubles each time. */
internal const val THROTTLE_WAIT_MS: Long = 2_000L

/** Cap on any one throttle wait. */
internal const val THROTTLE_CAP_MS: Long = 30_000L

/**
 * Refusals in a row before the track is *held paused* instead of re-attempted.
 *
 * Six attempts on a 2 s → 30 s ladder is about a minute of trying. Past that the app knows
 * nothing it can do will help, so it stops asking and waits for the user - which is what makes
 * "no connection" a message rather than an infinite quiet retry loop.
 */
internal const val THROTTLE_LIMIT: Int = 6

/**
 * How long to wait before re-attempting a track whose failure was the network or the provider
 * being busy, rather than the track being unplayable.
 *
 * Sonora calls this `throttle_wait()`: 2 s, 4 s, 8 s, 16 s, then 30 s for ever. It is the
 * difference between "the app is trying" and a queue that empties itself while the phone is in a
 * tunnel - each attempt is one request, and the same track is still selected.
 */
internal fun throttleWaitMs(refusals: Int): Long {
    val exponent = refusals.coerceAtLeast(0).coerceAtMost(20)
    return minOf(THROTTLE_WAIT_MS * (1L shl exponent), THROTTLE_CAP_MS)
}

/**
 * True when this failure says nothing about the track and everything about the connection or the
 * provider.
 *
 * Sonora's `network_blocked()` holds the queue for these: every other track would fail the same
 * way, so advancing is a fiction that marches silently through the user's whole queue. That is the
 * auto-skip being fixed here. A timeout counts too - it is the one failure a listener can fix by
 * walking out of the lift - and so does an expired signature, which is a URL the provider stopped
 * honouring and not a recording that stopped working.
 *
 * The complement is [StreamTrouble.TRACK], the only verdict that may ever leave a song behind.
 */
internal fun isConnectionTrouble(trouble: StreamTrouble): Boolean =
    trouble == StreamTrouble.OFFLINE ||
        trouble == StreamTrouble.SLOW ||
        trouble == StreamTrouble.BUSY ||
        trouble == StreamTrouble.BLOCKED ||
        trouble == StreamTrouble.EXPIRED
