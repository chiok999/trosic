package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs

private const val STORY_ASPECT = 9f / 16f
private const val PAGE_MS = 6_000f
private const val BACK_ZONE = 0.32f
private const val SWIPE_PX = 120f

@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    onShare: (ReplayYearStory, ReplayYearSlide) -> Unit,
    onPlayRecord: (ReplayListen?) -> Unit,
    hapticsEnabled: Boolean = true,
) {
    val reduceMotion = LocalReduceMotion.current
    var index by remember(story) { mutableIntStateOf(0) }
    var progress by remember(story) { mutableFloatStateOf(0f) }
    var held by remember(story) { mutableStateOf(false) }
    var muted by remember(story) { mutableStateOf(false) }
    var forward by remember(story) { mutableStateOf(true) }
    val slide = story.slides[index.coerceIn(0, story.slides.lastIndex)]
    val haptics = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val hidden = !lifecycleState.isAtLeast(Lifecycle.State.STARTED)

    fun goTo(target: Int) {
        if (target !in story.slides.indices) return
        forward = target > index
        progress = 0f
        index = target
    }

    fun step(ahead: Boolean) {
        if (ahead && index == story.slides.lastIndex) onClose()
        else goTo(index + if (ahead) 1 else -1)
    }

    BackHandler(onBack = onClose)

    LaunchedEffect(index, story, muted) {
        val relevant = replayRecordFor(story, slide)
        onPlayRecord(if (muted) null else relevant)
    }

    val beats = remember(index) { HapticBeats() }
    LaunchedEffect(index, beats, hapticsEnabled, reduceMotion) {
        var last = -1f
        snapshotFlow { progress * PAGE_MS }.collect { now ->
            val cue = beats.strongestBetween(last, now)
            last = now
            if (hapticsEnabled && cue != null && !(reduceMotion && cue == Haptic.Tick)) {
                haptics.performHapticFeedback(
                    if (cue == Haptic.Slam) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                )
            }
        }
    }

    LaunchedEffect(index, held, hidden, story) {
        if (held || hidden) return@LaunchedEffect
        val remaining = ((1f - progress) * PAGE_MS).toInt().coerceAtLeast(0)
        animate(progress, 1f, animationSpec = tween(remaining, easing = LinearEasing)) { value, _ -> progress = value }
        if (index == story.slides.lastIndex) onClose() else goTo(index + 1)
    }

    val art = remember(slide, story) { replayCoverForSlide(story, slide) }
    val sampled = rememberCoverPalette(art)
    val colors = remember(sampled, slide) {
        (sampled?.ambientColors() ?: replayFallbackPalette(slide)).let { rotateReplayColors(it, slide.hue) }
    }
    val accent = colors.firstOrNull() ?: Color(0xFF9A67FF)
    val confetti = remember(colors) { colors.map { liftReplayColor(it) } + Color.White }

    Box(
        Modifier.fillMaxSize().zIndex(10f).background(Color.Black).statusBarsPadding().navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val fitsByWidth = maxWidth / maxHeight < STORY_ASPECT
            Box(
                Modifier
                    .then(if (fitsByWidth) Modifier.fillMaxWidth() else Modifier.fillMaxHeight())
                    .aspectRatio(STORY_ASPECT)
                    .clipToBounds()
                    .background(Color(0xFF17171A)),
            ) {
                ReplayYearBackdrop(colors)
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    held = true
                                    tryAwaitRelease()
                                    held = false
                                },
                                onLongPress = {},
                                onTap = { point -> step(point.x >= size.width * BACK_ZONE) },
                            )
                        }
                        .pointerInput(Unit) {
                            var dragged = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragged = 0f },
                                onHorizontalDrag = { change, amount -> dragged += amount; change.consume() },
                                onDragEnd = { if (abs(dragged) > SWIPE_PX) step(ahead = dragged < 0f) },
                            )
                        },
                ) {
                    AnimatedContent(
                        targetState = index,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = { replayYearTransition(story.slides[targetState], forward, reduceMotion) },
                        label = "replay-year-card",
                    ) { shown ->
                        val isLive = shown == index
                        val lastSeen = remember { floatArrayOf(0f) }
                        val clock = remember(isLive, reduceMotion, beats) {
                            if (isLive) SlideClock({ (progress * PAGE_MS).also { lastSeen[0] = it } }, reduceMotion, beats)
                            else SlideClock({ lastSeen[0] }, reduceMotion)
                        }
                        androidx.compose.runtime.CompositionLocalProvider(LocalSlideClock provides clock) {
                            ReplayYearSlideContent(story, story.slides[shown], accent, confetti)
                        }
                    }
                }
                ReplayYearChrome(
                    story = story,
                    count = story.slides.size,
                    current = index,
                    progress = { progress },
                    muted = muted,
                    onMute = { muted = !muted },
                    onClose = onClose,
                )
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 18.dp)
                        .size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f))
                        .clickable(role = Role.Button) { onShare(story, slide) }
                        .semantics { contentDescription = "Share this Replay card" },
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon("share", size = 20.dp, tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ReplayYearChrome(
    story: ReplayYearStory,
    count: Int,
    current: Int,
    progress: () -> Float,
    muted: Boolean,
    onMute: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMute)
                    .semantics { contentDescription = if (muted) "Unmute Replay" else "Mute Replay" },
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon(if (muted) "volume_off" else "volume_up", size = 22.dp, tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = "Close Replay" },
                contentAlignment = Alignment.Center,
            ) { TrosicIcon("x", size = 20.dp, tint = Color.White) }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            repeat(count) { i ->
                val fraction = when { i < current -> 1f; i > current -> 0f; else -> progress() }
                Box(Modifier.weight(1f).height(2.5.dp).clip(RoundedCornerShape(Radius.micro)).background(Color.White.copy(alpha = .28f))) {
                    Box(Modifier.fillMaxWidth(fraction).height(2.5.dp).background(Color.White))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Replay ${story.year % 100}", style = TrosicType.brandName,
                fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
            TrosicIcon("music", size = 17.dp, tint = Color.White.copy(alpha = .9f))
            Spacer(Modifier.width(Spacing.step7))
            Text("Trosic", style = TrosicType.brandName,
                fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = .9f))
        }
    }
}

@Composable
private fun ReplayYearBackdrop(colors: List<Color>) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(colors + colors.firstOrNull().orEmptyColor()))) {
        Box(Modifier.fillMaxSize().drawBehind {
            val radius = size.maxDimension * .75f
            val first = colors.firstOrNull() ?: Color(0xFF6222A2)
            val other = colors.getOrNull(2) ?: Color(0xFF111B44)
            drawCircle(Brush.radialGradient(listOf(first.copy(alpha = .72f), Color.Transparent), Offset(size.width * .18f, size.height * .2f), radius), radius, Offset(size.width * .18f, size.height * .2f))
            drawCircle(Brush.radialGradient(listOf(other.copy(alpha = .64f), Color.Transparent), Offset(size.width * .82f, size.height * .84f), radius), radius, Offset(size.width * .82f, size.height * .84f))
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = .45f), Color.Black.copy(alpha = .10f), Color.Black.copy(alpha = .34f)),
        )))
    }
}

private fun replayYearTransition(slide: ReplayYearSlide, forward: Boolean, reduceMotion: Boolean): ContentTransform {
    if (reduceMotion) return fadeIn(tween(220)) togetherWith fadeOut(tween(180))
    val enter = 600
    val exit = 600
    return when (slide.ordinal % 3) {
        // The reel's portal: outgoing card pushes toward the lens, next card opens from a small iris.
        0 -> (scaleIn(tween(enter), initialScale = if (forward) .65f else 1.35f) + fadeIn(tween(enter))) togetherWith
            (scaleOut(tween(exit), targetScale = if (forward) 1.35f else .65f) + fadeOut(tween(exit)))
        // The cube turn is represented by a narrow horizontal hinge and a counter-sliding face.
        1 -> (slideInHorizontally(tween(enter)) { if (forward) it / 2 else -it / 2 } + scaleIn(tween(enter), initialScale = .88f) + fadeIn(tween(enter))) togetherWith
            (slideOutHorizontally(tween(exit)) { if (forward) -it / 2 else it / 2 } + scaleOut(tween(exit), targetScale = .88f) + fadeOut(tween(exit)))
        // Vertical whip, with a short blur-like scale squeeze at the cut.
        else -> (slideInVertically(tween(enter)) { if (forward) it else -it } + scaleIn(tween(enter), initialScale = .96f) + fadeIn(tween(enter))) togetherWith
            (slideOutVertically(tween(exit)) { if (forward) -it else it } + scaleOut(tween(exit), targetScale = 1.04f) + fadeOut(tween(exit)))
    }
}

private fun replayCoverForSlide(story: ReplayYearStory, slide: ReplayYearSlide): String? = when (slide) {
    ReplayYearSlide.TOP_ARTIST, ReplayYearSlide.TOP_ARTISTS -> story.summary.topArtists.firstOrNull()?.artworkUrl
    ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> story.summary.topSongs.firstOrNull()?.artworkUrl
    ReplayYearSlide.TOP_ALBUMS -> story.summary.topAlbums.firstOrNull()?.artworkUrl
    ReplayYearSlide.MONTHS -> story.monthTops.firstOrNull()?.item?.artworkUrl
    ReplayYearSlide.BUSIEST_DAY -> story.busiestDaySong?.artworkUrl
    else -> story.summary.topSongs.firstOrNull()?.artworkUrl ?: story.summary.topArtists.firstOrNull()?.artworkUrl
}

private fun replayFallbackPalette(slide: ReplayYearSlide): List<Color> = when (slide.ordinal % 6) {
    0 -> listOf(Color(0xFF3A167B), Color(0xFFC12772), Color(0xFF071B45), Color(0xFF201339))
    1 -> listOf(Color(0xFFBA283D), Color(0xFFFF8B42), Color(0xFF36124C), Color(0xFF25152E))
    2 -> listOf(Color(0xFF0B6A81), Color(0xFF2359A8), Color(0xFF101534), Color(0xFF12172E))
    3 -> listOf(Color(0xFF0E8065), Color(0xFF17A6B7), Color(0xFF36166C), Color(0xFF141B33))
    4 -> listOf(Color(0xFF8026B1), Color(0xFFE34686), Color(0xFF28154C), Color(0xFF1B1436))
    else -> listOf(Color(0xFFB97516), Color(0xFFD7414B), Color(0xFF3B234D), Color(0xFF1D1937))
}

private fun rotateReplayColors(colors: List<Color>, degrees: Float): List<Color> =
    if (degrees == 0f) colors else colors.map { color ->
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color.toArgb(), hsl)
        hsl[0] = (hsl[0] + degrees) % 360f
        Color(ColorUtils.HSLToColor(hsl))
    }

private fun liftReplayColor(color: Color): Color = Color(
    red = (color.red * .58f + .42f).coerceAtMost(1f),
    green = (color.green * .58f + .42f).coerceAtMost(1f),
    blue = (color.blue * .58f + .42f).coerceAtMost(1f),
)

private fun Color?.orEmptyColor(): Color = this ?: Color(0xFF10121C)

private fun replayRecordFor(story: ReplayYearStory, slide: ReplayYearSlide): ReplayListen? {
    val ranked = when (slide) {
        ReplayYearSlide.TOP_ARTIST, ReplayYearSlide.TOP_ARTISTS -> story.summary.topArtists.firstOrNull()
        ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> story.summary.topSongs.firstOrNull()
        ReplayYearSlide.TOP_ALBUMS -> story.summary.topAlbums.firstOrNull()
        ReplayYearSlide.BUSIEST_DAY -> story.busiestDaySong
        ReplayYearSlide.MONTHS -> story.monthTops.firstOrNull()?.item
        else -> story.summary.topSongs.firstOrNull()
    }
    if (ranked != null) {
        story.records.firstOrNull { record ->
            record.title.equals(ranked.name, ignoreCase = true) ||
                record.albumTitle.equals(ranked.name, ignoreCase = true) ||
                record.artistNames.any { it.equals(ranked.name, ignoreCase = true) }
        }?.let { return it }
    }
    return story.records.firstOrNull()
}
