package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The word sweep's arithmetic ([litCharCount]), including the long-break case:
 * a line-synced line is stamped by the adapter as one word stretching to the
 * next line, so sweeping by that word would leave the last line before a long
 * break almost unlit when the clip has already moved on. One word is not word
 * timing — the window is the clock, and it finishes one tail before it ends.
 */
class LyricsSweepTest {

    private val text25 = "abcdefghijklmnopqrstuvwxy"

    @Test
    fun sweepCompletesBeforeALongBreak() {
        // Window 10000..12600 (sung end 12000 + 600 tail). The full line must
        // stand lit at 12000 and hold until the window ends.
        fun litAt(trackMs: Long) = litCharCount(
            words = emptyList(),
            fullText = text25,
            textLength = 25,
            trackMs = trackMs,
            start = 10_000L,
            end = 12_600L,
        )
        assertEquals(10.9375f, litAt(10_875L), 0.001f)
        assertEquals(25f, litAt(12_000L), 0.001f)
        assertEquals(25f, litAt(12_599L), 0.001f)
        assertEquals(25f, litAt(12_600L), 0.001f)
    }

    @Test
    fun `a single-word line sweeps by its window not by the next stamp`() {
        // The adapter's shape for line-synced lyrics: one word from the line's
        // stamp to the next line's stamp, 40 s away across a break. Sweeping by
        // the word gives 0.625 of 25 chars at t=11000; the window gives 12.5.
        fun litAt(trackMs: Long) = litCharCount(
            words = listOf(LyricWord(startTime = 10_000L, endTime = 50_000L, word = text25)),
            fullText = text25,
            textLength = 25,
            trackMs = trackMs,
            start = 10_000L,
            end = 12_600L,
        )
        assertEquals(12.5f, litAt(11_000L), 0.001f)
        assertEquals(25f, litAt(12_000L), 0.001f)
        assertEquals(25f, litAt(12_599L), 0.001f)
    }

    @Test
    fun `multi-word timings sweep word by word`() {
        fun litAt(trackMs: Long) = litCharCount(
            words = listOf(
                LyricWord(startTime = 0L, endTime = 1_000L, word = "aa "),
                LyricWord(startTime = 1_000L, endTime = 3_000L, word = "bbb"),
            ),
            fullText = "aa bbb",
            textLength = 6,
            trackMs = trackMs,
            start = 0L,
            end = 3_600L,
        )
        assertEquals(0f, litAt(0L), 0.001f)
        assertEquals(1.5f, litAt(500L), 0.001f)
        assertEquals(3.75f, litAt(1_500L), 0.001f)
        assertEquals(6f, litAt(3_000L), 0.001f)
        assertEquals(6f, litAt(9_999L), 0.001f)
    }

    @Test
    fun `leading whitespace belongs to the first word`() {
        // fullText coordinates include the leading spaces; the count starts
        // negative by that many so completion lands exactly on the trimmed
        // length, neither short nor over.
        fun litAt(trackMs: Long) = litCharCount(
            words = listOf(
                LyricWord(startTime = 0L, endTime = 1_000L, word = "  aa "),
                LyricWord(startTime = 1_000L, endTime = 3_000L, word = "bbb"),
            ),
            fullText = "  aa bbb",
            textLength = 6,
            trackMs = trackMs,
            start = 0L,
            end = 3_600L,
        )
        assertEquals(0.5f, litAt(500L), 0.001f)
        assertEquals(6f, litAt(3_000L), 0.001f)
    }

    @Test
    fun `the fallback is dark before the window and lit from its sung end`() {
        fun litAt(trackMs: Long) = litCharCount(
            words = emptyList(),
            fullText = text25,
            textLength = 25,
            trackMs = trackMs,
            start = 10_000L,
            end = 12_600L,
        )
        assertEquals(0f, litAt(9_000L), 0.001f)
        assertEquals(0f, litAt(10_000L), 0.001f)
        assertEquals(18.75f, litAt(11_500L), 0.001f)
    }

    @Test
    fun `a window shorter than the tail lights fully instead of dividing by a negative span`() {
        fun litAt(trackMs: Long) = litCharCount(
            words = emptyList(),
            fullText = "0123456789",
            textLength = 10,
            trackMs = trackMs,
            start = 0L,
            end = 300L,
        )
        assertEquals(0f, litAt(0L), 0.001f)
        assertEquals(10f, litAt(150L), 0.001f)
    }
}
