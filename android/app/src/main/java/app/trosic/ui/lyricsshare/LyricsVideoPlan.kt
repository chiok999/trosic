package app.trosic.ui.lyricsshare

/**
 * The video share's timeline and budget, worked out before a single frame is
 * drawn — pure, so the unit tests can pin every number the export will spend.
 *
 * The clip is built from the picked lines' own sing windows ([LyricsShareLine]
 * start/end), compressed where the song rests: an interlude longer than
 * [GAP_AUDIO_CAP_MS] between picks is shortened to that much lead-in under the
 * gap marker, so a verse picked either side of a long instrumental still
 * comes out as a short clip rather than the instrumental with lyrics at both
 * ends. The whole clip is capped at [MAX_CLIP_MS]; gap allowances shrink
 * first, and only a pathological passage loses the tail of its last line.
 *
 * Size is a budget, not a hope: [VideoTier.targetBytes] is what the finished
 * file may weigh, the audio takes its share off the top, and the video
 * bitrate is whatever is left for the seconds there are. On a small device
 * the tier itself drops — lower resolution and frame rate, a smaller budget —
 * rather than the export gambling the app's life on a full-size render.
 *
 * The same plan drives the sweep: [trackTimeAt] maps a moment of the output
 * clip back to its moment in the track, which is what the frame painter is
 * handed, so preview, export and audio can never drift apart.
 */

/** One export shape: frame size, rate and byte budget for a class of device. */
internal data class VideoTier(
    val width: Int,
    val height: Int,
    val fps: Int,
    /** What the finished file should weigh, in bytes. A target, not a wall. */
    val targetBytes: Long,
    val audioKbps: Int,
)

/** A capable phone: story-sized frames at a rate the sweep still reads smoothly at. */
internal val VIDEO_TIER_HIGH = VideoTier(width = 540, height = 960, fps = 15, targetBytes = 2_500_000L, audioKbps = 64)

/** A small device: smaller frames, gentler rate, half the bytes. */
internal val VIDEO_TIER_LOW = VideoTier(width = 360, height = 640, fps = 12, targetBytes = 1_200_000L, audioKbps = 48)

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
internal fun timedShareLines(lines: List<LyricsShareLine>): List<LyricsShareLine> {
    val sung = lines.filter { !it.isGap }
    val allUsable = sung.isNotEmpty() && sung.all { line ->
        line.startMs != null && line.endMs != null && line.endMs > line.startMs && line.startMs >= 0L
    }
    if (allUsable) return lines
    var at = 0L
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
internal fun buildVideoPlan(lines: List<LyricsShareLine>, tier: VideoTier, silent: Boolean): VideoPlan? {
    if (lines.none { !it.isGap && it.text.isNotBlank() }) return null
    // H.264 wants even frame sides; the tiers are built even, and this keeps
    // any future tier honest without a second thought at the encoder.
    val evenTier = tier.copy(width = tier.width - tier.width % 2, height = tier.height - tier.height % 2)
    if (evenTier.width <= 0 || evenTier.height <= 0) return null
    val timed = timedShareLines(lines)
    var cap = GAP_AUDIO_CAP_MS
    var built = syncedSpans(timed, cap)
    while (built.durationMs > MAX_CLIP_MS && cap > 0L) {
        cap /= 2
        built = syncedSpans(timed, cap)
    }
    val (capped, dropped) = capDuration(built.spans)
    if (capped.isEmpty()) return null
    val durationMs = capped.last().outEndMs
    if (durationMs <= 0L) return null

    // Audio clips are the spans merged wherever the track runs continuously
    // through them — a picked run, a short rest between picks, the lead-in
    // under a gap marker — with a finger's width of tolerance for stamps
    // that abut within a frame of each other. A trimmed interlude breaks
    // the run, and the next clip starts at its lead-in.
    val clips = buildList {
        var current: AudioClip? = null
        for (span in capped) {
            val open = current
            if (open != null && span.trackStartMs <= open.trackEndMs + AUDIO_MERGE_TOLERANCE_MS) {
                current = AudioClip(open.trackStartMs, maxOf(open.trackEndMs, span.trackEndMs))
            } else {
                open?.let(::add)
                current = AudioClip(span.trackStartMs, span.trackEndMs)
            }
        }
        current?.let(::add)
    }

    val durationSec = durationMs / 1_000.0
    val audioBps = if (silent) 0 else evenTier.audioKbps * 1_000
    val audioBytes = audioBps * durationSec / 8.0
    val videoBps = (((evenTier.targetBytes - audioBytes) * 8.0) / durationSec)
        .toInt()
        .coerceIn(MIN_VIDEO_BITRATE_BPS, MAX_VIDEO_BITRATE_BPS)
    return VideoPlan(timed, capped, clips, durationMs, evenTier, videoBps, audioBps, dropped)
}

private class BuiltSpans(val spans: List<TimedSpan>) {
    val durationMs: Long get() = spans.lastOrNull()?.span?.outEndMs ?: 0L
}

/** One output span, still knowing which kind of line it came from. */
private data class TimedSpan(val span: PlanSpan, val isGap: Boolean)

/**
 * Spans from the lines' sing windows, with each gap marker's stretch capped
 * at [gapCapMs] of lead-in to the next sung line. Sung spans keep their full
 * windows — the words are the point; only the rests compress. A gap span
 * never reaches before the track does: its lead-in is clamped at zero.
 */
private fun syncedSpans(lines: List<LyricsShareLine>, gapCapMs: Long): BuiltSpans {
    val spans = mutableListOf<TimedSpan>()
    var out = 0L
    lines.forEachIndexed { index, line ->
        val start = line.startMs
        val end = line.endMs
        if (start == null || end == null || end <= start) return@forEachIndexed
        if (line.isGap) {
            val nextStart = lines.drop(index + 1).firstOrNull { !it.isGap }?.startMs ?: end
            val slot = minOf(end - start, gapCapMs, nextStart).coerceAtLeast(0L)
            if (slot > 0L) {
                spans += TimedSpan(PlanSpan(out, out + slot, nextStart - slot, nextStart), isGap = true)
                out += slot
            }
        } else {
            spans += TimedSpan(PlanSpan(out, out + (end - start), start, end), isGap = false)
            out += end - start
        }
    }
    return BuiltSpans(spans)
}

/**
 * The clip at [MAX_CLIP_MS]: spans past the cap are cut, never the sung head
 * of one. Returns the kept spans and how many *sung* lines the cap cut into
 * or dropped outright, so the sheet can say so instead of trimming silently.
 */
private fun capDuration(spans: List<TimedSpan>): Pair<List<PlanSpan>, Int> {
    if (spans.isEmpty() || spans.last().span.outEndMs <= MAX_CLIP_MS) {
        return spans.map { it.span } to 0
    }
    val out = mutableListOf<PlanSpan>()
    var dropped = 0
    for (timed in spans) {
        val span = timed.span
        if (span.outStartMs >= MAX_CLIP_MS) {
            if (!timed.isGap) dropped++
            continue
        }
        if (span.outEndMs > MAX_CLIP_MS) {
            if (!timed.isGap) dropped++
            out += span.copy(
                outEndMs = MAX_CLIP_MS,
                trackEndMs = span.trackStartMs + (MAX_CLIP_MS - span.outStartMs),
            )
        } else {
            out += span
        }
    }
    return out to dropped
}

/** Below this much total RAM the render drops a tier, whatever Android says. */
private const val LOW_RAM_THRESHOLD_MB = 3_072L

/** Longest clip a share may run, in ms — a story's minute, not a song. */
internal const val MAX_CLIP_MS = 60_000L

/** Longest stretch of lead-in under one gap marker, in ms. */
internal const val GAP_AUDIO_CAP_MS = 4_000L

/** How far apart two stamps may sit and still count as one continuous stretch of song. */
private const val AUDIO_MERGE_TOLERANCE_MS = 20L

/** Slot a sung line gets with no timing to place it by. */
private const val UNSYNCED_LINE_SLOT_MS = 3_000L

/** Slot a gap marker gets in an untimed clip. */
private const val UNSYNCED_GAP_SLOT_MS = 2_000L

/** The floor under the video bitrate: below it the words stop being readable, whatever the budget says. */
internal const val MIN_VIDEO_BITRATE_BPS = 200_000

/** The ceiling over it: past it the extra bits buy nothing at these sizes. */
internal const val MAX_VIDEO_BITRATE_BPS = 2_500_000
