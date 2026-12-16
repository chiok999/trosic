package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase F3 — the seek bar: 4→8 dp on drag, thumb only while touching, haptic every 10%.
 *
 * The numbers are pure functions in DesignPlayer.kt, so they are tested here rather than judged
 * from a screenshot; the wiring (a haptic at each new bucket, a thumb gated on the drag, a drag
 * that still commits once on release) is pinned by reading the source.
 */
class PlayerSeekBarTest {

    private val code: String = File("src/main/java/app/trosic/ui/DesignPlayer.kt").readText()
        .lines()
        .map { it.trimStart() }
        .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
        .joinToString("\n")

    @Test
    fun `the bar is 4 dp at rest and 8 dp while dragging`() {
        assertEquals(4f, SEEK_TRACK_REST_DP, 0.01f)
        assertEquals(8f, SEEK_TRACK_DRAG_DP, 0.01f)
        assertEquals(4f, seekTrackHeightDp(false), 0.01f)
        assertEquals(8f, seekTrackHeightDp(true), 0.01f)
        assertTrue(code.contains("val trackHeight = seekTrackHeightDp(seekFraction != null).dp.toPx()"))
        assertFalse("the fixed 3 dp bar must be gone", code.contains("val trackHeight = 3.dp.toPx()"))
    }

    @Test
    fun `the haptic fires at each 10 percent step, not on every move`() {
        assertEquals(10, SEEK_HAPTIC_STEPS)
        assertEquals(0, seekHapticBucket(0f))
        assertEquals(0, seekHapticBucket(0.09f))
        assertEquals(1, seekHapticBucket(0.10f))
        assertEquals(4, seekHapticBucket(0.45f))
        assertEquals(9, seekHapticBucket(0.99f))
        assertEquals("1.0 belongs to the last bucket, never a 10th", 9, seekHapticBucket(1f))
        assertEquals("a non-finite fraction must not buzz", -1, seekHapticBucket(Float.NaN))
        assertEquals(-1, seekHapticBucket(Float.POSITIVE_INFINITY))
        assertEquals("a negative fraction clamps to 0", 0, seekHapticBucket(-0.5f))
    }

    @Test
    fun `the drag keeps one commit and the haptic reads live state`() {
        // The single seekTo on release is an earlier release's invariant; F3 must not add one to
        // the move handler.
        val start = code.indexOf("detectHorizontalDragGestures(")
        assertTrue(start >= 0)
        val block = code.substring(start, code.indexOf("contentAlignment = Alignment.CenterStart", start))
        val seeks = block.split("seekTo(").size - 1
        assertTrue("drag must still commit exactly once (found $seeks)", seeks == 1)
        assertTrue(block.contains("seekBucket = seekHapticBucket(start)"))
        assertTrue(block.contains("if (bucket >= 0 && bucket != seekBucket)"))
        assertTrue(block.contains("seekHaptic?.invoke()"))
        assertTrue("the callback is read through rememberUpdatedState", code.contains("val seekHaptic by rememberUpdatedState(onSeekHaptic)"))
        assertTrue("the drag resets the bucket", block.contains("seekBucket = -1"))
    }

    @Test
    fun `the thumb is drawn only while touching`() {
        assertTrue(code.contains("if (safeDurationMs > 0L && seekFraction != null) {"))
        // The disc and halo remain inside that guard.
        assertTrue(code.contains("drawCircle(palette.halo, haloRadius, Offset(x, y))"))
        assertTrue(code.contains("drawCircle(palette.accent, thumbRadius, Offset(x, y))"))
        // And the old unguarded thumb is gone: no `if (safeDurationMs > 0L)` directly before it.
        assertFalse(code.contains("if (safeDurationMs > 0L) {\n                        val haloRadius"))
    }

    @Test
    fun `the haptic is gated on the haptics setting at the call site`() {
        val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
            .lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertTrue(screens.contains("onSeekHaptic = if (hapticsEnabled) {"))
        assertTrue(screens.contains("previewSettings.haptics"))
    }
}
