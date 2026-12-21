package app.trosic.ui

import app.trosic.core.lyrics.LyricsHit
import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine as StageLine
import app.trosic.ui.amll.model.LyricWord as StageWord

/** Adapts Trosic provider timings to the lyric-stage model without losing word/vocal timing. */
internal fun LyricsHit.toStageGroups(durationMs: Long): List<LyricGroup> = lines.mapIndexed { index, line ->
    val endMs = line.endMs ?: lines.getOrNull(index + 1)?.startMs ?: durationMs.takeIf { it > line.startMs }
        ?: (line.startMs + 3_000L)
    val safeLineEnd = maxOf(line.startMs + 1L, endMs)
    val timedWords = if (line.words.isEmpty()) {
        listOf(StageWord(line.startMs, safeLineEnd, line.text))
    } else {
        line.words.mapIndexed { wordIndex, word ->
            val wordEnd = word.endMs ?: line.words.getOrNull(wordIndex + 1)?.startMs ?: endMs
            StageWord(word.startMs, maxOf(word.startMs + 1L, wordEnd), word.text)
        }
    }
    val background = line.background.trim().takeIf(String::isNotEmpty)?.let { text ->
        StageLine(
            words = listOf(StageWord(line.startMs, safeLineEnd, text)),
            startTime = line.startMs,
            endTime = safeLineEnd,
            isBG = true,
        )
    }
    LyricGroup(
        index = index,
        mainLine = StageLine(
            words = timedWords,
            startTime = line.startMs,
            endTime = safeLineEnd,
        ),
        bgLine = background,
    )
}
