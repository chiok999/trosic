package app.trosic.playback

import app.trosic.core.stream.StreamTrouble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue policy is the fix for auto-skipping, so every branch is proven here rather than on a
 * phone. The property that matters most: **a connection failure may never advance the queue.**
 */
class PlaybackPolicyTest {

    private var now = 0L
    private fun arbiter() = FailureArbiter { now }

    @Test
    fun `a lost network holds the same track instead of skipping`() {
        val q = arbiter()
        repeat(6) { attempt ->
            val action = q.onFailure("track-1", StreamTrouble.OFFLINE)
            assertTrue(
                "attempt $attempt must stay on the same track, was $action",
                action is FailureAction.HoldAndRetry,
            )
        }
        assertEquals(0, q.deadStreakForTest)
    }

    @Test
    fun `the hold ladder is sonora's throttle - two seconds doubling to thirty`() {
        val q = arbiter()
        val waits = (0 until 5).map {
            (q.onFailure("t", StreamTrouble.BUSY) as FailureAction.HoldAndRetry).delayMs
        }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L), waits)
    }

    @Test
    fun `only the first refusal is worth announcing`() {
        val q = arbiter()
        assertTrue((q.onFailure("t", StreamTrouble.SLOW) as FailureAction.HoldAndRetry).first)
        assertTrue(!(q.onFailure("t", StreamTrouble.SLOW) as FailureAction.HoldAndRetry).first)
    }

    @Test
    fun `past the refusal limit the queue waits for the user rather than spinning`() {
        val q = arbiter()
        repeat(6) { q.onFailure("t", StreamTrouble.BUSY) }
        assertEquals(FailureAction.HoldPaused, q.onFailure("t", StreamTrouble.BUSY))
    }

    @Test
    fun `pressing play after a hold re-arms the same track`() {
        val q = arbiter()
        repeat(6) { q.onFailure("t", StreamTrouble.OFFLINE) }
        assertEquals(FailureAction.HoldPaused, q.onFailure("t", StreamTrouble.OFFLINE))

        q.retryAfterHold("t")
        assertTrue(q.onFailure("t", StreamTrouble.OFFLINE) is FailureAction.HoldAndRetry)
    }

    @Test
    fun `a track that will not decode gets the ladder, then one skip`() {
        val q = arbiter()
        val actions = mutableListOf<FailureAction>()
        repeat(MAX_PLAYBACK_RETRIES) {
            actions += q.onFailure("dead", StreamTrouble.TRACK)
        }
        // One attempt past the budget: this is the skip. The very next failure is a *new* budget
        // because the dead track has left the queue - so it re-opens rather than skipping twice.
        actions += q.onFailure("dead", StreamTrouble.TRACK)
        actions += q.onFailure("dead", StreamTrouble.TRACK)

        assertTrue(
            "the first attempts re-open the same track, got $actions",
            actions.take(MAX_PLAYBACK_RETRIES).all { it is FailureAction.RetrySameTrack },
        )
        assertEquals("the sixth failure skips", FailureAction.SkipTrack, actions[MAX_PLAYBACK_RETRIES])
        assertTrue(
            "the budget is consumed by the skip, not re-spent",
            actions[MAX_PLAYBACK_RETRIES + 1] is FailureAction.RetrySameTrack,
        )
    }

    @Test
    fun `the retry window alone can end a track's budget`() {
        val q = arbiter()
        q.onFailure("slow-death", StreamTrouble.TRACK)
        now += RETRY_WINDOW_MS + 1
        assertEquals(FailureAction.SkipTrack, q.onFailure("slow-death", StreamTrouble.TRACK))
    }

    @Test
    fun `three dead tracks in a row stop the queue instead of emptying it`() {
        val q = arbiter()
        // A track dies by spending its budget: one retry per attempt, then the skip.
        fun deadTrack(id: String): FailureAction {
            repeat(MAX_PLAYBACK_RETRIES) { q.onFailure(id, StreamTrouble.TRACK) }
            return q.onFailure(id, StreamTrouble.TRACK)
        }
        assertEquals(FailureAction.SkipTrack, deadTrack("a"))
        assertEquals(FailureAction.SkipTrack, deadTrack("b"))
        assertEquals(FailureAction.StopQueue, deadTrack("c"))
    }

    @Test
    fun `a track that actually plays clears the dead streak`() {
        val q = arbiter()
        repeat(MAX_PLAYBACK_RETRIES) { q.onFailure("a", StreamTrouble.TRACK) }
        assertEquals(FailureAction.SkipTrack, q.onFailure("a", StreamTrouble.TRACK))
        assertEquals(1, q.deadStreakForTest)

        q.onPlaying("a")
        assertEquals(0, q.deadStreakForTest)

        // Two more dead tracks after a good one must not reach the stop limit.
        repeat(2) { track ->
            repeat(MAX_PLAYBACK_RETRIES) { q.onFailure("x$track", StreamTrouble.TRACK) }
            assertEquals(FailureAction.SkipTrack, q.onFailure("x$track", StreamTrouble.TRACK))
        }
        assertEquals(2, q.deadStreakForTest)
    }

    @Test
    fun `connection failures never spend a dead track's budget`() {
        val q = arbiter()
        // A tunnel in the middle of a track, then the same track losing its network 20 times.
        repeat(20) { q.onFailure("t", StreamTrouble.OFFLINE) }
        // The connection comes back and the track turns out to be broken: it still gets its
        // own full budget rather than being skipped on the first attempt.
        assertTrue(q.onFailure("t", StreamTrouble.TRACK) is FailureAction.RetrySameTrack)
        assertEquals(0, q.deadStreakForTest)
    }

    @Test
    fun `an expired signature is re-opened at once and is never a skip`() {
        val q = arbiter()
        val action = q.onFailure("t", StreamTrouble.EXPIRED)
        assertEquals(FailureAction.RetrySameTrack(EXPIRED_RETRY_DELAY_MS), action)
        assertEquals(0, q.deadStreakForTest)
    }

    @Test
    fun `a cdn that refuses every renewal is held instead of retried for ever`() {
        val q = arbiter()
        // A CDN answering 403 no matter how fresh the URL: every renewal comes back EXPIRED.
        val actions = (0 until THROTTLE_LIMIT + 3).map { q.onFailure("t", StreamTrouble.EXPIRED) }
        // The renewal itself stays instant while it still has allowance - no skip, no wait.
        actions.take(THROTTLE_LIMIT).forEach { action ->
            assertEquals(FailureAction.RetrySameTrack(EXPIRED_RETRY_DELAY_MS), action)
        }
        // ...and then it stops asking, rather than looping at 250 ms until the app is killed.
        actions.drop(THROTTLE_LIMIT).forEach { action ->
            assertEquals(FailureAction.HoldPaused, action)
        }
        // Holding is the connection's verdict, so no track was ever blamed.
        assertEquals(0, q.deadStreakForTest)
    }

    @Test
    fun `pressing play gives a held expiry its renewals back`() {
        val q = arbiter()
        repeat(THROTTLE_LIMIT + 2) { q.onFailure("t", StreamTrouble.EXPIRED) }
        assertEquals(FailureAction.HoldPaused, q.onFailure("t", StreamTrouble.EXPIRED))
        // "Try again" means try again: one instant renewal, then the cap applies again.
        q.retryAfterHold("t")
        assertEquals(
            FailureAction.RetrySameTrack(EXPIRED_RETRY_DELAY_MS),
            q.onFailure("t", StreamTrouble.EXPIRED),
        )
    }

    @Test
    fun `a track that plays clears the expiry counter so the next expiry is instant`() {
        val q = arbiter()
        repeat(THROTTLE_LIMIT - 1) { q.onFailure("t", StreamTrouble.EXPIRED) }
        q.onPlaying("t")
        assertEquals(
            FailureAction.RetrySameTrack(EXPIRED_RETRY_DELAY_MS),
            q.onFailure("t", StreamTrouble.EXPIRED),
        )
    }

    @Test
    fun `every connection verdict is treated as the connection and never the track`() {
        val connection = listOf(
            StreamTrouble.OFFLINE,
            StreamTrouble.SLOW,
            StreamTrouble.BUSY,
            StreamTrouble.BLOCKED,
            StreamTrouble.EXPIRED,
        )
        connection.forEach { trouble ->
            assertTrue("$trouble must be connection trouble", isConnectionTrouble(trouble))
            val action = arbiter().onFailure("t", trouble)
            assertTrue(
                "$trouble must not skip, was $action",
                action is FailureAction.HoldAndRetry || action is FailureAction.RetrySameTrack,
            )
        }
        assertTrue("TRACK is the only one that may skip", !isConnectionTrouble(StreamTrouble.TRACK))
    }
}
