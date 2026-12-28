package app.trosic.ui.lyricsshare

/**
 * The video share's timeline and budget, worked out before a single frame is
 * drawn — pure, so the unit tests can pin every number the export will spend.
 *
 * The clip is a single timeline ([buildSegments]): each picked line
 * contributes its sing window with a short pre-roll, so a line never starts
 * mid-word, and stretches that overlap or abut merge into one continuous
 * segment. Everything between segments — unpicked lines, long interludes —
 * is simply not in the clip, so the soundtrack can never play words the
 * picture skipped. Video spans and audio clips are both derived from those
 * segments, which makes output length and audio length the same number by
 * construction. The whole clip is capped at [MAX_CLIP_MS] by cutting the
 * segment that straddles the cap, never by shrinking rests — there are none
 * left in the timeline to shrink.
 *
 * Quality is a rate, not a byte budget: each tier fixes a video bitrate
 * (and a soundtrack rate) per second, so a longer clip weighs more without
 * starving — the previous file-size target spent the same bytes on ten
 * seconds or sixty, leaving a minute of words at a slideshow's bitrate.
 * The one-minute cap bounds what a clip can weigh (a full minute at the
 * high tier is roughly 38 MB, and the sheet names the estimated weight
 * before the render starts). On a small device the tier itself drops —
 * smaller frames at the same rate — rather than the export gambling the
 * app's life on a full-size render.
 *
 * The same plan drives the sweep: [trackTimeAt] maps a moment of the output
 * clip back to its moment in the track, which is what the frame painter is
 * handed, so preview, export and audio can never drift apart.
 */

/** One export shape: frame size, rate and bitrates for a class of device. */
internal data class VideoTier(
    val width: Int,
    val height: Int,
    val fps: Int,
    /** The video bitrate every clip at this tier is encoded at, bits per second. */
    val videoBitrateBps: Int,
    val audioKbps: Int,
)

/** A capable phone: full story frames at thirty a second, at the bitrate they deserve. */
internal val VIDEO_TIER_HIGH = VideoTier(width = 1080, height = 1920, fps = 30, videoBitrateBps = 5_000_000, audioKbps = 128)

/** A small device: smaller frames at the same rate, half the video bitrate. */
internal val VIDEO_TIER_LOW = VideoTier(width = 720, height = 1280, fps = 30, videoBitrateBps = 2_500_000, audioKbps = 128)

/**
 * The tier a device can afford: Android's own low-RAM verdict, or a small
 * heap of total RAM, drops to [VIDEO_TIER_LOW] — the export's per-frame work
 * is sized for the phone it runs on, not the phone the reader owns.
 */
internal fun videoTierFor(totalRamMb: Long, isLowRam: Boolean): VideoTier =
    if (isLowRam || totalRamMb < LOW_RAM_THRESHOLD_MB) VIDEO_TIER_LOW else VIDEO_TIER_HIGH

/** One stretch of the output clip: output time [outStartMs]..[outEndMs] plays track time [trackStartMs]..[trackEndMs]. */
internal data class PlanSpan(
    val outStartMs: Long,
    val outEndMs: Long,
    val trackStartMs: Long,
    val trackEndMs: Long,
)

/** One continuous stretch of the song the clip's audio plays, in track time. */
internal data class AudioClip(val trackStartMs: Long, val trackEndMs: Long)

/**
 * Every line carrying a usable window: synced lines keep the ones
 * [buildShareLines] gave them, but only when *every* sung line's window is
 * usable — a single inverted or negative window would otherwise poison the
 * span maths into negative track times and an empty plan. Untimed (or
 * partly broken) lyrics get equal synthetic slots, line to line, so the
 * sweep and the spans are always reading the same clock.
 */
internal fun timedShareLines(lines: List<LyricsShareLine>, startAtMs: Long = 0L): List<LyricsShareLine> {
    val sung = lines.filter { !it.isGap }
    val allUsable = sung.isNotEmpty() && sung.all { line ->
        line.startMs != null && line.endMs != null && line.endMs > line.startMs && line.startMs >= 0L
    }
    if (allUsable) return lines
    // Untimed slots run on a clock of their own, starting where the reader
    // asked the clip to start (0 unless they chose otherwise in the sheet).
    var at = startAtMs.coerceAtLeast(0L)
    return lines.map { line ->
        val slot = if (line.isGap) UNSYNCED_GAP_SLOT_MS else UNSYNCED_LINE_SLOT_MS
        val timed = line.copy(startMs = at, endMs = at + slot)
        at += slot
        timed
    }
}

/** The worked-out clip: spans for the sweep, clips for the soundtrack, rates for the encoder. */
internal class VideoPlan(
    /** [lines] as timed by [timedShareLines] — the list the painter lays out and the spans align to. */
    val timedLines: List<LyricsShareLine>,
    val spans: List<PlanSpan>,
    val audioClips: List<AudioClip>,
    val durationMs: Long,
    val tier: VideoTier,
    val videoBitrateBps: Int,
    val audioBitrateBps: Int,
    /**
     * Sung lines the one-minute cap left out (cut short at the cap, or past
     * it entirely). The sheet names them so a clipped verse is a told
     * shortening, never a silent one.
     */
    val droppedLineCount: Int = 0,
) {
    val silent: Boolean get() = audioBitrateBps == 0

    /** What the finished file should weigh, at the negotiated rates. */
    val estimatedBytes: Long
        get() = (videoBitrateBps + audioBitrateBps).toLong() * durationMs / 8_000L

    /** The track moment playing at output moment [outMs], clamped to the clip. */
    fun trackTimeAt(outMs: Long): Long {
        val span = spans.lastOrNull { outMs >= it.outStartMs } ?: spans.firstOrNull() ?: return 0L
        val offset = (outMs - span.outStartMs).coerceIn(0L, span.trackEndMs - span.trackStartMs)
        return span.trackStartMs + offset
    }
}

/**
 * The plan for [lines] (already gap-marked and windowed by [buildShareLines])
 * at [tier], or null when there is nothing sung to play.
 *
 * [silent] is the caller's call — no stream resolved, or unsynced lyrics whose
 * sweep would only pretend to follow the song. Unsynced lines get synthetic
 * equal slots instead of windows, so a silent clip still steps line to line.
 */
internal fun buildVideoPlan(
    lines: List<LyricsShareLine>,
    tier: VideoTier,
    silent: Boolean,
    /** Where an untimed clip's synthetic slots begin; timed lines ignore it. */
    untimedStartMs: Long = 0L,
    /** The clip's length cap; the timeline's end handle lowers it for untimed clips. */
    maxDurationMs: Long = MAX_CLIP_MS,
): VideoPlan? {
    if (lines.none { !it.isGap && it.text.isNotBlank() }) return null
    // H.264 wants even frame sides; the tiers are built even, and this keeps
    // any future tier honest without a second thought at the encoder.
    val evenTier = tier.copy(width = tier.width - tier.width % 2, height = tier.height - tier.height % 2)
    if (evenTier.width <= 0 || evenTier.height <= 0) return null
    val timed = timedShareLines(lines, untimedStartMs)
    val segments = buildSegments(timed)
    if (segments.isEmpty()) return null

    // The one-minute cap falls on segments: a segment straddling it keeps its
    // head and loses its tail, segments past it never start. Every sung line
    // whose window is not fully kept — cut at the cap or past it entirely —
    // is counted, so the sheet can say so instead of trimming silently.
    val kept = mutableListOf<AudioClip>()
    var dropped = 0
    var outMs = 0L
    var capped = false
    for (segment in segments) {
        if (capped) {
            dropped += segment.lines.size
            continue
        }
        val clip = segment.clip
        val length = clip.trackEndMs - clip.trackStartMs
        if (outMs + length <= maxDurationMs) {
            kept += clip
            outMs += length
        } else {
            val allowance = maxDurationMs - outMs
            if (allowance > 0L) {
                val keptEnd = clip.trackStartMs + allowance
                kept += AudioClip(clip.trackStartMs, keptEnd)
                dropped += segment.lines.count { (it.endMs ?: keptEnd) > keptEnd }
            } else {
                // The minute is already exactly full: nothing of this segment
                // is kept, and no zero-length clip is manufactured for it.
                dropped += segment.lines.size
            }
            outMs = maxDurationMs
            capped = true
        }
    }
    if (kept.isEmpty()) return null
    val durationMs = outMs
    if (durationMs <= 0L) return null

    // One span per kept segment, laid end to end. The spans and the audio
    // clips below are the same stretches read two ways, so the sweep and
    // the soundtrack cannot drift apart.
    val spans = buildList {
        var out = 0L
        for (clip in kept) {
            val end = out + (clip.trackEndMs - clip.trackStartMs)
            add(PlanSpan(out, end, clip.trackStartMs, clip.trackEndMs))
            out = end
        }
    }

    val audioBps = if (silent) 0 else evenTier.audioKbps * 1_000
    // A fixed rate per tier, whatever the clip's length: lengthening the
    // clip must never dilute the picture.
    val videoBps = evenTier.videoBitrateBps
    return VideoPlan(timed, spans, kept, durationMs, evenTier, videoBps, audioBps, dropped)
}

/** One continuous stretch of the song, and the sung lines it was built from. */
private class Segment(var clip: AudioClip, val lines: MutableList<LyricsShareLine>)

/**
 * The clip's stretches of song, built once from the picked lines' sing
 * windows: each sung line contributes its window with a
 * [SEGMENT_PRE_ROLL_MS] lead-in (clamped at the track's start, so a line
 * never starts mid-word and never before the track does), and stretches
 * that overlap or abut — a picked run sung straight through, two lines
 * stamped on the same moment — merge into one segment. Stretches that do
 * not touch stay apart: the silence between them is unpicked singing or a
 * rest, and neither belongs in the clip. Gap markers contribute no
 * stretch of their own; the pre-roll of the next segment is the lead-in
 * the marker breathes over.
 */
private fun buildSegments(lines: List<LyricsShareLine>): List<Segment> {
    val out = mutableListOf<Segment>()
    lines.mapNotNull { line ->
        val start = line.startMs ?: return@mapNotNull null
        val end = line.endMs ?: return@mapNotNull null
        if (line.isGap || end <= start) {
            null
        } else {
            Segment(
                AudioClip((start - SEGMENT_PRE_ROLL_MS).coerceAtLeast(0L), end),
                mutableListOf(line),
            )
        }
    }
        .sortedBy { it.clip.trackStartMs }
        .forEach { next ->
            val last = out.lastOrNull()
            if (last != null && next.clip.trackStartMs <= last.clip.trackEndMs) {
                last.clip = AudioClip(last.clip.trackStartMs, maxOf(last.clip.trackEndMs, next.clip.trackEndMs))
                last.lines += next.lines
            } else {
                out += next
            }
        }
    return out
}

/** Below this much total RAM the render drops a tier, whatever Android says. */
private const val LOW_RAM_THRESHOLD_MB = 3_072L

/** Longest clip a share may run, in ms — a story's minute, not a song. */
internal const val MAX_CLIP_MS = 60_000L

/** Lead-in before each picked line's stamp, in ms: the breath before the word, so a segment never opens on top of a syllable. */
private const val SEGMENT_PRE_ROLL_MS = 250L

/** Slot a sung line gets with no timing to place it by. */
private const val UNSYNCED_LINE_SLOT_MS = 3_000L

/** Slot a gap marker gets in an untimed clip. */
private const val UNSYNCED_GAP_SLOT_MS = 2_000L

