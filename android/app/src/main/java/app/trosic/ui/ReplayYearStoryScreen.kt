package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

private const val STORY_ASPECT = 9f / 16f
private const val BACK_ZONE = 0.32f
private const val SWIPE_DP = 72f

@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    onShare: (ReplayYearStory, ReplayYearSlide, (Boolean) -> Unit) -> Unit,
    onPlayRecord: (ReplayListen?) -> Unit,
    onPauseRecord: () -> Unit = {},
    onResumeRecord: () -> Unit = {},
    hapticsEnabled: Boolean = true,
) {
    val reduceMotion = LocalReduceMotion.current
    var index by remember(story) { mutableIntStateOf(0) }
    var progress by remember(story) { mutableFloatStateOf(0f) }
    var held by remember(story) { mutableStateOf(false) }
    var muted by remember(story) { mutableStateOf(false) }
    var forward by remember(story) { mutableStateOf(true) }
    var completed by remember(story) { mutableStateOf(false) }
    var sharePending by remember(story) { mutableStateOf(false) }
    var shareWasPaused by remember(story) { mutableStateOf(false) }
    var sharePreparing by remember(story) { mutableStateOf(false) }
    var shareFailed by remember(story) { mutableStateOf(false) }
    val slide = story.slides[index.coerceIn(0, story.slides.lastIndex)]
    val timeline = slide.timeline
    val pageDurationMs = timeline.pageDurationMs.toFloat()
    val haptics = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val hidden = !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val swipeThresholdPx = with(LocalDensity.current) { SWIPE_DP.dp.toPx() }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> if (sharePending) shareWasPaused = true
                Lifecycle.Event.ON_RESUME -> if (sharePending && shareWasPaused) {
                    sharePending = false
                    shareWasPaused = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(onPauseRecord) {
        onDispose { onPauseRecord() }
    }

    fun goTo(target: Int) {
        if (target !in story.slides.indices) return
        forward = target > index
        progress = 0f
        completed = false
        index = target
    }

    fun step(ahead: Boolean) {
        if (ahead && index == story.slides.lastIndex) return
        goTo(index + if (ahead) 1 else -1)
    }

    fun beginShare() {
        sharePending = true
        shareWasPaused = false
        sharePreparing = true
        shareFailed = false
        onShare(story, slide) { success ->
            sharePreparing = false
            shareFailed = !success
        }
    }

    BackHandler(onBack = onClose)

    LaunchedEffect(index, story, muted) {
        val relevant = replayRecordFor(story, slide)
        onPlayRecord(if (muted) null else relevant)
    }
    LaunchedEffect(held, hidden, sharePending) {
        if (held || hidden || sharePending) onPauseRecord() else onResumeRecord()
    }

    val beats = remember(index) { HapticBeats() }
    LaunchedEffect(index, beats, hapticsEnabled, reduceMotion, timeline) {
        var last = -1f
        snapshotFlow { progress * pageDurationMs }.collect { now ->
            val cue = beats.strongestBetween(last, now)
            last = now
            if (hapticsEnabled && !reduceMotion && cue != null) {
                haptics.performHapticFeedback(
                    if (cue == Haptic.Slam) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                )
            }
        }
    }

    LaunchedEffect(index, held, hidden, sharePending, completed, story, timeline) {
        if (held || hidden || sharePending || completed) return@LaunchedEffect
        val remaining = ((1f - progress) * pageDurationMs).toInt().coerceAtLeast(0)
        animate(progress, 1f, animationSpec = tween(remaining, easing = LinearEasing)) { value, _ -> progress = value }
        if (index == story.slides.lastIndex) {
            progress = 1f
            completed = true
        } else {
            goTo(index + 1)
        }
    }

    val art = remember(slide, story) { replayCoverForSlide(story, slide) }
    val context = LocalContext.current
    val nextSlide = story.slides.getOrNull(index + 1)
    val preloadUrls = remember(story, index) {
        (replayArtworkForSlide(story, slide) + nextSlide?.let { replayArtworkForSlide(story, it).orEmpty() }.orEmpty())
            .filter(String::isNotBlank).distinct().take(8)
    }
    LaunchedEffect(preloadUrls, context) {
        val loader = SingletonImageLoader.get(context)
        coroutineScope {
            preloadUrls.map { url ->
                async(Dispatchers.IO) {
                    try {
                        loader.execute(ImageRequest.Builder(context).data(url).size(480, 480).allowHardware(false).build())
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A failed prefetch is ordinary; ReplayArt keeps its branded fallback.
                    }
                }
            }.awaitAll()
        }
    }
    val sampled = rememberCoverPalette(art)
    val visualSpec = slide.visualSpec
    val colors = remember(sampled, slide, visualSpec.hueShiftDegrees) {
        val fallback = visualSpec.fallbackArgb.map { Color(it.toInt()) }
        (sampled?.ambientColors() ?: fallback).let { rotateReplayColors(it, visualSpec.hueShiftDegrees) }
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
                                onDragEnd = { if (abs(dragged) > swipeThresholdPx) step(ahead = dragged < 0f) },
                                onDragCancel = { dragged = 0f },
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
                        val shownSlide = story.slides[shown]
                        val shownDuration = shownSlide.timeline.pageDurationMs.toFloat()
                        val lastSeen = remember { floatArrayOf(0f) }
                        val clock = remember(shown, isLive, reduceMotion, beats, shownDuration) {
                            SlideClock(
                                elapsed = {
                                    if (reduceMotion) shownDuration
                                    else if (isLive) (progress * shownDuration).also { lastSeen[0] = it }
                                    else lastSeen[0]
                                },
                                reduceMotion = reduceMotion,
                                beats = if (isLive) beats else null,
                            )
                        }
                        androidx.compose.runtime.CompositionLocalProvider(LocalSlideClock provides clock) {
                            ReplayYearSlideContent(
                                story,
                                shownSlide,
                                accent,
                                confetti,
                                enterPortal = isLive && (shown > 0 || !forward),
                            )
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
                if (!completed) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 18.dp)
                            .size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f))
                            .clickable(role = Role.Button, onClick = ::beginShare)
                            .semantics { contentDescription = "Share this Replay card" },
                        contentAlignment = Alignment.Center,
                    ) {
                        TrosicIcon("share", size = 20.dp, tint = Color.White)
                    }
                }
                AnimatedVisibility(
                    visible = completed,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(120)),
                ) {
                    Row(
                        Modifier.padding(bottom = 18.dp).zIndex(20f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = { goTo(0) }) { Text("Replay again", color = Color.White) }
                        TextButton(onClick = ::beginShare) { Text("Share", color = Color.White) }
                        TextButton(onClick = onClose) { Text("Close Replay", color = Color.White) }
                    }
                }
                AnimatedVisibility(
                    visible = sharePending && !hidden,
                    modifier = Modifier.fillMaxSize().zIndex(30f),
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(120)),
                ) {
                    Column(
                        Modifier.fillMaxSize().zIndex(30f).background(Color.Black.copy(alpha = .76f)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            when {
                                sharePreparing -> "Preparing your share card…"
                                shareFailed -> "Couldn’t prepare the share card"
                                else -> "Replay paused"
                            },
                            style = TrosicType.fullTitle.copy(color = Color.White),
                        )
                        if (shareFailed) {
                            TextButton(onClick = ::beginShare) { Text("Try again", color = Color.White) }
                        }
                        TextButton(onClick = {
                            sharePending = false
                            shareWasPaused = false
                            sharePreparing = false
                            shareFailed = false
                        }) {
                            Text("Continue Replay", color = Color.White)
                        }
                    }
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
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMute)
                    .semantics { contentDescription = if (muted) "Unmute Replay" else "Mute Replay" },
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon(if (muted) "volume_off" else "volume_up", size = 22.dp, tint = Color.White)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose)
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
    // The Python reel uses a single 600 ms portal cut: the outgoing card pushes
    // toward the lens while the incoming scene opens from a smaller scale.
    val duration = slide.timeline.exitMs.toInt()
    return (scaleIn(tween(duration), initialScale = if (forward) .82f else 1.35f) + fadeIn(tween(duration))) togetherWith
        (scaleOut(tween(duration), targetScale = if (forward) 1.35f else .82f) + fadeOut(tween(duration)))
}

private fun replayCoverForSlide(story: ReplayYearStory, slide: ReplayYearSlide): String? = when (slide) {
    ReplayYearSlide.TOP_ARTIST, ReplayYearSlide.TOP_ARTISTS -> story.summary.topArtists.firstOrNull()?.artworkUrl
    ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> story.summary.topSongs.firstOrNull()?.artworkUrl
    ReplayYearSlide.TOP_ALBUMS -> story.summary.topAlbums.firstOrNull()?.artworkUrl
    ReplayYearSlide.MONTHS -> story.monthTops.firstOrNull()?.item?.artworkUrl
    ReplayYearSlide.BUSIEST_DAY -> story.busiestDaySong?.artworkUrl
    else -> story.summary.topSongs.firstOrNull()?.artworkUrl ?: story.summary.topArtists.firstOrNull()?.artworkUrl
}

private fun replayArtworkForSlide(story: ReplayYearStory, slide: ReplayYearSlide): List<String> = when (slide) {
    ReplayYearSlide.OPENER -> story.summary.topSongs.mapNotNull { it.artworkUrl } + story.summary.topAlbums.mapNotNull { it.artworkUrl }
    ReplayYearSlide.BUSIEST_DAY -> listOfNotNull(story.busiestDaySong?.artworkUrl)
    ReplayYearSlide.TOP_ARTIST, ReplayYearSlide.TOP_ARTISTS -> story.summary.topArtists.mapNotNull { it.artworkUrl }
    ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> story.summary.topSongs.mapNotNull { it.artworkUrl }
    ReplayYearSlide.TOP_ALBUMS -> story.summary.topAlbums.mapNotNull { it.artworkUrl }
    ReplayYearSlide.MONTHS -> story.monthTops.mapNotNull { it.item.artworkUrl }
    ReplayYearSlide.DISCOVERY -> story.summary.topSongs.mapNotNull { it.artworkUrl } + story.summary.topAlbums.mapNotNull { it.artworkUrl }
    ReplayYearSlide.MINUTES, ReplayYearSlide.LISTENING_HOURS, ReplayYearSlide.TOP_GENRE, ReplayYearSlide.SUMMARY ->
        listOfNotNull(story.summary.topSongs.firstOrNull()?.artworkUrl, story.summary.topArtists.firstOrNull()?.artworkUrl)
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
