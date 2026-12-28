package app.trosic.ui.lyricsshare

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.R
import app.trosic.ui.Radius
import app.trosic.ui.Spacing
import app.trosic.ui.T
import app.trosic.ui.TrosicType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LyricsShareSheet"

/**
 * One stretch of the song as a preview player item: the same clipping the
 * export cuts. The clipping configuration is unstable API, hence the opt-in
 * kept to this one builder.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun previewClipItem(uri: String, clip: AudioClip): MediaItem =
    MediaItem.Builder()
        .setUri(uri)
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionUs(clip.trackStartMs * 1_000L)
                .setEndPositionUs(clip.trackEndMs * 1_000L)
                .build(),
        )
        .build()

/**
 * The picked lines, drawn, with the two things you can do to the picture.
 *
 * Built on the same [ModalBottomSheet] furniture as the lyrics appearance
 * sheet — same container, same drag handle, same control surfaces — so the
 * share reads as part of the lyrics screen rather than a sheet borrowed from
 * another app. The render happens off the UI thread and the preview is a
 * plain [Image] of the result: identical pixels to what Save and Share
 * write. In Video the preview is the destined clip's own sweep, played.
 *
 * Failures are staged ([ShareFailure]) and logged where they happen, so the
 * message names what actually failed — a storage denial says so, instead of
 * the v1.10.111 sheet's blanket "try picking fewer lines" for failures that
 * had nothing to do with lines.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsShareSheet(
    request: LyricsShareRequest,
    onDismiss: () -> Unit,
    /** The video preview is about to sound: pause the song underneath it. */
    onPreviewAudioStart: () -> Unit = {},
    /** The preview has gone quiet (mode changed, export started, sheet closing): restore the song. */
    onPreviewAudioStop: () -> Unit = {},
    /** Every line of the verse, index-aligned with [pickedIndices], for the in-sheet line list. */
    pickerLines: List<String> = emptyList(),
    /** Which of [pickerLines] the card currently carries. */
    pickedIndices: Set<Int> = emptySet(),
    /** Add or drop a line and re-issue the request; null hides the line list. */
    onToggleLine: ((Int) -> Unit)? = null,
    /** The song's length, for the untimed clip's start choice; 0 when unknown. */
    trackDurationMs: Long = 0L,
) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.lyrics_share_chooser)
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    // The sheet may grow to most of the window — measured from the window
    // itself, so a split screen or a foldable gets the same courtesy.
    val maxSheetHeight = with(LocalDensity.current) {
        (LocalWindowInfo.current.containerSize.height * 0.92f).roundToInt().toDp()
    }

    // The story is what these are mostly made for, so it is where the sheet
    // opens; the sung clip and the card cut to its lines are one tap away.
    var mode by remember(request) { mutableStateOf(ShareMode.STORY) }
    /** How the passage is dressed; the request's look until the reader picks another. */
    var look by remember(request) { mutableStateOf(request.look) }
    /** The trim window's start in song seconds (0 = the clip's own first moment); an untimed clip's start offset. */
    var trimStartSec by remember(request) { mutableIntStateOf(0) }
    /** The trim window's end in song seconds; 0 = automatic (the minute cap, or the song's remainder). */
    var trimEndSec by remember(request) { mutableIntStateOf(0) }
    /** Whether the live preview is playing; tapping the preview flips it. */
    var previewPlaying by remember(request) { mutableStateOf(true) }
    /** Timed lines trimmed to the window; untouched lines pass through as they are. */
    val trimmedLines = remember(request, trimStartSec, trimEndSec) {
        if (request.lines.any { it.timing != null } && (trimStartSec > 0 || trimEndSec > 0)) {
            trimShareLines(
                request.lines,
                trimStartSec * 1_000L,
                if (trimEndSec > 0) trimEndSec * 1_000L else Long.MAX_VALUE,
            )
        } else {
            request.lines
        }
    }
    /** The request as dressed and trimmed: what every painter, plan and export is handed. */
    val lookRequest = remember(request, look, trimmedLines) { request.copy(look = look, lines = trimmedLines) }
    /** How long an untimed clip may run: the end handle's span, never past the minute cap. */
    val untimedCapMs = remember(trimStartSec, trimEndSec) {
        if (trimEndSec > 0) {
            ((trimEndSec - trimStartSec).coerceAtLeast(1) * 1_000L).coerceAtMost(MAX_CLIP_MS)
        } else {
            MAX_CLIP_MS
        }
    }
    var showLogo by remember(request) { mutableStateOf(loadShowLogo(context)) }
    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failure by remember(request) { mutableStateOf<ShareFailure?>(null) }
    var saved by remember(request) { mutableStateOf(false) }
    var busy by remember(request) { mutableStateOf(false) }
    var videoPlan by remember(request) { mutableStateOf<VideoPlan?>(null) }
    var videoOutcome by remember(request) { mutableStateOf<VideoExportOutcome?>(null) }
    var exportProgress by remember(request) { mutableStateOf<Int?>(null) }
    var preparingAudio by remember(request) { mutableStateOf(false) }
    var exportJob by remember(request) { mutableStateOf<Job?>(null) }
    var exportGeneration by remember(request) { mutableIntStateOf(0) }
    var previewPainter by remember(request) { mutableStateOf<LyricsCardPainter?>(null) }
    /** Output-time moment the video preview frame shows: the player's position while it sounds, the stepping clock while it is silent. */
    var previewFrameMs by remember(request) { mutableLongStateOf(0L) }
    var previewPlayer by remember(request) { mutableStateOf<Player?>(null) }
    /** The clips the preview player was prepared with, so returning to Video does not restart the song. */
    var previewClips by remember(request) { mutableStateOf<List<AudioClip>?>(null) }
    var previewAudioOn by remember(request) { mutableStateOf(false) }
    /** Set when the preview stream fails to open: the stepping clock takes over for this request. */
    var previewPlayerFailed by remember(request) { mutableStateOf(false) }
    var resetKey by remember(request) { mutableStateOf<List<Any?>?>(null) }

    fun cancelExport() {
        exportGeneration++
        exportJob?.cancel()
        exportJob = null
        exportProgress = null
        preparingAudio = false
        busy = false
    }

    fun failWith(error: Throwable, stage: String) {
        Log.e(TAG, stage, error)
        failure = (error as? ShareExportException)?.failure ?: ShareFailure.ENCODE
    }

    fun launchChooser(intent: Intent) {
        try {
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        } catch (error: ActivityNotFoundException) {
            Log.e(TAG, "no app accepted the share intent", error)
            failure = ShareFailure.NO_SHARE_TARGET
        }
    }

    // Android 8/9 save to the public gallery folders, which needs the storage
    // permission; the system prompt is asked here, at the moment of saving,
    // and the save it was asked for runs when it is granted.
    var pendingSave by remember(request) { mutableStateOf<(() -> Unit)?>(null) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingSave
        pendingSave = null
        if (granted) {
            action?.invoke()
        } else {
            failure = ShareFailure.SAVE
        }
    }
    fun ensureSavePermission(action: () -> Unit) {
        val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingSave = action
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    // Renders and clips are working files; sweep leftovers whenever the sheet
    // opens so the cache cannot grow by a share at a time forever.
    LaunchedEffect(request) {
        sweepLyricsShareCache(context)
    }

    // The video preview, sounding when it can: a small player built like
    // the export's soundtrack — the same clips, the same stream factory —
    // drives the frames from its own position, so what is heard is what is
    // shown. While it sounds, the song underneath is paused and restored
    // the moment it goes quiet. A silent plan keeps the stepping clock.
    LaunchedEffect(mode, busy, videoPlan, previewPlayer, previewPlaying) {
        val plan = videoPlan
        val player = previewPlayer
        if (mode == ShareMode.VIDEO && !busy && previewPlaying && player != null && plan != null && !plan.silent) {
            if (!previewAudioOn) {
                previewAudioOn = true
                onPreviewAudioStart()
                player.play()
            }
            while (true) {
                previewFrameMs = player.currentPosition
                delay(VIDEO_PREVIEW_FRAME_MS)
            }
        } else if (previewAudioOn) {
            previewAudioOn = false
            player?.pause()
            onPreviewAudioStop()
        }
    }

    // The stepping clock for a silent preview: frames advance in ticks
    // while the sheet shows a preview and nothing is exporting (and no
    // player sounds) — in every mode, so Story and Card move too.
    LaunchedEffect(mode, busy, videoPlan, previewPlayer, previewPlaying) {
        val sounding = mode == ShareMode.VIDEO && !busy && previewPlaying && previewPlayer != null && videoPlan?.silent == false
        if (!busy && !sounding && previewPlaying) {
            while (true) {
                delay(VIDEO_PREVIEW_TICK_MS)
                previewFrameMs += VIDEO_PREVIEW_TICK_MS
            }
        }
    }

    // The preview player itself: created when a scored plan first stands,
    // prepared with the plan's own clips (the same clipping the export
    // cuts), looping so the preview runs without a seek. Released when the
    // sheet leaves, restoring the song underneath as it goes.
    LaunchedEffect(videoPlan, request.streamUri, mode) {
        val plan = videoPlan
        val uri = request.streamUri
        // Only Video previews sound: Story and Card step silently, so the
        // player (and its stream) is not even created for them.
        if (mode != ShareMode.VIDEO || plan == null || plan.silent || uri == null || previewPlayerFailed) return@LaunchedEffect
        val player = previewPlayer ?: ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DeezerDataSource.Factory(context, resolverProvider = { DeezerStreaming.resolver })
                    .mediaSourceFactory(),
            )
            .build()
            .also { created ->
                previewPlayer = created
                // A stream that will not open (an expired token, say) must
                // not leave the preview frozen at the first frame with the
                // song underneath still paused: fall back to stepping.
                created.addListener(
                    object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            Log.e(TAG, "preview player failed; stepping instead", error)
                            previewPlayerFailed = true
                            previewPlayer = null
                        }
                    },
                )
            }
        if (previewClips != plan.audioClips) {
            previewClips = plan.audioClips
            player.setMediaItems(plan.audioClips.map { clip -> previewClipItem(uri, clip) })
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.prepare()
        }
    }

    DisposableEffect(previewPlayer) {
        val player = previewPlayer
        onDispose {
            player?.release()
            if (previewAudioOn) {
                previewAudioOn = false
                onPreviewAudioStop()
            }
        }
    }

    val tickKey = previewFrameMs
    LaunchedEffect(lookRequest, mode, showLogo, tickKey) {
        val key = listOf(mode, showLogo, trimStartSec, trimEndSec, look)
        val wasReset = resetKey != key
        if (wasReset) {
            resetKey = key
            cancelExport()
            image = null
            failure = null
            saved = false
            videoPlan = null
            videoOutcome = null
            previewPainter = null
        }
        try {
            // One plan for every mode: Story and Card preview it live too —
            // stepping silently through the same sweep Video would export —
            // so the passage is always seen moving, and only the sound
            // differs between modes. The stills Save/Share send are rendered
            // fresh at full size on tap (see renderFullStill), never lifted
            // from this capped-width performance.
            val tier = deviceVideoTier(context)
            val silent = lookRequest.streamUri == null ||
                (lookRequest.lines.none { it.timing != null } && trimStartSec <= 0)
            val plan = buildVideoPlan(
                lookRequest.lines, tier, silent,
                untimedStartMs = trimStartSec * 1_000L,
                maxDurationMs = untimedCapMs,
            )
            if (wasReset) videoPlan = plan
            image = if (plan == null) {
                failure = ShareFailure.ENCODE
                null
            } else {
                val timed = if (plan.timedLines === lookRequest.lines) {
                    lookRequest
                } else {
                    lookRequest.copy(lines = plan.timedLines)
                }
                // The preview is drawn at most 720 wide however the export
                // tier sizes its frames: the sheet shows a few hundred dp
                // of it, and a 1080x1920 render every tick would buy
                // nothing visible.
                val painter = previewPainter ?: lyricsCardPainter(
                    context = context,
                    request = timed,
                    story = mode != ShareMode.CARD,
                    showLogo = showLogo,
                    cardWidthPx = minOf(tier.width, VIDEO_PREVIEW_WIDTH_PX),
                ).also { previewPainter = it }
                val loopMs = plan.durationMs + VIDEO_PREVIEW_HOLD_MS
                val at = plan.trackTimeAt(previewFrameMs % loopMs)
                withContext(Dispatchers.Default) { painter.render(at) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "preview render failed", error)
            failure = ShareFailure.DRAW
            image = null
        }
    }

    // One export, shared by both buttons: the first tap renders the clip (with
    // its progress, and an honest "preparing the song" while it stages), the
    // second just sends the file it left behind.
    val startVideoExport: (save: Boolean) -> Unit = { save ->
        if (!busy) {
            failure = null
            saved = false
            busy = true
            preparingAudio = false
            exportProgress = 0
            val generation = ++exportGeneration
            val job = scope.launch {
                try {
                    val outcome = videoOutcome ?: exportLyricsVideo(
                        context,
                        lookRequest,
                        showLogo,
                        onProgress = { p -> exportProgress = p },
                        untimedStartMs = trimStartSec * 1_000L,
                        maxDurationMs = untimedCapMs,
                        onPreparingAudio = {
                            preparingAudio = true
                            exportProgress = null
                        },
                    ).fold(
                        onSuccess = { it.also { videoOutcome = it } },
                        onFailure = { error ->
                            failWith(error, "video export failed")
                            null
                        },
                    )
                    exportProgress = null
                    preparingAudio = false
                    if (outcome != null) {
                        if (save) {
                            saveVideoToGallery(context, outcome.file, request.title).fold(
                                onSuccess = { saved = true },
                                onFailure = { error -> failWith(error, "save video failed") },
                            )
                        } else {
                            shareCardIntent(context, outcome.file, "video/mp4").fold(
                                onSuccess = { send -> launchChooser(send) },
                                onFailure = { error -> failWith(error, "share video failed") },
                            )
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    preparingAudio = false
                    exportProgress = null
                    failWith(error, "video export crashed")
                } finally {
                    // Only the export that owns the buttons may clear them — a
                    // cancelled export's tail must not stomp its replacement.
                    if (generation == exportGeneration) {
                        exportJob = null
                        busy = false
                        exportProgress = null
                        preparingAudio = false
                    }
                }
            }
            exportJob = job
        }
    }

    // The stills Save and Share send, rendered fresh at full size on tap:
    // the preview is a live, capped-width performance of the same passage,
    // and a mid-sweep frame at preview size is not what anyone meant to
    // post. Reads mode/look/trim at call time, so it always renders the
    // sheet as it stands when tapped.
    val renderFullStill: suspend () -> Bitmap = {
        withContext(Dispatchers.Default) {
            lyricsCardPainter(context, lookRequest, story = mode != ShareMode.CARD, showLogo = showLogo).render(null)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xF2151519),
        contentColor = Color.White,
        dragHandle = {
            Box(
                Modifier.padding(top = 12.dp, bottom = 10.dp).width(44.dp).height(4.dp)
                    .clip(RoundedCornerShape(Radius.handle)).background(Color(0x2DFFFFFF)),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.lyrics_share_title),
                style = TrosicType.lyricsTrackTitle,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.lyrics_share_description),
                style = TrosicType.settingSub,
                color = Color.White.copy(alpha = 0.62f),
            )

            // Story, the sung clip, or the card cut to its lines. Changing
            // shape (or the mark) cancels any export in flight: its file was
            // being made for the old shape.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_story),
                    selected = mode == ShareMode.STORY,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    mode = ShareMode.STORY
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_video),
                    selected = mode == ShareMode.VIDEO,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    mode = ShareMode.VIDEO
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_card),
                    selected = mode == ShareMode.CARD,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    mode = ShareMode.CARD
                }
            }

            // The look: how the passage is dressed. Changing it cancels any
            // export in flight (its frames were being made in the old look)
            // and every preview re-dresses at once.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_poster),
                    selected = look == ShareLook.POSTER,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    look = ShareLook.POSTER
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_glow),
                    selected = look == ShareLook.GLOW,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    look = ShareLook.GLOW
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_vinyl),
                    selected = look == ShareLook.VINYL,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    look = ShareLook.VINYL
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_minimal),
                    selected = look == ShareLook.MINIMAL,
                    modifier = Modifier.weight(1f),
                ) {
                    cancelExport()
                    look = ShareLook.MINIMAL
                }
            }

            val errorText = when (failure) {
                ShareFailure.SAVE -> stringResource(R.string.lyrics_share_couldnt_save)
                ShareFailure.SHARE -> stringResource(R.string.lyrics_share_couldnt_share)
                ShareFailure.NO_SHARE_TARGET -> stringResource(R.string.lyrics_share_no_target)
                ShareFailure.ENCODE -> stringResource(R.string.lyrics_share_couldnt_video)
                else -> stringResource(R.string.lyrics_share_couldnt_draw)
            }
            val bitmap = image
            val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: (9f / 16f)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (bitmap != null) {
                    Box(
                        Modifier.fillMaxWidth(0.92f).heightIn(max = 384.dp)
                            .aspectRatio(ratio, matchHeightConstraintsFirst = true),
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.lyrics_share_your_card),
                            modifier = Modifier.fillMaxSize()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(
                                        if (previewPlaying) R.string.lyrics_share_pause_preview
                                        else R.string.lyrics_share_resume_preview,
                                    ),
                                ) { previewPlaying = !previewPlaying },
                        )
                        // The preview is live: this chip says so, and what a
                        // tap does — playing while it plays, a play mark when held.
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(10.dp).size(34.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (previewPlaying) "❚❚" else "▶",
                                style = TrosicType.settingSub,
                                color = Color.White,
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier.fillMaxWidth(0.92f).height(220.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.06f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (failure == null) {
                            CircularProgressIndicator(
                                color = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(26.dp),
                            )
                        } else {
                            Text(
                                text = errorText,
                                style = TrosicType.settingSub,
                                color = Color.White.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                }
            }

            // What the clip will weigh and run, before committing to rendering it —
            // and, when the minute cap will bite, that it will.
            videoPlan?.takeIf { mode == ShareMode.VIDEO }?.let { plan ->
                val localeList = LocalConfiguration.current.locales
                val locale = if (localeList.size() > 0) localeList[0] else Locale.US
                val meta = stringResource(
                    R.string.lyrics_share_video_meta,
                    String.format(locale, "%.1f", plan.estimatedBytes / 1_000_000.0),
                    plan.durationMs / 1_000,
                )
                val parts = buildList {
                    add(meta)
                    if (plan.silent) add(stringResource(R.string.lyrics_share_video_silent))
                    if (plan.droppedLineCount > 0) {
                        add(stringResource(R.string.lyrics_share_video_dropped, plan.droppedLineCount))
                    }
                }
                Text(
                    text = parts.joinToString(" · "),
                    style = TrosicType.settingSub,
                    color = Color.White.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // What the finished clip actually is, when it is not quite what
            // the plan promised: silent, or short a line to the minute cap.
            videoOutcome?.takeIf { mode == ShareMode.VIDEO }?.let { outcome ->
                val notes = buildList {
                    if (!outcome.hasAudio) add(stringResource(R.string.lyrics_share_video_no_sound))
                    if (outcome.droppedLines > 0) {
                        add(stringResource(R.string.lyrics_share_video_dropped, outcome.droppedLines))
                    }
                }
                if (notes.isNotEmpty()) {
                    Text(
                        text = notes.joinToString("\n"),
                        style = TrosicType.settingSub,
                        color = Color(0xFFFFC98A),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // The verse, still editable: tapping a line here adds or drops
            // it and the preview re-renders — no closing the sheet to go
            // back to picking. Dropping the last picked line closes the
            // sheet instead (handled by the caller).
            if (onToggleLine != null && pickerLines.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.lyrics_share_lines_heading),
                    style = TrosicType.settingSub,
                    color = Color.White.copy(alpha = 0.62f),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 176.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(pickerLines) { index, text ->
                        val picked = index in pickedIndices
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (picked) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                                .toggleable(value = picked, role = Role.Checkbox) { onToggleLine(index) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) T.c.brandFill else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (picked) T.c.brandFill else Color.White.copy(alpha = 0.25f),
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (picked) {
                                    Text(
                                        text = "✓",
                                        style = TrosicType.settingSub,
                                        color = Color.White,
                                    )
                                }
                            }
                            Text(
                                text = text.ifBlank { "…" },
                                style = TrosicType.settingSub,
                                color = Color.White.copy(alpha = if (picked) 0.92f else 0.62f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // The song timeline: where the clip sits in the track, with a
            // handle at each end. For untimed lyrics the handles move the
            // clip's window in the song (a start offset and a length cap,
            // and the song sounds from there); for timed ones they trim
            // the passage to the window. Commits cancel any export in
            // flight, whose file was being made for the old window.
            if (request.streamUri != null && trackDurationMs > 0L) {
                val durationSec = (trackDurationMs / 1_000L).toInt()
                val plan = videoPlan
                val spanStartSec = when {
                    trimStartSec > 0 -> trimStartSec
                    plan != null -> ((plan.spans.firstOrNull()?.trackStartMs ?: 0L) / 1_000L).toInt()
                    else -> ((lookRequest.lines.mapNotNull { it.startMs }.minOrNull() ?: 0L) / 1_000L).toInt()
                }.coerceIn(0, durationSec)
                val spanEndSec = when {
                    trimEndSec > 0 -> trimEndSec
                    plan != null -> ((plan.spans.lastOrNull()?.trackEndMs ?: 0L) / 1_000L).toInt()
                    else -> ((lookRequest.lines.mapNotNull { it.endMs }.maxOrNull() ?: 0L) / 1_000L).toInt()
                }.coerceIn(spanStartSec + 1, durationSec)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ShareTimeline(
                        durationSec = durationSec,
                        initialStartSec = spanStartSec,
                        initialEndSec = spanEndSec,
                        onStartCommitted = { sec ->
                            cancelExport()
                            trimStartSec = sec
                            if (trimEndSec > 0 && trimEndSec <= sec) trimEndSec = 0
                        },
                        onEndCommitted = { sec ->
                            cancelExport()
                            trimEndSec = if (sec >= durationSec) 0 else sec
                        },
                    )
                    val untimed = lookRequest.lines.none { it.timing != null }
                    Text(
                        text = stringResource(
                            when {
                                untimed -> R.string.lyrics_share_trim_untimed_note
                                trimStartSec > 0 || trimEndSec > 0 -> R.string.lyrics_share_trimmed_note
                                else -> R.string.lyrics_share_trim_note
                            },
                        ),
                        style = TrosicType.settingSub,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }
            }

            // The mark toggle: remembered across shares, in this session and the next.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228))
                    .toggleable(value = showLogo, role = Role.Switch) { on ->
                        cancelExport()
                        showLogo = on
                        saveShowLogo(context, on)
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_share_show_logo),
                    style = TrosicType.settingSub,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                LogoSwitch(checked = showLogo)
            }

            if (failure != null && bitmap != null) {
                Text(
                    text = errorText,
                    style = TrosicType.settingSub,
                    color = Color(0xFFFF8A7A),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val exporting = exportProgress
            if (preparingAudio) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)),
                        color = T.c.brandFill,
                        trackColor = Color.White.copy(alpha = 0.14f),
                    )
                    Text(
                        text = stringResource(R.string.lyrics_share_video_preparing),
                        style = TrosicType.settingSub,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                    Text(
                        text = stringResource(R.string.lyrics_share_cancel),
                        style = TrosicType.settingSub,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { cancelExport() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            } else if (exporting != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { exporting / 100f },
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)),
                        color = T.c.brandFill,
                        trackColor = Color.White.copy(alpha = 0.14f),
                    )
                    Text(
                        text = stringResource(R.string.lyrics_share_video_making, exporting),
                        style = TrosicType.settingSub,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                    Text(
                        text = stringResource(R.string.lyrics_share_cancel),
                        style = TrosicType.settingSub,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { cancelExport() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ShareSheetButton(
                        label = when {
                            busy -> stringResource(R.string.lyrics_share_saving)
                            saved -> stringResource(R.string.lyrics_share_saved)
                            else -> stringResource(R.string.lyrics_share_save)
                        },
                        accent = false,
                        enabled = if (mode == ShareMode.VIDEO) {
                            videoPlan != null && !busy
                        } else {
                            bitmap != null && !busy
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        if (mode == ShareMode.VIDEO) {
                            ensureSavePermission { startVideoExport(true) }
                        } else {
                            if (bitmap == null) return@ShareSheetButton
                            ensureSavePermission {
                                busy = true
                                failure = null
                                saved = false
                                scope.launch {
                                    try {
                                        val drawn = renderFullStill()
                                        saveCardToGallery(context, drawn, request.title).fold(
                                            onSuccess = { saved = true },
                                            onFailure = { error -> failWith(error, "save picture failed") },
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Throwable) {
                                        failWith(error, "save picture crashed")
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    }
                    ShareSheetButton(
                        label = stringResource(R.string.lyrics_share_share),
                        accent = true,
                        enabled = if (mode == ShareMode.VIDEO) {
                            videoPlan != null && !busy
                        } else {
                            bitmap != null && !busy
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        if (mode == ShareMode.VIDEO) {
                            startVideoExport(false)
                        } else {
                            if (bitmap == null) return@ShareSheetButton
                            busy = true
                            failure = null
                            scope.launch {
                                try {
                                    val drawn = renderFullStill()
                                    val file = cacheCardForSharing(context, drawn).fold(
                                        onSuccess = { it },
                                        onFailure = { error ->
                                            failWith(error, "cache picture failed")
                                            null
                                        },
                                    )
                                    if (file != null) {
                                        shareCardIntent(context, file).fold(
                                            onSuccess = { send -> launchChooser(send) },
                                            onFailure = { error -> failWith(error, "share picture failed") },
                                        )
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Throwable) {
                                    failWith(error, "share picture crashed")
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The song timeline: the whole track as a bar with the clip's span lit
 * inside it and a handle at each end, both draggable and committing on
 * release. Drafts live here so a drag never rebuilds the plan mid-flight;
 * they re-seed from [initialStartSec]/[initialEndSec] whenever the
 * committed window moves.
 */
@Composable
private fun ShareTimeline(
    durationSec: Int,
    initialStartSec: Int,
    initialEndSec: Int,
    onStartCommitted: (Int) -> Unit,
    onEndCommitted: (Int) -> Unit,
) {
    var startDraft by remember(durationSec, initialStartSec, initialEndSec) {
        mutableFloatStateOf(initialStartSec.toFloat())
    }
    var endDraft by remember(durationSec, initialStartSec, initialEndSec) {
        mutableFloatStateOf(initialEndSec.toFloat())
    }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    fun frac(sec: Float): Float =
        if (durationSec > 0) (sec / durationSec).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatClock(startDraft.roundToLong()),
                style = TrosicType.settingSub,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatClock(endDraft.roundToLong()),
                style = TrosicType.settingSub,
                color = Color.White.copy(alpha = 0.62f),
            )
        }
        Box(
            Modifier.fillMaxWidth().height(36.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat() },
        ) {
            Box(
                Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f)),
            )
            Box(
                Modifier.align(Alignment.CenterStart)
                    .offset { IntOffset((frac(startDraft) * trackWidthPx).roundToInt(), 0) }
                    .width(with(density) { ((frac(endDraft) - frac(startDraft)) * trackWidthPx).toDp() })
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(T.c.brandFill),
            )
            // Commits happen on release: a drag only moves the handles.
            TimelineHandle(
                modifier = Modifier.align(Alignment.CenterStart),
                positionFrac = frac(startDraft),
                trackWidthPx = trackWidthPx,
                label = stringResource(R.string.lyrics_share_trim_start),
                onDragEnd = { onStartCommitted(startDraft.roundToInt()) },
            ) { delta ->
                if (trackWidthPx > 0f) {
                    startDraft = (startDraft + delta / trackWidthPx * durationSec)
                        .coerceIn(0f, (endDraft - 1f).coerceAtLeast(0f))
                }
            }
            TimelineHandle(
                modifier = Modifier.align(Alignment.CenterStart),
                positionFrac = frac(endDraft),
                trackWidthPx = trackWidthPx,
                label = stringResource(R.string.lyrics_share_trim_end),
                onDragEnd = { onEndCommitted(endDraft.roundToInt()) },
            ) { delta ->
                if (trackWidthPx > 0f) {
                    endDraft = (endDraft + delta / trackWidthPx * durationSec)
                        .coerceIn(startDraft + 1f, durationSec.toFloat())
                }
            }
        }
    }
}

/** One trim handle: a brand-filled disc with a white rim, centred on its point of the track. */
@Composable
private fun TimelineHandle(
    positionFrac: Float,
    trackWidthPx: Float,
    label: String,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
    onDrag: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val state = rememberDraggableState { delta -> onDrag(delta) }
    Box(
        modifier
            .offset {
                IntOffset(
                    (positionFrac * trackWidthPx).roundToInt() - with(density) { 10.dp.roundToPx() },
                    0,
                )
            }
            .size(20.dp)
            .clip(CircleShape)
            .background(T.c.brandFill)
            .border(2.dp, Color.White, CircleShape)
            .semantics { contentDescription = label }
            .draggable(state = state, orientation = Orientation.Horizontal, onDragStopped = { onDragEnd() }),
    )
}

@Composable
private fun ShapeButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.small))
            .background(if (selected) Color(0xFF34343E) else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color(0xFF96969F),
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ShareSheetButton(
    label: String,
    accent: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (accent) T.c.brandFill else Color(0xFF222228))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.5f),
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The sheet's three shapes: the still story, the sung clip, the still card. */
private enum class ShareMode { STORY, VIDEO, CARD }

/** A small pill switch in the sheet's own colours; the row around it is the toggle. */
@Composable
private fun LogoSwitch(checked: Boolean) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        label = "logoSwitch",
    )
    Box(
        Modifier.width(48.dp).height(28.dp)
            .clip(RoundedCornerShape(50))
            .background(if (checked) T.c.brandFill else Color.White.copy(alpha = 0.18f))
            .padding(Spacing.step3),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.size(22.dp)
                .offset { IntOffset(x = (20f * progress * density).roundToInt(), y = 0) }
                .clip(RoundedCornerShape(50))
                .background(Color.White),
        )
    }
}

/** Widest the video preview painter is built, whatever the export tier. */
private const val VIDEO_PREVIEW_WIDTH_PX = 720

/** How often the video preview's clock advances between frames. */
private const val VIDEO_PREVIEW_TICK_MS = 200L

/** How often a sounding preview's frame follows the player's position. */
private const val VIDEO_PREVIEW_FRAME_MS = 50L

/** How long the video preview holds its last frame before looping. */
private const val VIDEO_PREVIEW_HOLD_MS = 1_200L

private const val SHARE_PREFS = "lyrics_share"
private const val KEY_SHOW_LOGO = "show_logo"

/** The remembered mark choice; a share is still a share whether or not this app remembered. */
private fun loadShowLogo(context: Context): Boolean =
    context.getSharedPreferences(SHARE_PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW_LOGO, true)

private fun saveShowLogo(context: Context, value: Boolean) {
    context.getSharedPreferences(SHARE_PREFS, Context.MODE_PRIVATE).edit {
        putBoolean(KEY_SHOW_LOGO, value)
    }
}
