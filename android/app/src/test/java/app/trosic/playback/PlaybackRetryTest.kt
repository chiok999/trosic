package app.trosic.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** The retry ladder is pure timing, so it can be proven in CI instead of on a phone. */
class PlaybackRetryTest {

    @Test
    fun `a transient failure retries quickly then backs off`() {
        assertEquals(500L, playbackRetryDelayMs(0))
        assertEquals(1_000L, playbackRetryDelayMs(1))
        assertEquals(2_000L, playbackRetryDelayMs(2))
        assertEquals(4_000L, playbackRetryDelayMs(3))
    }

    @Test
    fun `the delay is capped and a bad attempt cannot overflow it`() {
        assertEquals(8_000L, playbackRetryDelayMs(4))
        assertEquals(8_000L, playbackRetryDelayMs(20))
        assertEquals(500L, playbackRetryDelayMs(-3))
    }
}
