package app.trosic.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F4 — cover swipes classify deliberate directions without stealing unrelated drags. */
class PlayerCoverGestureTest {
    @Test
    fun `left and right swipes navigate the queue`() {
        assertEquals(PlayerCoverSwipe.NEXT, playerCoverSwipeAction(-120f, 8f, 72f))
        assertEquals(PlayerCoverSwipe.PREVIOUS, playerCoverSwipeAction(120f, -8f, 72f))
    }

    @Test
    fun `down minimizes but up does not trigger a player action`() {
        assertEquals(PlayerCoverSwipe.MINIMIZE, playerCoverSwipeAction(4f, 110f, 72f))
        assertNull(playerCoverSwipeAction(0f, -110f, 72f))
    }

    @Test
    fun `short and diagonal gestures are ignored`() {
        assertNull(playerCoverSwipeAction(-71f, 0f, 72f))
        assertNull(playerCoverSwipeAction(80f, 80f, 72f))
        assertNull(playerCoverSwipeAction(-70f, 80f, 72f))
    }

    @Test
    fun `invalid coordinates and thresholds are ignored`() {
        assertNull(playerCoverSwipeAction(Float.NaN, 100f, 72f))
        assertNull(playerCoverSwipeAction(100f, Float.POSITIVE_INFINITY, 72f))
        assertNull(playerCoverSwipeAction(100f, 0f, 0f))
        assertNull(playerCoverSwipeAction(100f, 0f, Float.NaN))
    }

    @Test
    fun `gesture handler stays on the front cover and only runs while playback is active`() {
        val source = File("src/main/java/app/trosic/ui/DesignPlayer.kt").readText()
            .lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertTrue(source.contains(".playerCoverSwipeGestures("))
        assertTrue(source.contains("enabled = active && flipDegrees <= 90f"))
        assertTrue(source.contains("onPrevious = { latestPrevious.value() }"))
        assertTrue(source.contains("onNext = { latestNext.value() }"))
        assertTrue(source.contains("onMinimize = { latestMinimize.value() }"))
        assertTrue(PLAYER_COVER_SWIPE_THRESHOLD_DP == 72f)
    }
}
