package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine
import app.trosic.ui.amll.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The video's movement arithmetic: palette drift, the entrance breath, the
 * active line's swell, the block's settle onto its centre, the end card's
 * claim, the record's turn — and the background vocal's own clock reaching
 * the share line. Pure functions of track time, pinned here so the frames
 * the painter draws at a moment can never drift from the maths.
 */
class LyricsMotionTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        0xFF000000.toInt() or (r shl 16) or (g shl 8) or b

    @Test fun driftStopsWalkThePaletteAndReturn() {
        val stops = intArrayOf(argb(10, 20, 30), argb(110, 120, 130))
        assertTrue(stops.contentEquals(driftStops(stops, 0f)))
        val halfway = driftStops(stops, 0.5f)
        assertEquals(argb(60, 70, 80), halfway[0])
        assertEquals(argb(60, 70, 80), halfway[1])
        // Phase 1 is the palette rotated by one stop — continuous under a
        // triangle phase, which walks it back the same way it came.
        val rotated = driftStops(stops, 1f)
        assertEquals(stops[1], rotated[0])
        assertEquals(stops[0], rotated[1])
    }

    @Test fun paletteColourLoopsThroughEveryStop() {
        val stops = intArrayOf(argb(0, 0, 0), argb(100, 0, 0), argb(200, 0, 0), argb(300.coerceAtMost(255), 0, 0))
        assertEquals(stops[0], paletteColourAt(stops, 0f))
        assertEquals(stops[1], paletteColourAt(stops, 0.25f))
        assertEquals(stops[0], paletteColourAt(stops, 1f))
        assertEquals(argb(50, 0, 0), paletteColourAt(stops, 0.125f))
        assertEquals(0xFF17141F.toInt(), paletteColourAt(intArrayOf(), 0.5f))
    }

    @Test fun driftPhaseIsATriangleOverTwoLegs() {
        val start = 10_000L
        assertEquals(0f, driftPhase(start, start), 0.001f)
        assertEquals(0.5f, driftPhase(start + 6_000L, start), 0.001f)
        assertEquals(1f, driftPhase(start + DRIFT_LEG_MS, start), 0.001f)
        assertEquals(0.5f, driftPhase(start + DRIFT_LEG_MS + 6_000L, start), 0.001f)
        assertEquals(0f, driftPhase(start + 2 * DRIFT_LEG_MS, start), 0.001f)
        // Before the clip's head the drift rests at the palette itself.
        assertEquals(0f, driftPhase(start - 5_000L, start), 0.001f)
    }

    @Test fun entranceEndAndGrowFollowTheirWindows() {
        val start = 20_000L
        assertEquals(0f, entranceFactor(start, start), 0.001f)
        assertEquals(0.5f, entranceFactor(start + 150L, start), 0.001f)
        assertEquals(1f, entranceFactor(start + ENTRANCE_MS, start), 0.001f)
        assertEquals(0f, entranceFactor(start - 100L, start), 0.001f)

        val end = 80_000L
        assertEquals(0f, endCardFactor(end - END_CARD_MS, end), 0.001f)
        assertEquals(0.5f, endCardFactor(end - END_CARD_MS / 2, end), 0.001f)
        assertEquals(1f, endCardFactor(end, end), 0.001f)
        assertEquals(0f, endCardFactor(end - 10_000L, end), 0.001f)

        assertEquals(1f, growScale(0f), 0.001f)
        assertEquals(1.02f, growScale(0.5f), 0.001f)
        assertEquals(GROW_MAX, growScale(1f), 0.001f)
        assertEquals(0f, windowProgress(0L, 1_000L, 5_000L), 0.001f)
        assertEquals(0.5f, windowProgress(3_000L, 1_000L, 5_000L), 0.001f)
        assertEquals(1f, windowProgress(9_000L, 1_000L, 5_000L), 0.001f)
    }

    @Test fun theRecordTurnsOncePerTurnPeriod() {
        val start = 5_000L
        assertEquals(0f, vinylAngleDeg(start, start), 0.001f)
        assertEquals(180f, vinylAngleDeg(start + VINYL_TURN_MS / 2, start), 0.001f)
        assertEquals(0f, vinylAngleDeg(start + VINYL_TURN_MS, start), 0.001f)
        assertEquals(90f, vinylAngleDeg(start + VINYL_TURN_MS / 4, start), 0.001f)
    }

    @Test fun activeWindowFindsTheSingingLine() {
        val starts = longArrayOf(1_000L, 10_000L, 30_000L)
        val ends = longArrayOf(5_000L, 14_000L, 34_000L)
        assertEquals(0, activeWindowIndex(starts, ends, 500L))
        assertEquals(0, activeWindowIndex(starts, ends, 3_000L))
        // In the long break after the first line, the block rests on it.
        assertEquals(0, activeWindowIndex(starts, ends, 8_000L))
        assertEquals(1, activeWindowIndex(starts, ends, 12_000L))
        assertEquals(2, activeWindowIndex(starts, ends, 90_000L))
        assertEquals(-1, activeWindowIndex(longArrayOf(), longArrayOf(), 0L))
    }

    @Test fun scrollCentresTheActiveLineWithinItsRegion() {
        val starts = longArrayOf(0L, 10_000L, 20_000L)
        val ends = longArrayOf(4_000L, 14_000L, 24_000L)
        val centres = floatArrayOf(200f, 400f, 600f)
        // Block 100..700 in a 0..1000 region: centring line 2 (centre 400
        // needs +100) is inside the clamp, so the block settles there.
        val settled = scrollOffset(
            trackMs = 12_000L, starts = starts, ends = ends, centres = centres,
            firstTop = 100f, lastBottom = 700f, regionTop = 0f, regionBottom = 1_000f,
        )
        assertEquals(100f, settled, 0.001f)
        // Mid-blend just after the change: between line 1's rest (centring
        // 200 needs +300, clamped to +300 by the top edge... regionTop -
        // firstTop = -100 is the floor, regionBottom - lastBottom = 300
        // the ceiling, so line 1 rests at +300) and line 2's +100.
        val blending = scrollOffset(
            trackMs = 10_150L, starts = starts, ends = ends, centres = centres,
            firstTop = 100f, lastBottom = 700f, regionTop = 0f, regionBottom = 1_000f,
        )
        assertTrue("blend $blending sits between the two rests", blending > 150f && blending < 290f)
        // A block taller than its region cannot scroll: pinned at the top.
        val pinned = scrollOffset(
            trackMs = 12_000L, starts = starts, ends = ends, centres = centres,
            firstTop = 100f, lastBottom = 1_100f, regionTop = 200f, regionBottom = 900f,
        )
        assertEquals(100f, pinned, 0.001f)
    }

    @Test fun aTimedBackgroundVocalKeepsItsOwnClock() {
        val main = LyricLine(
            words = listOf(
                LyricWord(startTime = 1_000L, endTime = 2_000L, word = "hello "),
                LyricWord(startTime = 2_000L, endTime = 3_000L, word = "world"),
            ),
            startTime = 1_000L, endTime = 3_000L,
        )
        val bg = LyricLine(
            words = listOf(LyricWord(startTime = 1_500L, endTime = 2_500L, word = "echo")),
            startTime = 1_500L, endTime = 2_500L,
        )
        val lines = buildShareLines(listOf(LyricGroup(index = 0, mainLine = main, bgLine = bg)), setOf(0))
        assertEquals(1, lines.size)
        assertEquals("echo", lines[0].subText)
        assertNotNull("the vocal's timing reaches the share line", lines[0].subTiming)
        assertEquals(1_500L, lines[0].subTiming!!.startTime)
    }

    @Test fun anUntimedBackgroundVocalCarriesTextWithoutAClock() {
        val main = LyricLine(
            words = listOf(
                LyricWord(startTime = 1_000L, endTime = 2_000L, word = "hello "),
                LyricWord(startTime = 2_000L, endTime = 3_000L, word = "world"),
            ),
            startTime = 1_000L, endTime = 3_000L,
        )
        val bg = LyricLine(
            words = listOf(LyricWord(startTime = 0L, endTime = 0L, word = "echo")),
            startTime = 0L, endTime = 0L,
        )
        val lines = buildShareLines(listOf(LyricGroup(index = 0, mainLine = main, bgLine = bg)), setOf(0))
        assertEquals("echo", lines[0].subText)
        assertNull("no invented clock for an untimed vocal", lines[0].subTiming)
    }
}
