package app.trosic.ui.lyricsshare

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import app.trosic.R
import app.trosic.ui.Radius
import app.trosic.ui.Spacing
import app.trosic.ui.T
import app.trosic.ui.TrosicType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The picked lines, drawn, with the two things you can do to the picture.
 *
 * Built on the same [ModalBottomSheet] furniture as the lyrics appearance
 * sheet — same container, same drag handle, same control surfaces — so the
 * share reads as part of the lyrics screen rather than a sheet borrowed from
 * another app. The render happens off the UI thread and the preview is a
 * plain [Image] of the result: identical pixels to what Save and Share write.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsShareSheet(
    request: LyricsShareRequest,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.lyrics_share_chooser)
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // The story is what these are mostly made for, so it is where the sheet
    // opens; the sung clip and the card cut to its lines are one tap away.
    var mode by remember(request) { mutableStateOf(ShareMode.STORY) }
    var showLogo by rememberSaveable { mutableStateOf(true) }
    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(request) { mutableStateOf(false) }
    var saved by remember(request) { mutableStateOf(false) }
    var busy by remember(request) { mutableStateOf(false) }
    var videoPlan by remember(request) { mutableStateOf<VideoPlan?>(null) }
    var videoFile by remember(request) { mutableStateOf<File?>(null) }
    var exportProgress by remember(request) { mutableStateOf<Int?>(null) }
    var exportJob by remember(request) { mutableStateOf<Job?>(null) }

    LaunchedEffect(request, mode, showLogo) {
        image = null
        failed = false
        saved = false
        videoPlan = null
        videoFile = null
        try {
            image = when (mode) {
                ShareMode.STORY -> withContext(Dispatchers.Default) {
                    lyricsCardPainter(context, request, story = true, showLogo = showLogo).render(null)
                }

                ShareMode.CARD -> withContext(Dispatchers.Default) {
                    lyricsCardPainter(context, request, story = false, showLogo = showLogo).render(null)
                }

                ShareMode.VIDEO -> {
                    // The preview is a frame from the destined clip — same
                    // painter, same plan, at the moment the sweep is mid-line.
                    val tier = deviceVideoTier(context)
                    val silent = request.streamUri == null || request.lines.none { it.timing != null }
                    val plan = buildVideoPlan(request.lines, tier, silent)
                    videoPlan = plan
                    if (plan == null) {
                        failed = true
                        null
                    } else {
                        val timed = if (plan.timedLines === request.lines) {
                            request
                        } else {
                            request.copy(lines = plan.timedLines)
                        }
                        val painter = lyricsCardPainter(
                            context = context,
                            request = timed,
                            story = true,
                            showLogo = showLogo,
                            cardWidthPx = tier.width,
                        )
                        val at = plan.trackTimeAt(plan.durationMs * 3 / 5)
                        withContext(Dispatchers.Default) { painter.render(at) }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            failed = true
        }
    }

    // One export, shared by both buttons: the first tap renders the clip (with
    // its progress), the second just sends the file it left behind.
    val startVideoExport: (save: Boolean) -> Unit = { save ->
        failed = false
        saved = false
        busy = true
        exportProgress = 0
        exportJob = scope.launch {
            val file = videoFile ?: exportLyricsVideo(context, request, showLogo) { p ->
                exportProgress = p
            }.also { videoFile = it }
            exportProgress = null
            exportJob = null
            busy = false
            if (file == null) {
                failed = true
            } else if (save) {
                saved = saveVideoToGallery(context, file, request.title)
                if (!saved) failed = true
            } else {
                val send = shareCardIntent(context, file, "video/mp4")
                if (send == null) {
                    failed = true
                } else {
                    context.startActivity(Intent.createChooser(send, chooserTitle))
                }
            }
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
            Modifier.fillMaxWidth().heightIn(max = 680.dp)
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

            // Story, the sung clip, or the card cut to its lines.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_story),
                    selected = mode == ShareMode.STORY,
                    modifier = Modifier.weight(1f),
                ) { mode = ShareMode.STORY }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_video),
                    selected = mode == ShareMode.VIDEO,
                    modifier = Modifier.weight(1f),
                ) { mode = ShareMode.VIDEO }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_card),
                    selected = mode == ShareMode.CARD,
                    modifier = Modifier.weight(1f),
                ) { mode = ShareMode.CARD }
            }

            val errorText = stringResource(
                if (mode == ShareMode.VIDEO) {
                    R.string.lyrics_share_couldnt_video
                } else {
                    R.string.lyrics_share_couldnt_draw
                },
            )
            val bitmap = image
            val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: (9f / 16f)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.lyrics_share_your_card),
                        modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 320.dp)
                            .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(18.dp)),
                    )
                } else {
                    Box(
                        Modifier.fillMaxWidth(0.92f).height(220.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.06f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!failed) {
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

            // What the clip will weigh and run, before committing to rendering it.
            videoPlan?.takeIf { mode == ShareMode.VIDEO }?.let { plan ->
                val meta = stringResource(
                    R.string.lyrics_share_video_meta,
                    String.format(LocalConfiguration.current.locales[0], "%.1f", plan.estimatedBytes / 1_000_000.0),
                    plan.durationMs / 1_000,
                )
                Text(
                    text = if (plan.silent) {
                        "$meta · ${stringResource(R.string.lyrics_share_video_silent)}"
                    } else {
                        meta
                    },
                    style = TrosicType.settingSub,
                    color = Color.White.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // The mark toggle: remembered across shares, in this session.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228))
                    .clickable { showLogo = !showLogo }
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

            if (failed && bitmap != null) {
                Text(
                    text = errorText,
                    style = TrosicType.settingSub,
                    color = Color(0xFFFF8A7A),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val exporting = exportProgress
            if (exporting != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = exporting / 100f,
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
                        modifier = Modifier.clickable {
                            exportJob?.cancel()
                            exportJob = null
                            exportProgress = null
                            busy = false
                        }.padding(horizontal = 8.dp, vertical = 6.dp),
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
                            startVideoExport(true)
                        } else {
                            val drawn = bitmap ?: return@ShareSheetButton
                            busy = true
                            saved = false
                            scope.launch {
                                val done = saveCardToGallery(context, drawn, request.title)
                                busy = false
                                if (!done) failed = true
                                saved = done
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
                            val drawn = bitmap ?: return@ShareSheetButton
                            busy = true
                            scope.launch {
                                val file = cacheCardForSharing(context, drawn)
                                val send = file?.let { shareCardIntent(context, it) }
                                busy = false
                                if (send == null) {
                                    failed = true
                                    saved = false
                                } else {
                                    context.startActivity(
                                        Intent.createChooser(send, chooserTitle),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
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
            .clickable(onClick = onClick)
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
