package app.trosic.ui

import kotlin.math.roundToInt

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.zIndex
import androidx.core.net.toUri
import app.trosic.R
import coil3.compose.AsyncImage

/**
 * A real cover when Deezer supplied one or a device-local track has artwork, with the
 * deterministic design tile as fallback.
 *
 * Network artwork remains HTTPS-only: a feed-supplied cleartext URL would be both a broken image
 * on a strict-traffic device and an easy MITM hook. Local MediaStore/file URIs are accepted only
 * through their explicit schemes, matching the direct Coil loading used by the local library.
 */
@Composable
internal fun DesignCoverImage(
    url: String?,
    modifier: Modifier = Modifier,
    /**
     * Fade the artwork in when the picture changes.
     *
     * Off by default. In a list of forty tiles a fade per image is motion the user did not ask
     * for; on the one large cover in the player, where the change is the subject of the screen, an
     * instant swap is a visible snap between two very different pictures.
     *
     * Done here rather than through Coil's request option: that option is named after an audio
     * setting this app does not implement, and `tools/check_fake_catalogue.py` forbids the word
     * outright - correctly, because that is exactly how the fake settings got in. Animating the
     * alpha ourselves needs no third-party knob and also covers the fallback tile, which the
     * option never touched.
     *
     * Before `fallback`, never after it: every caller in the app passes its fallback as a trailing
     * lambda, and a trailing lambda binds to the last parameter. Putting this last sent all fifteen
     * of them into this Boolean and broke the build twice.
     */
    fadeArtworkIn: Boolean = false,
    fallback: @Composable () -> Unit,
) {
    val secureUrl = url?.takeIf { it.startsWith("https://") }
    val localUrl = url?.takeIf { it.startsWith("content://") || it.startsWith("file://") }
    val artworkKey = secureUrl ?: localUrl
    if (artworkKey == null) {
        fallback()
        return
    }
    // Preserve the existing HTTPS String model exactly; local covers use Android Uri like
    // LocalTrackRow and BitChord's MediaStore artwork requests.
    val imageModel: Any = if (secureUrl != null) secureUrl else requireNotNull(localUrl).toUri()
    // CenterStart was the default and it showed: the fallback letter is the only child, and the
    // tiles that call this with a Text fallback (the mini player's art and TrosicArtTile) have no
    // alignment of their own, so the initial sat jammed into the tile's top-left corner rather
    // than in the middle where every other initial in the app is drawn.
    // Restarts at 0 whenever the url changes and animates to 1, so a new picture arrives by
    // fading rather than by replacing the old one between frames.
    // designMotionDuration, not a literal 220: this file has a reduce-motion preference and the
    // OS animator setting behind it, and every other animation here honours both. A literal would
    // make the artwork the one thing that still moves for a user who asked it not to.
    // Clamped to at least 1 ms. `Animatable` rejects a non-finite or zero-length spec, and the
    // reduce-motion preference legitimately produces 0 - so the one code path that exists to be
    // calm would instead throw while the artwork drew.
    val fadeMillis = designMotionDuration(220).coerceAtLeast(1)
    val alpha = remember(artworkKey) { Animatable(if (fadeArtworkIn) 0f else 1f) }
    if (fadeArtworkIn) {
        LaunchedEffect(artworkKey) { alpha.animateTo(1f, tween(fadeMillis)) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        fallback()
        // A failed or still-loading image draws nothing, so the tile stays visible behind it.
        AsyncImage(
            model = imageModel,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
            contentScale = ContentScale.Crop,
        )
    }
}

/** All design motion is switched off by the user preference or the OS animator setting. */
@Composable
internal fun designMotionDuration(duration: Int): Int = if (LocalReduceMotion.current) 0 else duration

/**
 * DZ4 — the loading skeleton's pulse, one transition per skeleton block that asks for it.
 *
 * Returns the alpha [ShimmerBlock] draws at: between [SKELETON_ALPHA_LOW] and
 * [SKELETON_ALPHA_HIGH] on a [SKELETON_PULSE_MS] half-pulse, and the old fixed 0.8 when
 * reduce-motion is on. The maths is `skeletonAlpha` in Motion.kt.
 */
@Composable
internal fun rememberSkeletonAlpha(): Float {
    val reduce = LocalReduceMotion.current
    if (reduce) return skeletonAlpha(0f, reduceMotion = true)
    val infinite = rememberInfiniteTransition(label = "skeleton")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = designMotionDuration(SKELETON_PULSE_MS), easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonPhase",
    )
    return skeletonAlpha(phase, reduceMotion = false)
}

@Composable
internal fun Modifier.pressScale(
    scale: Float,
    onClick: () -> Unit,
    enabled: Boolean = true,
    /** Null keeps the plain clickable; set where a long-press menu hangs off the press. */
    onLongClick: (() -> Unit)? = null,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val currentScale by animateFloatAsState(
        targetValue = if (pressed && enabled) scale else 1f,
        animationSpec = tween(
            durationMillis = designMotionDuration(120),
            easing = CubicBezierEasing(.2f, .8f, .2f, 1f),
        ),
        label = "trosicPressScale",
    )
    val scaled = this.graphicsLayer { scaleX = currentScale; scaleY = currentScale }
    return if (onLongClick != null) {
        scaled.combinedClickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        scaled.clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
    }
}

/**
 * Press feedback on touch-down, and the action on touch-down too.
 *
 * [pressScale] waits for the finger to lift. In a list that is rebuilt by every keystroke - the
 * search suggestions under a text field - the row the finger landed on can be replaced before the
 * lift, and the tap is lost: the list is re-keyed, the pressed row is a different node, and the
 * release lands on nothing. Acting on the press removes the window entirely, which is what the
 * search history needs. The press is still cancelled if the finger slides away, so a row cannot
 * fire because a scroll started on it.
 *
 * The up is consumed even when the pointer never comes back, so the cancelled press cannot fall
 * through to whatever ends up underneath.
 */
@Composable
internal fun Modifier.pressNow(
    scale: Float,
    onClick: () -> Unit,
    enabled: Boolean = true,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val currentScale by animateFloatAsState(
        targetValue = if (pressed && enabled) scale else 1f,
        animationSpec = tween(
            durationMillis = designMotionDuration(120),
            easing = CubicBezierEasing(.2f, .8f, .2f, 1f),
        ),
        label = "trosicPressNow",
    )
    val run = rememberUpdatedState(onClick)
    val isEnabled = rememberUpdatedState(enabled)
    return this
        .graphicsLayer { scaleX = currentScale; scaleY = currentScale }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (!isEnabled.value) return@awaitEachGesture
                down.consume()
                // Drag detection, not a tap detector: a scroll that starts on the row cancels it.
                val moved = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (moved == null) {
                    // `null` from the slop wait means "no drag", but it covers two very different
                    // endings: the finger went up (a tap) and the gesture was cancelled (the system
                    // took the pointer away, or a parent consumed it). The first must run the
                    // action and the second must not - firing on a cancelled gesture plays a track
                    // the user never chose. So the ending is resolved first and only a real up
                    // reaches the action.
                    val up = waitForUpOrCancellation()
                    if (up != null) run.value()
                    // Swallow the matching up so it cannot activate anything underneath - including
                    // when the press was cancelled and nothing fired.
                    up?.consume()
                }
            }
        }
}

@Composable
internal fun TrosicHeader(
    accountName: String? = null,
    themeIsDark: Boolean,
    onSearch: () -> Unit,
    onToggleTheme: () -> Unit,
    onSettings: () -> Unit,
    replayYear: Int? = null,
    onReplay: () -> Unit = {},
) {
    // The supplied music-note mark and wordmark lead the home header, followed by search, the
    // theme switch, and the profile circle. The brand image is deliberately artwork (not a text
    // initial in a decorative box), while the wordmark is tinted to the active text color.
    // The visible tool icons remain 22 dp inside 44 dp targets for accessibility.
    val headerLine = T.c.line
    // 16 dp of visual inset plus whatever the status bar actually occupies. One owner for the
    // inset: this composable, not the shell above it.
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val gutter = if (windowWidth <= 359.dp) HomeSpacing.gutterNarrow else HomeSpacing.gutter
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(T.c.bg)
            .padding(top = topInset),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 44 dp is the interactive minimum; the visible row is 40 dp of content inside it.
                .heightIn(min = 44.dp)
                .padding(horizontal = gutter),
            verticalAlignment = Alignment.CenterVertically,
            // SpaceBetween across the *two clusters* only. The tools cluster keeps its own even
            // spacing, which is what the handoff asks for: SpaceBetween inside the tools would
            // spread three icons to the edges and leave a hole in the middle.
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                // weight(1f, fill = false): the brand yields before the controls do. At a large
                // font scale on a 320 dp phone the wordmark used to push into the search button.
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
            ) {
                Image(
                    painter = painterResource(R.drawable.trosic_brand_icon),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    contentScale = ContentScale.Crop,
                )
                Image(
                    painter = painterResource(R.drawable.trosic_wordmark),
                    contentDescription = "Trosic",
                    modifier = Modifier.width(74.dp).height(20.dp),
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(T.c.t1),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // No horizontal spacing between the targets: each is already 44 dp wide, and the
                // visible 22 dp glyph inside leaves 11 dp of air on both sides. Adding a gap on top
                // of that was what made the cluster wider than the 132 dp the handoff budgets.
                HeaderIconButton("search", "Search", onSearch)
                // The label describes the *next action*, per §19, so it flips with the theme.
                HeaderIconButton(
                    if (themeIsDark) "sun" else "moon",
                    if (themeIsDark) "Switch to light theme" else "Switch to dark theme",
                    onToggleTheme,
                )
                Box(
                    // The initials are drawn, not described, so a screen reader saw an unlabelled
                    // 44 dp target between the theme toggle and the edge of the screen. The two
                    // other header tools carry their labels through `TrosicIcon`'s
                    // contentDescription; this one has to say it itself.
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = PROFILE_LABEL }
                        .pressScale(.92f, onSettings),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(T.c.brand),
                        contentAlignment = Alignment.Center,
                    ) {
                        val initials = accountName.orEmpty().trim()
                            .split(Regex("\\s+"))
                            .mapNotNull { it.firstOrNull() }
                            .take(2)
                            .joinToString("")
                            .uppercase()
                            .ifBlank { "T" }
                        Text(initials, style = TrosicType.hdrProfile, color = T.c.onBrand, maxLines = 1)
                    }
                }
            }
        }
        if (replayYear != null) {
            Row(Modifier.fillMaxWidth().padding(start = gutter, top = 4.dp, bottom = 4.dp)) {
                ReplayYearButton(replayYear, onReplay)
            }
        }
    }
}

/**
 * What the header's profile target is called.
 *
 * A constant because the screenshot probe finds it by name: the two icon buttons get their labels
 * from `TrosicIcon`, the avatar is a drawn initial and had none, so it was both unlabelled for a
 * screen reader and invisible to the accessibility tree the probe reads.
 */
private const val PROFILE_LABEL = "Open profile"

@Composable
private fun HeaderIconButton(icon: String, label: String, onClick: () -> Unit) {
    Box(
        // 44 dp target, 22 dp visible glyph - the handoff's §8 geometry and its §23 rule that no
        // essential target is smaller than 44.
        modifier = Modifier.size(44.dp).clip(CircleShape).pressScale(.92f, onClick),
        contentAlignment = Alignment.Center,
    ) {
        TrosicIcon(icon, size = 22.dp, tint = T.c.t1, contentDescription = label)
    }
}

/**
 * The width of the content column for a given window width.
 *
 * Every screen, sheet and the player were pinned to 430 dp. That is the design's width for a
 * phone, but on a tablet it meant a phone-shaped strip down the middle of a wide display. These
 * are the same thresholds the root layout uses, kept here so the sheet and the player - which
 * are siblings of the screens, not children - cannot drift away from it.
 */
internal fun designContentWidth(windowWidth: Dp): Dp = when {
    windowWidth >= 840.dp -> 560.dp
    windowWidth >= 600.dp -> 460.dp
    else -> 430.dp
}

/**
 * The heights of the bottom chrome, in one place.
 *
 * Every screen had its own copy of `154 dp` of bottom padding, the mini player was placed `72 dp`
 * above the bottom edge, and the toast `166 dp`. All three were hand-derived from the same two
 * numbers - the 62 dp tab bar and the 58 dp mini player - and none of them said so. Changing
 * either bar meant finding and editing fourteen literals spread over two files, and missing one
 * left a list's last row hidden behind the mini player.
 *
 * These are the derivations, written down:
 *   - the mini player is one 10 dp gap above the tab bar: 62 + 10 = 72
 *   - content must clear the tab bar, that gap, the mini player and another gap: 72 + 58 + 24 = 154
 *   - the toast sits above the mini player with room to breathe: 154 + 12 = 166
 *
 * Each is added to the navigation-bar inset at the call site, because the bars are drawn behind
 * the gesture area rather than above it.
 */
internal object BottomChrome {
    /** Height of `TrosicTabBar`, excluding the navigation-bar inset. */
    val TabBar = 64.dp

    /** Height of `TrosicMiniPlayer`, excluding the navigation-bar inset. */
    val MiniPlayer = 58.dp

    /**
     * How tall the mini player may ever grow.
     *
     * The cap that keeps the "minimum, not a height" rule honest: everything below it is a
     * minimum so a large font scale can grow the row instead of clipping it, and this is the
     * point at which it must stop. 58 dp is the row; two 11 sp lines of title and artist at the
     * largest system font size need about 78.
     */
    val MiniPlayerTouch = 80.dp

    /** Gap between the tab bar and the mini player floating above it. */
    val Gap = 10.dp

    /**
     * The most a scrolling list could need: room for both bars.
     *
     * Superseded by [LocalBottomInset] everywhere it is read. Reserving this unconditionally left
     * about 82 dp of dead space at the bottom of every page whenever nothing was playing - 13% of
     * a 640 dp screen showing nothing at all. It is kept here as the ceiling the provider clamps
     * to, and so nothing silently reintroduces the constant.
     */
    val ContentInset = TabBar + Gap + MiniPlayer + 24.dp

    /** Where the mini player's bottom edge sits, above the navigation-bar inset. */
    val MiniPlayerOffset = TabBar + Gap

    /** Where a toast's bottom edge sits: above the mini player, with a little air. */
    val ToastOffset = ContentInset + 12.dp
}

/** Room for the tab bar, plus the mini player only when one is actually on screen. */
internal fun bottomInset(hasItem: Boolean): Dp =
    BottomChrome.TabBar + 24.dp + (if (hasItem) BottomChrome.Gap + BottomChrome.MiniPlayer else 0.dp)

/**
 * How much room the chrome is actually occupying right now.
 *
 * Every list used to reserve `BottomChrome.ContentInset`, which always includes the mini player.
 * With no track loaded there is no mini player, so every page ended in an empty band where it
 * would have been - and the toast floated 166 dp above the navigation bar in mid-screen. The
 * provider sits where the snapshot is known, so this is the one number that tracks it.
 *
 * The default matches "nothing playing", which is what an un-provided caller would be drawing.
 */
internal val LocalBottomInset = staticCompositionLocalOf { bottomInset(hasItem = false) }

@Composable
internal fun TrosicTabBar(selected: Int, onSelect: (Int) -> Unit) {
    val tabBarLine = T.c.line
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // heightIn, not height: the Row inside is a minimum now that a large font scale is a
            // real possibility, and a hard outer height would clip it. The two minimums add, so
            // the bar is still exactly 62 dp + the gesture inset at default text size.
            .heightIn(min = BottomChrome.TabBar + safeBottom)
            // Opaque, not the 97%-opaque glass. The handoff (§15) wants a near-black band; a glass
            // band let the last row of content show through the navigation.
            .background(T.c.bg)
            .drawBehind { drawLine(tabBarLine, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .zIndex(40f),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = BottomChrome.TabBar), verticalAlignment = Alignment.CenterVertically) {
            TabButton(0, "Home", "home", selected, Modifier.weight(1f), onSelect)
            TabButton(1, "Explore", "compass", selected, Modifier.weight(1f), onSelect)
            TabButton(2, "Library", "lib", selected, Modifier.weight(1f), onSelect)
            TabButton(3, "Favourites", "heart", selected, Modifier.weight(1f), onSelect)
        }
        Spacer(Modifier.height(safeBottom))
    }
}

@Composable
private fun TabButton(
    index: Int,
    label: String,
    icon: String,
    selected: Int,
    // Modifier first after the required arguments and defaulted, which is the convention
    // ModifierParameter enforces: a caller with a modifier cannot silently pass it in the wrong
    // position, and every other argument keeps working by name.
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val active = selected == index
    Column(
        // fillMaxWidth, never fillMaxSize. `heightIn(min = ...)` on the bar above sets a minimum
        // and passes the screen's height down as the maximum, so a child asking to fill would
        // grow to the whole window - the bar then painted a 94%-opaque rectangle over every
        // screen, floated its icons mid-page and ate every tap. Width is the axis this button
        // actually distributes; height comes from the row's minimum.
        modifier = modifier.fillMaxWidth().heightIn(min = BottomChrome.TabBar).pressScale(.94f, { onSelect(index) }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // §15: a 22 dp icon and a 10/14 label, a 6 dp gap, the active destination in `primary` for
        // both icon and label, and everything else in `muted-foreground` - not near-black, which
        // was dim enough to read as disabled.
        TrosicIcon(icon, size = 22.dp, tint = if (active) T.c.brand else T.c.t2, contentDescription = label)
        Spacer(Modifier.height(Spacing.step6))
        Text(label, style = TrosicType.navLabel, color = if (active) T.c.brand else T.c.t2, maxLines = 1)
    }
}

private fun Rgb.toMiniColor(): Color = Color(r, g, b)

private fun Color.toMiniRgb(): Rgb = Rgb(
    (red * 255f).roundToInt().coerceIn(0, 255),
    (green * 255f).roundToInt().coerceIn(0, 255),
    (blue * 255f).roundToInt().coerceIn(0, 255),
)

@Composable
internal fun TrosicMiniPlayer(
    title: String,
    artist: String,
    coverUrl: String? = null,
    progress: Float,
    playing: Boolean,
    liked: Boolean,
    onOpen: () -> Unit,
    onLike: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    showLike: Boolean = true,
) {
    val art = designArt(title)
    // The adaptive gradient: the full player's treatment on the small card, animated between
    // tracks the same way PlayerBackdrop animates its stops. The palette is already washed
    // into the theme background upstream (CoverPaletteCache keys on it), and a theme-bg veil
    // over the stops keeps handoff §4's rule - text contrast never depends on the artwork
    // alone. No palette (no cover, or the load failed) leaves the flat §14 fill untouched.
    val coverPalette = rememberCoverPalette(coverUrl)
    val paletteStops = coverPalette?.gradientColors?.takeIf { it.isNotEmpty() }
    val stopTargets = paletteStops?.let { stops ->
        listOf(
            stops.first(),
            stops.getOrElse(1) { stops.first() },
            stops.getOrElse(2) { stops.last() },
            stops.last(),
        )
    }
    val miniFallback = T.c.s1
    val grad0 by animateColorAsState(stopTargets?.get(0)?.toMiniColor() ?: miniFallback, tween(900), label = "Mini player gradient 0")
    val grad1 by animateColorAsState(stopTargets?.get(1)?.toMiniColor() ?: miniFallback, tween(900), label = "Mini player gradient 1")
    val grad2 by animateColorAsState(stopTargets?.get(2)?.toMiniColor() ?: miniFallback, tween(900), label = "Mini player gradient 2")
    val grad3 by animateColorAsState(stopTargets?.get(3)?.toMiniColor() ?: miniFallback, tween(900), label = "Mini player gradient 3")
    val veil = T.c.bg

    // The approved home player (handoff §14): a compact utility surface, 58 dp, a 38 dp cover,
    // three 44 dp controls, and a 2 dp progress hairline inset 10 dp from each side.
    // The progress colour is the spec's `primary`.
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(designMotionDuration(250), easing = LinearEasing),
        label = "miniPlayerProgress",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // A maximum as well as a minimum: the parent supplies only a minimum, and without the
            // cap the row filled the screen and the player became a full-page card.
            .heightIn(min = BottomChrome.MiniPlayer, max = BottomChrome.MiniPlayerTouch)
            .clip(RoundedCornerShape(Radius.player))
            // Make the whole visible card the open-player target. The transport controls below
            // are nested clickables, so their own actions remain the more specific hit targets.
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = "Open player" }
            .background(T.c.s1)
            .border(1.dp, T.c.line2, RoundedCornerShape(Radius.player))
            .zIndex(39f),
    ) {
        if (stopTargets != null) {
            Canvas(Modifier.matchParentSize()) {
                val stops = interpolateArtworkGradient(listOf(grad0, grad1, grad2, grad3).map { it.toMiniRgb() })
                    .map { it.toMiniColor() }
                drawRect(Brush.verticalGradient(stops))
                drawRect(
                    Brush.verticalGradient(
                        0f to veil.copy(alpha = .20f),
                        1f to veil.copy(alpha = .46f),
                    ),
                )
            }
        }
        // The width budget from §14: 354 total (at a 390 page) - 20 padding - 38 cover - 10 gap
        // - 132 for three 44 dp targets = 154 for the title column. `weight(1f)` on the text and
        // nothing on the controls is that budget expressed structurally, so it cannot drift.
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = HomeSpacing.playerPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(Radius.small)).background(art.color),
                contentAlignment = Alignment.Center,
            ) {
                DesignCoverImage(coverUrl, Modifier.fillMaxSize()) {
                    Text(title.take(1).uppercase(), style = TrosicType.miniArt, color = art.onColor(), maxLines = 1)
                }
            }
            Column(
                // min-width: 0 is a web idiom; in Compose it is `weight(1f)` with no fillMaxWidth
                // on the texts, which is what lets a long title ellipsize instead of pushing the
                // controls off the row.
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                // DZ4: the beating-heart motif on the mini player. It is always in the row so
                // play/pause cannot shift the title; it beats while playing and holds the still
                // bars (5 / 9 / 6 dp) while paused or under reduce-motion.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    TrosicEqualizer(active = playing, heightDp = 10f)
                    Text(title, style = TrosicType.playerTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(artist, style = TrosicType.playerArtist, color = T.c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showLike) MiniButton("heart", if (liked) "Remove from favourites" else "Add to favourites", onLike, tint = T.c.t1, filled = liked)
            MiniButton(if (playing) "pause" else "play", if (playing) "Pause" else "Play", onPlayPause, tint = T.c.t1, filled = true)
            MiniButton("next", "Next track", onNext, tint = T.c.t1, filled = true)
        }
        // The hairline: an inactive track across the full inner width, and the played part in
        // `primary` on top of it. Both inset 10 dp, per §14.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = HomeSpacing.progressInset)
                .fillMaxWidth()
                .height(2.dp)
                .background(T.c.progressTrack),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = HomeSpacing.progressInset)
                .fillMaxWidth(animatedProgress)
                .height(2.dp)
                .background(T.c.brand),
        )
    }
}

/** 44 dp target, 20 dp visible symbol - the handoff's §14 control geometry. */
@Composable
private fun MiniButton(icon: String, description: String, onClick: () -> Unit, tint: Color, filled: Boolean = false, size: Dp = 20.dp) {
    Box(Modifier.size(44.dp).clip(CircleShape).pressScale(.90f, onClick), contentAlignment = Alignment.Center) {
        TrosicIcon(icon, size = size, tint = tint, filled = filled, contentDescription = description)
    }
}

@Composable
internal fun BoxScope.TrosicFloatingMiniPlayer(
    visible: Boolean,
    title: String,
    artist: String,
    coverUrl: String? = null,
    progress: Float,
    playing: Boolean,
    liked: Boolean,
    onOpen: () -> Unit,
    onLike: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    showLike: Boolean = true,
) {
    if (!visible) return
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = Spacing.step10)
            .padding(bottom = BottomChrome.MiniPlayerOffset + safeBottom)
            .widthIn(max = 410.dp)
            // A maximum is the point of this Box: it is the parent that hands the mini player its
            // constraints, so a bare floor here lets the child inside grow to the window. The card
            // inside caps itself too - belt and braces, because this pairing is what shipped a
            // full-screen tab bar.
            .heightIn(min = BottomChrome.MiniPlayer, max = BottomChrome.MiniPlayerTouch),
    ) {
        TrosicMiniPlayer(
            title = title,
            artist = artist,
            coverUrl = coverUrl,
            progress = progress,
            playing = playing,
            liked = liked,
            onOpen = onOpen,
            onLike = onLike,
            onPlayPause = onPlayPause,
            onNext = onNext,
            showLike = showLike,
        )
    }
}

/**
 * A single-selection filter chip.
 *
 * The dimensions are §11's and they are deliberate in a way the previous version was not: the
 * *visible* pill is a fixed 34 dp tall, the *target* around it is 44, and the extra 10 dp is spent
 * as padding *outside* the pill rather than as part of it - so the chip is a comfortable touch
 * target without the selector row growing into 44 dp tall grey rectangles. 34 + 5 + 5 = 44.
 *
 * The selected pill changes fill and ink only. It keeps the same border slot (a transparent 1 dp,
 * so nothing shifts by a pixel when selection moves) and the same type, which is what §11 means by
 * "a selected-state change must not alter dimensions".
 *
 * Colours come from the handoff's own two roles: pale lilac for the chosen filter, charcoal for
 * the rest. This used to paint the selected chip in `t1` - white in dark mode - which is the one
 * bright surface the reference never uses for a filter.
 *
 * Width: the pill fills a *bounded* track and hugs its label when the width is unbounded, which is
 * what makes the home row's equal-width tracks real (§11's selector look) while leaving the
 * Library row's content-width chips alone. `fillMaxWidth` is a no-op under an unbounded width -
 * a `LazyRow` measures its items with `maxWidth = Infinity` - so the same composable serves both.
 * A label longer than its track ellipsises on the one line rather than being cut mid-glyph.
 */
@Composable
internal fun TrosicChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.full)
    // A transparent border on the selected pill rather than no border at all: `border` with 0 dp
    // still allocates the same space here, but keeping the width explicit means the pill cannot
    // change size if a theme ever gives the selected state a stroke (§11 forbids the dimension
    // change, not the idea of a stroke).
    val stroke = if (selected) Color.Transparent else T.c.line
    // Aliased and receiver-qualified below: the parameter is also named `selected`, and inside
    // the semantics block it shadows the semantics property of the same name.
    val chipSelected = selected
    Box(Modifier.padding(vertical = HomeSpacing.chipTargetPad)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HomeSpacing.chipHeight)
                .clip(shape)
                .background(if (selected) T.c.selectedFilter else T.c.s1)
                .border(1.dp, stroke, shape)
                .semantics { this.selected = chipSelected }
                .pressScale(.96f, onClick)
                .padding(horizontal = Spacing.lg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = TrosicType.moodLabel,
                color = if (selected) T.c.onSelectedFilter else T.c.t2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


@Composable
internal fun RailHeader(
    title: String,
    subtitle: String? = null,
    seeAll: String = "See all",
    onSeeAll: (() -> Unit)? = null,
) {
    // The 48 dp row is the heading's own minimum, so it costs no extra height. Before this, the
    // heading was as short as its text and "See all" padded to a ~20 dp target. The text is
    // bottom-aligned so it still sits on the same baseline as the subtitle.
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(bottom = Spacing.md).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f).padding(bottom = Spacing.step6)) {
            Text(title, style = TrosicType.railTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = TrosicType.railSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)) }
        }
        if (onSeeAll != null) {
            // An explicit 48 dp rather than fillMaxHeight: the section sits in a LazyColumn item,
            // where the height constraint is unbounded, and fill there depends on how the Row
            // resolves an infinite cross axis. It is exactly the row's own minimum, so it grows
            // nothing.
            Box(
                Modifier.height(48.dp).pressScale(.96f, onSeeAll).padding(horizontal = Spacing.md, vertical = Spacing.step6),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Text(seeAll, style = TrosicType.seeAll, color = T.c.t3, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun TrosicCard(
    title: String,
    subtitle: String,
    seed: Int,
    width: Dp,
    large: Boolean = false,
    small: Boolean = false,
    explicit: Boolean = false,
    note: String? = null,
    coverUrl: String? = null,
    /** False where tapping the card only opens it: the pressed play badge must not promise playback. */
    showPressPlay: Boolean = true,
    /** Set where a long-press menu hangs off the card (the Library grid's tiles). */
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val art = designArt(title, seed)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .965f else 1f,
        animationSpec = tween(designMotionDuration(180), easing = CubicBezierEasing(.2f, .8f, .2f, 1f)),
        label = "coverPress",
    )
    val coverPadding = when { large -> 14.dp; else -> 12.dp }
    val coverStyle = when { large -> TrosicType.coverNameLarge; small -> TrosicType.coverNameSmall; else -> TrosicType.coverName }
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = source,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        Modifier.clickable(source, indication = null, onClick = onClick)
    }
    Column(Modifier.width(width).then(clickModifier)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(Radius.card))
                .background(art.color)
                .drawBehind {
                    val diameter = size.width * .72f
                    val center = Offset(size.width * .82f, size.height * .22f)
                    drawCircle(if (art.light) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .13f), diameter / 2f, center)
                }
                .border(1.dp, T.c.artRing, RoundedCornerShape(Radius.card)),
        ) {
            // A fetched cover fills the tile and is left alone. The printed title and the scrim
            // are placeholders for a tile that has no artwork - printing "BILLIE EILISH" across
            // a photo of Billie Eilish, and again underneath the card, was the duplication that
            // made every real cover look like a failed load.
            DesignCoverImage(coverUrl, Modifier.fillMaxSize(), fallback = {})
            if (coverUrl == null) {
                Text(
                    title.uppercase(),
                    modifier = Modifier.align(Alignment.BottomStart).padding(coverPadding).fillMaxWidth(.94f),
                    style = coverStyle,
                    color = art.onColor(),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (pressed && showPressPlay) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(Spacing.step10).size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = .94f)),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon("play", size = 15.dp, tint = T.c.artInk, filled = true, modifier = Modifier.padding(start = Spacing.base))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = TrosicType.cardTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (explicit) ExplicitBadge()
            }
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = TrosicType.cardSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            note?.takeIf(String::isNotBlank)?.let {
                Text(it, style = TrosicType.libraryNote, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Spacing.base))
            }
        }
    }
}

@Composable
internal fun ExplicitBadge() {
    Box(
        modifier = Modifier.padding(start = 5.dp).clip(RoundedCornerShape(Radius.micro)).border(1.dp, T.c.line2, RoundedCornerShape(Radius.micro)).padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("E", style = TrosicType.explicit, color = T.c.t3, maxLines = 1)
    }
}

@Composable
internal fun TrosicArtTile(
    title: String,
    size: Dp,
    corner: Dp = Radius.small,
    initialStyle: TextStyle = TrosicType.rowArtInitial,
    coverUrl: String? = null,
) {
    val art = designArt(title)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner)).background(art.color)
            .border(1.dp, T.c.artRing, RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center,
    ) {
        DesignCoverImage(coverUrl, Modifier.fillMaxSize()) {
            Text(
                title.take(1).uppercase(),
                style = initialStyle,
                color = art.onColor(),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun TrosicTrackRow(
    title: String,
    artist: String,
    duration: String,
    explicit: Boolean = false,
    /** A finished plain-file download exists for this track. */
    downloaded: Boolean = false,
    active: Boolean = false,
    numbered: Int? = null,
    removeAction: Boolean = false,
    coverUrl: String? = null,
    /** When set, the artist line is its own target and opens that artist. */
    onArtist: (() -> Unit)? = null,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) T.c.s1 else Color.Transparent)
            .clickable(source, indication = null, onClick = onClick)
            .padding(horizontal = Spacing.xl, vertical = if (numbered != null) 7.dp else Spacing.step6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (numbered != null) Spacing.step14 else Spacing.md),
    ) {
        if (numbered != null) {
            Text(numbered.toString(), modifier = Modifier.width(18.dp), style = TrosicType.chartNumber, color = T.c.t3, textAlign = TextAlign.Center, maxLines = 1)
            TrosicArtTile(title, 46.dp, corner = Radius.small, initialStyle = TrosicType.chartArtInitial, coverUrl = coverUrl)
        } else {
            TrosicArtTile(title, 46.dp, corner = Radius.small, coverUrl = coverUrl)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = if (numbered != null) TrosicType.chartTitle else TrosicType.rowTitle, color = if (active) T.c.brand else T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (explicit) ExplicitBadge()
                if (downloaded) {
                    Spacer(Modifier.width(Spacing.step6))
                    TrosicIcon("check", size = 14.dp, tint = T.c.t2, contentDescription = "Downloaded")
                }
                if (active && !removeAction) {
                    Spacer(Modifier.width(7.dp))
                    TrosicEqualizer(active = true)
                }
            }
            // An artist name is a door to that artist. It is its own press target - and it
            // only swallows the press when it really is one - so tapping the name opens the
            // artist while tapping anywhere else on the row still plays the track.
            val artistLine = @Composable {
                Text(
                    artist,
                    style = TrosicType.rowSub,
                    color = if (onArtist != null) T.c.t2 else T.c.t3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            if (onArtist != null) {
                // The line is ~14 dp of text with 1 dp above and below: a target a third of the
                // height it needs. Growing it downward would push the row taller and upward would
                // cover the title, so it grows into the row's own vertical padding instead - 12 dp
                // each way, which is what the row already reserves around this second line.
                Box(
                    Modifier.heightIn(min = 48.dp)
                        .pressNow(.98f, onArtist).padding(end = Spacing.step6, top = 1.dp, bottom = 1.dp),
                ) { artistLine() }
            } else {
                artistLine()
            }
        }
        Text(duration, style = TrosicType.duration, color = T.c.t3, maxLines = 1)
        if (onMore != null || removeAction) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .pressScale(.92f, onMore ?: onClick),
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon(if (removeAction) "heart" else "more", size = if (removeAction) 19.dp else 16.dp, tint = if (removeAction) T.c.brand else T.c.t3, filled = removeAction, contentDescription = if (removeAction) "Remove from favourites" else "More actions")
            }
        }
    }
}

/**
 * DZ4 — the app's one motion signature: three bars that beat while something is playing.
 *
 * Promoted from the track row's private equaliser, so every place the accent marks "music is on"
 * draws the same motif: the mini player while playing, the player's NOW PLAYING line, the Flow
 * card's DAILY MIX glyph, and the active track row. The geometry and the two states are pure
 * functions in Motion.kt ([equalizerBarHeightDp]); this composable only drives the phase.
 *
 * [active] false (paused) and reduce-motion both draw the still bars 5 / 9 / 6 dp, so the motif
 * is present without pretending to play. [heightDp] scales the bars and their width together.
 */
@Composable
internal fun TrosicEqualizer(
    active: Boolean,
    modifier: Modifier = Modifier,
    heightDp: Float = EQUALIZER_HEIGHT_DP,
    tint: Color = T.c.brand,
) {
    val reduce = LocalReduceMotion.current
    val moving = active && !reduce
    val infinite = rememberInfiniteTransition(label = "equalizer")
    Row(
        modifier = modifier.height(heightDp.dp),
        horizontalArrangement = Arrangement.spacedBy(EQUALIZER_GAP_DP.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        repeat(EQUALIZER_BAR_COUNT) { index ->
            val phase = if (!moving) {
                0f
            } else {
                val animated by infinite.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = designMotionDuration(EQUALIZER_PERIOD_MS),
                            delayMillis = designMotionDuration(index * EQUALIZER_STAGGER_MS),
                            easing = LinearEasing,
                        ),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "eq$index",
                )
                animated
            }
            Box(
                Modifier.width(equalizerBarWidthDp(heightDp).dp)
                    .height(equalizerBarHeightDp(index, phase, moving, heightDp).dp)
                    .clip(RoundedCornerShape(Radius.full))
                    .background(tint),
            )
        }
    }
}

@Composable
internal fun TrosicButton(
    label: String,
    solid: Boolean,
    modifier: Modifier = Modifier,
    icon: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    // The measured deezer.com button, from the 4 Nov 2026 capture: a purple fill with white bold
    // ink, a transparent hollow variant with a #555257 border, radius 12, 9x20 padding.
    //
    // Two things are this app's own rather than the measurement's:
    //   - the fill reads `brandFill`, not `brand`, because the detail page's Play/Save row sits
    //     inside `OnColourSurface`, which remaps `brand` to ink (`t1`) - the button would have
    //     turned white on the wash;
    //   - the hollow border reads `controlBorder`: #555257 measures 2.52:1 on the dark page, under
    //     the 3:1 an essential control boundary needs, so dark uses the next measured neutral up.
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier = modifier
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(
                when {
                    solid -> T.c.brandFill
                    selected -> T.c.brandWash
                    else -> Color.Transparent
                },
            )
            .border(
                when { solid -> 0.dp; selected -> 1.dp; else -> 1.dp },
                when { solid -> Color.Transparent; selected -> T.c.brand; else -> T.c.controlBorder },
                shape,
            )
            .pressScale(.96f, onClick)
            .padding(horizontal = Spacing.xl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (icon != null) TrosicIcon(icon, size = 16.dp, tint = if (solid) T.c.onBrand else if (selected) T.c.brand else T.c.t1, filled = icon in setOf("play", "shuffle"))
        Text(label, style = if (solid) TrosicType.solidButton else TrosicType.ghostButton, color = if (solid) T.c.onBrand else if (selected) T.c.brand else T.c.t1, maxLines = 1)
    }
}

@Composable
internal fun TrosicToggle(checked: Boolean, onChange: ((Boolean) -> Unit)? = null) {
    val x by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = tween(designMotionDuration(180), easing = CubicBezierEasing(.3f, .9f, .3f, 1f)),
        label = "toggleKnob",
    )
    val background by animateColorAsState(
        targetValue = if (checked) T.c.brand else T.c.s3,
        animationSpec = tween(designMotionDuration(180)),
        label = "toggleBackground",
    )
    // The knob is inset 3 dp at each end and travels 18 dp, so its centre goes from 13 dp to
    // 31 dp inside the 44 dp track - which is exactly the travel of a 44x26 switch.
    //
    // The bug this replaces: the padding that was supposed to enlarge the hit box was applied
    // AFTER .clickable, so it was inner padding. It shrank the content area to 36x2 dp and
    // Compose coerced the 20 dp knob to that height - a flat sliver instead of a circle - while
    // the hit box stayed 44x26. Padding outside the visual node enlarges the touch area and
    // leaves the track at its drawn size, which is what the comment always claimed.
    Box(
        Modifier
            .padding(3.dp)
            .size(44.dp, 26.dp)
            .clip(RoundedCornerShape(Radius.full))
            .background(background)
            // A null onChange means the row around this switch owns the tap. Two clickable targets
            // on one control fire twice or fight for the gesture; a settings row that responds to
            // its label needs the switch to stop being one.
            .then(
                if (onChange == null) Modifier
                else Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onChange(!checked) },
            )
            .semantics {
                role = Role.Switch
                stateDescription = if (checked) "On" else "Off"
                contentDescription = if (checked) "On" else "Off"
            },
    ) {
        Box(
            Modifier
                .offsetX(3.dp + x)
                .align(Alignment.CenterStart)
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
internal fun TrosicSegmentedControl(
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(Radius.control)).background(T.c.s2).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.base),
    ) {
        options.forEach { value ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.small))
                    .background(if (active) T.c.s3 else Color.Transparent)
                    .pressScale(.96f, { onSelected(value) })
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(value, style = TrosicType.segment, color = if (active) T.c.t1 else T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun TrosicGenreTile(genre: DesignGenre, small: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.card)
    val minHeight = if (small) 68.dp else 86.dp
    val padding = if (small) 12.dp else 14.dp
    val style = if (small) TrosicType.genreSmall else TrosicType.genre
    Box(
        Modifier
            .fillMaxWidth()
            .height(minHeight)
            .clip(shape)
            .background(genre.color)
            .pressScale(.97f, onClick)
            .padding(padding),
    ) {
        Box(
            Modifier.align(Alignment.TopEnd).size(64.dp).then(Modifier.offsetX(16.dp)).offsetY((-16).dp).clip(CircleShape)
                .background(if (genre.light) Color.Black.copy(alpha = .10f) else Color.White.copy(alpha = .16f)),
        )
        Text(genre.name.uppercase(), style = style, color = if (genre.light) T.c.artInk else Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart))
    }
}

@Composable
internal fun BoxScope.TrosicToast(
    message: String,
    safeBottom: Dp,
    visible: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val alpha by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = tween(designMotionDuration(200)),
        label = "toastAlpha",
    )
    val offset by animateDpAsState(
        if (visible) 0.dp else 14.dp,
        animationSpec = tween(designMotionDuration(200)),
        label = "toastOffset",
    )
    if (message.isNotBlank()) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // Tracks the chrome that is actually there, so a toast does not float in
                // mid-screen when nothing is playing.
                .padding(bottom = LocalBottomInset.current + Spacing.md + safeBottom)
                .graphicsLayer { this.alpha = alpha; translationY = offset.toPx() }
                .zIndex(70f),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                Modifier
                    .shadow(10.dp, RoundedCornerShape(Radius.hero), ambientColor = T.c.shadow, spotColor = T.c.shadow)
                    .clip(RoundedCornerShape(Radius.hero))
                    .background(T.c.t1)
                    .padding(horizontal = Spacing.step18, vertical = Spacing.step10),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, style = TrosicType.toast, color = T.c.bg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (actionLabel != null && onAction != null) {
                        Text(
                            actionLabel,
                            style = TrosicType.toast,
                            color = T.c.brand,
                            modifier = Modifier
                                .clickable { onAction() }
                                .padding(start = Spacing.md),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The grab bar at the top of a sheet.
 *
 * It used to be four pixels with no behaviour at all. That is worse than no handle: it tells the
 * user the sheet can be pulled down and then nothing happens when they try, which reads as a
 * frozen app. It now dismisses the sheet on a downward drag, and it is labelled so a screen reader
 * can reach the same action - every sheet already has a visible close button, so this is an
 * additional way out, not the only one.
 *
 * Only a clearly downward drag counts. A short flick or a sideways drag is ignored so a scroll
 * that starts on the handle is not swallowed.
 */
@Composable
internal fun SheetHandle(onDismiss: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.step10, bottom = Spacing.xs),
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(38.dp, 4.dp)
                .clip(RoundedCornerShape(Radius.full))
                .background(T.c.s3)
                .then(
                    if (onDismiss == null) Modifier else Modifier
                        // Drag only. A tap on the handle is not a dismissal gesture anyone
                        // expects, and putting `clickable` here would also make the 4 dp box the
                        // focus target instead of letting the drag own the pointer stream.
                        .pointerInput(onDismiss) {
                            var dragged = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dragged = 0f },
                                onDragEnd = { if (dragged > 24.dp.toPx()) onDismiss() },
                                onVerticalDrag = { _, delta -> dragged += delta },
                            )
                        }
                        // TalkBack cannot drag, so the same dismissal is an action on the node.
                        .semantics {
                            contentDescription = "Drag down to close"
                            customActions = listOf(
                                androidx.compose.ui.semantics.CustomAccessibilityAction("Close") {
                                    onDismiss()
                                    true
                                },
                            )
                        },
                ),
        )
    }
}

@Composable
internal fun SheetTitleRow(title: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = TrosicType.sheetTitle, color = T.c.t1, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, onClose), contentAlignment = Alignment.Center) {
            TrosicIcon("x", size = 20.dp, tint = T.c.t1, contentDescription = "Close")
        }
    }
}

@Composable
internal fun DesignSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = TrosicType.groupTitle, color = T.c.t3, modifier = modifier.padding(start = Spacing.base, bottom = Spacing.step10), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun DesignDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(T.c.line))
}

@Composable
internal fun TrosicAppBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(T.c.bg))
}

private fun Modifier.offsetX(value: Dp): Modifier = offset(x = value)
private fun Modifier.offsetY(value: Dp): Modifier = offset(y = value)

internal fun formatClock(totalSeconds: Long): String {
    if (totalSeconds < 0) return "0:00"
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    val mm = if (hours > 0) minutes.toString().padStart(2, '0') else minutes.toString()
    return if (hours > 0) "$hours:$mm:${seconds.toString().padStart(2, '0')}" else "$mm:${seconds.toString().padStart(2, '0')}"
}
