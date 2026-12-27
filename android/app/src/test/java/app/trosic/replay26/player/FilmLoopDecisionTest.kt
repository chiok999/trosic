package app.trosic.replay26.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmLoopDecisionTest {
    @Test
    fun `first frame keeps the choreographer chain alive before ready flips`() {
        // Regression: ready flips via a runnable posted after the first paint, so
        // frame 1 always evaluates running=false. Gating the next frame on running
        // alone broke the chain after one frame and froze the film on frame 1
        // while the clock (and progress bar) kept advancing invisibly.
        assertTrue(shouldScheduleNextFrame(running = false, ready = false))
    }

    @Test
    fun `running clock keeps scheduling`() {
        assertTrue(shouldScheduleNextFrame(running = true, ready = true))
        assertTrue(shouldScheduleNextFrame(running = true, ready = false))
    }

    @Test
    fun `paused clock with ready set stops scheduling`() {
        assertFalse(shouldScheduleNextFrame(running = false, ready = true))
    }
}
