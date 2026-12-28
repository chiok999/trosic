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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.trosic.R
import app.trosic.ui.Radius
import app.trosic.ui.Spacing
import app.trosic.ui.T
import app.trosic.ui.TrosicType
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LyricsShareSheet"

/**
 * The share sheet for one passage: how the card is dressed (the look, the
 * mark), a still preview of exactly what will be sent, and Save/Share for
 * the card picture. A lyric share is a card now; the video clip and story
 * shapes it once offered are deleted, not hidden.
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

    /** How the passage is dressed; the request's look until the reader picks another. */
    var look by remember(request) { mutableStateOf(request.look) }
    /** The request as dressed: what the painter and the stills are handed. */
    val lookRequest = remember(request, look) { request.copy(look = look) }
    var showLogo by remember(request) { mutableStateOf(loadShowLogo(context)) }
    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failure by remember(request) { mutableStateOf<ShareFailure?>(null) }
    var saved by remember(request) { mutableStateOf(false) }
    var busy by remember(request) { mutableStateOf(false) }

    fun failWith(error: Throwable, stage: String) {
        Log.e(TAG, stage, error)
        failure = (error as? ShareExportException)?.failure ?: ShareFailure.DRAW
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

    // Renders are working files; sweep leftovers whenever the sheet opens so
    // the cache cannot grow by a share at a time forever.
    LaunchedEffect(request) {
        sweepLyricsShareCache(context)
    }

    // The card preview: a still, rendered once per (passage, look, mark) at
    // preview width. What Save/Share send is the same picture at full size
    // (see renderFullStill), never lifted from this smaller performance.
    LaunchedEffect(lookRequest, showLogo) {
        image = null
        failure = null
        saved = false
        try {
            image = withContext(Dispatchers.Default) {
                lyricsCardPainter(
                    context = context,
                    request = lookRequest,
                    showLogo = showLogo,
                    cardWidthPx = PREVIEW_WIDTH_PX,
                ).render(null)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "preview render failed", error)
            failure = ShareFailure.DRAW
            image = null
        }
    }

    // The still Save and Share send, rendered fresh at full size on tap.
    // Reads lookRequest at call time, so it always renders the sheet as it
    // stands when tapped.
    val renderFullStill: suspend () -> Bitmap = {
        withContext(Dispatchers.Default) {
            lyricsCardPainter(context, lookRequest, showLogo = showLogo).render(null)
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

            // The look: how the passage is dressed. Every preview re-dresses
            // at once, and the stills follow on tap.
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
                    look = ShareLook.POSTER
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_glow),
                    selected = look == ShareLook.GLOW,
                    modifier = Modifier.weight(1f),
                ) {
                    look = ShareLook.GLOW
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_vinyl),
                    selected = look == ShareLook.VINYL,
                    modifier = Modifier.weight(1f),
                ) {
                    look = ShareLook.VINYL
                }
                ShapeButton(
                    label = stringResource(R.string.lyrics_share_look_minimal),
                    selected = look == ShareLook.MINIMAL,
                    modifier = Modifier.weight(1f),
                ) {
                    look = ShareLook.MINIMAL
                }
            }

            val errorText = when (failure) {
                ShareFailure.SAVE -> stringResource(R.string.lyrics_share_couldnt_save)
                ShareFailure.SHARE -> stringResource(R.string.lyrics_share_couldnt_share)
                ShareFailure.NO_SHARE_TARGET -> stringResource(R.string.lyrics_share_no_target)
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
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)),
                        )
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

            // The mark toggle: remembered across shares, in this session and the next.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228))
                    .toggleable(value = showLogo, role = Role.Switch) { on ->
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
                ShareSheetButton(
                    label = stringResource(R.string.lyrics_share_share),
                    accent = true,
                    enabled = bitmap != null && !busy,
                    modifier = Modifier.weight(1f),
                ) {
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

/** Widest the card preview painter is built; the sheet shows a few hundred dp of it. */
private const val PREVIEW_WIDTH_PX = 720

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
