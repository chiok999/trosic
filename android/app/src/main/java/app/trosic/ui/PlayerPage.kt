package app.trosic.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil3.compose.AsyncImage

private enum class PlayerPanel { Queue, Artwork }

/** Reference-player UI adapted to Trosic's live Media3 session and its separate full lyrics page. */
@Composable
internal fun TrosicPlayerPage(
    visible: Boolean,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    coverUrl: String?,
    liked: Boolean,
    preferences: PlayerPagePreferences,
    hapticsEnabled: Boolean,
    onPreferences: (PlayerPagePreferences) -> Unit,
    onClose: () -> Unit,
    onLyrics: () -> Unit,
    onFavorite: () -> Unit,
    artistId: String?,
    onArtistTap: (String) -> Unit,
    onShare: () -> Unit,
    onOpenPlayerSettings: () -> Unit,
    onSleepTimer: () -> Unit,
) {
    val colors = playerChromeColors(preferences.highContrast)
    val palette = rememberCoverPalette(coverUrl)
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isResumed = lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val reducedMotion = LocalReduceMotion.current
    val queueCount = snapshot.queue.size
    val canSkip = actions != null && queueCount > 1
    val trackId = snapshot.nowPlaying.trackId
    val durationMs = snapshot.durationMs.coerceAtLeast(0L)
    val tickingPosition = rememberTickingPosition(actions?.controller, visible && snapshot.playing, trackId)
    val position = if (snapshot.playing) tickingPosition else snapshot.positionMs
    var panel by rememberSaveable(trackId) { mutableStateOf<PlayerPanel?>(null) }
    var seeking by remember(trackId) { mutableStateOf(false) }
    var artworkAttempt by remember(coverUrl) { mutableIntStateOf(0) }
    var artworkFailed by remember(coverUrl, artworkAttempt) { mutableStateOf(false) }
    var confirmArtworkAction by remember { mutableStateOf<String?>(null) }
    val queueListState = rememberLazyListState()
    LaunchedEffect(panel, snapshot.currentIndex, snapshot.queue.size) {
        if (panel == PlayerPanel.Queue && snapshot.queue.isNotEmpty()) {
            queueListState.animateScrollToItem(snapshot.currentIndex.coerceIn(snapshot.queue.indices))
        }
    }
    var artworkPickingFor by rememberSaveable { mutableStateOf<String?>(null) }

    val artworkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = artworkPickingFor
        artworkPickingFor = null
        if (uri != null && id != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.exceptionOrNull()
            onPreferences(preferences.copy(artworkOverrides = preferences.artworkOverrides + (id to uri.toString())))
            if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            @Suppress("DEPRECATION")
            view.announceForAccessibility("New artwork selected")
        }
    }

    fun confirmHaptic() {
        if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }
    fun announce(message: String) {
        @Suppress("DEPRECATION")
        view.announceForAccessibility(message)
    }
    fun skip(direction: Int) {
        if (!canSkip) return
        if (direction < 0) actions.previous() else actions.next()
        confirmHaptic()
        announce(if (direction < 0) "Previous track" else "Next track")
    }

    if (!visible) return

    Box(Modifier.fillMaxSize().blur(if (panel != null) 24.dp else 0.dp)) {
        PlayerBackdrop(
            palette = palette,
            playing = snapshot.playing,
            visible = visible && isResumed,
            staticBackground = preferences.staticBackground || reducedMotion,
            highContrast = preferences.highContrast,
        )
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            val landscape = maxWidth > maxHeight * 1.16f && maxWidth >= 570.dp
            val compact = maxHeight < 708.dp || landscape
            val pageWidth = minOf(maxWidth, 516.dp)
            val side = (pageWidth * .082f).coerceIn(21.dp, 42.dp)
            val contentWidth = pageWidth - side * 2
            val extraTextHeight = ((LocalDensity.current.fontScale - 1f).coerceAtLeast(0f) * 200f).dp
            if (!landscape) {
                val reserve = (if (compact) 396.dp else 440.dp) + extraTextHeight
                val artworkSize = minOf(contentWidth, (maxHeight - reserve).coerceAtLeast(172.dp))
                val pageHeight = maxOf(maxHeight, reserve + artworkSize)
                Column(
                    Modifier.width(pageWidth).verticalScroll(rememberScrollState()).height(pageHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(if (compact) Spacing.xs else Spacing.step9))
                    PlayerHeader(
                        snapshot = snapshot,
                        colors = colors,
                        animateLevels = snapshot.playing && !reducedMotion && isResumed,
                        onClose = onClose,
                        onSettings = onOpenPlayerSettings,
                        modifier = Modifier.padding(horizontal = side - Spacing.step5),
                    )
                    Spacer(Modifier.height(10.dp))
                    Spacer(Modifier.weight(1f))
                    PlayerArtworkCard(
                        title = snapshot.nowPlaying.title,
                        coverUrl = coverUrl,
                        palette = palette,
                        colors = colors,
                        canSwipe = canSkip && !seeking,
                        onOptions = { panel = PlayerPanel.Artwork },
                        onSkip = ::skip,
                        hapticsEnabled = hapticsEnabled,
                        onArtworkState = { artworkFailed = it },
                        retryToken = artworkAttempt,
                        modifier = Modifier.size(artworkSize),
                    )
                    Spacer(Modifier.height(if (compact) 16.dp else 20.dp))
                    Spacer(Modifier.weight(.7f))
                    PlayerSongInfo(snapshot, liked, colors, artistId, onArtistTap, onFavorite, { panel = PlayerPanel.Artwork }, Modifier.width(contentWidth))
                    Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                    Spacer(Modifier.weight(.25f))
                    PlayerSeekBar(
                        title = snapshot.nowPlaying.title.ifBlank { "current track" },
                        elapsedMs = position,
                        durationMs = durationMs,
                        colors = colors,
                        hapticsEnabled = hapticsEnabled,
                        onSeek = { actions?.seekTo(it); confirmHaptic() },
                        onScrub = { seeking = it },
                        modifier = Modifier.width(contentWidth),
                    )
                    Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                    Spacer(Modifier.weight(.45f))
                    PlayerTransport(
                        snapshot = snapshot,
                        canSkip = canSkip,
                        colors = colors,
                        onPrevious = { skip(-1) },
                        onToggle = { actions?.togglePlay(); confirmHaptic() },
                        onNext = { skip(1) },
                        onShuffle = { actions?.toggleShuffle(); confirmHaptic(); announce(if (snapshot.shuffle) "Shuffle off" else "Shuffle on") },
                        onRepeat = { actions?.cycleRepeat(); confirmHaptic() },
                    )
                    Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
                    Spacer(Modifier.weight(.8f))
                    PlayerActionPills(
                        queueCount = queueCount,
                        colors = colors,
                        onLyrics = onLyrics,
                        onQueue = { panel = PlayerPanel.Queue },
                        modifier = Modifier.width(contentWidth),
                    )
                    Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
                    Spacer(Modifier.weight(.4f))
                }
            } else {
                val contentHeight = maxOf(300.dp + extraTextHeight, maxHeight - 48.dp)
                Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState())) {
                    PlayerHeader(
                        snapshot = snapshot,
                        colors = colors,
                        animateLevels = snapshot.playing && !reducedMotion && isResumed,
                        onClose = onClose,
                        onSettings = onOpenPlayerSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth().widthIn(max = 1080.dp).align(Alignment.CenterHorizontally).height(contentHeight),
                        horizontalArrangement = Arrangement.spacedBy(30.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerArtworkCard(
                            title = snapshot.nowPlaying.title,
                            coverUrl = coverUrl,
                            palette = palette,
                            colors = colors,
                            canSwipe = canSkip && !seeking,
                            onOptions = { panel = PlayerPanel.Artwork },
                            onSkip = ::skip,
                            hapticsEnabled = hapticsEnabled,
                            onArtworkState = { artworkFailed = it },
                            retryToken = artworkAttempt,
                            modifier = Modifier.weight(.9f).aspectRatio(1f),
                        )
                        Column(Modifier.weight(1.1f).fillMaxHeight().padding(bottom = 8.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                            PlayerSongInfo(snapshot, liked, colors, artistId, onArtistTap, onFavorite, { panel = PlayerPanel.Artwork }, Modifier.fillMaxWidth())
                            PlayerSeekBar(
                                title = snapshot.nowPlaying.title.ifBlank { "current track" },
                                elapsedMs = position,
                                durationMs = durationMs,
                                colors = colors,
                                hapticsEnabled = hapticsEnabled,
                                onSeek = { actions?.seekTo(it); confirmHaptic() },
                                onScrub = { seeking = it },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            PlayerTransport(
                                snapshot = snapshot,
                                canSkip = canSkip,
                                colors = colors,
                                onPrevious = { skip(-1) },
                                onToggle = { actions?.togglePlay(); confirmHaptic() },
                                onNext = { skip(1) },
                                onShuffle = { actions?.toggleShuffle(); confirmHaptic() },
                                onRepeat = { actions?.cycleRepeat(); confirmHaptic() },
                            )
                            PlayerActionPills(queueCount, colors, onLyrics, { panel = PlayerPanel.Queue }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    when (panel) {
        PlayerPanel.Queue -> PlayerQueueSheet(
            snapshot = snapshot,
            palette = palette,
            playing = snapshot.playing,
            staticBackground = preferences.staticBackground || reducedMotion,
            highContrast = preferences.highContrast,
            actions = actions,
            colors = colors,
            hapticsEnabled = hapticsEnabled,
            listState = queueListState,
            onDismiss = { panel = null },
        )
        PlayerPanel.Artwork -> PlayerArtworkSheet(
            snapshot = snapshot,
            coverUrl = coverUrl,
            palette = palette,
            playing = snapshot.playing,
            staticBackground = preferences.staticBackground || reducedMotion,
            highContrast = preferences.highContrast,
            failed = artworkFailed,
            colors = colors,
            onRetry = { artworkAttempt++ },
            onChoose = {
                panel = null
                artworkPickingFor = trackId
                try {
                    artworkPicker.launch(arrayOf("image/*"))
                } catch (_: ActivityNotFoundException) {
                    artworkPickingFor = null
                    announce("No image picker available")
                }
            },
            onRemove = { confirmArtworkAction = "remove" },
            onRestore = { confirmArtworkAction = "restore" },
            hasOverride = trackId in preferences.artworkOverrides,
            onShare = { panel = null; onShare() },
            onSettings = { panel = null; onOpenPlayerSettings() },
            onSleepTimer = { panel = null; onSleepTimer() },
            onDismiss = { panel = null },
        )
        null -> Unit
    }

    when (confirmArtworkAction) {
        "remove" -> PlayerConfirmDialog(
            title = "Remove artwork?",
            message = "${snapshot.nowPlaying.title} will use the default player artwork until you choose another image or restore the original cover.",
            confirmLabel = "Remove",
            colors = colors,
            onConfirm = {
                onPreferences(preferences.copy(artworkOverrides = preferences.artworkOverrides + (trackId to "")))
                confirmArtworkAction = null
                panel = null
            },
            onDismiss = { confirmArtworkAction = null },
        )
        "restore" -> PlayerConfirmDialog(
            title = "Restore original artwork?",
            message = "The selected image for ${snapshot.nowPlaying.title} will be replaced by its original cover.",
            confirmLabel = "Restore",
            colors = colors,
            onConfirm = {
                onPreferences(preferences.copy(artworkOverrides = preferences.artworkOverrides - trackId))
                confirmArtworkAction = null
                panel = null
            },
            onDismiss = { confirmArtworkAction = null },
        )
        else -> Unit
    }
}

@Composable
private fun PlayerHeader(
    snapshot: PlayerSnapshot,
    colors: PlayerChromeColors,
    animateLevels: Boolean,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerHeaderButton(Icons.Rounded.ExpandMore, "Minimize player", colors, onClose)
        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlayerEqualizer(snapshot.playing, animateLevels, colors.secondary, Modifier.size(14.dp))
                Text("NOW PLAYING", style = TrosicType.detailKicker, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold, color = colors.secondary, maxLines = 1)
            }
            Spacer(Modifier.height(Spacing.step3))
            Text(
                snapshot.queue.getOrNull(snapshot.currentIndex)?.mediaMetadata?.albumTitle?.toString().orEmpty(),
                color = colors.ink,
                style = TrosicType.fullArtist,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PlayerHeaderButton(Icons.Outlined.Settings, "Player settings", colors, onSettings)
    }
}

@Composable
private fun PlayerHeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, colors: PlayerChromeColors, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) .92f else 1f, tween(90), label = "Player header press")
    Box(
        Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .clickable(interaction, indication = androidx.compose.material3.ripple(color = colors.ink), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).background(if (pressed) colors.pressed else colors.container, CircleShape).border(1.dp, colors.border, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.ink)
        }
    }
}

@Composable
private fun PlayerArtworkCard(
    title: String,
    coverUrl: String?,
    palette: PaletteEntry?,
    colors: PlayerChromeColors,
    canSwipe: Boolean,
    hapticsEnabled: Boolean,
    onOptions: () -> Unit,
    onSkip: (Int) -> Unit,
    onArtworkState: (Boolean) -> Unit,
    retryToken: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(Radius.album)
    val haptics = LocalHapticFeedback.current
    var dragX by remember(title) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var armed by remember(title) { mutableStateOf(false) }
    val fallbackColor = palette?.accent?.let { Color(it.r, it.g, it.b).copy(alpha = .55f) } ?: Color(0xFF252132)
    Box(
        modifier.shadow(22.dp, shape).clip(shape).background(fallbackColor)
            .then(if (canSwipe) Modifier.pointerInput(title, canSwipe) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f; armed = false },
                    onDragCancel = { dragX = 0f; armed = false },
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        dragX = (dragX + delta).coerceIn(-size.width.toFloat(), size.width.toFloat())
                        val crossed = kotlin.math.abs(dragX) > size.width * .32f
                        if (crossed && !armed && hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        armed = crossed
                    },
                    onDragEnd = {
                        if (armed) onSkip(if (dragX < 0f) 1 else -1)
                        dragX = 0f
                        armed = false
                    },
                )
            } else Modifier)
            .graphicsLayer { translationX = dragX * .12f }
            .clickable(role = Role.Button, onClickLabel = "Artwork options", onClick = onOptions)
            .semantics { contentDescription = if (title.isBlank()) "Track artwork" else "$title cover" },
        contentAlignment = Alignment.BottomStart,
    ) {
        PlayerCoverImage(title, coverUrl, retryToken, onArtworkState, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .23f)))
        Text(
            title.uppercase(),
            Modifier.fillMaxWidth(.75f).padding(18.dp),
            color = Color.White,
            style = TrosicType.coverName,
            letterSpacing = .35.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (armed) {
            Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), color = colors.scrim, shape = CircleShape) {
                Text(if (dragX < 0f) "Release to skip next" else "Release to skip previous", Modifier.padding(horizontal = Spacing.step14, vertical = Spacing.step7), color = colors.ink, style = TrosicType.rowSub, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.fillMaxSize().border(1.dp, colors.border, shape))
    }
}

@Composable
private fun PlayerCoverImage(title: String, url: String?, retryToken: Int, onState: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val accepted = url?.takeIf {
        it.startsWith("https://") || it.startsWith("content://") || it.startsWith("file://") || it.startsWith("android.resource://")
    }
    val model: Any? = when {
        accepted == null -> null
        accepted.startsWith("https://") -> accepted
        else -> accepted.toUri()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (model == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(72.dp), tint = Color.White.copy(alpha = .6f))
                Text("NO ARTWORK", color = Color.White.copy(alpha = .8f), style = TrosicType.detailKicker, fontWeight = FontWeight.Bold)
            }
        } else {
            val request = remember(context, accepted, retryToken) {
                coil3.request.ImageRequest.Builder(context = context)
                    .data(model)
                    .memoryCacheKey("player-cover:$accepted:attempt-$retryToken")
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { state ->
                    when (state) {
                        is coil3.compose.AsyncImagePainter.State.Success -> onState(false)
                        is coil3.compose.AsyncImagePainter.State.Error -> onState(true)
                        else -> Unit
                    }
                },
            )
        }
    }
}

@Composable
private fun PlayerSongInfo(
    snapshot: PlayerSnapshot,
    liked: Boolean,
    colors: PlayerChromeColors,
    artistId: String?,
    onArtistTap: (String) -> Unit,
    onFavorite: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(snapshot.nowPlaying.title.ifBlank { "Nothing playing" }, style = TrosicType.fullTitle, fontWeight = FontWeight.Bold, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Spacing.step3))
            Text(
                snapshot.nowPlaying.subtitle.orEmpty(),
                modifier = if (artistId != null) Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = "Open artist",
                    onClick = { onArtistTap(artistId) },
                ) else Modifier,
                style = TrosicType.replayRow,
                fontWeight = FontWeight.Medium,
                color = colors.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            snapshot.error?.let { Text(it, Modifier.padding(top = Spacing.step5), style = TrosicType.rowSub, color = Color(0xFFFF9DAA), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        PlayerFavoriteButton(liked, colors, onFavorite)
        PlayerMoreButton(colors, onMore)
    }
}

@Composable
private fun PlayerActionPills(queueCount: Int, colors: PlayerChromeColors, onLyrics: () -> Unit, onQueue: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayerActionPill(Icons.Outlined.Lyrics, "Lyrics", colors, onLyrics, Modifier.weight(1f))
        PlayerActionPill(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", colors, onQueue, Modifier.weight(1f), queueCount)
    }
}

@Composable
private fun PlayerActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, colors: PlayerChromeColors, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int? = null) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = CircleShape,
        color = colors.container,
        contentColor = colors.ink,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
    ) {
        Row(Modifier.padding(horizontal = Spacing.step14, vertical = Spacing.step10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.step7))
            Text(label, style = TrosicType.rowTitle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (badge != null) {
                Spacer(Modifier.width(Spacing.step7))
                Text(badge.toString(), Modifier.clip(CircleShape).background(colors.pressed).padding(horizontal = Spacing.step7, vertical = Spacing.base), style = TrosicType.detailKicker, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerQueueSheet(
    snapshot: PlayerSnapshot,
    palette: PaletteEntry?,
    playing: Boolean,
    staticBackground: Boolean,
    highContrast: Boolean,
    actions: PlayerActions?,
    colors: PlayerChromeColors,
    hapticsEnabled: Boolean,
    listState: LazyListState,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val haptics = LocalHapticFeedback.current
    val sheetShape = PlayerGlassTokens.sheetShape
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PlayerGlassTokens.opaqueBase,
        contentColor = colors.sheetInk,
        scrimColor = colors.scrim,
        shape = sheetShape,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Box(Modifier.fillMaxWidth().background(PlayerGlassTokens.opaqueBase)) {
            PlayerBackdrop(
                palette = palette,
                playing = playing,
                visible = true,
                staticBackground = staticBackground,
                highContrast = highContrast,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                Modifier.fillMaxWidth().border(1.dp, colors.border, sheetShape)
                    .padding(horizontal = 20.dp),
            ) {
                PlayerSheetDragHandle()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Queue", style = TrosicType.fullTitle, fontWeight = FontWeight.Bold, color = colors.sheetInk)
                        Text("${snapshot.queue.size} ${if (snapshot.queue.size == 1) "track" else "tracks"}", color = colors.sheetMuted, style = TrosicType.fullArtist)
                    }
                    if (snapshot.queue.size > 1) TextButton(onClick = { actions?.clearQueueKeepCurrent() }) { Text("Clear up next", color = colors.accent, fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(12.dp))
                if (snapshot.queue.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(44.dp), tint = colors.sheetMuted)
                        Spacer(Modifier.height(12.dp))
                        Text("Queue is empty", color = colors.sheetInk, style = TrosicType.detailTitle, fontWeight = FontWeight.Bold)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).weight(1f, fill = false),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(snapshot.queue, key = { index, item -> "$index|${item.mediaId}|${item.localConfiguration?.uri}" }) { index, item ->
                            PlayerQueueRow(
                                item = item,
                                index = index,
                                lastIndex = snapshot.queue.lastIndex,
                                currentIndex = snapshot.currentIndex,
                                playing = snapshot.playing,
                                colors = colors,
                                onSelect = {
                                    actions?.jumpTo(index)
                                    if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    onDismiss()
                                },
                                onMove = { delta ->
                                    actions?.moveAt(index, delta)
                                    if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                },
                                onRemove = {
                                    actions?.removeAt(index)
                                    if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerQueueRow(item: MediaItem, index: Int, lastIndex: Int, currentIndex: Int, playing: Boolean, colors: PlayerChromeColors, onSelect: () -> Unit, onMove: (Int) -> Unit, onRemove: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val current = index == currentIndex
    val metadata = item.mediaMetadata
    val title = metadata.title?.toString().orEmpty().ifBlank { "Unknown track" }
    val artist = metadata.artist?.toString().orEmpty()
    val cover = metadata.artworkUri?.toString()
    val rowShape = RoundedCornerShape(Radius.control)
    Row(
        Modifier.fillMaxWidth().clip(rowShape).background(if (current) colors.pressed else Color.Transparent)
            .then(if (current) Modifier.border(1.dp, colors.borderStrong, rowShape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Play $title", onClick = onSelect)
            .semantics { selected = current; if (current) stateDescription = "Now playing" }
            .padding(vertical = 8.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(Radius.small)).background(colors.container), contentAlignment = Alignment.Center) {
            if (cover != null) AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Album, contentDescription = null, tint = colors.sheetMuted)
            if (current) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
                    PlayerEqualizer(playing, animate = playing && !LocalReduceMotion.current, color = Color.White, modifier = Modifier.size(23.dp))
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = TrosicType.rowTitle, color = colors.sheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Spacing.base))
            Text(if (current) "Now playing · $artist" else artist, color = if (current) colors.accent else colors.sheetMuted, style = TrosicType.rowSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) { Icon(Icons.Rounded.MoreVert, contentDescription = "Queue options for $title", tint = colors.sheetMuted) }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { menuOpen = false; onMove(-1) })
                DropdownMenuItem(text = { Text("Move down") }, enabled = index < lastIndex, onClick = { menuOpen = false; onMove(1) })
                DropdownMenuItem(text = { Text("Remove from queue") }, onClick = { menuOpen = false; onRemove() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerArtworkSheet(
    snapshot: PlayerSnapshot,
    coverUrl: String?,
    palette: PaletteEntry?,
    playing: Boolean,
    staticBackground: Boolean,
    highContrast: Boolean,
    failed: Boolean,
    colors: PlayerChromeColors,
    onRetry: () -> Unit,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
    onRestore: () -> Unit,
    hasOverride: Boolean,
    onShare: () -> Unit,
    onSettings: () -> Unit,
    onSleepTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    var artworkAvailable by remember(coverUrl) { mutableStateOf(true) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val outerShape = PlayerGlassTokens.sheetShape
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PlayerGlassTokens.opaqueBase,
        contentColor = PlayerGlassTokens.primaryText,
        scrimColor = colors.scrim,
        shape = outerShape,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Box(Modifier.fillMaxWidth().background(PlayerGlassTokens.opaqueBase)) {
            PlayerBackdrop(
                palette = palette,
                playing = playing,
                visible = true,
                staticBackground = staticBackground,
                highContrast = highContrast,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                Modifier.fillMaxWidth().border(1.dp, colors.border, outerShape)
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
            ) {
                PlayerSheetDragHandle()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val artShape = PlayerGlassTokens.miniArtworkShape
                    Box(
                        Modifier.size(64.dp).clip(artShape).background(colors.container)
                            .border(1.dp, PlayerGlassTokens.artworkBorder, artShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (coverUrl == null) Icon(Icons.Rounded.Album, contentDescription = null, tint = colors.sheetMuted)
                        else AsyncImage(model = coverUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onState = { artworkAvailable = it !is coil3.compose.AsyncImagePainter.State.Error })
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(snapshot.nowPlaying.title, style = TrosicType.detailTitle, fontWeight = FontWeight.Bold, color = colors.sheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(snapshot.nowPlaying.subtitle.orEmpty(), style = TrosicType.fullArtist, color = colors.sheetMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(snapshot.queue.getOrNull(snapshot.currentIndex)?.mediaMetadata?.albumTitle?.toString().orEmpty(), style = TrosicType.rowSub, color = colors.sheetMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(Modifier.padding(top = 18.dp, bottom = 16.dp), color = PlayerGlassTokens.divider)
                Text("PLAYER ARTWORK", style = TrosicType.detailKicker, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold, color = PlayerGlassTokens.sectionText)
                Text(
                    if (failed || !artworkAvailable) "Couldn't load this cover. Retry or choose another image." else "Player colors adapt to the current cover automatically.",
                    color = PlayerGlassTokens.secondaryText,
                    style = TrosicType.fullArtist,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                if (failed || !artworkAvailable) {
                    PlayerSheetSimpleAction(Icons.Outlined.Refresh, "Retry artwork", colors, onRetry)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlayerSheetPillAction(Icons.Outlined.AddPhotoAlternate, "Choose image", colors, Modifier.weight(1f), onChoose)
                    if (coverUrl != null) {
                        PlayerSheetPillAction(Icons.Outlined.HideImage, "Remove", colors, Modifier.weight(1f), onRemove)
                    }
                }
                if (hasOverride) PlayerSheetSimpleAction(Icons.Outlined.Restore, "Restore original artwork", colors, onRestore)
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier.fillMaxWidth().clip(PlayerGlassTokens.groupShape)
                        .background(PlayerGlassTokens.cardFill)
                        .border(1.dp, colors.border, PlayerGlassTokens.groupShape),
                ) {
                    PlayerSheetGroupedAction(Icons.Outlined.Share, "Share track", colors, onShare)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PlayerGlassTokens.divider)
                    PlayerSheetGroupedAction(Icons.Outlined.Tune, "Player settings", colors, onSettings)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PlayerGlassTokens.divider)
                    PlayerSheetGroupedAction(Icons.Outlined.Timer, "Sleep timer", colors, onSleepTimer)
                }
            }
        }
    }
}

@Composable
private fun PlayerSheetDragHandle() {
    Box(Modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(PlayerGlassTokens.dragHandle))
    }
}

@Composable
private fun PlayerSheetPillAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    colors: PlayerChromeColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.clip(PlayerGlassTokens.pillShape).background(PlayerGlassTokens.pillFill).border(1.dp, colors.border, PlayerGlassTokens.pillShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = PlayerGlassTokens.primaryText)
        Spacer(Modifier.width(8.dp))
        Text(label, style = TrosicType.sheetTitle, fontWeight = FontWeight.Medium, color = PlayerGlassTokens.primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlayerSheetSimpleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    colors: PlayerChromeColors,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(PlayerGlassTokens.pillShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.sheetInk)
        Spacer(Modifier.width(10.dp))
        Text(label, style = TrosicType.sheetTitle, fontWeight = FontWeight.Medium, color = colors.sheetInk)
    }
}

@Composable
private fun PlayerSheetGroupedAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    colors: PlayerChromeColors,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = PlayerGlassTokens.primaryText)
        Spacer(Modifier.width(14.dp))
        Text(label, modifier = Modifier.weight(1f), style = TrosicType.sheetTitle, fontWeight = FontWeight.Medium, color = PlayerGlassTokens.primaryText)
        Text("›", style = TrosicType.railTitle, color = PlayerGlassTokens.secondaryText)
    }
}

@Composable
private fun PlayerConfirmDialog(title: String, message: String, confirmLabel: String, colors: PlayerChromeColors, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheet,
        titleContentColor = colors.sheetInk,
        textContentColor = colors.sheetMuted,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = colors.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = colors.sheetMuted) } },
    )
}

@Composable
internal fun PlayerPageSettingsScreen(
    coverUrl: String?,
    playing: Boolean,
    preferences: PlayerPagePreferences,
    hapticsEnabled: Boolean,
    onChange: (PlayerPagePreferences) -> Unit,
    onHaptics: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val reducedMotion = LocalReduceMotion.current
    val highContrast = preferences.highContrast
    val palette = rememberCoverPalette(coverUrl)
    Box(
        Modifier.fillMaxSize().background(PlayerGlassTokens.opaqueBase)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        PlayerBackdrop(
            palette = palette,
            playing = playing,
            visible = true,
            staticBackground = preferences.staticBackground || reducedMotion,
            highContrast = highContrast,
        )
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayerControlButton(
                    Icons.Rounded.ExpandMore,
                    "Back to player",
                    playerChromeColors(highContrast),
                    onBack,
                    size = 44,
                    glassSurface = true,
                )
                Spacer(Modifier.width(8.dp))
                Text("Settings", fontWeight = FontWeight.Bold, style = TrosicType.pageTitle, color = PlayerGlassTokens.primaryText)
            }
            Text(
                "PLAYER",
                Modifier.padding(start = Spacing.xs, top = Spacing.md, bottom = Spacing.sm),
                style = TrosicType.detailKicker,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.Bold,
                color = PlayerGlassTokens.sectionText,
            )
            Column(
                Modifier.fillMaxWidth().clip(PlayerGlassTokens.groupShape)
                    .background(PlayerGlassTokens.cardFill)
                    .border(1.dp, PlayerGlassTokens.hairline(highContrast), PlayerGlassTokens.groupShape)
                    .padding(horizontal = 16.dp),
            ) {
                PlayerPreferenceSwitch("High contrast", "Stronger text, borders and darker gradients for readability.", preferences.highContrast, highContrast) {
                    onChange(preferences.copy(highContrast = it))
                    @Suppress("DEPRECATION")
                    view.announceForAccessibility(if (it) "High contrast on" else "High contrast off")
                }
                HorizontalDivider(color = PlayerGlassTokens.divider)
                PlayerPreferenceSwitch(
                    "Static background",
                    if (reducedMotion) "System reduce motion is active, so the background is already still." else "Keep the cover colors still instead of letting the backdrop drift.",
                    preferences.staticBackground || reducedMotion,
                    highContrast,
                    enabled = !reducedMotion,
                ) {
                    onChange(preferences.copy(staticBackground = it))
                    @Suppress("DEPRECATION")
                    view.announceForAccessibility(if (it) "Static background on" else "Static background off")
                }
                HorizontalDivider(color = PlayerGlassTokens.divider)
                PlayerPreferenceSwitch("Haptic feedback", "Vibrate on play, skip, shuffle, repeat and artwork actions.", hapticsEnabled, highContrast) {
                    onHaptics(it)
                    @Suppress("DEPRECATION")
                    view.announceForAccessibility(if (it) "Haptics on" else "Haptics off")
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp)
                    .clip(PlayerGlassTokens.groupShape)
                    .background(PlayerGlassTokens.cardFill)
                    .border(1.dp, PlayerGlassTokens.hairline(highContrast), PlayerGlassTokens.groupShape)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.padding(top = Spacing.base).size(20.dp), tint = PlayerGlassTokens.secondaryText)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Player preferences are stored separately from lyrics appearance, so the lyrics page keeps its own background and colors.",
                    color = PlayerGlassTokens.secondaryText,
                    style = TrosicType.settingSub,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PlayerPreferenceSwitch(
    title: String,
    description: String,
    checked: Boolean,
    highContrast: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Switch, onClickLabel = title, onClick = { onChange(!checked) }).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = TrosicType.sheetTitle, color = if (enabled) PlayerGlassTokens.primaryText else PlayerGlassTokens.secondaryText)
            Spacer(Modifier.height(Spacing.step3))
            Text(description, color = PlayerGlassTokens.secondaryText, style = TrosicType.settingSub)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PlayerGlassTokens.onThumb,
                checkedTrackColor = Color.White,
                checkedBorderColor = Color.White,
                uncheckedThumbColor = PlayerGlassTokens.offThumb,
                uncheckedTrackColor = PlayerGlassTokens.offTrack,
                uncheckedBorderColor = PlayerGlassTokens.hairline(highContrast),
                disabledCheckedThumbColor = PlayerGlassTokens.onThumb.copy(alpha = .5f),
                disabledCheckedTrackColor = Color.White.copy(alpha = .45f),
                disabledUncheckedThumbColor = PlayerGlassTokens.offThumb.copy(alpha = .45f),
                disabledUncheckedTrackColor = PlayerGlassTokens.offTrack.copy(alpha = .45f),
                disabledUncheckedBorderColor = PlayerGlassTokens.hairline(highContrast).copy(alpha = .55f),
            ),
        )
    }
}
