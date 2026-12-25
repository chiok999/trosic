package app.trosic.core.lyrics

/**
 * LRC parsing, including the enhanced `<mm:ss.xx>` word stamps, ported from
 * `lib/lyrics/lrc.dart` (itself from Sonora's `music/src/lyrics/lrc.rs`, GPL-3.0-or-later).
 *
 * LRC is one of the common formats returned by the registered providers, and it has the most
 * dialects in the wild: two-digit or three-digit fractions, `.` or `:` before them, several
 * timestamps on one line for a repeated hook, and an `[offset:]` tag that shifts everything.
 * The parser here accepts all of it and normalises the result, because a sheet that is a
 * quarter second early on every line is the difference between lyrics that feel synced and
 * lyrics that feel broken.
 */

private val STAMP_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")

private val WORD_TAG = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")

private val OFFSET_TAG = Regex("^\\s*\\[offset:\\s*([+-]?\\d+)\\s*\\]", RegexOption.MULTILINE)

private val BACKGROUND_TAG = Regex("^\\s*\\[bg:(.*)]\\s*$", RegexOption.IGNORE_CASE)

private data class LrcRow(val source: String, val backgrounds: MutableList<String> = mutableListOf())

/**
 * A timestamp to milliseconds.
 *
 * The fraction is read by how many digits it has, not by value: `5` means 500 ms, `50` means
 * 500 ms, `500` means 500 ms. Treating them all as a decimal fraction is the single most common
 * way to parse LRC wrongly.
 */
private fun stamp(match: MatchResult): Long {
    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
    val fraction = match.groupValues[3]
    val milliseconds = when {
        fraction.isEmpty() -> 0L
        fraction.length == 1 -> fraction.toLong() * 100
        fraction.length == 2 -> fraction.toLong() * 10
        else -> fraction.substring(0, 3).toLong()
    }
    return minutes * 60_000 + seconds * 1_000 + milliseconds
}

/**
 * Reads an LRC sheet. Lines without a timestamp are ignored, `[offset:±n]` shifts every line,
 * and `<mm:ss.xx>` word stamps are turned into [LyricsWord]s.
 */
fun parseLrc(source: String, trackLengthMs: Long? = null): List<LyricsLine> {
    val offset = OFFSET_TAG.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val rows = mutableListOf<LrcRow>()
    var lead: LrcRow? = null
    for (raw in source.lineSequence()) {
        val background = BACKGROUND_TAG.matchEntire(raw)?.groupValues?.get(1)
        if (background != null) {
            lead?.backgrounds?.add(background)
            continue
        }
        val row = LrcRow(raw)
        rows += row
        // A background row belongs to the preceding timestamped lead row, not a metadata line.
        if (STAMP_TAG.find(raw)?.range?.first == 0) lead = row
    }

    val lines = mutableListOf<LyricsLine>()
    for (row in rows) {
        val line = row.source.trimEnd()
        if (line.isEmpty()) continue

        // Only the run of timestamps at the very start belongs to this line.
        val stamps = mutableListOf<Long>()
        var cursor = 0
        while (cursor < line.length) {
            val match = STAMP_TAG.find(line, cursor)
            if (match == null || match.range.first != cursor) break
            stamps.add(stamp(match) + offset)
            cursor = match.range.last + 1
        }
        if (stamps.isEmpty()) continue

        val body = line.substring(cursor)
        val words = mutableListOf<LyricsWord>()
        val text = StringBuilder()
        val wordTags = WORD_TAG.findAll(body).toList()
        if (wordTags.isEmpty()) {
            text.append(body)
        } else {
            text.append(body.substring(0, wordTags.first().range.first))
            for (i in wordTags.indices) {
                val start = stamp(wordTags[i]) + offset
                val end = if (i + 1 < wordTags.size) stamp(wordTags[i + 1]) + offset else null
                val spanEnd = if (i + 1 < wordTags.size) wordTags[i + 1].range.first else body.length
                val wordText = body.substring(wordTags[i].range.last + 1, spanEnd)
                text.append(wordText)
                if (wordText.trim().isNotEmpty()) {
                    words.add(LyricsWord(startMs = start, endMs = end, text = wordText))
                }
            }
        }

        val lineText = text.toString().trim()
        if (lineText.isEmpty()) continue
        val backgroundText = row.backgrounds
            .map { bodyText -> WORD_TAG.replace(bodyText, "").trim() }
            .filter(String::isNotEmpty)
            .joinToString(" ")

        for (start in stamps) {
            lines.add(
                LyricsLine(
                    startMs = start,
                    text = lineText,
                    // Word stamps are absolute to the first timestamp; re-using them for a line
                    // that repeats with several timestamps would place every word at the wrong
                    // offset.
                    words = if (stamps.size == 1) words else emptyList(),
                    background = backgroundText,
                ),
            )
        }
    }

    return normalizeLines(lines, trackLengthMs)
}
