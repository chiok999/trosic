package app.trosic.ui.lyricsshare

import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.effect.CanvasOverlay
import androidx.media3.common.audio.GainProcessor
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.transformer.AudioEncoderSettings
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.TrosicSession
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The picked lines as a short video: the card's own story base held under a
 * timed overlay, the song clipped underneath, sized and priced by
 * [buildVideoPlan] before anything renders.
 *
 * Built to survive the phones it runs on. The render is one still image and
 * one reused overlay bitmap at the device's tier size and frame rate — never
 * a screen recording, never a stack of full-size frames — and every failure
 * steps down a ladder instead of failing the share:
 *
 * 1. the full plan: tier frames, timed overlay, clipped song;
 * 2. the same song with the payload lightened: the lower tier, still timed;
 * 3. silent: the timed overlay with no soundtrack (no stream, or a broken one);
 * 4. static: the still card — lyrics lit, no sweep — held for the clip's
 *    length, no overlay at all;
 * 5. nothing — the sheet says the video could not be made, with the rung
 *    failures logged rather than swallowed.
 *
 * The outcome says whether the file has sound and whether the minute cap
 * left lines out, so the sheet can promise neither falsely. The audio is
 * staged through the app's own decrypting data source (the transformer
 * takes no custom source factory) and clipped from the file, so a streamed
 * track sounds exactly as it plays. Composition is two parallel sequences —
 * the still base with its overlay, and the song clips abutting in output
 * time — mixed by the transformer, so the soundtrack and the sweep share
 * the plan's one timeline by construction.
 */

/** A finished clip, and the two facts the sheet owes the reader about it. */
internal data class VideoExportOutcome(
    val file: File,
    /** False when the ladder fell to a silent rung, or no song was ever scored. */
    val hasAudio: Boolean,
    /** Sung lines the one-minute cap left out of this clip. */
    val droppedLines: Int,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal suspend fun exportLyricsVideo(
    context: Context,
    request: LyricsShareRequest,
    showLogo: Boolean,
    onProgress: (Int) -> Unit,
    /** Fired before the (slow, network-shaped) audio staging, so the sheet can say what is happening. */
    onPreparingAudio: () -> Unit = {},
    /** Where an untimed clip starts in the song, when the reader chose one (0 = silent). */
    untimedStartMs: Long = 0L,
    /** The clip's length cap, lowered by the timeline's end handle for untimed clips. */
    maxDurationMs: Long = MAX_CLIP_MS,
): Result<VideoExportOutcome> = withContext(Dispatchers.Default) {
    val tier = deviceVideoTier(context)
    val dir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
    // Soundtrack only when there is something to clip and lyrics timed to it:
    // an untimed sweep over the real song would only pretend to follow it —
    // unless the reader chose where the clip starts, which is their call to
    // make (the sheet says the words cannot follow the song exactly).
    // The stream is staged to a local file first (see materializeAudio); if
    // staging fails the plans are silent from the first rung instead — and
    // the outcome says so, instead of the file quietly having no sound.
    val wantsSong = request.streamUri != null &&
        (request.lines.any { it.timing != null } || untimedStartMs > 0L)
    val audioFile = if (wantsSong) {
        onPreparingAudio()
        materializeAudio(context, request.streamUri!!, dir)
    } else {
        null
    }
    try {
        val scored = audioFile != null
        val basePlan = buildVideoPlan(request.lines, tier, silent = !scored, untimedStartMs = untimedStartMs, maxDurationMs = maxDurationMs)
            ?: return@withContext Result.failure(
                ShareExportException(ShareFailure.ENCODE, IllegalStateException("nothing to play")),
            )
        val lowPlan = if (tier == VIDEO_TIER_HIGH) {
            buildVideoPlan(request.lines, VIDEO_TIER_LOW, silent = !scored, untimedStartMs = untimedStartMs, maxDurationMs = maxDurationMs)
        } else {
            null
        }
        val lightest = lowPlan ?: basePlan
        val attempts = listOfNotNull(
            Attempt(basePlan, withAudio = !basePlan.silent, overlay = true),
            lowPlan?.let { Attempt(it, withAudio = !it.silent, overlay = true) },
            Attempt(lightest, withAudio = false, overlay = true),
            Attempt(lightest, withAudio = false, overlay = false),
        )
        var lastError: Throwable? = null
        attempts.forEachIndexed { rung, attempt ->
            onProgress(0)
            val file = try {
                exportAttempt(context, request, attempt, showLogo, audioFile, onProgress)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e(TAG, "video export rung $rung failed (audio=${attempt.withAudio}, overlay=${attempt.overlay})", error)
                lastError = error
                null
            }
            if (file != null) {
                return@withContext Result.success(
                    VideoExportOutcome(file, hasAudio = attempt.withAudio, droppedLines = attempt.plan.droppedLineCount),
                )
            }
        }
        Log.e(TAG, "video export failed on every rung", lastError)
        Result.failure(ShareExportException(ShareFailure.ENCODE, lastError))
    } finally {
        audioFile?.delete()
    }
}

/** Which device tier an export on this phone should cost. */
internal fun deviceVideoTier(context: Context): VideoTier {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return VIDEO_TIER_LOW
    val info = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
    return videoTierFor(info.totalMem / (1024L * 1024L), manager.isLowRamDevice)
}

private class Attempt(val plan: VideoPlan, val withAudio: Boolean, val overlay: Boolean)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private suspend fun exportAttempt(
    context: Context,
    request: LyricsShareRequest,
    attempt: Attempt,
    showLogo: Boolean,
    audioFile: File?,
    onProgress: (Int) -> Unit,
): File? {
    val plan = attempt.plan
    val tier = plan.tier
    // The overlay draws the timed words onto the still card's own base: the
    // base PNG is that card minus its rows, so image, preview and video are
    // one layout at three moments, never three layouts.
    val timedRequest = if (plan.timedLines === request.lines) {
        request
    } else {
        request.copy(lines = plan.timedLines)
    }
    val painter = lyricsCardPainter(
        context = context,
        request = timedRequest,
        story = true,
        showLogo = showLogo,
        cardWidthPx = tier.width,
    )
    val dir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
    val basePng = File(dir, "video-base-${tier.width}x${tier.height}.png")
    // With the overlay the base is the frosted card minus its rows, drawn by
    // the overlay itself. Without it (the last rung) the still must carry the
    // lyrics lit — a base-only frame would ship a clip with no words at all.
    val still = if (attempt.overlay) painter.baseBitmap else painter.render(null)
    if (!attempt.overlay && still !== painter.baseBitmap) {
        try {
            FileOutputStream(basePng).use { out ->
                check(still.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) {
                    "base frame would not write"
                }
            }
        } finally {
            still.recycle()
        }
    } else {
        FileOutputStream(basePng).use { out ->
            check(still.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) {
                "base frame would not write"
            }
        }
    }
    val output = File(dir, "lyrics-${System.currentTimeMillis()}.mp4")
    val overlay = if (attempt.overlay) LyricsOverlay(painter, plan) else null
    val composition = buildComposition(basePng, plan, audioFile, attempt.withAudio, overlay)
    // Audio encoder settings only mean anything when there is audio to
    // encode; asking for a zero-bitrate track on a silent plan is invalid.
    val encoderBuilder = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(
            VideoEncoderSettings.Builder().setBitrate(plan.videoBitrateBps).build(),
        )
    if (attempt.withAudio && plan.audioBitrateBps > 0) {
        encoderBuilder.setRequestedAudioEncoderSettings(
            AudioEncoderSettings.Builder().setBitrate(plan.audioBitrateBps).build(),
        )
    }
    val encoderFactory = encoderBuilder.build()
    val done = runTransformer(context, composition, encoderFactory, output, onProgress)
    if (!done || output.length() == 0L) {
        output.delete()
        return null
    }
    return output
}

/**
 * The composition: the still base (with the timed overlay and the exact tier
 * size presented over it) in one sequence, the song's clips abutting in
 * output time in a parallel one. Audio ids are unique per clip, as a
 * composition requires.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun buildComposition(
    basePng: File,
    plan: VideoPlan,
    audioFile: File?,
    withAudio: Boolean,
    overlay: LyricsOverlay?,
): Composition {
    val effects = mutableListOf<Effect>(
        Presentation.createForWidthAndHeight(
            plan.tier.width,
            plan.tier.height,
            Presentation.LAYOUT_STRETCH_TO_FIT,
        ),
    )
    overlay?.let { effects += OverlayEffect(listOf(it)) }
    val imageItem = EditedMediaItem.Builder(
        MediaItem.Builder()
            .setUri(Uri.fromFile(basePng))
            .setImageDurationMs(plan.durationMs)
            .setMediaId("lyrics-share-base")
            .build(),
    )
        .setFrameRate(plan.tier.fps)
        .setEffects(Effects(emptyList(), effects))
        .build()
    val sequences = mutableListOf(EditedMediaItemSequence.withVideoFrom(listOf(imageItem)))
    if (withAudio && audioFile != null && plan.audioClips.isNotEmpty()) {
        val audioItems = plan.audioClips.mapIndexed { index, clip ->
            val builder = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(audioFile))
                    .setMediaId("lyrics-share-audio-$index")
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionUs(clip.trackStartMs * 1_000L)
                            .setEndPositionUs(clip.trackEndMs * 1_000L)
                            .build(),
                    )
                    .build(),
            ).setRemoveVideo(true)
            // The clip's edges fade instead of cutting: a short breath in at
            // the very start, a longer settle at the very end. Stretches in
            // between keep plain gain — their joins are already cuts in the
            // song, and fading every one would pump the volume at each join.
            audioFade(clip, fadeIn = index == 0, fadeOut = index == plan.audioClips.lastIndex)
                ?.let { builder.setEffects(Effects(listOf(it), emptyList())) }
            builder.build()
        }
        sequences += EditedMediaItemSequence.withAudioFrom(audioItems)
    }
    return Composition.Builder(sequences).build()
}

/**
 * One export run, awaited: built and started on the main thread (where the
 * transformer wants its calls), progress polled onto [onProgress], and
 * cancellation cancelling the render itself rather than merely ceasing to
 * watch it.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private suspend fun runTransformer(
    context: Context,
    composition: Composition,
    encoderFactory: DefaultEncoderFactory,
    output: File,
    onProgress: (Int) -> Unit,
): Boolean = withContext(Dispatchers.Main) {
    suspendCancellableCoroutine { cont ->
        val handler = Handler(Looper.getMainLooper())
        val holder = ProgressHolder()
        var transformer: Transformer? = null
        val poll = object : Runnable {
            override fun run() {
                if (!cont.isActive) return
                val state = runCatching { transformer?.getProgress(holder) }.getOrNull()
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(holder.progress)
                }
                handler.postDelayed(this, PROGRESS_POLL_MS)
            }
        }
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                handler.removeCallbacks(poll)
                if (cont.isActive) cont.resume(true)
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exception: ExportException,
            ) {
                handler.removeCallbacks(poll)
                Log.e(TAG, "transformer export error", exception)
                if (cont.isActive) cont.resume(false)
            }
        }
        transformer = Transformer.Builder(context.applicationContext)
            .setEncoderFactory(encoderFactory)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(listener)
            .build()
        cont.invokeOnCancellation {
            handler.removeCallbacks(poll)
            // Cancellation can land on any thread; the transformer was built
            // and started on the main looper, so the cancel goes there too.
            handler.post {
                try {
                    transformer?.cancel()
                } catch (ignored: Throwable) {
                    // Already gone; nothing to unwind.
                }
            }
        }
        handler.post(poll)
        transformer?.start(composition, output.absolutePath)
    }
}

/**
 * The timed words over the still base, one reused bitmap (the overlay's own),
 * redrawn only when the frame-rate bucket changes — at the tier's rate the
 * sweep steps cleanly without the pipeline ever asking for a second buffer.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class LyricsOverlay(
    private val painter: LyricsCardPainter,
    private val plan: VideoPlan,
) : CanvasOverlay(true) {
    private var lastBucket = -1L

    override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
        val outMs = presentationTimeUs / 1_000L
        val quantumMs = (1_000L / plan.tier.fps).coerceAtLeast(1L)
        val bucket = outMs / quantumMs
        if (bucket == lastBucket) return
        lastBucket = bucket
        painter.drawOn(canvas, plan.trackTimeAt(outMs))
    }
}

/** How fast the soundtrack breathes in at the clip's head, in microseconds. */
private const val FADE_IN_US = 150_000L

/** How long the soundtrack settles for at the clip's tail, in microseconds. */
private const val FADE_OUT_US = 300_000L

/**
 * The fade processor for one audio stretch, or null when the stretch is
 * neither the clip's head nor its tail. Fade lengths clamp to the stretch
 * itself, so a one-breath clip still fades in without its out-fade starting
 * before its in-fade has finished.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun audioFade(clip: AudioClip, fadeIn: Boolean, fadeOut: Boolean): GainProcessor? {
    if (!fadeIn && !fadeOut) return null
    val clipUs = (clip.trackEndMs - clip.trackStartMs) * 1_000L
    if (clipUs <= 0L) return null
    val inUs = if (fadeIn) minOf(FADE_IN_US, clipUs) else 0L
    val outUs = if (fadeOut) minOf(FADE_OUT_US, clipUs - inUs) else 0L
    if (inUs <= 0L && outUs <= 0L) return null
    val gain = DefaultGainProvider.Builder(1f).apply {
        if (inUs > 0L) addFadeAt(0L, inUs, DefaultGainProvider.FADE_IN_LINEAR)
        if (outUs > 0L) addFadeAt(clipUs - outUs, outUs, DefaultGainProvider.FADE_OUT_LINEAR)
    }.build()
    return GainProcessor(gain)
}

/**
 * The song as a local file, staged through the playback data source itself.
 * The transformer takes no custom media-source factory, so a streamed track
 * is read and decrypted the way playback reads it (from the vault when the
 * song is already cached — the common case, and instant) and written out
 * once; the export then clips from the file. The factory's scheme dispatch
 * sends `trosic-stream://` URIs to the decrypting source and every other
 * URI (local file, http) to the stock source, so downloaded and local
 * tracks stage too. The whole track is staged — byte positions in the
 * decrypted stream do not map to track time reliably enough to range-read —
 * under a cap well past any fluent-length song; past the cap the export
 * goes silent (and says so) rather than staging for minutes.
 *
 * The staging file is unique per export (two exports never share a path a
 * sweep or a second run could be reading) and named for the container the
 * bytes actually are, sniffed from the first bytes written. Cancellation
 * stops the read loop between chunks — a slow network read must not strand
 * the sheet at zero percent with no way out. Null on any failure, logged:
 * the ladder simply starts silent.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private suspend fun materializeAudio(context: Context, streamUri: String, dir: File): File? =
    withContext(Dispatchers.IO) {
        val stamp = System.nanoTime()
        val tmp = File(dir, "share-audio-$stamp.tmp")
        var renamed: File? = null
        try {
            val factory = DeezerDataSource.Factory(
                context,
                resolverProvider = { DeezerStreaming.resolver },
                vaultMaxBytes = TrosicSession.settings.readPreferences().cacheSizeMb * 1024L * 1024L,
                allowNetwork = { TrosicSession.settings.musicMode.allowsDeezerMusicNetwork },
            )
            val source = factory.createDataSource()
            var opened = false
            val head = ByteArray(12)
            var headSeen = 0
            try {
                source.open(DataSpec(streamUri.toUri()))
                opened = true
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                tmp.outputStream().use { sink ->
                    while (true) {
                        ensureActive()
                        val read = source.read(buffer, 0, buffer.size)
                        if (read == C.RESULT_END_OF_INPUT) break
                        ensureActive()
                        if (headSeen < head.size) {
                            val n = minOf(read, head.size - headSeen)
                            System.arraycopy(buffer, 0, head, headSeen, n)
                            headSeen += n
                        }
                        sink.write(buffer, 0, read)
                        total += read
                        check(total <= MAX_MATERIALIZED_BYTES) { "stream too large to stage" }
                    }
                }
            } finally {
                if (opened) {
                    try {
                        source.close()
                    } catch (ignored: Throwable) {
                        // The staged bytes stand or fall on their own.
                    }
                }
            }
            if (tmp.length() == 0L) return@withContext null
            val staged = File(dir, "share-audio-$stamp.${audioExtension(head, headSeen)}")
            renamed = if (tmp.renameTo(staged)) staged else tmp
            renamed
        } catch (cancelled: CancellationException) {
            tmp.delete()
            renamed?.delete()
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "audio staging failed", error)
            tmp.delete()
            renamed?.delete()
            null
        }
    }

/** The container the staged bytes announce themselves as; mp3 when they don't. */
private fun audioExtension(head: ByteArray, seen: Int): String {
    fun at(index: Int): Int = if (index < seen) head[index].toInt() and 0xFF else -1
    fun ascii(vararg codes: Int): Boolean = codes.indices.all { at(it) == codes[it] }
    return when {
        ascii(0x66, 0x4C, 0x61, 0x43) -> "flac" // fLaC
        ascii(0x4F, 0x67, 0x67, 0x53) -> "ogg" // OggS
        at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 -> "m4a" // ftyp brand box
        else -> "mp3" // ID3 tag or an MPEG audio frame sync; the extractor sniffs the rest
    }
}

private const val TAG = "LyricsVideoExport"
private const val PROGRESS_POLL_MS = 250L

/** Ceiling on the staged song: past this the export goes silent rather than staging for minutes. */
private const val MAX_MATERIALIZED_BYTES = 48L * 1024L * 1024L
