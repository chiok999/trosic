package app.trosic.ui

import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLine
import app.trosic.core.lyrics.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsAdapterTest {
    @Test
    fun carriesProviderWordTimingsAndBackgroundVocalsIntoPlayerStage() {
        val hit = LyricsHit(
            source = "test",
            lines = listOf(
                LyricsLine(
                    startMs = 1_000,
                    text = "Hello world",
                    words = listOf(
                        LyricsWord(startMs = 1_000, endMs = 1_400, text = "Hello "),
                        LyricsWord(startMs = 1_400, endMs = 2_000, text = "world"),
                    ),
                    background = "oh",
                ),
                LyricsLine(startMs = 2_500, text = "Again", endMs = 3_200),
            ),
        )

        val groups = hit.toStageGroups(durationMs = 5_000)

        assertEquals(2, groups.size)
        assertEquals(1_000L, groups[0].mainLine.words[0].startTime)
        assertEquals(1_400L, groups[0].mainLine.words[0].endTime)
        assertEquals("Hello world", groups[0].mainLine.fullText)
        assertEquals("oh", groups[0].bgLine?.fullText)
        assertEquals(2_500L, groups[0].mainLine.endTime)
        assertEquals(3_200L, groups[1].mainLine.endTime)
        // The first line's last word carries a provider stamp; the second
        // line is plain-timed and the adapter stamped its only word itself.
        assertTrue(groups[0].mainLine.lastWordEndIsMeasured)
        assertFalse(groups[1].mainLine.lastWordEndIsMeasured)
    }

    @Test
    fun theLastWordEndIsMeasuredOnlyWhenTheProviderStampedIt() {
        val hit = LyricsHit(
            source = "test",
            lines = listOf(
                LyricsLine(
                    startMs = 1_000,
                    text = "Hello world",
                    words = listOf(
                        LyricsWord(startMs = 1_000, endMs = 1_400, text = "Hello "),
                        LyricsWord(startMs = 1_400, endMs = null, text = "world"),
                    ),
                ),
                LyricsLine(
                    startMs = 3_000,
                    text = "Again now",
                    words = listOf(
                        LyricsWord(startMs = 3_000, endMs = null, text = "Again "),
                        LyricsWord(startMs = 3_100, endMs = 3_600, text = "now"),
                    ),
                ),
            ),
        )

        val groups = hit.toStageGroups(durationMs = 5_000)

        // Only the last word's own stamp counts: an end filled in from the
        // line chain is not measured, however the earlier words were stamped.
        assertFalse(groups[0].mainLine.lastWordEndIsMeasured)
        assertTrue(groups[1].mainLine.lastWordEndIsMeasured)
    }

    @Test
    fun createsUsableWordTimingForPlainTimedLinesAndReturnsNoGroupsForPlainText() {
        val synced = LyricsHit(
            source = "test",
            lines = listOf(LyricsLine(startMs = 400, text = "One line")),
        )
        val group = synced.toStageGroups(durationMs = 0).single()
        assertEquals(400L, group.mainLine.words.single().startTime)
        assertEquals(3_400L, group.mainLine.words.single().endTime)
        assertEquals("One line", group.mainLine.fullText)

        assertTrue(LyricsHit(source = "plain", plain = "Un-timed lyrics").toStageGroups(0).isEmpty())
    }
}
