package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Contract checks for the active reference player's waveform seek surface. */
class PlayerSeekBarTest {
    private val code = File("src/main/java/app/trosic/ui/PlayerPageComponents.kt").readText()

    @Test
    fun `seek targets clamp to the known duration and handle unknown duration`() {
        assertEquals(0L, seekTargetMs(-.5f, 60_000L))
        assertEquals(60_000L, seekTargetMs(1.5f, 60_000L))
        assertEquals(0L, seekTargetMs(.5f, 0L))
        assertEquals(60_000L, seekTargetAfter(55_000L, 60_000L, 10_000L))
        assertEquals(0L, seekTargetAfter(5_000L, 60_000L, -10_000L))
    }

    @Test
    fun `drag commits one seek on release and gates haptics on player settings`() {
        val start = code.indexOf(".pointerInput(title, known)")
        val end = code.indexOf(".semantics {", start)
        assertTrue("the seek pointer handler must exist", start >= 0 && end > start)
        val pointerHandler = code.substring(start, end)
        assertEquals(1, Regex("currentSeek\\(").findAll(pointerHandler).count())
        assertTrue(pointerHandler.contains("currentSeek(seekTargetMs(latest, durationMs))"))
        assertTrue(code.contains("if (hapticsEnabled) haptics.performHapticFeedback"))
    }

    @Test
    fun `seek surface exposes progress and accessible ten second actions`() {
        assertTrue(code.contains("progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)"))
        assertTrue(code.contains("CustomAccessibilityAction(\"Forward 10 seconds\")"))
        assertTrue(code.contains("CustomAccessibilityAction(\"Back 10 seconds\")"))
        assertTrue(code.contains("Duration unknown, seeking unavailable"))
    }

    @Test
    fun `reference waveform is drawn as progress-aware bars`() {
        assertTrue(code.contains("FloatArray(72)"))
        assertTrue(code.contains("drawLine(color, Offset(barX, y - halfHeight)"))
        assertTrue(code.contains("val active = !known || barX <= x"))
    }
}
