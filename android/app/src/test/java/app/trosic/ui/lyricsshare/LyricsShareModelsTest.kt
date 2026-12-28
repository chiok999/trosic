package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine
import app.trosic.ui.amll.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules that keep a share card from being handed a verse it could only
 * set in type too small to read — the card draws everything it is given, so
 * the pick (and the line-building that follows it) is the one place a limit
 * can sit. Adapted from BitChord's LyricsShareCardTest (GPLv3).
 */
class LyricsShareModelsTest {
    /** At the length a line of a song usually has. */
    private val shortLine = "Nie dzwoń do mnie teraz, nie przeszkadzaj mi"

    @Test fun fiveShortLinesStillFit() {
        var taken = 0
        repeat(5) {
            assertTrue("line ${it + 1} must be pickable", fitsOnCard(taken, shortLine))
            taken += shortLine.length
        }
    }

    @Test fun theSixthLineIsRefusedRatherThanShrinkingTheType() {
        val taken = shortLine.length * 5
        assertFalse(fitsOnCard(taken, shortLine))
    }

    @Test fun aLineOverTheBudgetOnItsOwnIsRefused() {
        assertFalse(fitsOnCard(0, "x".repeat(SHARE_CARD_CHAR_BUDGET + 1)))
    }

    @Test fun theBudgetIsInclusiveByOneCharacter() {
        assertTrue(fitsOnCard(SHARE_CARD_CHAR_BUDGET, ""))
        assertFalse(fitsOnCard(SHARE_CARD_CHAR_BUDGET, "x"))
    }

    @Test fun aLineWithNoWordsCostsNothing() {
        assertTrue(fitsOnCard(SHARE_CARD_CHAR_BUDGET, null))
    }

    @Test fun contiguousPicksHaveNoGapAndChainTheirWindows() {
        val groups = verse()
        val lines = buildShareLines(groups, setOf(0, 1))
        assertEquals(2, lines.size)
        assertTrue(lines.none { it.isGap })
        // First line runs on into the second's stamp; the run's last line ends
        // at the next stamp, not through the instrumental after it.
        assertEquals(0L, lines[0].startMs)
        assertEquals(4_000L, lines[0].endMs)
        assertEquals(4_000L, lines[1].startMs)
        assertEquals(8_000L, lines[1].endMs)
    }

    @Test fun skippingALineInsertsAGapMarkerWithItsWindow() {
        val groups = verse()
        val lines = buildShareLines(groups, setOf(0, 2))
        assertEquals(3, lines.size)
        assertTrue(lines[1].isGap)
        assertEquals(4_000L, lines[1].startMs)
        assertEquals(8_000L, lines[1].endMs)
        assertEquals("third line", lines[2].text)
    }

    @Test fun aLongInterludeBetweenPickedLinesInsertsAGapMarker() {
        val groups = listOf(
            group(0, stageLine("first", 0, 3_000)),
            group(1, stageLine("second", 20_000, 23_000)),
        )
        val lines = buildShareLines(groups, setOf(0, 1))
        assertEquals(3, lines.size)
        assertTrue(lines[1].isGap)
        // The first line ends at its sung-until plus the tail, gap plays to the verse.
        assertEquals(3_600L, lines[1].startMs)
        assertEquals(20_000L, lines[1].endMs)
    }

    @Test fun aRunsLastLineIsCappedRatherThanRunningOn() {
        val groups = listOf(group(0, stageLine("outro", 10_000, 40_000)))
        val lines = buildShareLines(groups, setOf(0))
        assertEquals(1, lines.size)
        assertEquals(19_000L, lines[0].endMs)
    }

    @Test fun backgroundVocalRidesUnderTheLineAsSubText() {
        val groups = listOf(group(0, stageLine("lead", 0, 3_000), bg = "echo"))
        val lines = buildShareLines(groups, setOf(0))
        assertEquals("echo", lines.single().subText)
    }

    @Test fun blankLinesAreNotPicked() {
        val groups = listOf(group(0, stageLine(" ", 0, 3_000)))
        assertTrue(buildShareLines(groups, setOf(0)).isEmpty())
    }

    private fun verse(): List<LyricGroup> = listOf(
        group(0, stageLine("first line", 0, 3_500)),
        group(1, stageLine("second line", 4_000, 7_500)),
        group(2, stageLine("third line", 8_000, 11_000)),
    )

    private fun stageLine(text: String, start: Long, end: Long): LyricLine = LyricLine(
        words = listOf(LyricWord(start, end, text)),
        startTime = start,
        endTime = end,
    )

    private fun group(index: Int, main: LyricLine, bg: String? = null): LyricGroup = LyricGroup(
        index = index,
        mainLine = main,
        bgLine = bg?.let {
            LyricLine(
                words = listOf(LyricWord(main.startTime, main.endTime, it)),
                startTime = main.startTime,
                endTime = main.endTime,
                isBG = true,
            )
        },
    )
}
