package app.trosic.ui.amll.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricSettings
import app.trosic.ui.amll.graphics.AmllSpring
import app.trosic.ui.amll.graphics.AmllSpringPolicy
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Fullscreen AMLL LyricPlayer stage mirroring:
 * - packages/core/src/lyric-player/base/index.ts (layout, focus, blur, opacity, interlude)
 * - packages/core/src/lyric-player/base/spring.ts (analytical damped spring scroll physics)
 * - packages/react-full/src/layout/vertical.module.css (top/bottom gradient mask fade)
 */
@Composable
fun LyricPlayer(
    groups: List<LyricGroup>,
    creditLine: String,
    currentTimeMs: Long,
    isPlaying: Boolean,
    settings: LyricSettings,
    onSeek: (Long) -> Unit,
    onBackgroundTap: () -> Unit,
    modifier: Modifier = Modifier,
    onCreditClick: (() -> Unit)? = null,
    lyricColor: Color = Color.White,
    picking: Boolean = false,
    picks: Set<Int> = emptySet(),
    onLineTap: ((Int) -> Unit)? = null,
    onLineLongPress: ((Int) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val horizontalPadding = 20.dp // exact AMLL --lyric-line-padding-x: 20px on narrow screens

    val hasDuetInSong = remember(groups) { groups.any { it.mainLine.isDuet } }

    // Detect active / highlighted group indices
    val activeIndices = remember(groups, currentTimeMs) {
        val set = LinkedHashSet<Int>()
        for (i in groups.indices) {
            val g = groups[i]
            if (currentTimeMs >= g.startTime && currentTimeMs <= g.endTime + 150L) {
                set.add(i)
            }
        }
        set
    }

    val scrollToIndex = remember(groups, currentTimeMs, activeIndices) {
        when {
            activeIndices.isNotEmpty() -> activeIndices.first()
            groups.isEmpty() -> 0
            currentTimeMs < groups.first().startTime -> 0
            else -> {
                var lastStarted = 0
                for (i in groups.indices) {
                    if (groups[i].startTime <= currentTimeMs) lastStarted = i else break
                }
                lastStarted
            }
        }
    }

    val latestHighlightedIndex = if (activeIndices.isNotEmpty()) activeIndices.last() else scrollToIndex

    // Interlude detection (>= 3200ms gap before first line or between consecutive lines)
    val activeInterlude: Triple<Int, Long, Long>? = remember(groups, currentTimeMs) {
        if (groups.isEmpty()) return@remember null
        val firstStart = groups.first().startTime
        if (firstStart >= 3000L && currentTimeMs < firstStart) {
            return@remember Triple(-1, 0L, firstStart)
        }
        for (i in 0 until groups.lastIndex) {
            val gapStart = groups[i].endTime
            val gapEnd = groups[i + 1].startTime
            if (gapEnd - gapStart >= 3800L && currentTimeMs >= gapStart && currentTimeMs < gapEnd) {
                return@remember Triple(i, gapStart, gapEnd)
            }
        }
        null
    }

    val isEndOfSong = groups.isNotEmpty() && currentTimeMs > groups.last().endTime + 600L

    // While picking, the page holds still: the scroll anchor and the interlude
    // anchor freeze where they were when picking began, so the lines under the
    // reader's fingers do not drift away mid-selection as the song plays on.
    var frozenScrollIndex by remember { mutableIntStateOf(-1) }
    var frozenInterludeAnchor by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(picking) {
        if (picking) {
            frozenScrollIndex = scrollToIndex
            frozenInterludeAnchor = activeInterlude?.first
        }
    }
    val effectiveScrollToIndex = if (picking && frozenScrollIndex >= 0) frozenScrollIndex else scrollToIndex

    // Track measured heights for each lyric group + credit line
    val measuredHeights = remember(groups) { mutableStateMapOf<Int, Float>() }
    var bottomLineHeight by remember { mutableFloatStateOf(0f) }

    // Manual touch scroll suspension state (mirrors AMLL ScrollInteractionEngine)
    var isScrollSuspended by remember { mutableStateOf(false) }
    var manualScrollOffset by remember { mutableFloatStateOf(0f) }
    var lastInteractionMs by remember { mutableLongStateOf(0L) }

    // Per-group analytical AMLL spring positions
    val springs = remember(groups) { List(groups.size) { AmllSpring(0f) } }
    val bottomSpring = remember(groups) { AmllSpring(0f) }
    val interludeSpring = remember(groups) { AmllSpring(0f) }
    val renderPositions = remember(groups) { mutableStateMapOf<Int, Float>() }
    var bottomRenderY by remember { mutableFloatStateOf(0f) }
    var interludeRenderY by remember { mutableFloatStateOf(0f) }
    var hasInitializedPositions by remember(groups) { mutableStateOf(false) }
    var prevScrollToIndex by remember(groups) { mutableIntStateOf(-1) }
    var prevInterludeAnchor by remember(groups) { mutableStateOf<Int?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            // Top & bottom fade mask matching AMLL vertical.module.css & horizontal.module.css
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val fadeBrush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.08f to Color.Black,
                    0.90f to Color.Black,
                    1.0f to Color.Transparent,
                )
                drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
            }
            .pointerInput(picking) {
                detectTapGestures(onTap = { if (!picking) onBackgroundTap() })
            }
            .pointerInput(groups) {
                detectVerticalDragGestures(
                    onDragStart = {
                        isScrollSuspended = true
                        lastInteractionMs = System.currentTimeMillis()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        manualScrollOffset -= dragAmount
                        lastInteractionMs = System.currentTimeMillis()
                    },
                )
            },
    ) {
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val defaultLineHeightPx = (containerHeightPx / 6f).coerceAtLeast(with(density) { 64.dp.toPx() })
        val interludeHeightPx = with(density) { (settings.fontSizeSp * 1.3f).dp.toPx() }

        // Compute prefix sums of lyric line heights
        val prefixSums = remember(groups, measuredHeights.size, measuredHeights.values.sum(), defaultLineHeightPx) {
            FloatArray(groups.size + 1).also { arr ->
                var acc = 0f
                for (i in groups.indices) {
                    arr[i] = acc
                    acc += measuredHeights[i] ?: defaultLineHeightPx
                }
                arr[groups.size] = acc
            }
        }
        val totalLyricHeight = prefixSums.lastOrNull() ?: 0f

        val activeInterludeAnchor = if (picking) frozenInterludeAnchor else activeInterlude?.first
        val interludeAdd = if (activeInterludeAnchor != null) interludeHeightPx else 0f

        // Compute focal Y offset matching AMLL layout.ts beginFrame() & focus.ts resolveActiveTarget()
        val focalIndex = if (isEndOfSong && creditLine.isNotBlank()) groups.size else effectiveScrollToIndex
        val focalHeight = when {
            activeInterludeAnchor != null -> interludeHeightPx
            focalIndex == groups.size -> bottomLineHeight.coerceAtLeast(defaultLineHeightPx * 0.5f)
            else -> measuredHeights[focalIndex] ?: defaultLineHeightPx
        }
        val focalTopY = when {
            activeInterludeAnchor != null -> prefixSums[activeInterludeAnchor + 1]
            focalIndex == groups.size -> totalLyricHeight + interludeAdd
            else -> prefixSums[focalIndex]
        }

        val anchorOffset = focalHeight * 0.5f
        val minScroll = -focalTopY
        val maxScroll = max(0f, totalLyricHeight + interludeAdd - focalTopY - containerHeightPx * 0.25f)
        val clampedManualOffset = if (isScrollSuspended) {
            manualScrollOffset.coerceIn(minScroll, maxScroll).also { manualScrollOffset = it }
        } else {
            0f
        }

        val viewportStartY = containerHeightPx * settings.alignPosition - anchorOffset - clampedManualOffset - focalTopY

        // Update analytical spring targets whenever layout shifts
        val isJumping = prevScrollToIndex >= 0 && abs(effectiveScrollToIndex - prevScrollToIndex) > 1
        LaunchedEffect(
            groups,
            effectiveScrollToIndex,
            activeInterludeAnchor,
            isEndOfSong,
            viewportStartY,
            settings.enableSpring,
            isScrollSuspended,
            clampedManualOffset,
        ) {
            val intervalMs = if (effectiveScrollToIndex > 0 && effectiveScrollToIndex < groups.size) {
                (groups[effectiveScrollToIndex].startTime - groups[effectiveScrollToIndex - 1].startTime).toFloat()
            } else {
                null
            }
            val springParams = AmllSpringPolicy.getPosYSpringParams(
                isSeeking = isJumping,
                isInterludeActive = activeInterludeAnchor != null,
                intervalMs = intervalMs,
                isEndOfSong = isEndOfSong,
            )

            var delaySec = 0f
            var baseDelaySec = if (isScrollSuspended || isJumping || !settings.enableSpring) 0f else 0.048f

            for (i in groups.indices) {
                var targetY = viewportStartY + prefixSums[i]
                if (activeInterludeAnchor != null && i > activeInterludeAnchor) {
                    targetY += interludeHeightPx
                }
                val s = springs[i]
                s.updateParams(springParams)
                if (!hasInitializedPositions || isScrollSuspended || !settings.enableSpring) {
                    s.setPosition(targetY)
                    renderPositions[i] = targetY
                } else {
                    s.setTargetPosition(targetY, delaySec)
                }
                if (targetY + (measuredHeights[i] ?: defaultLineHeightPx) >= 0f) {
                    delaySec += baseDelaySec
                    if (i >= effectiveScrollToIndex) {
                        baseDelaySec /= 1.05f
                    }
                }
            }

            val bTargetY = viewportStartY + totalLyricHeight + interludeAdd
            bottomSpring.updateParams(springParams)
            if (!hasInitializedPositions || isScrollSuspended || !settings.enableSpring) {
                bottomSpring.setPosition(bTargetY)
                bottomRenderY = bTargetY
            } else {
                bottomSpring.setTargetPosition(bTargetY, delaySec)
            }

            if (activeInterludeAnchor != null) {
                val iTargetY = viewportStartY + prefixSums[activeInterludeAnchor + 1]
                interludeSpring.updateParams(springParams)
                val shouldSnapInterlude = !hasInitializedPositions || isScrollSuspended || !settings.enableSpring || prevInterludeAnchor != activeInterludeAnchor
                if (shouldSnapInterlude) {
                    interludeSpring.setPosition(iTargetY)
                    interludeRenderY = iTargetY
                } else {
                    interludeSpring.setTargetPosition(iTargetY)
                }
            }

            hasInitializedPositions = true
            prevScrollToIndex = effectiveScrollToIndex
            prevInterludeAnchor = activeInterludeAnchor
        }

        // Advance analytical springs every display frame when spring physics is active
        LaunchedEffect(groups, settings.enableSpring) {
            if (!settings.enableSpring) return@LaunchedEffect
            var lastNanos = 0L
            while (true) {
                withFrameNanos { now ->
                    if (lastNanos == 0L) {
                        lastNanos = now
                        return@withFrameNanos
                    }
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = now
                    for (i in springs.indices) {
                        val s = springs[i]
                        if (!s.isArrived()) {
                            s.update(dt)
                            renderPositions[i] = s.getCurrentPosition()
                        }
                    }
                    if (!bottomSpring.isArrived()) {
                        bottomSpring.update(dt)
                        bottomRenderY = bottomSpring.getCurrentPosition()
                    }
                    if (!interludeSpring.isArrived()) {
                        interludeSpring.update(dt)
                        interludeRenderY = interludeSpring.getCurrentPosition()
                    }
                }
            }
        }

        // Auto-resume alignment after 5s of idle manual scroll while playing —
        // never while picking: snapping back to the live line would move the
        // very lines being chosen.
        LaunchedEffect(isScrollSuspended, lastInteractionMs, isPlaying, picking) {
            if (isScrollSuspended && isPlaying && !picking) {
                kotlinx.coroutines.delay(5000L)
                isScrollSuspended = false
                manualScrollOffset = 0f
            }
        }

        // Interlude Dots (exact AMLL placement above next line, right-aligned for duets)
        if (activeInterlude != null) {
            val nextLineIdx = (activeInterlude.first + 1).coerceIn(0, groups.lastIndex)
            val nextIsDuet = groups.getOrNull(nextLineIdx)?.mainLine?.isDuet == true
            val dotDiameter = (settings.fontSizeSp * 0.30f).dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = interludeRenderY },
                contentAlignment = if (nextIsDuet) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                InterludeDots(
                    startMs = activeInterlude.second,
                    endMs = activeInterlude.third,
                    currentTimeMs = currentTimeMs,
                    dotSize = dotDiameter,
                    horizontalPadding = horizontalPadding,
                )
            }
        }

        // Overscan render window matching AMLL LayoutCalculator overscanPx
        val overscan = 280f
        groups.forEachIndexed { index, group ->
            val y = renderPositions[index] ?: (viewportStartY + prefixSums[index])
            val h = measuredHeights[index] ?: defaultLineHeightPx
            val isInViewport = y <= containerHeightPx + overscan && y + h >= -overscan
            if (!isInViewport) return@forEachIndexed

            val isActive = index in activeIndices || (activeIndices.isEmpty() && index == scrollToIndex && activeInterlude == null)

            // Passed lines retain the configured fade; the live line is always full opacity.
            // While picking nothing hides and nothing blurs: the reader is
            // choosing among all of them, including the ones already sung.
            val targetOpacity = if (
                settings.hidePassedLines && isPlaying && index < effectiveScrollToIndex && !isScrollSuspended && !picking
            ) 0.0f else 1.0f

            // Exact AMLL resolveBlurLevel() (unblurs all lines when user scrolls!)
            val distance = if (index < effectiveScrollToIndex) {
                abs(effectiveScrollToIndex - index) + 1
            } else {
                abs(index - latestHighlightedIndex)
            }
            val rawBlur = if (!settings.enableBlur || isScrollSuspended || isActive || picking) {
                0f
            } else {
                (1f + distance) * 0.8f // narrow viewport factor from base/index.ts
            }

            LyricGroupView(
                group = group,
                currentTimeMs = currentTimeMs,
                isActive = isActive,
                isPlaying = isPlaying,
                blurLevel = rawBlur,
                targetOpacity = targetOpacity,
                hasDuetInSong = hasDuetInSong,
                horizontalPadding = horizontalPadding,
                settings = settings,
                lyricColor = lyricColor,
                picking = picking,
                picked = picking && index in picks,
                onPickTap = onLineTap?.let { handler -> { handler(index) } },
                onPickLongPress = onLineLongPress?.let { handler -> { handler(index) } },
                onClick = {
                    isScrollSuspended = false
                    manualScrollOffset = 0f
                    onSeek(group.startTime)
                },
                modifier = Modifier
                    .onSizeChanged { size ->
                        val fH = size.height.toFloat()
                        if (fH > 0f && abs((measuredHeights[index] ?: 0f) - fH) > 1f) {
                            measuredHeights[index] = fH
                        }
                    }
                    .graphicsLayer {
                        translationY = y
                    },
            )
        }

        // Bottom credit line matching AMLL .bottomLine
        if (creditLine.isNotBlank()) {
            val isCreditInView = bottomRenderY <= containerHeightPx + overscan && bottomRenderY + bottomLineHeight >= -overscan
            if (isCreditInView) {
                val creditFontSp = max(settings.fontSizeSp * 0.56f, 11f)
                Text(
                    text = creditLine,
                    style = TextStyle(
                        color = lyricColor.copy(alpha = if (isEndOfSong) 0.85f else 0.22f),
                        fontSize = creditFontSp.sp,
                        lineHeight = (creditFontSp * 1.6f).sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 18.dp)
                        .clickable(enabled = onCreditClick != null) { onCreditClick?.invoke() }
                        .onSizeChanged { bottomLineHeight = it.height.toFloat() }
                        .graphicsLayer { translationY = bottomRenderY },
                )
            }
        }

        // Floating "Sync" pill shown only when user manually scrolls away
        AnimatedVisibility(
            visible = isScrollSuspended,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x66121217))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
                    .clickable {
                        isScrollSuspended = false
                        manualScrollOffset = 0f
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("↻", color = Color.White, fontSize = 16.sp)
                Text(
                    text = "Sync",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
