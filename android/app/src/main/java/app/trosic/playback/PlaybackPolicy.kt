package app.trosic.playback

import app.trosic.core.stream.StreamTrouble

/**
 * What the queue should do about one failed attempt.
 *
 * Every branch keeps the *same* track selected except [SkipTrack] and [StopQueue]. That is the
 * whole point: none of Sonora's eight failure modes ever advances the queue while the connection
 * is the problem.
 */
internal sealed interface FailureAction {
    /** The track's own problem, and it still has budget. Re-open it in place. */
    data class RetrySameTrack(val delayMs: Long) : FailureAction

    /** The connection's problem. Re-open the same track after a throttle wait. */
    data class HoldAndRetry(val delayMs: Long, val first: Boolean) : FailureAction

    /** Too many refusals to keep asking. Hold the position until the user presses play. */
    data object HoldPaused : FailureAction

    /** This track is genuinely dead. One skip, with the cause named. */
    data object SkipTrack : FailureAction

    /** Different tracks have failed in a row: stop and confess rather than empty the queue. */
    data object StopQueue : FailureAction
}

/**
 * Sonora's queue policy, as a pure state machine.
 *
 * The retry ladder in [playbackRetryDelayMs] answers "how long does one track keep being asked
 * for". This answers the question that actually produced the auto-skipping: **after** that,
 * whose fault was it - and the answer decides between `retry`, `hold`, `skip` and `stop`.
 *
 * The distinction it exists to enforce:
 *
 *  * a failure that is the *connection* (offline, slow, provider busy, network blocked) never
 *    consumes the track's retry budget and never skips. It is re-attempted on Sonora's throttle
 *    ladder (2 s doubling to 30 s) and, past [THROTTLE_LIMIT], held paused;
 *  * a failure that is the *track* gets the 45 s / [MAX_PLAYBACK_RETRIES] ladder, and only then
 *    one skip - and three such tracks in a row stop the queue instead of walking to the end of it.
 *
 * Deliberately free of Android types so CI can prove every branch on the JVM, which is the only
 * channel this project has for testing: no device, no emulator.
 */
internal class FailureArbiter(
    private val clock: () -> Long,
) {
    private val startedAt = mutableMapOf<String, Long>()
    private val attempts = mutableMapOf<String, Int>()
    private val refusals = mutableMapOf<String, Int>()

    /** Different tracks that have died in a row, without a single successful play between them. */
    private var deadStreak = 0

    /** Called on every transition, successful play and user action: nothing carries over. */
    fun reset() {
        startedAt.clear()
        attempts.clear()
        refusals.clear()
        deadStreak = 0
    }

    /**
     * The user pressed play on a held track. Only the connection counters restart - a track that
     * was skipped for being undecodable must not get a fresh budget because someone tapped play.
     */
    fun retryAfterHold(trackId: String) {
        refusals.remove(trackId)
    }

    fun onFailure(trackId: String, trouble: StreamTrouble): FailureAction {
        val now = clock()
        if (isConnectionTrouble(trouble)) {
            // Not this track's fault. It must not spend the track budget on it, or a phone that
            // drove through a tunnel would have spent every song's allowance by the next town.
            // The dead streak is deliberately *not* cleared here: only a track that actually
            // played says the queue is healthy again.
            if (trouble == StreamTrouble.EXPIRED) {
                // The signature is renewable and the data source already tried; re-open at once.
                //
                // But a CDN that answers 403 for *every* renewal never stops saying 403, and this
                // branch used to re-open for ever without consulting a counter: one bad URL meant
                // an eternal 250 ms loop, a frozen spinner and no skip, no hold, no message. The
                // first renewal is still instant - a single expiry is normal - and only the
                // repeats are bounded. Past [THROTTLE_LIMIT] renewals this is the same verdict as
                // any other unusable connection: hold the position and tell the listener.
                val renewals = refusals.getOrDefault(trackId, 0)
                if (renewals >= THROTTLE_LIMIT) return FailureAction.HoldPaused
                refusals[trackId] = renewals + 1
                return FailureAction.RetrySameTrack(EXPIRED_RETRY_DELAY_MS)
            }
            val seen = refusals.getOrDefault(trackId, 0)
            if (seen >= THROTTLE_LIMIT) return FailureAction.HoldPaused
            refusals[trackId] = seen + 1
            return FailureAction.HoldAndRetry(throttleWaitMs(seen), first = seen == 0)
        }

        val started = startedAt.getOrPut(trackId) { now }
        val attempt = attempts.getOrDefault(trackId, 0)
        if (now - started > RETRY_WINDOW_MS || attempt >= MAX_PLAYBACK_RETRIES) {
            startedAt.remove(trackId)
            attempts.remove(trackId)
            refusals.remove(trackId)
            deadStreak++
            return if (deadStreak >= QUEUE_FAILURE_LIMIT) FailureAction.StopQueue
            else FailureAction.SkipTrack
        }
        attempts[trackId] = attempt + 1
        return FailureAction.RetrySameTrack(playbackRetryDelayMs(attempt))
    }

    /** A track is producing sound: its budget and the dead streak both start over. */
    fun onPlaying(trackId: String) {
        startedAt.remove(trackId)
        attempts.remove(trackId)
        refusals.remove(trackId)
        deadStreak = 0
    }

    internal val deadStreakForTest: Int get() = deadStreak
}

/**
 * An expired signed URL is re-fetched at the same position almost immediately. Not zero,
 * because a synchronous retry storm against a CDN that keeps answering 403 would spin the loader.
 */
internal const val EXPIRED_RETRY_DELAY_MS: Long = 250L
