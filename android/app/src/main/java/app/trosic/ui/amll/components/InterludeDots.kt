package app.trosic.ui.amll.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

// Exact bezier curves & timing constants from AMLL packages/core/src/lyric-player/base/interlude-dots.ts
private const val DOT3_TRAILING_MS = 750f
private const val EXIT_PHASE1_MS = 750f
private const val EXIT_PHASE2_MS = 250f
private const val EXIT_TOTAL_MS = EXIT_PHASE1_MS + EXIT_PHASE2_MS
private const val EXIT_FADE_MS = 250f
private const val ENTER_HOLD_MS = 300f
private const val ENTER_FADE_MS = 180f
private const val DOT_ENTER_FADE_MS = 750f
private const val DOT_ENTER_STAGGER_MS = 80f
private const val DOT_ENTER_TOTAL_MS = 2 * DOT_ENTER_STAGGER_MS + DOT_ENTER_FADE_MS
private const val BREATHE_BASE_PERIOD_MS = 4000f
private const val FALLBACK_HOLD_THRESHOLD_MS = 3000f
private const val BREATHE_MAX_SCALE = 1.25f
private const val BREATHE_MIN_SCALE = 0.4f
private const val DOT_INACTIVE_OPACITY = 0.2f
private const val DOT_ACTIVE_OPACITY = 0.9f

private val lightingEasing = CubicBezierEasing(0.56f, 0.01f, 0.45f, 1f)
private val enterFadeEasing = CubicBezierEasing(0.59f, 0.02f, 0.07f, 1f)
private val exitPhase1Easing = CubicBezierEasing(0.14f, 0.06f, 0.25f, 1f)
private val exitPhase2Easing = CubicBezierEasing(0.29f, 0.03f, 1f, 0.38f)
private val exitFadeEasing = CubicBezierEasing(0.43f, 0.08f, 0.83f, 0.31f)

/**
 * Exact visual & animation port of AMLL InterludeDotsBase + interludeDots CSS.
 * Dot diameter = 0.3em, gap = 0.18em (0.6:1 ratio).
 */
@Composable
fun InterludeDots(
    startMs: Long,
    endMs: Long,
    currentTimeMs: Long,
    dotSize: Dp,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val totalDurationMs = (endMs - startMs).coerceAtLeast(0L).toFloat()
    val elapsedMs = (currentTimeMs - startMs).coerceAtLeast(0L).toFloat()
    val delayEndMs = if (startMs <= 100L) 0f else ENTER_HOLD_MS
    val bodyMs = totalDurationMs - delayEndMs - EXIT_TOTAL_MS

    if (bodyMs < DOT_ENTER_TOTAL_MS || elapsedMs >= totalDurationMs) return

    val bodyEndMs = delayEndMs + bodyMs
    val internalMs = (elapsedMs - delayEndMs).coerceAtLeast(0f)

    val containerOpacity: Float
    val scale: Float
    val dotOpacities: FloatArray

    if (elapsedMs < delayEndMs) {
        containerOpacity = 0f
        scale = 1f
        dotOpacities = floatArrayOf(0f, 0f, 0f)
    } else if (elapsedMs >= bodyEndMs) {
        val exitElapsed = elapsedMs - bodyEndMs
        val fadeT = ((exitElapsed - (EXIT_TOTAL_MS - EXIT_FADE_MS)) / EXIT_FADE_MS).coerceIn(0f, 1f)
        containerOpacity = enterOpacity(internalMs) * (1f - exitFadeEasing.transform(fadeT))
        scale = if (exitElapsed < EXIT_PHASE1_MS) {
            1f + exitPhase1Easing.transform((exitElapsed / EXIT_PHASE1_MS).coerceIn(0f, 1f)) * (BREATHE_MAX_SCALE - 1f)
        } else {
            val phase2T = ((exitElapsed - EXIT_PHASE1_MS) / EXIT_PHASE2_MS).coerceIn(0f, 1f)
            BREATHE_MAX_SCALE - exitPhase2Easing.transform(phase2T) * (BREATHE_MAX_SCALE - BREATHE_MIN_SCALE)
        }
        val dot3Target = if (bodyMs < FALLBACK_HOLD_THRESHOLD_MS) 1f else {
            val segMs = ((bodyMs + DOT3_TRAILING_MS) / 3f).roundToLong().toFloat().coerceAtLeast(1f)
            val d3Dur = (bodyMs - segMs * 2f).coerceAtLeast(0f)
            (d3Dur / segMs).coerceIn(0f, 1f)
        }
        val trailing = (exitElapsed / DOT3_TRAILING_MS).coerceIn(0f, 1f)
        dotOpacities = floatArrayOf(
            dotOpacity(1f) * dotEnterAlpha(0, internalMs),
            dotOpacity(1f) * dotEnterAlpha(1, internalMs),
            dotOpacity(dot3Target + (1f - dot3Target) * trailing) * dotEnterAlpha(2, internalMs),
        )
    } else {
        containerOpacity = enterOpacity(internalMs)
        if (bodyMs < FALLBACK_HOLD_THRESHOLD_MS) {
            scale = 1f
            dotOpacities = floatArrayOf(
                dotOpacity(1f) * dotEnterAlpha(0, internalMs),
                dotOpacity(1f) * dotEnterAlpha(1, internalMs),
                dotOpacity(1f) * dotEnterAlpha(2, internalMs),
            )
        } else {
            val breatheCycles = (bodyMs / BREATHE_BASE_PERIOD_MS).toInt().coerceAtLeast(1)
            val breathePeriod = bodyMs / breatheCycles
            val cycleT = (internalMs % breathePeriod) / breathePeriod
            val progress = breathingProgress(cycleT)
            scale = if (progress <= 0.5f) {
                1f + (progress / 0.5f) * (BREATHE_MAX_SCALE - 1f)
            } else {
                BREATHE_MAX_SCALE - ((progress - 0.5f) / 0.5f) * (BREATHE_MAX_SCALE - 1f)
            }
            val segMs = ((bodyMs + DOT3_TRAILING_MS) / 3f).roundToLong().toFloat().coerceAtLeast(1f)
            val d3Dur = (bodyMs - segMs * 2f).coerceAtLeast(1f)
            val d3Target = (d3Dur / segMs).coerceIn(0f, 1f)

            val f0 = lightingEasing.transform((internalMs / segMs).coerceIn(0f, 1f))
            val f1 = lightingEasing.transform(((internalMs - segMs) / segMs).coerceIn(0f, 1f))
            val f2 = lightingEasing.transform(((internalMs - segMs * 2f) / d3Dur).coerceIn(0f, 1f)) * d3Target

            dotOpacities = floatArrayOf(
                dotOpacity(f0) * dotEnterAlpha(0, internalMs),
                dotOpacity(f1) * dotEnterAlpha(1, internalMs),
                dotOpacity(f2) * dotEnterAlpha(2, internalMs),
            )
        }
    }

    val gap = dotSize * 0.6f
    Row(
        modifier = modifier
            .padding(horizontal = horizontalPadding, vertical = dotSize * 0.9f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = containerOpacity
            },
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer { alpha = dotOpacities[i] }
                    .background(Color.White, CircleShape),
            )
        }
    }
}

private fun breathingProgress(t: Float): Float {
    if (t <= 0f) return 0f
    if (t >= 1f) return 1f
    val angle = 4.0 * PI * t
    val s = sin(angle)
    val c = cos(angle)
    return (t - 0.084 * s + 0.008 * (1.0 - c) + 0.0046 * s * (c - s)).toFloat()
}

private fun dotOpacity(fraction: Float): Float =
    DOT_INACTIVE_OPACITY + (DOT_ACTIVE_OPACITY - DOT_INACTIVE_OPACITY) * fraction.coerceIn(0f, 1f)

private fun enterOpacity(internalMs: Float): Float =
    enterFadeEasing.transform((internalMs / ENTER_FADE_MS).coerceIn(0f, 1f))

private fun dotEnterAlpha(index: Int, internalMs: Float): Float {
    val t = ((internalMs - index * DOT_ENTER_STAGGER_MS) / DOT_ENTER_FADE_MS).coerceIn(0f, 1f)
    return t * t
}
