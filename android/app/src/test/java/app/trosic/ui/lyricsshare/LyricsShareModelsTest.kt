package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine
import app.trosic.ui.amll.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules that keep a share card from being handed a verse it could only
 * set in type too small to read — the card draws everything it is given, so
 * the pick (and the line-building that follows it) is the one place a limit
 * can sit. Adapted from BitChord's LyricsShareCardTest (GPLv3), extended for
 * the row budget that replaced the character count after thirty-five short
 * lines walked straight off a v1.10.111 card.
 */
class LyricsShareModelsTest {
    /** At the length a line of a song usually has. */
    private val shortLine = "Nie dzwoń do mnie teraz, nie przeszkadzaj mi"

    @Test fun fiveShortLinesStillFit() {
        var used = 0
        repeat(5) { i ->
            val group = group(i, stageLine(shortLine, 0, 3_000))
            assertTrue("line ${i + 1} must be pickable", fitsOnCard(used, i, group))
            used += rowCostOf(group)
        }
    }

    @Test fun aSixthLineIsRefusedHoweverShort() {
        var used = 0
        repeat(SHARE_MAX_LINES) { i ->
            val group = group(i, stageLine("yeah oh", 0, 3_000))
            used += rowCostOf(group)
        }
        val sixth = group(SHARE_MAX_LINES, stageLine("yeah oh", 0, 3_000))
        assertFalse(fitsOnCard(used, SHARE_MAX_LINES, sixth))
    }

    @Test fun thirtyFiveShortLinesCannotAllFit() {
        val groups = (0 until 35).map { group(it, stageLine("yeah oh", it * 4_000L, it * 4_000L + 3_000)) }
        val picks = mutableSetOf<Int>()
        var used = 0
        for (candidate in groups) {
            if (fitsOnCard(used, picks.size, candidate)) {
                picks += candidate.index
                used += rowCostOf(candidate)
            }
        }
        assertTrue(picks.size <= SHARE_MAX_LINES)
        assertTrue(used <= SHARE_ROW_BUDGET)
    }

    @Test fun aSingleOverlongLineStillFitsAlone() {
        val longGroup = group(0, stageLine("x".repeat(SHARE_ROW_BUDGET + 50), 0, 9_000))
        // Alone it always fits — the painter sets it smaller instead of the
        // pick mode opening with nothing chosen and no way out.
        assertTrue(fitsOnCard(0, 0, longGroup))
        // Behind anything else, the budget rule applies again.
        assertFalse(fitsOnCard(10, 1, longGroup))
    }

    @Test fun aLineWithNoWordsCostsNothingAndFitsNowhere() {
        val blank = group(0, stageLine(" ", 0, 3_000))
        assertEquals(0, rowCostOf(blank))
        assertFalse(fitsOnCard(0, 0, blank))
    }

    @Test fun backgroundVocalCountsAtHalfWeight() {
        val plain = group(0, stageLine("abcd", 0, 3_000))
        val withBg = group(0, stageLine("abcd", 0, 3_000), bg = "abcdefgh")
        assertEquals(5, rowCostOf(plain))
        assertEquals(9, rowCostOf(withBg))
    }

    @Test fun wideGlyphsCountDouble() {
        assertEquals(6, weightedChars("a你好b"))
        assertEquals(8, weightedChars("你好世界"))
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

    @Test fun consecutivePicksHaveNoGapMarker() {
        // Two picked neighbours either side of a long instrumental: nothing
        // was omitted between them, so no marker — the timeline just moves
        // on from the first line's sung end.
        val groups = listOf(
            group(0, stageLine("first", 0, 3_000)),
            group(1, stageLine("second", 20_000, 23_000)),
        )
        val lines = buildShareLines(groups, setOf(0, 1))
        assertEquals(2, lines.size)
        assertTrue(lines.none { it.isGap })
        // The first line still ends at its own sung-until plus the tail.
        assertEquals(3_600L, lines[0].endMs)
    }

    @Test fun aSlowWordTimedLineIsNotCutByTheEstimate() {
        // 25 characters genuinely sung over seven seconds, word-timed end
        // to end with the last word's end measured: the estimate would cap
        // this at two seconds, and the stamp wins instead.
        val line = LyricLine(
            words = listOf(
                LyricWord(10_000, 13_500, "abcdefghijklm"),
                LyricWord(13_500, 17_000, "nopqrstuvwxy"),
            ),
            startTime = 10_000,
            endTime = 17_000,
            lastWordEndIsMeasured = true,
        )
        assertEquals(17_000L, sungWindowEnd(line))
        val lines = buildShareLines(listOf(group(0, line)), setOf(0))
        // The window keeps the measured end plus the breath of tail.
        assertEquals(17_600L, lines[0].endMs)
    }

    @Test fun aFilledLastWordEndIsStillDistrusted() {
        // Identical stamps, but the last word's end was filled in by the
        // adapter rather than measured: the estimate rules again.
        val line = LyricLine(
            words = listOf(
                LyricWord(10_000, 13_500, "abcdefghijklm"),
                LyricWord(13_500, 17_000, "nopqrstuvwxy"),
            ),
            startTime = 10_000,
            endTime = 17_000,
            lastWordEndIsMeasured = false,
        )
        assertEquals(12_000L, sungWindowEnd(line))
    }

    @Test fun aSingleMeasuredWordIsNotTrustedEither() {
        // One word is not word timing, stamp or no stamp: a single-word
        // line's "measured" end is the next stamp wearing a stamp's clothes.
        val line = LyricLine(
            words = listOf(LyricWord(10_000, 17_000, "abcdefghijklmnopqrstuvwxy")),
            startTime = 10_000,
            endTime = 17_000,
            lastWordEndIsMeasured = true,
        )
        assertEquals(12_000L, sungWindowEnd(line))
    }

    @Test fun aFabricatedEndIsNotTrustedPastALongBreak() {
        // Line-synced data ends a line where the next begins; for a five-word
        // line stamped thirty seconds long, that end is the break wearing the
        // line's name. The sung estimate (not the stamp) bounds the window.
        val groups = listOf(group(0, stageLine("outro", 10_000, 40_000)))
        val lines = buildShareLines(groups, setOf(0))
        assertEquals(1, lines.size)
        assertEquals(10_000L, lines[0].startMs)
        assertEquals(12_600L, lines[0].endMs)
    }

    @Test fun aPlausibleDeclaredEndIsTrusted() {
        // Sixty characters genuinely sung over nine seconds: the claim fits
        // the words, so the window keeps it (plus the breath of tail).
        val text = "word ".repeat(12).trim()
        val groups = listOf(
            group(0, stageLine(text, 0, 9_000)),
            group(1, stageLine("next", 12_000, 15_000)),
        )
        val lines = buildShareLines(groups, setOf(0))
        assertEquals(9_600L, lines[0].endMs)
    }

    @Test fun aLineBeforeALongBreakKeepsItsOwnLength() {
        val groups = listOf(
            group(0, stageLine("first", 0, 3_000)),
            group(1, stageLine("second", 20_000, 23_000)),
        )
        val lines = buildShareLines(groups, setOf(0, 1))
        // Sung line "first" ends at its own end plus tail — not held to :20.
        assertEquals(3_600L, lines[0].endMs)
    }

    @Test fun untimedLinesGetNoWindowsAndNoSweep() {
        val groups = listOf(
            group(0, stageLine("first line", 0, 0)),
            group(1, stageLine("second line", 0, 0)),
        )
        val lines = buildShareLines(groups, setOf(0, 1))
        assertEquals(2, lines.size)
        lines.forEach { line ->
            assertEquals(null, line.startMs)
            assertEquals(null, line.endMs)
            assertEquals(null, line.timing)
            assertFalse(line.hasTiming)
        }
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
