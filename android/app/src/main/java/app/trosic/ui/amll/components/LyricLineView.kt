package app.trosic.ui.amll.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.LyricLine
import app.trosic.ui.amll.model.LyricSettings
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders a single AMLL lyric group (optional background vocal + main line + translation + romanization)
 * matching packages/core/src/styles/lyric-player.module.css and dom/animation/ exact specs.
 */
@Composable
fun LyricGroupView(
    group: LyricGroup,
    currentTimeMs: Long,
    isActive: Boolean,
    isPlaying: Boolean,
    blurLevel: Float,
    targetOpacity: Float,
    hasDuetInSong: Boolean,
    horizontalPadding: Dp,
    settings: LyricSettings,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    lyricColor: Color = Color.White,
    picking: Boolean = false,
    picked: Boolean = false,
    onPickTap: (() -> Unit)? = null,
    onPickLongPress: (() -> Unit)? = null,
) {
    val isDuet = group.mainLine.isDuet
    val shouldBgFirst = !settings.alwaysPostpositionBg && group.isBgFirst

    // Scale mirrors AMLL group.ts: inactive main line = 0.97 when playing & enableScale
    val targetScale = if (!isActive && isPlaying && settings.enableScale) 0.97f else 1.0f
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (settings.enableSpring) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 320)
        },
        label = "lineScale",
    )

    // Smooth opacity transition mirroring lyric-player.module.css opacity 0.4s ease
    val animatedOpacity by animateFloatAsState(
        targetValue = targetOpacity,
        animationSpec = tween(durationMillis = 350),
        label = "lineOpacity",
    )

    // Smooth blur level capped at 5 like AMLL lyric-group.ts Math.min(5, this.blur)
    val cappedBlur = min(5f, blurLevel)
    val animatedBlur by animateFloatAsState(
        targetValue = cappedBlur,
        animationSpec = tween(durationMillis = 300),
        label = "lineBlur",
    )

    val alignment = if (isDuet) Alignment.End else Alignment.Start
    val textAlign = if (isDuet) TextAlign.End else TextAlign.Start
    val pivot = if (isDuet) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)

    // Duet horizontal padding mirrors lyric-player.module.css: 15% opposite padding
    val duetPadStart = if (hasDuetInSong && isDuet) 44.dp else 0.dp
    val duetPadEnd = if (hasDuetInSong && !isDuet) 44.dp else 0.dp

    // On API < 31 where Modifier.blur is unsupported, use subtle extra alpha falloff
    val compatAlphaFactor = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !isActive && settings.enableBlur) {
        (1f - animatedBlur * 0.08f).coerceIn(0.45f, 1f)
    } else {
        1f
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && animatedBlur > 0.15f) {
        Modifier.blur((animatedBlur * 0.75f).dp)
    } else {
        Modifier
    }

    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding * 0.5f)
            .then(
                if (picked) Modifier.background(Color.White.copy(alpha = 0.13f), RoundedCornerShape(10.dp))
                else Modifier,
            )
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (onPickLongPress != null) {
                    // Pick mode attached: a tap toggles the line while picking, a
                    // long-press starts picking (or toggles) from the player.
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = Color.White.copy(alpha = 0.25f)),
                        onClick = { if (picking) onPickTap?.invoke() else onClick() },
                        onLongClick = onPickLongPress,
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = Color.White.copy(alpha = 0.25f)),
                        onClick = onClick,
                    )
                },
            )
            .padding(horizontal = horizontalPadding * 0.5f, vertical = 10.dp)
            .padding(start = duetPadStart, end = duetPadEnd)
            .graphicsLayer {
                alpha = animatedOpacity * compatAlphaFactor * if (picking && !picked) 0.55f else 1f
                scaleX = animatedScale
                scaleY = animatedScale
                transformOrigin = pivot
            }
            .then(blurModifier),
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val bgLine = group.bgLine
        val showBg = bgLine != null && (isActive || !isPlaying)

        if (bgLine != null && shouldBgFirst) {
            AnimatedVisibility(
                visible = showBg,
                enter = fadeIn(tween(280)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(260)) + shrinkVertically(shrinkTowards = Alignment.Bottom),
            ) {
                BackgroundVocalRow(
                    line = bgLine,
                    currentTimeMs = currentTimeMs,
                    isActive = isActive,
                    isDuet = isDuet,
                    settings = settings,
                    lyricColor = lyricColor,
                )
            }
        }

        // Main lyric line
        KaraokeWordsLine(
            line = group.mainLine,
            currentTimeMs = currentTimeMs,
            isActive = isActive,
            isBg = false,
            isDuet = isDuet,
            lyricColor = lyricColor,
            fontSizeSp = settings.fontSizeSp,
            wordFadeWidth = settings.wordFadeWidth,
            textAlign = textAlign,
        )

        // Translation sub-line (exact AMLL 0.5em min 10sp, line-height 1.5em, opacity 0.3 base)
        if (settings.showTranslation && group.mainLine.translatedLyric.isNotBlank()) {
            val transFontSp = max(settings.fontSizeSp * 0.5f, 10f)
            val transAlpha by animateFloatAsState(
                targetValue = if (isActive) 0.56f else 0.30f,
                animationSpec = tween(260),
                label = "transAlpha",
            )
            Text(
                text = group.mainLine.translatedLyric,
                style = TextStyle(
                    color = lyricColor.copy(alpha = transAlpha),
                    fontSize = transFontSp.sp,
                    lineHeight = (transFontSp * 1.45f).sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = textAlign,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }

        // Romanization sub-line (exact AMLL 0.5em min 10sp, line-height 1.5em, opacity 0.3 base)
        if (settings.showRomanization && group.mainLine.romanLyric.isNotBlank()) {
            val romanFontSp = max(settings.fontSizeSp * 0.45f, 10f)
            val romanAlpha by animateFloatAsState(
                targetValue = if (isActive) 0.46f else 0.25f,
                animationSpec = tween(260),
                label = "romanAlpha",
            )
            Text(
                text = group.mainLine.romanLyric,
                style = TextStyle(
                    color = lyricColor.copy(alpha = romanAlpha),
                    fontSize = romanFontSp.sp,
                    lineHeight = (romanFontSp * 1.4f).sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = textAlign,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (bgLine != null && !shouldBgFirst) {
            AnimatedVisibility(
                visible = showBg,
                enter = fadeIn(tween(280)) + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut(tween(260)) + shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                BackgroundVocalRow(
                    line = bgLine,
                    currentTimeMs = currentTimeMs,
                    isActive = isActive,
                    isDuet = isDuet,
                    settings = settings,
                    lyricColor = lyricColor,
                )
            }
        }
    }
}

@Composable
private fun BackgroundVocalRow(
    line: LyricLine,
    currentTimeMs: Long,
    isActive: Boolean,
    isDuet: Boolean,
    settings: LyricSettings,
    lyricColor: Color,
) {
    // Exact AMLL --amll-lp-bg-line-scale: 0.7, min 10sp
    val bgFontSp = max(settings.fontSizeSp * 0.7f, 10f)
    val targetBgScale = if (isActive) 1.0f else 0.8f
    val bgScale by animateFloatAsState(
        targetValue = targetBgScale,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 120f),
        label = "bgScale",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = 0.40f
                scaleX = bgScale
                scaleY = bgScale
                transformOrigin = if (isDuet) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
            },
        horizontalAlignment = if (isDuet) Alignment.End else Alignment.Start,
    ) {
        KaraokeWordsLine(
            line = line,
            currentTimeMs = currentTimeMs,
            isActive = isActive,
            isBg = true,
            isDuet = isDuet,
            lyricColor = lyricColor,
            fontSizeSp = bgFontSp,
            wordFadeWidth = settings.wordFadeWidth,
            textAlign = if (isDuet) TextAlign.End else TextAlign.Start,
        )
    }
}

/**
 * Word-by-word karaoke gradient mask sweep matching AMLL:
 * - Active line bright portion: alpha = 1.0
 * - Active line unsung portion: alpha = 0.40 (--dark-mask-alpha: 0.4)
 * - Inactive line uniform dim: alpha = 0.20 (.lyricMainLineDim)
 * - Subtle float-up (-0.05em main, -0.10em BG) + held-word emphasis glow & scale
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeWordsLine(
    line: LyricLine,
    currentTimeMs: Long,
    isActive: Boolean,
    isBg: Boolean,
    isDuet: Boolean,
    lyricColor: Color,
    fontSizeSp: Float,
    wordFadeWidth: Float,
    textAlign: TextAlign,
) {
    val density = LocalDensity.current
    val fontSizePx = with(density) { fontSizeSp.sp.toPx() }
    val lineHeightSp = (fontSizeSp * 1.18f).sp
    val arrangement = if (isDuet) Arrangement.End else Arrangement.Start

    // Fast path for inactive lines (mirrors AMLL LineBrightness single-layer dim copy!)
    if (!isActive) {
        Text(
            text = line.fullText,
            style = TextStyle(
                color = lyricColor.copy(alpha = 0.20f),
                fontSize = fontSizeSp.sp,
                lineHeight = lineHeightSp,
                fontWeight = if (isBg) FontWeight.SemiBold else FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                textAlign = textAlign,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }

    val fullyBrightMainLine = isActive && !isBg
    val activeLineShadow = if (fullyBrightMainLine) {
        Shadow(
            color = Color.Black.copy(alpha = 0.48f),
            offset = Offset(0f, with(density) { 1.5.dp.toPx() }),
            blurRadius = with(density) { 4.dp.toPx() },
        )
    } else {
        null
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = arrangement,
        verticalArrangement = Arrangement.Center,
    ) {
        val lastIdx = line.words.lastIndex
        line.words.forEachIndexed { idx, word ->
            val durationMs = max(1L, word.endTime - word.startTime).toFloat()
            val rawProgress = ((currentTimeMs - word.startTime).toFloat() / durationMs)
            val progress = rawProgress.coerceIn(0f, 1f)

            // Exact float-up from AMLL float/index.ts (-0.05em, doubled for BG)
            val maxUp = fontSizePx * (if (isBg) 0.10f else 0.05f)
            val floatProgress = (1f - (1f - progress) * (1f - progress))
            val floatY = -maxUp * floatProgress

            // Emphasis glow & subtle scale for long held words (>= 900ms), mirroring emphasize/index.ts
            val isLastWord = idx == lastIdx
            val shouldEmphasize = !isBg && durationMs >= 900f && word.word.trim().isNotEmpty()
            var empScale = 1f
            var glowAlpha = 0f
            var glowBlur = 0f
            var empOffsetY = 0f

            if (shouldEmphasize && rawProgress > 0f && rawProgress < 1.35f) {
                val empX = (rawProgress / 1.15f).coerceIn(0f, 1f)
                val pulse = sin(empX * PI).toFloat()
                val du = max(1000f, durationMs)
                var amount = du / 2000f
                amount = if (amount > 1f) sqrt(amount) else amount.pow(3)
                var blurAmt = du / 3000f
                blurAmt = if (blurAmt > 1f) sqrt(blurAmt) else blurAmt.pow(3)
                amount *= 0.6f
                blurAmt *= 0.5f
                if (isLastWord) {
                    amount *= 1.55f
                    blurAmt *= 1.45f
                }
                amount = min(1.2f, amount)
                blurAmt = min(0.8f, blurAmt)

                empScale = 1f + pulse * 0.07f * amount
                empOffsetY = -pulse * fontSizePx * 0.025f * amount
                glowAlpha = pulse * blurAmt * 0.72f
                glowBlur = min(0.32f, blurAmt * 0.32f) * fontSizePx
            }

            // Fade edge width proportional to AMLL wordFadeWidth (0.5 default = half em)
            val softWidthFraction = (wordFadeWidth * 0.42f).coerceIn(0.06f, 0.75f)
            val sweepStart = progress * (1f + softWidthFraction) - softWidthFraction
            val sweepEnd = sweepStart + softWidthFraction

            val maskModifier = when {
                fullyBrightMainLine -> Modifier
                progress <= 0f -> Modifier.graphicsLayer { alpha = 0.40f }
                progress >= 1f -> Modifier
                else -> Modifier
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val w = size.width.coerceAtLeast(1f)
                        val startX = sweepStart * w
                        val endX = sweepEnd * w
                        val brush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = 1.0f),
                                1.0f to Color.White.copy(alpha = 0.40f),
                            ),
                            startX = startX,
                            endX = endX.coerceAtLeast(startX + 1f),
                        )
                        drawRect(brush = brush, blendMode = BlendMode.DstIn)
                    }
            }

            Text(
                text = word.word,
                style = TextStyle(
                    color = if (fullyBrightMainLine) Color.White else lyricColor,
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    fontWeight = if (isBg) FontWeight.SemiBold else FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    shadow = activeLineShadow ?: if (glowAlpha > 0.01f) {
                        Shadow(
                            color = lyricColor.copy(alpha = glowAlpha),
                            offset = Offset.Zero,
                            blurRadius = glowBlur,
                        )
                    } else {
                        null
                    },
                ),
                modifier = Modifier
                    .graphicsLayer {
                        translationY = floatY + empOffsetY
                        scaleX = empScale
                        scaleY = empScale
                    }
                    .then(maskModifier),
            )
        }
    }
}
