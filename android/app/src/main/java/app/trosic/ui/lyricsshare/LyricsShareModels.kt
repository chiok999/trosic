package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine
import app.trosic.ui.amll.model.PaletteColors

/**
 * One picked passage, as the text that goes on the share card.
 *
 * Held as plain text (plus the timed [timing] line when the lyrics are synced)
 * because the card has no idea what a line's timing is: it is handed what the
 * reader was looking at, background vocal and all, and nothing else.
 *
 * Adapted from BitChord's lyrics sharing (GPLv3, like Trosic) with its logic
 * kept — the budget, the gap markers, the sing windows — and the shapes
 * re-expressed over Trosic's own stage models.
 *
 * @property subText The background vocal drawn small underneath, or null when
 * the group has none.
 * @property isGap A stand-in for the lines skipped between two picked ones,
 * drawn as "(...)" rather than as words.
 */
internal data class LyricsShareLine(
    val text: String,
    val subText: String? = null,
    val isGap: Boolean = false,
    /**
     * Where the line is sung in the track, when the lyrics are synced: the
     * share video plays this stretch of the song and lights the line for it.
     * Null for unsynced lyrics and for gap markers without a window.
     */
    val startMs: Long? = null,
    val endMs: Long? = null,
    /**
     * The line as the player animates it — word timings included — so the
     * share video can sweep the words exactly as the player does.
     * Null for unsynced lyrics.
     */
    val timing: LyricLine? = null,
    /**
     * The background vocal's own timed line, when the provider timed it —
     * so the small line underneath sweeps with its own words instead of
     * sitting flat while the line above it lights. Null whenever [subText]
     * is absent or carries no timing of its own.
     */
    val subTiming: LyricLine? = null,
) {
    /**
     * Whether this line carries real timing (a stamp, or words that span
     * time). Unsynced material converted for sharing has neither, and must
     * never be handed sing windows: a window invented from a zero stamp
     * would light every line from the first frame of the clip.
     */
    val hasTiming: Boolean
        get() = !isGap && (startMs != null || timing?.hasTiming == true)
}

/** Whether this stage line carries real timing: a stamp past zero, or any word spanning time. */
internal val LyricLine.hasTiming: Boolean
    get() = startTime > 0L || words.any { it.endTime > it.startTime }

/** The four ways a share can be dressed. One painter, four looks — a look is data (see the painter's spec table), never a second painter. */
internal enum class ShareLook {
    /** Huge left-aligned type filling the frame, small credit at the bottom. */
    POSTER,

    /** Blurred full-bleed artwork, one active line centred and large. */
    GLOW,

    /** A turning record with the sleeve, the lyrics underneath. */
    VINYL,

    /** Flat colour, type only. */
    MINIMAL,
}

/**
 * Everything the card renderer needs, gathered once by the lyrics screen:
 * who the song is, where its sleeve is, the palette the lyrics were picked
 * over, and the picked lines.
 */
internal data class LyricsShareRequest(
    val title: String,
    val artist: String,
    /** Remote URL or local artwork URI, whatever the player already resolved. */
    val artworkUrl: String?,
    /** The lyrics screen's palette at pick time; the card backdrop is built from it. */
    val palette: PaletteColors?,
    val lines: List<LyricsShareLine>,
    /**
     * The playing item's URI (`trosic-stream://…` for streamed tracks), read at
     * share time for the video export's audio. Null when nothing is resolved —
     * the video then exports silent rather than failing. Only ever set when
     * the URI still belongs to the item the lines were picked from.
     */
    val streamUri: String? = null,
    /** How the passage is dressed; chosen in the share sheet, [ShareLook.POSTER] until then. */
    val look: ShareLook = ShareLook.POSTER,
)

/**
 * How much *row* one card is allowed to hold, in weighted characters: wide
 * (CJK) glyphs count double, a background vocal counts at half its length,
 * and every line pays one for the gap above it. This is the picker's budget —
 * counting characters of the main line alone, as v1.10.111 did, let thirty
 * five "yeah oh" lines through and the card drew off its own frame.
 */
internal const val SHARE_ROW_BUDGET = 260


/** The most sung lines one card ever carries, however short they are. */
internal const val SHARE_MAX_LINES = 6

/**
 * A seconds count as a clock: `0:05`, `12:34`, or `1:01:01` past the hour.
 * For the untimed clip's start choice in the sheet.
 */
/**
 * [lines] trimmed to the song window [startMs]..[endMs]: sung lines whose
 * window overlaps it survive, gap markers survive only between two kept
 * lines (a marker with nothing after or before it would only confess to a
 * skip nobody can see). A window that would empty the passage leaves it
 * untouched — trimming everything is a picking decision, not an accident
 * of a dragged handle.
 */
internal fun trimShareLines(lines: List<LyricsShareLine>, startMs: Long, endMs: Long): List<LyricsShareLine> {
    val kept = lines.indices.filter { index ->
        val line = lines[index]
        !line.isGap && (line.endMs ?: Long.MAX_VALUE) > startMs && (line.startMs ?: 0L) < endMs
    }
    if (kept.isEmpty()) return lines
    val first = kept.first()
    val last = kept.last()
    val keptSet = kept.toSet()
    return lines.filterIndexed { index, line -> if (line.isGap) index in first..last else index in keptSet }
}

internal fun formatClock(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    val secs = seconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, secs)
    } else {
        "%d:%02d".format(minutes, secs)
    }
}

/**
 * The weighted length of [text]: a wide glyph (CJK, fullwidth) occupies two
 * narrow cells, an astral character (emoji, rare CJK) one grapheme. Spaces
 * count — they are width the painter has to lay out too.
 */
internal fun weightedChars(text: String?): Int {
    if (text.isNullOrEmpty()) return 0
    var total = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        total += if (isWideCodePoint(cp)) 2 else 1
        i += Character.charCount(cp)
    }
    return total
}

private fun isWideCodePoint(cp: Int): Boolean =
    cp in 0x1100..0x115F || // Hangul Jamo
        cp in 0x2E80..0x9FFF || // CJK radicals, ideographs, syllables
        cp in 0xAC00..0xD7AF || // Hangul syllables
        cp in 0xF900..0xFAFF || // compatibility ideographs
        cp in 0xFE30..0xFE6F || // small forms
        cp in 0xFF00..0xFF60 || // fullwidth forms
        cp in 0xFFE0..0xFFE6 ||
        cp > 0xFFFF // astral planes render wide in practice

/** The row cost of one picked group: its words, its background vocal at half weight, plus its gap. */
internal fun rowCostOf(group: LyricGroup?): Int {
    val main = group?.mainLine?.fullText?.trim().orEmpty()
    if (main.isEmpty()) return 0
    val sub = group?.bgLine?.fullText?.trim()?.takeIf { it.isNotBlank() && it != main }.orEmpty()
    return weightedChars(main) + (weightedChars(sub) + 1) / 2 + 1
}

/** The row cost of one already-built share line (gap markers cost their marker). */
internal fun rowCostOf(line: LyricsShareLine): Int {
    if (line.isGap) return weightedChars("...")
    val text = line.text.trim()
    if (text.isEmpty()) return 0
    val sub = line.subText?.trim()?.takeIf { it.isNotBlank() && it != text }.orEmpty()
    return weightedChars(text) + (weightedChars(sub) + 1) / 2 + 1
}

/**
 * Whether [group] can still join a selection already holding [usedRows]
 * weighted rows across [pickedCount] lines.
 *
 * One exemption, on purpose: a single line always fits alone. A long sung
 * line that exceeds the whole budget would otherwise open pick mode with
 * nothing chosen and no way out; alone, the painter simply sets it smaller.
 */
internal fun fitsOnCard(usedRows: Int, pickedCount: Int, group: LyricGroup?): Boolean {
    val cost = rowCostOf(group)
    if (cost == 0) return false
    if (pickedCount == 0) return true
    return pickedCount < SHARE_MAX_LINES && usedRows + cost <= SHARE_ROW_BUDGET
}

/** Weighted rows of picked groups in [picks], for the budget check and readout. */
internal fun shareUsedRows(groups: List<LyricGroup>, picks: Set<Int>): Int =
    picks.sumOf { rowCostOf(groups.getOrNull(it)) }

/**
 * The picked lines as card lines, in order, with a gap marker wherever the
 * pick jumps over unchosen lines. An instrumental between two picked
 * neighbours earns no marker: nothing was omitted there, and the timeline
 * moves on from the sung end.
 *
 * Pure on purpose: the picker owns the gestures, this owns the reading of
 * them, and the unit tests pin the reading.
 */
internal fun buildShareLines(groups: List<LyricGroup>, picks: Set<Int>): List<LyricsShareLine> {
    val lines = groups.map { it.mainLine }
    val chosen = picks.sorted()
    // Sync is a property of the timing data, believed only when some line
    // actually carries it. Zero-stamped lines (unsynced lyrics converted for
    // sharing) get no windows and no sweep timing — inventing either would
    // light the whole passage at the clip's first frame.
    val synced = lines.any { it.hasTiming }
    return buildList {
        chosen.forEachIndexed { position, index ->
            val main = lines.getOrNull(index) ?: return@forEachIndexed
            val text = main.fullText.trim()
            if (text.isBlank()) return@forEachIndexed
            if (position > 0) {
                val prevIndex = chosen[position - 1]
                // The marker means lines were omitted here. An instrumental
                // between two picked neighbours is not an omission: no marker,
                // and the timeline moves on from the sung end.
                if (index > prevIndex + 1) {
                    val prevWindow = if (synced) singWindow(lines, prevIndex, index) else null
                    val gapStart = prevWindow?.second
                    val currStart = main.startTime.coerceAtLeast(0L)
                    var gStart: Long? = null
                    var gEnd: Long? = null
                    if (synced && gapStart != null && currStart > gapStart) {
                        val dur = currStart - gapStart
                        if (dur <= MAX_GAP_SHARE_MS) {
                            gStart = gapStart
                            gEnd = currStart
                        } else {
                            // Capped long skip: the marker holds the last stretch
                            // of the skipped singing before the next picked line.
                            gStart = currStart - MAX_GAP_SHARE_MS
                            gEnd = currStart
                        }
                    }
                    add(LyricsShareLine(text = "", subText = null, isGap = true, startMs = gStart, endMs = gEnd))
                }
            }
            val window = if (synced) singWindow(lines, index, chosen.getOrNull(position + 1)) else null
            val bgLine = groups.getOrNull(index)?.bgLine
            val bg = bgLine?.fullText?.trim()?.takeIf { it.isNotBlank() && it != text }
            add(
                LyricsShareLine(
                    text = text,
                    subText = bg,
                    startMs = window?.first,
                    endMs = window?.second,
                    timing = main.takeIf { synced && main.hasTiming },
                    subTiming = bgLine?.takeIf { bg != null && synced && it.hasTiming },
                ),
            )
        }
    }
}

/**
 * The stretch of the track line [index] of [lines] is sung over, for the share
 * video: from its stamp to its sung end, extended into the next line's stamp
 * only when the two are sung continuously. A run of picked lines plays as one
 * unbroken take; a line before a long instrumental keeps its own length
 * instead of holding the screen through the break.
 *
 * The sung end is estimated, not trusted: line-synced providers end a line
 * where the next one begins, instrumental included, so the declared end of
 * a short line before a forty-second break is the break wearing the line's
 * name. [sungWindowEnd] believes a declared end only when it is plausible
 * for the words.
 */
internal fun singWindow(lines: List<LyricLine>, index: Int, nextPicked: Int?): Pair<Long, Long>? {
    val line = lines.getOrNull(index) ?: return null
    val start = line.startTime.coerceAtLeast(0L)
    val nextStamp = lines.getOrNull(index + 1)?.startTime?.takeIf { it > start }
    val sungEnd = sungWindowEnd(line)
    val continuous = nextPicked == index + 1 && nextStamp != null && nextStamp - sungEnd < BREAK_THRESHOLD_MS
    val end = if (continuous) {
        nextStamp
    } else {
        minOf(sungEnd + SHARE_TAIL_MS, nextStamp ?: Long.MAX_VALUE, start + SHARE_LINE_MAX_MS)
    }
    return start to end.coerceAtLeast(start + 1L)
}

/**
 * When [line] stops being sung. A multi-word line whose last word carries a
 * measured end ([LyricLine.lastWordEndIsMeasured]) is believed outright,
 * however long it claims: word timings know where the singing stopped, and
 * slow singing is slow singing. Every other line is believed only while its
 * earliest claimed end — its own end stamp or its last word's end — is
 * plausible for the words, and capped to a text-based estimate otherwise.
 * Line-synced data claims the next line's stamp as its end; past a long
 * break that claim is the break, not the singing.
 */
internal fun sungWindowEnd(line: LyricLine): Long {
    val start = line.startTime.coerceAtLeast(0L)
    if (line.words.size > 1 && line.lastWordEndIsMeasured) {
        val lastEnd = line.words.last().endTime
        if (lastEnd > start) return lastEnd
    }
    val estimated = estimateSungMs(line.fullText)
    val claimed = listOfNotNull(
        line.endTime.takeIf { it > start },
        line.words.maxOfOrNull { it.endTime }?.takeIf { it > start },
    ).minOrNull()
    return if (claimed != null && claimed - start <= estimated * 2L + SUNG_SLACK_MS) {
        claimed
    } else {
        start + estimated
    }
}

/**
 * How long [text] takes to sing, from its length alone: roughly seventy
 * milliseconds a character, clamped so a shout and a verse both stay sane.
 * Only ever used to distrust an implausible declared end, never to stretch
 * a plausible one.
 */
internal fun estimateSungMs(text: String): Long {
    val chars = weightedChars(text.trim())
    return (chars * SUNG_MS_PER_CHAR).coerceIn(SUNG_MIN_MS, SUNG_MAX_MS)
}

/** A breath of air after a line's own end, so its last word isn't clipped. */
internal const val SHARE_TAIL_MS = 600L

/** Longest one line is held for when it ends a run: no minute-long outros. */
private const val SHARE_LINE_MAX_MS = 30_000L

/** A rest at least this long after the sung end breaks a run instead of extending it. */
private const val BREAK_THRESHOLD_MS = 3_000L

/** Slack over the sing estimate before a declared end stops being believed. */
private const val SUNG_SLACK_MS = 2_000L

/** Singing pace the estimate assumes, in milliseconds per weighted character. */
private const val SUNG_MS_PER_CHAR = 70L

/** Shortest sung span the estimate will claim. */
private const val SUNG_MIN_MS = 2_000L

/** Longest sung span the estimate will claim. */
private const val SUNG_MAX_MS = 25_000L

/** Longest an instrumental gap between picked lines is held in the share clip. */
private const val MAX_GAP_SHARE_MS = 20_000L

