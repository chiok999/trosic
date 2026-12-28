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
)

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
     * the video then exports silent rather than failing.
     */
    val streamUri: String? = null,
)

/**
 * How much text one card is allowed to hold: the picked words, in characters.
 *
 * About five short lines — the point where the size ladder still lands near
 * its top rung and the type stays big enough to read in a chat without
 * pinching. Past it the only ways to keep going would be to shrink the type
 * or to grow the card past the 9:16 it is meant to be, so the picker stops
 * instead: the line is not added, and a message says why. Nothing already
 * picked is ever dropped.
 */
internal const val SHARE_CARD_CHAR_BUDGET = 250

/**
 * Whether a line of [text] can still join a selection already holding [taken]
 * characters. Only the words are counted — a background vocal drawn under a
 * line rides along free, the way it does in the player.
 */
internal fun fitsOnCard(taken: Int, text: String?): Boolean =
    taken + (text?.length ?: 0) <= SHARE_CARD_CHAR_BUDGET

/** Characters of picked main-line text in [picks], for the budget check. */
internal fun shareUsedChars(groups: List<LyricGroup>, picks: Set<Int>): Int =
    picks.sumOf { groups.getOrNull(it)?.mainLine?.fullText?.trim()?.length ?: 0 }

/**
 * The picked lines as card lines, in order, with a gap marker wherever the
 * pick jumps over unchosen lines or an instrumental interlude of at least
 * [GAP_NOTICE_MS] sits between two picked lines.
 *
 * Pure on purpose: the picker owns the gestures, this owns the reading of
 * them, and the unit tests pin the reading.
 */
internal fun buildShareLines(groups: List<LyricGroup>, picks: Set<Int>): List<LyricsShareLine> {
    val lines = groups.map { it.mainLine }
    val chosen = picks.sorted()
    val synced = lines.any { line ->
        line.startTime > 0L || line.words.any { word -> word.endTime > word.startTime }
    }
    return buildList {
        chosen.forEachIndexed { position, index ->
            val main = lines.getOrNull(index) ?: return@forEachIndexed
            val text = main.fullText.trim()
            if (text.isBlank()) return@forEachIndexed
            if (position > 0) {
                val prevIndex = chosen[position - 1]
                val skipped = index > prevIndex + 1
                val prevWindow = if (synced) singWindow(lines, prevIndex, index) else null
                val gapStart = prevWindow?.second
                val currStart = main.startTime.coerceAtLeast(0L)
                val interlude = synced && gapStart != null && currStart - gapStart >= GAP_NOTICE_MS
                if (skipped || interlude) {
                    var gStart: Long? = null
                    var gEnd: Long? = null
                    if (synced && gapStart != null && currStart > gapStart) {
                        val dur = currStart - gapStart
                        if (dur <= MAX_GAP_SHARE_MS) {
                            gStart = gapStart
                            gEnd = currStart
                        } else {
                            // Capped long skip: play the lead-in to the next line
                            // so the video transitions naturally instead of cutting dead air.
                            gStart = currStart - MAX_GAP_SHARE_MS
                            gEnd = currStart
                        }
                    }
                    add(LyricsShareLine(text = "", subText = null, isGap = true, startMs = gStart, endMs = gEnd))
                }
            }
            val window = if (synced) singWindow(lines, index, chosen.getOrNull(position + 1)) else null
            val bg = groups.getOrNull(index)?.bgLine?.fullText?.trim()
                ?.takeIf { it.isNotBlank() && it != text }
            add(
                LyricsShareLine(
                    text = text,
                    subText = bg,
                    startMs = window?.first,
                    endMs = window?.second,
                    timing = main.takeIf { synced },
                ),
            )
        }
    }
}

/**
 * The stretch of the track line [index] of [lines] is sung over, for the share
 * video: from its stamp to the next line's, so a run of picked lines plays as
 * one unbroken take. The last line of a run stops where it was sung until
 * (plus a breath of tail), never running on through a long instrumental.
 */
internal fun singWindow(lines: List<LyricLine>, index: Int, nextPicked: Int?): Pair<Long, Long>? {
    val line = lines.getOrNull(index) ?: return null
    val start = line.startTime.coerceAtLeast(0L)
    val nextStamp = lines.getOrNull(index + 1)?.startTime?.takeIf { it > start }
    val sungUntil = line.endTime.takeIf { it > start }
    val hasInterlude = sungUntil != null && nextStamp != null && (nextStamp - sungUntil) >= 3_000L

    val end = if (nextPicked == index + 1 && nextStamp != null && !hasInterlude) {
        nextStamp
    } else {
        val tail = sungUntil?.plus(SHARE_TAIL_MS)
            ?: nextStamp
            ?: (start + SHARE_LINE_FALLBACK_MS)
        minOf(tail, nextStamp ?: Long.MAX_VALUE, start + SHARE_LINE_MAX_MS)
    }
    return start to end
}

/** A beat of air after a line's own end, so its last word isn't clipped. */
private const val SHARE_TAIL_MS = 600L

/** A last line with nothing after it to time it by. */
private const val SHARE_LINE_FALLBACK_MS = 5_000L

/** Longest one line is held for when it ends a run: no minute-long outros. */
private const val SHARE_LINE_MAX_MS = 9_000L

/** Longest an instrumental gap between picked lines is held in the share clip. */
private const val MAX_GAP_SHARE_MS = 20_000L

/** An interlude at least this long between picked lines earns a gap marker. */
private const val GAP_NOTICE_MS = 1_500L
