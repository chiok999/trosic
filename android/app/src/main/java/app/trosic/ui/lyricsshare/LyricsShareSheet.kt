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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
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
    // opens; the card cut to its lines is one tap away.
    var story by remember(request) { mutableStateOf(true) }
    var showLogo by rememberSaveable { mutableStateOf(true) }
    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(request) { mutableStateOf(false) }
    var saved by remember(request) { mutableStateOf(false) }
    var busy by remember(request) { mutableStateOf(false) }

    LaunchedEffect(request, story, showLogo) {
        image = null
        failed = false
        saved = false
        try {
            val painter = lyricsCardPainter(context, request, story, showLogo)
            image = withContext(Dispatchers.Default) { painter.render(null) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            failed = true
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

            // Story or card: the two shapes a share card comes in.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_story),
                    selected = story,
                    modifier = Modifier.weight(1f),
                ) { story = true }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_card),
                    selected = !story,
                    modifier = Modifier.weight(1f),
                ) { story = false }
            }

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
                                text = stringResource(R.string.lyrics_share_couldnt_draw),
                                style = TrosicType.settingSub,
                                color = Color.White.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                }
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
                    text = stringResource(R.string.lyrics_share_couldnt_draw),
                    style = TrosicType.settingSub,
                    color = Color(0xFFFF8A7A),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShareSheetButton(
                    label = when {
                        busy -> stringResource(R.string.lyrics_share_saving)
                        saved -> stringResource(R.string.lyrics_share_saved)
                        else -> stringResource(R.string.lyrics_share_save)
                    },
                    accent = false,
                    enabled = bitmap != null && !busy,
                    modifier = Modifier.weight(1f),
                ) {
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
                ShareSheetButton(
                    label = stringResource(R.string.lyrics_share_share),
                    accent = true,
                    enabled = bitmap != null && !busy,
                    modifier = Modifier.weight(1f),
                ) {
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
