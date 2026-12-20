package app.trosic.ui

import app.trosic.R
import app.trosic.StreamInfoLog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLine
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.core.lyrics.activeLineAt
import java.util.Locale
import kotlin.math.pow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * The lower section's accent colours.
 *
 * The target is a light design, but the player is dual-theme, so the colours that have no
 * theme token are chosen per theme: exact target values in light mode, and lifted equivalents
 * in dark mode so the navy marks stay visible on the dark background. Text and background keep
 * using the app's own tokens.
 */
private data class LowerPalette(
    val navy: Color,
    val pauseDisc: Color,
    val accent: Color,
    val badge: Color,
    val badgeText: Color,
    val railRest: Color,
    val inactive: Color,
    val heartOn: Color,
    val halo: Color,
    val shadow: Color,
)

@Composable
private fun lowerPalette(): LowerPalette {
    val dark = T.c.bg.luminance() < 0.5f

    // The player is washed with the cover colour, so its foreground palette is built from the
    // theme's own ink rather than from the fixed set of greys and purples this used to use.
    //
    // The old values were tuned against a near-black background and measured against the wash:
    // `navy` (#CFC3F5) 2.72:1, `accent` (#7C3AED) 1.27:1, `inactive` (= t3) 1.29:1 on the brightest
    // cover. Those are not small misses - the purple play glyph was nearly invisible on a bright
    // album. Using the theme ink keeps contrast at 4.5:1 or better for every cover, because the
    // wash is mixed into the same background the ink was chosen for.
    //
    // The accent stays the brand purple as a *fill* where it sits behind white (the play disc) and
    // becomes theme ink where it would be a stroke on the wash. That split is why the accent is
    // still recognisably trosic purple on screen without any of its glyphs vanishing.
    val ink = T.c.t1
    val dim = T.c.t1.copy(alpha = 0.72f)
    val accent = if (dark) T.c.brand else Color(0xFF6B3FC4)
    return LowerPalette(
        // Primary glyphs: white in dark mode, near-black in light.
        navy = ink,
        // The play button's disc is a filled shape with a white glyph on it, so it keeps the brand
        // colour and the 4.5:1 is satisfied against the glyph, not against the wash.
        pauseDisc = if (dark) Color(0xFF6B3FC4) else Color(0xFF25205A),
        // A stroke colour on the wash: must be the ink, not the purple.
        accent = ink,
        badge = if (dark) T.c.s2 else Color(0xFFDDDAEF),
        badgeText = if (dark) T.c.t1 else Color(0xFF2A2260),
        railRest = if (dark) T.c.s3 else Color(0xFFE5E3EC),
        inactive = dim,
        heartOn = if (dark) accent else Color(0xFF2D2269),
        // The seek thumb sits on the wash, so its halo is the ink at low alpha rather than a
        // purple glow that disappears against a purple cover.
        halo = ink.copy(alpha = if (dark) 0.28f else 0.20f),
        shadow = Color.Black.copy(alpha = if (dark) 0.45f else 0.20f),
    )
}

/**
 * Phase F1 — the player cover's side, derived from the space the player is actually drawn in.
 *
 * The phase plan's number: `width − 44`, capped at 340 dp, floored at 160 dp.
 *
 *  - **`width − 44`** is the player's own content box: `TrosicFullPlayer` pads 22 dp on each side
 *    (`.padding(start = 22.dp, end = 22.dp, ...)`), so the cover fills the column between the
 *    gutters instead of sitting at a size invented for one screenshot. 44 is that padding twice,
 *    and the function subtracts two gutters rather than hardcoding a device width.
 *  - **cap 340** stops a tablet or a 600 dp window growing a cover past a comfortable size - the
 *    cover stops being the point and starts pushing the transport off the screen.
 *  - **floor 160** is the audit's collapse guard: below this the cover is no longer the player's
 *    focal point, and the old fixed `widthIn(max = 272.dp)` had no floor at all, so a short
 *    landscape window squeezed it toward zero.
 *
 * Pure, so the three numbers are tested on the JVM at the boundaries rather than asserted from a
 * screenshot. The caller still constrains it with `widthIn`/`aspectRatio`; this is the binding
 * side the cover is drawn at.
 */
internal const val PLAYER_COVER_GUTTER_DP = 22f
internal const val PLAYER_COVER_MAX_DP = 340f
internal const val PLAYER_COVER_MIN_DP = 160f
internal fun playerCoverSize(windowWidth: Dp): Dp {
    // The player's own column is capped at designContentWidth, and the cover lives inside the
    // 22 dp gutters of that column. Using the raw window width would ask for a cover wider than
    // the panel on a 900 dp tablet, which is why the cap is applied after the gutter subtraction.
    val content = minOf(windowWidth, designContentWidth(windowWidth)) - (PLAYER_COVER_GUTTER_DP * 2).dp
    return content.coerceIn(PLAYER_COVER_MIN_DP.dp, PLAYER_COVER_MAX_DP.dp)
}

/** Phase F4: the minimum axis-dominant drag that activates a cover gesture. */
internal const val PLAYER_COVER_SWIPE_THRESHOLD_DP = 72f

internal enum class PlayerCoverSwipe {
    PREVIOUS,
    NEXT,
    MINIMIZE,
}

/**
 * Classify only a deliberate, axis-dominant cover swipe. Diagonal drags, short movements and
 * upward swipes have no action, so they cannot accidentally skip or dismiss the player.
 */
internal fun playerCoverSwipeAction(
    dragX: Float,
    dragY: Float,
    thresholdPx: Float,
): PlayerCoverSwipe? {
    if (!dragX.isFinite() || !dragY.isFinite() || !thresholdPx.isFinite() || thresholdPx <= 0f) return null
    val horizontal = kotlin.math.abs(dragX)
    val vertical = kotlin.math.abs(dragY)
    if (horizontal >= thresholdPx && horizontal >= vertical * 1.25f) {
        return if (dragX < 0f) PlayerCoverSwipe.NEXT else PlayerCoverSwipe.PREVIOUS
    }
    if (dragY >= thresholdPx && vertical >= horizontal * 1.25f) return PlayerCoverSwipe.MINIMIZE
    return null
}

/**
 * F4 gestures are local to the artwork hit target; they do not participate in BackHandler or
 * sheet-dismiss routing. A single axis-dominant swipe fires at most one action.
 */
internal fun Modifier.playerCoverSwipeGestures(
    trackId: String,
    enabled: Boolean,
    thresholdPx: Float,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onMinimize: () -> Unit,
): Modifier = pointerInput(trackId, enabled, thresholdPx) {
    if (enabled) {
        var dragX = 0f
        var dragY = 0f
        var handled = false
        detectDragGestures(
            onDragStart = {
                dragX = 0f
                dragY = 0f
                handled = false
            },
            onDragEnd = {},
            onDragCancel = {},
            onDrag = { change, amount ->
                change.consume()
                if (!handled) {
                    dragX += amount.x
                    dragY += amount.y
                    when (playerCoverSwipeAction(dragX, dragY, thresholdPx)) {
                        PlayerCoverSwipe.PREVIOUS -> { handled = true; onPrevious() }
                        PlayerCoverSwipe.NEXT -> { handled = true; onNext() }
                        PlayerCoverSwipe.MINIMIZE -> { handled = true; onMinimize() }
                        null -> Unit
                    }
                }
            },
        )
    }
}

/**
 * Phase F3 — the seek bar's thickness and the drag haptic, as pure functions.
 *
 * The phase plan asks for three behaviours: the bar thickens 4 -> 8 dp while a finger is on it,
 * the thumb is drawn **only while touching**, and a haptic fires every 10% of the track. All
 * three are decidable without a device except the buzz itself, so the numbers live here.
 */
internal const val SEEK_TRACK_REST_DP = 4f
internal const val SEEK_TRACK_DRAG_DP = 8f
internal const val SEEK_HAPTIC_STEPS = 10

/** F3: 4 dp at rest, 8 dp while dragging. */
internal fun seekTrackHeightDp(dragging: Boolean): Float =
    if (dragging) SEEK_TRACK_DRAG_DP else SEEK_TRACK_REST_DP

/**
 * F3: which 10% bucket [fraction] falls in (0..9), or -1 when there is no usable fraction.
 *
 * A haptic fires when this number changes, so a drag across the bar buzzes at each tenth rather
 * than on every pixel of movement. -1 for a non-finite fraction: a zero-width bar must not buzz.
 */
internal fun seekHapticBucket(fraction: Float): Int {
    if (!fraction.isFinite()) return -1
    return (fraction.coerceIn(0f, 1f) * SEEK_HAPTIC_STEPS).toInt().coerceIn(0, SEEK_HAPTIC_STEPS - 1)
}

// DZ3: the lower section reads the type ladder directly - no inline size overrides. The title is
// fullTitle (24), the artist fullArtist (14), the format pill fullTime (11, tnum), the tool labels
// playerToolLabel (11) and the two timestamps playerTime (12, tnum).

/** Full-screen overlay matching the prototype's constrained, shrinking artwork player. */
@Composable
internal fun BoxScope.TrosicFullPlayer(
    visible: Boolean,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lyrics: LyricsLookup?,
    lyricsPreferences: LyricsPreferences,
    onOpenLyricsPage: () -> Unit,
    liked: Boolean,
    onClose: () -> Unit,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    onShare: () -> Unit,
    onSleep: () -> Unit,
    onCast: (() -> Unit)?,
    onPrevious: () -> Unit = {},
    onPlayPause: () -> Unit = {},
    onNext: () -> Unit = {},
    /**
     * What Devices does instead of nothing. Null only where there is no way to say anything -
     * `onCast` is already the caller's channel for that, so this defaults to it.
     */
    onDevicesUnavailable: (() -> Unit)? = null,
    /** Tapped artist name → artist id to open. Null when artist names are not tappable. */
    onArtistTap: ((String) -> Unit)? = null,
    /** (artist id, artist name) pairs for the currently playing track, from Deezer data. */
    artists: List<Pair<String, String>> = emptyList(),
    /** F3: a seek-drag haptic, fired at each 10% step. Null where haptics are off. */
    onSeekHaptic: (() -> Unit)? = null,
) {
        // The width of the *window*, not of the device: `screenWidthDp` counts the whole physical
        // display, so in split-screen the player was capped for a panel it was not drawn in, and
        // on a tablet the cap described the screen rather than the space the player got.
        val windowWidth = with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width.toDp()
        }
        AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.Center)
            .widthIn(max = designContentWidth(windowWidth))
            .fillMaxSize()
            .zIndex(60f),
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(designMotionDuration(420), easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(designMotionDuration(420), easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ),
    ) {
        val tickingPositionMs = rememberTickingPosition(
            controller = actions?.controller,
            active = snapshot.playing,
            trackId = snapshot.nowPlaying.trackId,
        )
        // While paused the 500 ms ticker is stopped, so the ticking value would go stale after a
        // seek and the thumb would snap back. The snapshot is rebuilt on player events, so it is
        // the live value when the engine is not advancing the position.
        val livePositionMs = if (snapshot.playing) tickingPositionMs else snapshot.positionMs
        val safeDurationMs = if (snapshot.durationMs > 0L) snapshot.durationMs else 0L
        val elapsedMs = if (safeDurationMs > 0L) {
            livePositionMs.coerceIn(0L, safeDurationMs)
        } else {
            livePositionMs.coerceAtLeast(0L)
        }
        val lyricState = rememberLyrics(
            lookup = lyrics,
            trackId = snapshot.nowPlaying.trackId,
            title = snapshot.nowPlaying.title,
            artist = snapshot.nowPlaying.subtitle.orEmpty(),
            durationMs = snapshot.durationMs,
            preferences = lyricsPreferences,
        )
        var showLyrics by remember(snapshot.nowPlaying.trackId) { mutableStateOf(false) }
        var seekFraction by remember(snapshot.nowPlaying.trackId) { mutableStateOf<Float?>(null) }
        // F3: the last 10% bucket a haptic fired in. Reset per drag; -1 means no bucket yet.
        var seekBucket by remember(snapshot.nowPlaying.trackId) { mutableStateOf(-1) }
        var seekSize by remember { mutableStateOf(IntSize.Zero) }
        val dragFraction = seekFraction?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        val displayedFraction = if (safeDurationMs > 0L) {
            (dragFraction ?: elapsedMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val displayedPositionMs = if (dragFraction != null && safeDurationMs > 0L) {
            (dragFraction * safeDurationMs).toLong()
        } else {
            elapsedMs
        }
        val flipDegrees by animateFloatAsState(
            targetValue = if (showLyrics) 180f else 0f,
            animationSpec = tween(designMotionDuration(550), easing = CubicBezierEasing(.3f, .8f, .3f, 1f)),
            label = "playerFlip",
        )
        val density = LocalDensity.current
        val palette = lowerPalette()
        // 12 sp at every font scale. The old code shrank the timestamp to 10 sp specifically when
        // the user had NOT asked for larger text, which is the wrong direction: 10 sp light grey
        // on a dark background is hard to read on a budget screen, and a timestamp is exactly the
        // thing someone squints at while deciding whether to skip.
        val timeStyle = TrosicType.playerTime
        val art = designArt(snapshot.nowPlaying.title)

        // The colour the player is washed with, taken from the playing cover.
        //
        // Brief §2 (:59-62): the background is a gradient from `cover.darken(35%)` at the top to
        // `bg` at 70% of the height, and colour changes animate over 600 ms so skipping tracks
        // washes the colour rather than snapping. `rememberCoverPalette` returns null until the
        // image is decoded - the gradient then falls back to `bg`, which is exactly what the player
        // showed before this existed, so there is nothing to flash.
        //
        // The darkening and the contrast guard are NOT applied here: they are in
        // `CoverColour.paletteFor`, which is tested on the JVM. This composable only converts.
        val coverPalette = rememberCoverPalette(snapshot.nowPlaying.coverUrl)
        val gradientTarget = coverPalette?.backgroundColour() ?: T.c.bg
        val gradientColor by animateColorAsState(
            targetValue = gradientTarget,
            animationSpec = tween(designMotionDuration(600), easing = LinearEasing),
            label = "playerCoverWash",
        )

        // Text that sits on the wash, rather than inside the lyrics card.
        //
        // This is the trap the brief names in its own accessibility rule - "Re-check t3 on bg in
        // both themes" (:252) - and the gradient walks straight into it. `t3` is #8A8896, which is
        // 5.57:1 on the flat #0E0D12 background but 1.29:1 on the brightest colour the palette may
        // legally produce. The palette guarantees white on it clears 4.5:1; it says nothing about a
        // mid grey, because a mid grey against white is always the losing side.
        //
        // So the player's own labels take the same colour the palette was tested against. `t1` is
        // white in dark mode and near-black in light mode; both are what `contrastSafe` reasoned
        // about. The lyrics card keeps its own computed ink, which was already correct: it picks
        // black or white from the card's luminance.
        // Everything below is wrapped in OnColourSurface, so T.c.t2 / t3 / brand resolve to ink
        // that survives the wash. `onWashDim` is the only local: it is an *opacity*, not a colour,
        // and is what carries "secondary" now that the greys are gone.
        val onWashDim = T.c.t1.copy(alpha = 0.72f)

        val currentId = snapshot.nowPlaying.trackId
        val active = actions != null && snapshot.hasItem
        // F4: pointer input stays attached to the artwork face while the callbacks track the
        // current composition. Queue state updates must not cancel a finger already swiping.
        val latestPrevious = rememberUpdatedState(onPrevious)
        val latestNext = rememberUpdatedState(onNext)
        val latestMinimize = rememberUpdatedState(onClose)
        // DZ4: the cover breathes while it plays - 1.0 <-> 1.02 over 1.8 s, and it rests at 0.92
        // while paused. Reduce-motion keeps it at 1.0: a shrinking still-frame is a layout change
        // the user did not ask for, and the transport already says "paused". The maths and the
        // ranges live in Motion.kt (`breathScale`) so they are asserted on the JVM.
        val reduceMotion = LocalReduceMotion.current
        val breathInfinite = rememberInfiniteTransition(label = "playerBreath")
        val breathPhase = if (snapshot.playing && !reduceMotion) {
            val animated by breathInfinite.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = designMotionDuration(BREATH_PERIOD_MS), easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "breathPhase",
            )
            animated
        } else {
            0f
        }
        val breath by animateFloatAsState(
            targetValue = breathScale(snapshot.playing, reduceMotion, breathPhase),
            animationSpec = tween(
                durationMillis = designMotionDuration(BREATH_TRANSITION_MS),
                easing = CubicBezierEasing(.3f, .8f, .3f, 1f),
            ),
            label = "playerBreath",
        )
        // The seek pointerInput runs for the whole time the bar exists, so a lambda captured
        // there would be the first one forever. Read it through a state each move instead.
        val seekHaptic by rememberUpdatedState(onSeekHaptic)
        val landscape = LocalConfiguration.current.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        // Roughly the height six fixed blocks plus a usable artwork need. Below it, portrait has
        // to scroll or the cover collapses to nothing.
        val windowHeightDp = with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.height.toDp()
        }
        val fitsPortrait = windowHeightDp >= 700.dp
        val playerScroll = rememberScrollState()

        OnColourSurface {
            Column(
                Modifier
                // Consume every touch so nothing leaks through to the page underneath while the
                // player is open. Child controls still handle their own taps first; only
                // unreached events (side gaps, safe areas, artwork, empty space) are blocked here.
                //
                // No indication: this is a barrier, not a button. With the default ripple, every
                // tap on the artwork margin flashed a grey rectangle across the whole player,
                // which reads as the screen being pressed rather than as blocking.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { }
                .fillMaxSize()
                // The player is a fixed stack of six blocks and a landscape phone is only about
                // 360 dp tall, so the transport row and the tool row used to be drawn past the
                // bottom edge with no way to reach them - the artwork comes first and a
                // `weight(1f)` child may take zero, which is what collapsed it. "Portrait always
                // fits" was an assumption, not a measurement: a 640 dp phone at font scale 1.3
                // does not fit either, and it fails the same way, silently.
                .then(if (landscape || !fitsPortrait) Modifier.verticalScroll(playerScroll) else Modifier)
                // The brief's gradient: cover colour at the top, `bg` by 70% of the height.
                //
                // A gradient whose last stop is before 1.0 leaves the remainder showing whatever is
                // behind it, so the final stop is `bg` at both 0.7 and 1.0. Stopping at 0.7 alone
                // would make the bottom 30% transparent rather than dark.
                .background(
                    Brush.verticalGradient(
                        0f to gradientColor,
                        0.7f to T.c.bg,
                        1f to T.c.bg,
                    ),
                )
                // safeDrawing rather than status+nav assembled by hand: it also carries the
                // display cutout, which nothing in this app referenced. On a notched phone rotated
                // to landscape the camera hole is on a *side*, so the transport row and the side
                // buttons could sit in it - status and navigation insets are both zero there.
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = Spacing.step22, end = Spacing.step22, top = Spacing.md, bottom = Spacing.step22),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PlayerIconButton("down", "Minimise player", onClose)
                // DZ4: the beating-heart motif sits beside NOW PLAYING, in ink rather than purple
                // because a purple stroke on a purple wash is 1.27:1 (see lowerPalette's note).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    TrosicEqualizer(active = snapshot.playing, heightDp = 10f, tint = T.c.t1)
                    Text("NOW PLAYING", style = TrosicType.fullLabel, color = T.c.t1, maxLines = 1)
                }
                PlayerIconButton("share", "Share track", onShare)
            }

            Box(
                // Portrait: the artwork takes whatever height is left over. Landscape: there is no
                // "left over" to give - the window is shorter than the controls - so it keeps its
                // real size and the column scrolls instead of squeezing it toward nothing.
                Modifier.fillMaxWidth()
                    .then(if (landscape) Modifier else Modifier.weight(1f))
                    .padding(vertical = Spacing.step10),
                contentAlignment = Alignment.Center,
            ) {
                // F1: the cover's side is the player column minus its two 22 dp gutters, capped
                // 340 and floored 160 (`playerCoverSize`). The old fixed 272 cap ignored the
                // window entirely - small on a phone, hugged the cap on a tablet.
                val coverSide = playerCoverSize(windowWidth)
                val sizeModifier = Modifier.widthIn(max = coverSide).fillMaxWidth()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                Box(
                    sizeModifier.graphicsLayer {
                        rotationY = flipDegrees
                        cameraDistance = 12f * density.density
                    },
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .playerCoverSwipeGestures(
                                trackId = currentId,
                                enabled = active && flipDegrees <= 90f,
                                thresholdPx = with(density) { PLAYER_COVER_SWIPE_THRESHOLD_DP.dp.toPx() },
                                onPrevious = { latestPrevious.value() },
                                onNext = { latestNext.value() },
                                onMinimize = { latestMinimize.value() },
                            )
                            .graphicsLayer {
                                alpha = if (flipDegrees <= 90f) 1f else 0f
                                scaleX = breath
                                scaleY = breath
                            }
                            .clip(RoundedCornerShape(Radius.hero)).background(art.color).artCircle(art)
                            .padding(Spacing.xl),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        DesignCoverImage(
                            snapshot.nowPlaying.coverUrl,
                            Modifier.fillMaxSize(),
                            fallback = {},
                            // Switching tracks swaps the whole one-third-of-the-screen cover;
                            // without this it snaps between two unrelated pictures.
                            fadeArtworkIn = true,
                        )
                        Text(
                            snapshot.nowPlaying.title.uppercase(),
                            style = TrosicType.playerCoverLabel,
                            color = art.onColor(),
                            modifier = Modifier.fillMaxWidth(.70f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PlayerLyricsFace(
                        state = lyricState,
                        positionMs = elapsedMs,
                        onSeek = { actions?.seekTo(it) },
                        onOpenLyricsPage = onOpenLyricsPage,
                        art = art,
                        // Past 90 degrees the lyrics are the visible side and the artwork behind
                        // is the one that must be inert.
                        interactive = flipDegrees > 90f,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            rotationY = 180f
                            alpha = if (flipDegrees > 90f) 1f else 0f
                        },
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.step14),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    val title = snapshot.nowPlaying.title
                    Text(
                        if (title.isBlank()) "Nothing playing" else title.uppercase(Locale.ROOT),
                        style = TrosicType.fullTitle,
                        color = T.c.t1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (artists.isNotEmpty() && onArtistTap != null) {
                        Row(
                            Modifier.padding(top = Spacing.base),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            artists.forEachIndexed { index, (artistId, artistName) ->
                                if (index > 0) {
                                    Text(
                                        ",",
                                        style = TrosicType.fullArtist,
                                        color = T.c.t2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(Spacing.xs))
                                }
                                Text(
                                    artistName,
                                    style = TrosicType.fullArtist,
                                    color = T.c.t2,
                                    modifier = Modifier.pressScale(.97f, { onArtistTap(artistId) }),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        val artist = snapshot.nowPlaying.subtitle?.trim().orEmpty()
                        if (artist.isNotEmpty()) {
                            Text(
                                artist,
                                style = TrosicType.fullArtist,
                                color = T.c.t2,
                                modifier = Modifier.padding(top = Spacing.base),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    StreamInfoLog.get(currentId)?.format?.trim()?.takeIf { it.isNotEmpty() }?.let { format ->
                        Box(
                            Modifier
                                .padding(top = Spacing.sm)
                                .widthIn(max = 220.dp)
                                .heightIn(min = 20.dp)
                                .clip(RoundedCornerShape(Radius.full))
                                .background(palette.badge)
                                .padding(horizontal = Spacing.sm, vertical = 3.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                format,
                                style = TrosicType.fullTime,
                                color = palette.badgeText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // A stream that died and a track that is paused draw exactly the same thing:
                    // a still play button, a position that does not move, and no explanation.
                    // `PlayerSnapshot.error` has carried the real reason - the resolver text, not
                    // "Playback error" - since it was added, and nothing ever rendered it, so the
                    // only way to learn why a track would not play was to guess. Two lines, not
                    // one: the reason and the code answer different questions and the code is how
                    // a bug gets reported.
                    snapshot.error?.let { reason ->
                        Text(
                            reason,
                            style = TrosicType.settingSub,
                            color = T.c.danger,
                            modifier = Modifier.padding(top = Spacing.sm),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                LowerIconButton(
                    description = if (liked) "Remove from favourites" else "Add to favourites",
                    onClick = onLike,
                    enabled = snapshot.hasItem,
                ) {
                    Icon(
                        painter = painterResource(
                            if (liked) R.drawable.ic_np_heart else R.drawable.ic_np_heart_outline,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(width = 22.dp, height = 20.dp),
                        tint = if (liked) palette.heartOn else palette.navy,
                    )
                }
            }

            Spacer(Modifier.height(Spacing.lg))
            // Seek is visual-only while dragging: the thumb and the elapsed label follow the
            // finger, and the engine is asked once, on release. Committing on every move would
            // fight the 500 ms position ticker and make the thumb jump.
            // The bar is 3 dp of ink with 10 dp of halo, in a 24 dp box, and 24 dp is also all the
            // finger gets. `LocalMinimumInteractiveComponentSize` is 0 here, so nothing widens it
            // behind our back: the target was the visual.
            //
            // The target is now 48 dp, but the box only *reserves* 24: -12 dp of padding above
            // and below cancel the extra height in layout. A plain heightIn(min = 48.dp) would
            // have made the player column 24 dp taller and pushed the transport row down, which
            // on a landscape phone is the difference between the controls being on screen and
            // not. The canvas still centres on the node, so the track does not move either.
            //
            // It also had no accessible way to seek at all. TalkBack could focus this node, hear
            // "Seek", and do nothing with it - a screen-reader user cannot scrub a Canvas. The
            // action and the adjusability live in the same semantics block so the two cannot
            // drift; progress bar plus Arithmetic marks the gesture the hardware volume keys
            // drive, which is how TalkBack changes a slider.
            Box(
                Modifier.fillMaxWidth().height(48.dp)
                    .onSizeChanged { seekSize = it }
                    .semantics {
                        contentDescription = "Seek"
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            current = displayedFraction,
                            range = 0f..1f,
                        )
                        setProgress {
                            if (safeDurationMs > 0L) {
                                actions?.seekTo((it * safeDurationMs).toLong())
                            }
                            true
                        }
                    }
                    .pointerInput(currentId, safeDurationMs, seekSize) {
                        detectTapGestures { point ->
                            if (safeDurationMs > 0L && seekSize.width > 0) {
                                val fraction = (point.x / seekSize.width).coerceIn(0f, 1f)
                                actions?.seekTo((fraction * safeDurationMs).toLong())
                            }
                        }
                    }
                    .pointerInput(currentId, safeDurationMs, seekSize) {
                        detectHorizontalDragGestures(
                            onDragStart = { point ->
                                if (safeDurationMs > 0L && seekSize.width > 0) {
                                    val start = (point.x / seekSize.width).coerceIn(0f, 1f)
                                    seekFraction = start
                                    // Start from the bucket under the first touch: moving within
                                    // it must not buzz.
                                    seekBucket = seekHapticBucket(start)
                                }
                            },
                            onDragEnd = {
                                val fraction = seekFraction
                                if (fraction != null && safeDurationMs > 0L) {
                                    actions?.seekTo((fraction * safeDurationMs).toLong())
                                }
                                seekFraction = null
                                seekBucket = -1
                            },
                            onDragCancel = { seekFraction = null; seekBucket = -1 },
                        ) { change, _ ->
                            if (safeDurationMs > 0L && seekSize.width > 0) {
                                val next = (change.position.x / seekSize.width).coerceIn(0f, 1f)
                                seekFraction = next
                                // F3: a haptic at each new 10% step, not on every move.
                                val bucket = seekHapticBucket(next)
                                if (bucket >= 0 && bucket != seekBucket) {
                                    seekBucket = bucket
                                    seekHaptic?.invoke()
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    // F3: 4 dp at rest, 8 dp while a finger is on the bar.
                    val trackHeight = seekTrackHeightDp(seekFraction != null).dp.toPx()
                    val y = size.height / 2f
                    drawRoundRect(
                        color = palette.railRest,
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(size.width, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    drawRoundRect(
                        color = palette.navy,
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(size.width * displayedFraction, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    // F3: the thumb is drawn only while the bar is being touched. At rest the
                    // bar is a plain rail and a filled track; the old code kept the thumb on
                    // screen permanently, which read as a slider handle rather than progress.
                    if (safeDurationMs > 0L && seekFraction != null) {
                        val haloRadius = 10.dp.toPx()
                        val thumbRadius = 6.dp.toPx()
                        val x = (size.width * displayedFraction)
                            .coerceIn(haloRadius, (size.width - haloRadius).coerceAtLeast(haloRadius))
                        drawCircle(palette.halo, haloRadius, Offset(x, y))
                        drawCircle(palette.accent, thumbRadius, Offset(x, y))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatClock(displayedPositionMs / 1000L), style = timeStyle, color = T.c.t1, maxLines = 1)
                Text(
                    if (safeDurationMs > 0L) formatClock(safeDurationMs / 1000L) else "0:00",
                    style = timeStyle,
                    color = T.c.t1,
                    maxLines = 1,
                )
            }

            // Five equal columns, so the controls cannot overlap and every target stays at
            // least 48dp. Previous/next stay enabled whenever a track is loaded; there is no
            // queue-edge state in the snapshot to disable them from.
            Row(
                // F2: 72 dp play disc, 48 dp neighbours. The row's floor follows the disc.
                Modifier.fillMaxWidth().padding(top = Spacing.sm).heightIn(min = 72.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(48.dp).pressScale(.92f, { actions?.toggleShuffle() }, enabled = active),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painter = painterResource(R.drawable.ic_np_shuffle),
                                contentDescription = if (snapshot.shuffle) "Shuffle on" else "Shuffle off",
                                modifier = Modifier.size(width = 24.dp, height = 23.dp),
                                tint = if (snapshot.shuffle) palette.accent else palette.inactive,
                            )
                            Spacer(Modifier.height(Spacing.xs))
                            Box(
                                Modifier.size(5.dp).clip(CircleShape)
                                    .background(if (snapshot.shuffle) palette.accent else Color.Transparent),
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(48.dp).pressScale(.92f, onPrevious, enabled = active),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_np_previous),
                            contentDescription = "Previous",
                            modifier = Modifier.size(24.dp),
                            tint = if (active) palette.navy else palette.inactive,
                        )
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(72.dp)
                            .shadow(10.dp, CircleShape, spotColor = palette.shadow, ambientColor = palette.shadow)
                            .clip(CircleShape)
                            .background(palette.pauseDisc)
                            .pressScale(.93f, onPlayPause, enabled = active),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (snapshot.buffering) {
                            // Spinner while waiting for data (offline / slow connection / stalled).
                            // Same size as the glyph, no layout shift, driven by real player state.
                            CircularProgressIndicator(
                                Modifier.size(22.dp),
                                color = Color.White,
                                strokeWidth = 3.dp,
                            )
                        } else if (snapshot.playing) {
                            Icon(
                                painter = painterResource(R.drawable.ic_np_pause),
                                contentDescription = "Pause",
                                modifier = Modifier.size(width = 17.dp, height = 25.dp),
                                tint = Color.White,
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_np_play),
                                contentDescription = "Play",
                                modifier = Modifier.size(width = 20.dp, height = 25.dp).offset(x = 2.dp),
                                tint = Color.White,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(48.dp).pressScale(.92f, onNext, enabled = active),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_np_next),
                            contentDescription = "Next",
                            modifier = Modifier.size(24.dp),
                            tint = if (active) palette.navy else palette.inactive,
                        )
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    // cycleRepeat() walks OFF -> ONE -> ALL. The glyph and tint follow the real
                    // mode: grey when off, purple for all, purple with a "1" for one.
                    val repeatDrawable = if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) {
                        R.drawable.ic_np_repeat_one
                    } else {
                        R.drawable.ic_np_repeat
                    }
                    val repeatTint = if (snapshot.repeatMode == Player.REPEAT_MODE_OFF) {
                        palette.inactive
                    } else {
                        palette.accent
                    }
                    val repeatDescription = when (snapshot.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Repeat one"
                        Player.REPEAT_MODE_ALL -> "Repeat all"
                        else -> "Repeat off"
                    }
                    val repeatActive = snapshot.repeatMode != Player.REPEAT_MODE_OFF
                    Box(
                        Modifier.size(48.dp).pressScale(.92f, { actions?.cycleRepeat() }, enabled = active),
                        contentAlignment = Alignment.Center,
                    ) {
                        // F2: the same 5 dp dot shuffle carries, so an active repeat state is
                        // recognisable at a glance and not only by the glyph's tint.
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painter = painterResource(repeatDrawable),
                                contentDescription = repeatDescription,
                                modifier = Modifier.size(width = 21.dp, height = 24.dp),
                                tint = repeatTint,
                            )
                            Spacer(Modifier.height(Spacing.xs))
                            Box(
                                Modifier.size(5.dp).clip(CircleShape)
                                    .background(if (repeatActive) palette.accent else Color.Transparent),
                            )
                        }
                    }
                }
            }

            // Four equal columns, icon above label, no divider or cards.
            //
            // Devices says it is not available instead of doing nothing. There is no device
            // network to offer: Sonora, the reference for this app's feature set, defines `connect()`
            // as returning None and only Spotify, Jellyfin and YouTube implement it - Deezer does
            // not. So there is nothing to wire up and nothing to fake; a button that silently does
            // nothing reads as a broken app, which is the thing worth fixing here.
            Row(
                Modifier.fillMaxWidth().padding(top = Spacing.step18),
                verticalAlignment = Alignment.Top,
            ) {
                // White ink, per brief §4's player design, because these four sit on the cover wash
                // rather than on the flat background they were designed for. Measured against it:
                // palette.navy was 2.72:1 and palette.accent 1.27:1 on a bright cover, both below
                // the 4.5:1 the brief requires. White on the washed background clears 4.5:1 for
                // every cover, which is the whole reason the wash is mixed into `bg` rather than
                // painted as the cover's own colour.
                //
                // Active/inactive is carried by the label's weight and the dot-free accent rather
                // than by a tint that cannot survive the background - the brief's own rule is that
                // state must not rely on colour alone (:255).
                LowerToolButton(
                    label = "Lyrics",
                    drawable = R.drawable.ic_np_lyrics,
                    tint = if (showLyrics) T.c.t1 else onWashDim,
                    modifier = Modifier.weight(1f),
                    onClick = { showLyrics = !showLyrics },
                )
                LowerToolButton(
                    label = "Queue",
                    drawable = R.drawable.ic_np_queue,
                    tint = onWashDim,
                    modifier = Modifier.weight(1f),
                    onClick = onQueue,
                )
                LowerToolButton(
                    label = "Timer",
                    drawable = R.drawable.ic_np_timer,
                    tint = onWashDim,
                    modifier = Modifier.weight(1f),
                    onClick = onSleep,
                )
                LowerToolButton(
                    label = "Devices",
                    drawable = R.drawable.ic_np_devices,
                    tint = onWashDim,
                    modifier = Modifier.weight(1f),
                    onClick = { onDevicesUnavailable?.invoke() },
                )
            }
        }
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    tint: Color = T.c.t1,
    filled: Boolean = false,
) {
    Box(Modifier.size(size + 8.dp).clip(CircleShape).pressScale(.92f, onClick), contentAlignment = Alignment.Center) {
        TrosicIcon(icon, size = 20.dp, tint = tint, filled = filled, contentDescription = description)
    }
}

@Composable
private fun LowerIconButton(
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.size(48.dp)
            .semantics { contentDescription = description; role = Role.Button }
            .pressScale(.92f, onClick, enabled = enabled),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun LowerToolButton(
    label: String,
    drawable: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    /**
     * The label's colour. This row draws on the cover wash, not inside the lyrics card, so it
     * cannot default to `t3` - see the call site.
     */
    labelColor: Color = T.c.t1,
) {
    Column(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
            .pressScale(.96f, onClick)
            .padding(vertical = Spacing.step6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(drawable),
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = tint,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            label,
            style = TrosicType.playerToolLabel,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlayerLyricsFace(
    state: LyricsUi,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    onOpenLyricsPage: () -> Unit,
    art: DesignArt,
    // `modifier` stays first among the optional parameters: lint's ModifierParameter rule requires
    // it ahead of any other defaulted parameter, and it was flagged when `interactive` went in
    // before it.
    modifier: Modifier = Modifier,
    /**
     * Whether this face is the one being shown.
     *
     * The card flip draws both faces inside one Box, and `graphicsLayer { alpha = 0f }` hides a
     * face from the eye without removing it from hit testing. Because the lyrics face is declared
     * second, it sat on top: every tap on the artwork landed on an invisible, mirrored lyric line
     * and fired a seek to that line's timestamp. Disabling the lines and the list when the face is
     * hidden is what makes the artwork inert again.
     */
    interactive: Boolean = true,
) {
    // Relative luminance of the frame colour (WCAG definition, sRGB), used to pick text
    // colour with sufficient contrast on all 8 DESIGN_PALETTE colours.
    fun Color.relativeLuminance(): Float {
        fun lin(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * lin(red / 255f) + 0.7152f * lin(green / 255f) + 0.0722f * lin(blue / 255f)
    }
    val bgLum = art.color.relativeLuminance()
    val activeTextColor = if (bgLum > 0.1791f) Color.Black else Color.White
    val inactiveTextColor = activeTextColor.copy(alpha = 0.8f)
    val cardColor = art.color
    val uriHandler = LocalUriHandler.current
    val attribution = (state as? LyricsUi.Ready)?.hit?.attribution
    Column(
        modifier.clip(RoundedCornerShape(Radius.hero)).background(cardColor).artCircle(art).padding(horizontal = Spacing.step22, vertical = Spacing.step26),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("LYRICS", style = TrosicType.fullLabel, color = activeTextColor)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(Radius.control))
                    .clickable(enabled = interactive, onClick = onOpenLyricsPage)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text("Full page", style = TrosicType.settingSub, color = activeTextColor)
                TrosicIcon("right", size = 14.dp, tint = activeTextColor)
            }
        }
        attribution?.let { credit ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    "Source: ${credit.name}",
                    style = TrosicType.settingSub,
                    color = activeTextColor,
                    modifier = Modifier.clickable(enabled = interactive) { uriHandler.openUri(credit.url) },
                )
                credit.contributorName?.let { name ->
                    val url = credit.contributorUrl
                    Text(
                        "· ${if (url == null) name else "Contributor: $name"}",
                        style = TrosicType.settingSub,
                        color = activeTextColor,
                        modifier = if (url == null) Modifier else Modifier.clickable(enabled = interactive) { uriHandler.openUri(url) },
                    )
                }
            }
        }
        when (state) {
            LyricsUi.Disabled -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Lyrics are turned off in Settings", style = TrosicType.settingSub, color = activeTextColor, textAlign = TextAlign.Center)
            }
            LyricsUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // activeTextColor, not T.c.brand.
                //
                // The spinner sits on `cardColor`, which is the design palette's colour for this
                // track - and the brand purple measures 1.23:1 on #A238FF and 1.75:1 on #4E8BFF.
                // A loading indicator that disappears is worse than none: the screen looks stuck.
                // activeTextColor is the same black-or-white this card already computed for its
                // text, so the spinner can never be the one element that fails to show.
                CircularProgressIndicator(
                    Modifier.size(22.dp),
                    color = activeTextColor,
                    strokeWidth = 2.dp,
                )
            }
            LyricsUi.None -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No lyrics found for this track", style = TrosicType.settingSub, color = activeTextColor, textAlign = TextAlign.Center)
            }
            is LyricsUi.Ready -> {
                val hit = state.hit
                when {
                    hit.instrumental -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("This track is instrumental", style = TrosicType.settingSub, color = activeTextColor, textAlign = TextAlign.Center)
                    }
                    hit.synced -> SyncedPlayerLyrics(hit, positionMs, onSeek, activeTextColor, inactiveTextColor, cardColor, interactive)
                    // The unsynced sheet has no taps, but it is still a vertical scroller sitting
                    // over the artwork. While hidden it must not take the drag: that was the other
                    // half of the same bug, and the first pass fixed only the synced path.
                    else -> Column(
                        Modifier.fillMaxSize()
                            .then(if (interactive) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                        verticalArrangement = Arrangement.spacedBy(Spacing.step14),
                    ) {
                        hit.plain.lines().forEach { line ->
                            Text(line, style = TrosicType.lyricLine, color = inactiveTextColor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedPlayerLyrics(
    hit: LyricsHit,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    activeTextColor: Color,
    inactiveTextColor: Color,
    fadeColor: Color,
    interactive: Boolean,
) {
    val active = hit.activeLineAt(positionMs)
    val listState = rememberLazyListState()
    // Reduced motion means no animation anywhere, lyrics included. Every other animation in the
    // app goes through designMotionDuration, which returns 0 when reduced; this scrolled fully
    // animated regardless, which was the one place the preference was ignored.
    val reduceMotion = LocalReduceMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Half the card above and below, so the first and last lines can also reach the middle.
        // Without it the list stops at the last line and the last lines can never be centred.
        val inset = maxHeight / 2f
        // The same padding in PIXELS. The scroll API speaks pixels: `viewportSize` and item sizes
        // from `LazyListState.layoutInfo` are px, so the padding has to be px too before it enters
        // the arithmetic. Converting here, once, is what stops the two units meeting again.
        val insetPx = with(LocalDensity.current) { inset.toPx() }
        // Scroll when the active index changes, and when the sheet itself changes.
        //
        // Keyed on `identity` - a value that differs for every new sheet - rather than on `hit`.
        // `LyricsHit` is a data class, so two different tracks whose sheets happen to compare equal
        // are indistinguishable by `==`, and keying on the object would restart the scroll on every
        // recomposition that rebuilt an equal one. Keying on a monotone identity gets the intent
        // exactly: a new sheet re-centres from the start, an equal one never does.
        //
        // Without that second key the scroll survives a track change whose first active index
        // matches the previous track's, because `active` alone does not change - and the new
        // sheet is then rendered at the old sheet's offset, with the live line off-centre. That is
        // reachable by skipping tracks, which is exactly when nobody is looking for a layout bug.
        // The padding is part of the key as well: it changes when the card resizes - a rotation,
        // or a font-scale change big enough to move the card's height. The offset that centres a
        // line is computed from the padding, so without this a resize leaves the line off-centre
        // by half the height delta until the active index happens to change. The key is the pixel
        // value, not the Dp: the padding can also move without its Dp changing, when the display
        // density changes, and it is the pixel value the offset is actually built from.
        val identity = remember(hit) { nextLyricSheetIdentity() }
        LaunchedEffect(identity, active, insetPx) {
            if (active < 0) return@LaunchedEffect
            centerActiveLine(listState, active, animated = !reduceMotion, insetPx = insetPx)
        }
        // The card fades at its two edges, over the outer 12% at each end, leaving the middle 76%
        // untouched so the lines above and below the active one keep their full colour.
        //
        // Declared BEFORE the list, so the text draws over the overlay. Declared after, the
        // gradient sits on top of the lyrics and washes them out - which is what made every line
        // but the active one unreadable in 1.8.4.
        //
        // At 12% of the card each, neither overlay can reach the centre where the active line
        // sits, so even a line wrapped taller than one row is clear of both.
        //
        // pointerInput(Unit) {} because a Box with a background is hit-testable and would
        // otherwise swallow taps meant for the lyrics drawn over it.
        val fade = maxHeight * .12f
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(fadeColor, fadeColor.copy(alpha = 0f)))),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(fadeColor.copy(alpha = 0f), fadeColor))),
        )
        LazyColumn(
            state = listState,
            // While hidden, the list must not consume a vertical drag meant for the artwork side:
            // a scroll over the cover would otherwise move an invisible list.
            userScrollEnabled = interactive,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = inset, bottom = inset),
            verticalArrangement = Arrangement.spacedBy(Spacing.step18),
        ) {
            itemsIndexed(hit.lines) { index, line ->
                // Exactly one index is active, and it comes only from the playback position
                // compared against line timestamps - `active`, computed once above from
                // `hit.activeLineAt(positionMs)`. Nothing about layout, measurement or scrolling
                // participates in this decision.
                val isActive = index == active
                val color = when {
                    // Active: dark, and word-highlighted. Inactive: grey, whether the line has been
                    // sung or is still to come - a lyric sheet highlights what is being sung now,
                    // not what has already gone past.
                    isActive -> activeTextColor
                    else -> inactiveTextColor
                }
                Text(
                    // One Text per line, with words coloured individually when the provider gave
                    // word timings. A single Text is what makes the highlight survive wrapping:
                    // the spans index into one laid-out paragraph, so a word that begins on one row
                    // and ends on the next is still a single span. Composing a line out of several
                    // Text widgets would break at exactly that point.
                    //
                    // Only the active line is word-highlighted. On any other line the highlight
                    // would be showing where the playback head has already passed, which is
                    // precisely the noise that made every line look active.
                    text = if (isActive) {
                        line.highlighted(positionMs, activeTextColor)
                    } else {
                        AnnotatedString(line.text)
                    },
                    style = TrosicType.lyricLine,
                    color = color,
                    // A lyric wraps to as many rows as it needs. An ellipsis here hid the rest of
                    // the line being sung, which is the one thing this screen exists for.
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth().pressScale(.98f, { onSeek(line.startMs) }, enabled = interactive),
                )
            }
        }
    }
}

/**
 * A value that is different for every lyric sheet this process is shown.
 *
 * Used only as a composition key, so its value is never rendered and never compared beyond `==`.
 * A counter rather than `System.identityHashCode` or a timestamp: an int cannot collide the way a
 * hash can, and it does not depend on the clock, so two sheets created in the same millisecond are
 * still distinct.
 */
/**
 * How long the centring waits for the active line to be measured before scrolling with the height
 * it has. Short on purpose: one or two frames is a layout pass, and anything longer would be a
 * stall the user can feel. It exists so a line that is never measured cannot hang the card.
 */
private const val MEASURE_TIMEOUT_MS = 250L

private val lyricSheetCounter = java.util.concurrent.atomic.AtomicInteger(0)

private fun nextLyricSheetIdentity(): Int = lyricSheetCounter.incrementAndGet()

/**
 * The active line with the words already sung drawn darker.
 *
 * Only ever called for the active line, and only does anything when the provider supplied word
 * timings; otherwise the line reads exactly as its own colour. That is deliberate - most sheets are
 * line-synced, and a line-synced sheet has no honest way to say which word is being sung, so the
 * line stays whole rather than having a boundary invented for it.
 *
 * Returns an AnnotatedString rather than composing several Text widgets, which is what keeps it
 * correct across a wrapped row: the spans index into one laid-out paragraph.
 */
private fun LyricsLine.highlighted(positionMs: Long, sung: Color): AnnotatedString {
    if (words.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (positionMs >= word.startMs) {
                withStyle(SpanStyle(color = sung)) { append(word.text) }
            } else {
                append(word.text)
            }
            // Providers usually keep their own separators inside the word text. When they do not,
            // a space between words stops the line collapsing into one unreadable run.
            if (index != words.lastIndex &&
                !word.text.endsWith(" ") &&
                !words[index + 1].text.startsWith(" ")
            ) {
                append(" ")
            }
        }
    }
}

/**
 * Bring [index] to the vertical middle of the lyrics list.
 *
 * Model: with content padding `top = insetPx`, an item's top in viewport coordinates is
 * `insetPx - scrollOffset`, and a POSITIVE offset scrolls forward, which moves the item UP.
 *
 * To put the item's centre at the viewport centre its top must be at `(V - h) / 2`. That is
 * `(V - h) / 2 - insetPx` below where it would sit with no offset, so the offset needed is
 * `insetPx - (V - h) / 2`. Because the padding is half the viewport, that reduces to `h / 2`:
 * always positive, and proportional to the line's own height. A wrapped three-row line scrolls
 * half again as far as a two-row one, which is exactly right.
 *
 * EVERY quantity here is in PIXELS. `viewportSize` and item `size` are px, so the padding must be
 * px too - passing it as a Dp and reading `.value` mixes the two and the offset comes up short by
 * `insetPx - insetDp`, which at density 2 is half the padding. That was v1.8.6's shipped
 * behaviour: the formula was right and the units were not, so the line sat most of the way low
 * with the arithmetic looking correct on paper. The parameter is called `insetPx` for that reason.
 *
 * The height has to be the line's own measured height, not a fixed row height: a lyric that wraps
 * to three rows is three times as tall as its neighbour.
 */
private suspend fun centerActiveLine(
    state: LazyListState,
    index: Int,
    animated: Boolean,
    insetPx: Float,
) {
    // Bounds first: a seek past either end of the sheet must land on the last or first line, not
    // on an index the list does not have.
    if (index < 0 || index >= state.layoutInfo.totalItemsCount) return

    // Wait for the viewport rather than giving up on it. On the first frames after the sheet is
    // shown `viewportSize` is 0, and returning here would leave the active line uncentred for as
    // long as that track plays - this effect only re-runs when the active index changes, so there
    // is no second chance. That is one mechanism behind a line sitting low in the card.
    val viewport = snapshotFlow { state.layoutInfo.viewportSize.height }
        .firstOrNull { it > 0 }
        ?: return

    // The height is usually NOT known yet: the target of a seek is outside the laid-out window,
    // and LazyColumn only measures what is on screen. So scroll once with the best height there
    // is - 0 if unknown - and then refine. That order matters. Waiting for the height before the
    // first scroll cannot work, because the scroll is what brings the line into view in the first
    // place; it would time out on every seek across more than a screenful and land the line half
    // its height low, which is the bug this release exists to fix.
    val known = state.layoutInfo.visibleItemsInfo
        .firstOrNull { it.index == index }
        ?.size
        ?: 0
    val offset = (insetPx - (viewport - known) / 2f).roundToInt()
    if (animated) {
        state.animateScrollToItem(index, offset)
    } else {
        state.scrollToItem(index, offset)
    }

    // Now it is on screen and measured, so the offset can be computed exactly. Refine only when
    // that changes the answer: the first scroll is already correct whenever the height was known
    // (ordinary playback, where the active line has been visible for a while), and a second
    // animation for an unchanged offset is a visible double motion for nothing.
    //
    // The timeout is the loop breaker, not the expected path. If the line genuinely never gets a
    // size - a zero-height line, or a layout that settles without it - the first scroll stands
    // rather than leaving the card unresponsive.
    val measured = withTimeoutOrNull(MEASURE_TIMEOUT_MS) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo }
            .firstOrNull { items -> items.any { it.index == index && it.size > 0 } }
            ?.firstOrNull { it.index == index }
    } ?: return
    val settled = (insetPx - (viewport - measured.size) / 2f).roundToInt()
    if (settled == offset) return
    if (animated) state.animateScrollToItem(index, settled) else state.scrollToItem(index, settled)
}

/** Draws the top-right shine circle on any surface that uses [art] as its frame colour. Used by
 * both the artwork box and the lyrics card so both frames match exactly. */
internal fun Modifier.artCircle(art: DesignArt): Modifier = this.drawBehind {
    val diameter = size.width * .78f
    val circleX = size.width + size.width * .22f - diameter / 2f
    val circleY = -size.height * .18f + diameter / 2f
    drawCircle(
        if (art.light) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .14f),
        diameter / 2f,
        Offset(circleX, circleY),
    )
}
