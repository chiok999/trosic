package app.trosic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlin.math.roundToInt

internal data class PlayerChromeColors(
    val ink: Color,
    val secondary: Color,
    val inactive: Color,
    val container: Color,
    val pressed: Color,
    val border: Color,
    val borderStrong: Color,
    val sheet: Color,
    val sheetInk: Color,
    val sheetMuted: Color,
    val accent: Color,
    val liked: Color,
    val scrim: Color,
)

internal fun playerChromeColors(highContrast: Boolean) = PlayerChromeColors(
    ink = PlayerGlassTokens.primaryText,
    secondary = PlayerGlassTokens.secondaryText,
    inactive = PlayerGlassTokens.secondaryText,
    container = PlayerGlassTokens.cardFill,
    pressed = PlayerGlassTokens.pillFill,
    border = PlayerGlassTokens.hairline(highContrast),
    borderStrong = PlayerGlassTokens.hairline(highContrast),
    sheet = PlayerGlassTokens.sheetFill(highContrast),
    sheetInk = PlayerGlassTokens.primaryText,
    sheetMuted = PlayerGlassTokens.secondaryText,
    accent = Color.White,
    liked = Color.White,
    scrim = PlayerGlassTokens.scrim(highContrast),
)

private fun Rgb.toComposeColor() = Color(r, g, b)

private fun Color.toRgb() = Rgb(
    (red * 255f).roundToInt().coerceIn(0, 255),
    (green * 255f).roundToInt().coerceIn(0, 255),
    (blue * 255f).roundToInt().coerceIn(0, 255),
)

@Composable
internal fun PlayerBackdrop(
    palette: PaletteEntry?,
    playing: Boolean,
    visible: Boolean,
    staticBackground: Boolean,
    highContrast: Boolean,
    modifier: Modifier = Modifier,
) {
    val defaults = listOf(Color(0xFF211B35), Color(0xFF33234B), Color(0xFF17131F), Color(0xFF111016))
    val source = palette?.gradientColors?.takeIf { it.isNotEmpty() }?.map(Rgb::toComposeColor) ?: defaults
    val target = listOf(source.first(), source.getOrElse(1) { source.first() }, source.getOrElse(2) { source.last() }, source.last())
    val c0 by animateColorAsState(target[0], tween(900), label = "Player gradient 0")
    val c1 by animateColorAsState(target[1], tween(900), label = "Player gradient 1")
    val c2 by animateColorAsState(target[2], tween(900), label = "Player gradient 2")
    val c3 by animateColorAsState(target[3], tween(900), label = "Player gradient 3")
    val drift = playing && visible && !staticBackground && !LocalReduceMotion.current
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val perceptualStops = interpolateArtworkGradient(listOf(c0, c1, c2, c3).map(Color::toRgb))
                .map(Rgb::toComposeColor)
            drawRect(Brush.verticalGradient(perceptualStops))
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = if (highContrast) .66f else .36f),
                    .5f to Color.Black.copy(alpha = if (highContrast) .40f else .10f),
                    1f to Color.Black.copy(alpha = if (highContrast) .78f else .58f),
                ),
            )
        }
        if (drift) PlayerBackdropDrift(c1)
    }
}

@Composable
private fun PlayerBackdropDrift(accent: Color) {
    val transition = rememberInfiniteTransition(label = "Player background drift")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "Player drift phase",
    )
    Canvas(Modifier.fillMaxSize()) {
        val x = size.width * (.18f + .64f * phase)
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = .16f), Color.Transparent)),
            radius = size.maxDimension * .64f,
            center = Offset(x, size.height * .36f),
        )
    }
}

@Composable
internal fun PlayerControlButton(
    icon: ImageVector,
    label: String,
    colors: PlayerChromeColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    state: String? = null,
    size: Int = 48,
    iconSize: Int = 26,
    glassSurface: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) .90f else 1f, tween(90), label = "Player control press")
    Box(
        modifier.size(size.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(if (glassSurface) PlayerGlassTokens.pillFill else if (pressed || active) colors.pressed else Color.Transparent)
            .then(if (glassSurface || active) Modifier.border(1.dp, colors.borderStrong, CircleShape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = colors.ink),
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                state?.let { stateDescription = it }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize.dp), tint = if (enabled) colors.ink else colors.inactive)
    }
}

@Composable
internal fun PlayerTransport(
    snapshot: PlayerSnapshot,
    canSkip: Boolean,
    colors: PlayerChromeColors,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
) {
    val isRepeating = snapshot.repeatMode != Player.REPEAT_MODE_OFF
    Row(Modifier.fillMaxWidth().height(82.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        PlayerControlButton(
            Icons.Rounded.Shuffle,
            if (snapshot.shuffle) "Shuffle on" else "Shuffle off",
            colors,
            onShuffle,
            active = snapshot.shuffle,
        )
        PlayerControlButton(Icons.Rounded.SkipPrevious, "Previous track", colors, onPrevious, enabled = canSkip, iconSize = 36, size = 52)
        val playIcon = if (snapshot.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
        Box(
            Modifier.size(74.dp).shadow(16.dp, CircleShape, spotColor = Color.Black, ambientColor = Color.Black)
                .clip(CircleShape).background(Color.White)
                .clickable(role = Role.Button, onClickLabel = if (snapshot.playing) "Pause playback" else "Start playback", onClick = onToggle)
                .semantics {
                    contentDescription = if (snapshot.playing) "Pause" else "Play"
                    stateDescription = when {
                        snapshot.buffering -> "Preparing playback"
                        snapshot.playing -> "Playing"
                        else -> "Paused"
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (snapshot.buffering) CircularProgressIndicator(Modifier.size(31.dp), color = Color(0xFF171421), strokeWidth = 2.5.dp)
            else Icon(playIcon, contentDescription = null, modifier = Modifier.size(42.dp), tint = Color(0xFF171421))
        }
        PlayerControlButton(Icons.Rounded.SkipNext, "Next track", colors, onNext, enabled = canSkip, iconSize = 36, size = 52)
        PlayerControlButton(
            if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            when (snapshot.repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repeat one"
                Player.REPEAT_MODE_ALL -> "Repeat all"
                else -> "Repeat off"
            },
            colors,
            onRepeat,
            active = isRepeating,
        )
    }
}

internal fun seekTargetMs(fraction: Float, durationMs: Long): Long =
    if (durationMs <= 0L) 0L else (fraction.coerceIn(0f, 1f) * durationMs).toLong().coerceIn(0L, durationMs)

internal fun formatPlayerTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
}

@Composable
internal fun PlayerSeekBar(
    title: String,
    elapsedMs: Long,
    durationMs: Long,
    colors: PlayerChromeColors,
    hapticsEnabled: Boolean,
    onSeek: (Long) -> Unit,
    onScrub: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val known = durationMs > 0L
    var dragFraction by remember(title) { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableIntStateOf(0) }
    val fraction = dragFraction ?: if (known) (elapsedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shown = if (known) seekTargetMs(fraction, durationMs) else 0L
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val currentSeek by rememberUpdatedState(onSeek)
    val currentScrub by rememberUpdatedState(onScrub)
    val density = LocalDensity.current
    val bubbleWidth = with(density) { 64.dp.toPx() }
    val waveform = remember(title) {
        FloatArray(72) { index ->
            val broad = kotlin.math.abs(kotlin.math.sin(index * .31 + title.hashCode() * .0007)).toFloat()
            val detail = kotlin.math.abs(kotlin.math.sin(index * 1.17 + title.length)).toFloat()
            (.14f + broad * .48f + detail * .30f).coerceIn(.12f, .94f)
        }
    }
    LaunchedEffect(dragFraction?.let { shown / 1_000L }) {
        if (dragFraction != null && known) {
            @Suppress("DEPRECATION")
            view.announceForAccessibility("${formatPlayerTime(shown)} of ${formatPlayerTime(durationMs)}")
        }
    }
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().height(60.dp).onSizeChanged { widthPx = it.width }
                .pointerInput(title, known) {
                    if (!known) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val width = size.width.coerceAtLeast(1)
                        var latest = (down.position.x / width).coerceIn(0f, 1f)
                        dragFraction = latest
                        currentScrub(true)
                        if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) { change.consume(); break }
                            latest = (change.position.x / width).coerceIn(0f, 1f)
                            dragFraction = latest
                            change.consume()
                        }
                        dragFraction = null
                        currentScrub(false)
                        currentSeek(seekTargetMs(latest, durationMs))
                    }
                }
                .semantics {
                    contentDescription = "Seek within $title"
                    stateDescription = if (known) "${formatPlayerTime(shown)} of ${formatPlayerTime(durationMs)}" else "Duration unknown, seeking unavailable"
                    if (known) {
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        setProgress { target -> currentSeek(seekTargetMs(target, durationMs)); true }
                        customActions = listOf(
                            CustomAccessibilityAction("Forward 10 seconds") {
                                currentSeek(seekTargetAfter(shown, durationMs, 10_000L)); true
                            },
                            CustomAccessibilityAction("Back 10 seconds") {
                                currentSeek(seekTargetAfter(shown, durationMs, -10_000L)); true
                            },
                        )
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxSize().padding(top = Spacing.md, bottom = Spacing.xs)) {
                val y = size.height / 2f
                val x = size.width * fraction
                val step = size.width / waveform.size
                val barWidth = (step * .52f).coerceAtLeast(1.dp.toPx())
                waveform.forEachIndexed { index, level ->
                    val barX = (index + .5f) * step
                    val halfHeight = (2.dp.toPx() + level * size.height * .42f).coerceAtMost(size.height * .48f)
                    val active = !known || barX <= x
                    val color = if (active) colors.ink else colors.ink.copy(alpha = .42f)
                    drawLine(color, Offset(barX, y - halfHeight), Offset(barX, y + halfHeight), barWidth, StrokeCap.Round)
                }
                if (known) {
                    val radius = if (dragFraction == null) 4.dp.toPx() else 7.dp.toPx()
                    val thumbX = x.coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
                    drawCircle(Color.Black.copy(alpha = .38f), radius + 2.dp.toPx(), Offset(thumbX, y))
                    drawCircle(colors.ink, radius, Offset(thumbX, y))
                }
            }
            if (dragFraction != null && known) {
                val x = (fraction * (widthPx - bubbleWidth).coerceAtLeast(0f)).roundToInt()
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).offset { IntOffset(x, 0) }.widthIn(min = 64.dp),
                    color = colors.sheet,
                    contentColor = colors.sheetInk,
                    shape = RoundedCornerShape(Radius.palette),
                    shadowElevation = 5.dp,
                ) {
                    Text(formatPlayerTime(shown), Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.step3), style = TrosicType.playerTime, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (known) formatPlayerTime(shown) else "--:--", color = colors.secondary, style = TrosicType.playerTime, fontWeight = FontWeight.Medium)
            Text(if (known) "-${formatPlayerTime((durationMs - shown).coerceAtLeast(0L))}" else "Duration unknown", color = colors.secondary, style = TrosicType.playerTime, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun PlayerFavoriteButton(liked: Boolean, colors: PlayerChromeColors, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .90f else 1f, tween(90), label = "Favorite press")
    Box(
        Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .clickable(interactionSource = interaction, indication = ripple(color = colors.liked), role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = if (liked) "Remove from favourites" else "Add to favourites"
                stateDescription = if (liked) "In favourites" else "Not in favourites"
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null,
            modifier = Modifier.size(24.dp), tint = if (liked) colors.liked else colors.ink)
    }
}

@Composable
internal fun PlayerMoreButton(colors: PlayerChromeColors, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .90f else 1f, tween(90), label = "Player more press")
    Box(
        Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .clickable(interactionSource = interaction, indication = ripple(color = colors.ink), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Track and artwork options" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.MoreHoriz, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.ink)
    }
}

@Composable
internal fun PlayerEqualizer(playing: Boolean, animate: Boolean, color: Color, modifier: Modifier = Modifier) {
    val bases = listOf(.48f, .86f, .62f, .74f)
    if (!playing || !animate) {
        Canvas(modifier) {
            bases.forEachIndexed { index, level ->
                val x = size.width * (index + .5f) / bases.size
                val half = size.height * level * .42f
                drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), size.width * .12f, StrokeCap.Round)
            }
        }
    } else {
        val transition = rememberInfiniteTransition(label = "Player equalizer")
        val heights = bases.mapIndexed { index, value ->
            transition.animateFloat(
                initialValue = .20f,
                targetValue = .62f + value * .27f,
                animationSpec = infiniteRepeatable(tween(260 + index * 61, easing = LinearEasing), RepeatMode.Reverse),
                label = "Player level $index",
            )
        }
        Canvas(modifier) {
            heights.forEachIndexed { index, height ->
                val x = size.width * (index + .5f) / heights.size
                val half = size.height * height.value * .5f
                drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), size.width * .12f, StrokeCap.Round)
            }
        }
    }
}
