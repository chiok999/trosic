package app.trosic.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import app.trosic.R
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.sin

private val WelcomePalettes = listOf(
    listOf(Color(0xFFFA2D48), Color(0xFF7B2FF7), Color(0xFFFF7A45), Color(0xFF2E1A8A)),
    listOf(Color(0xFFFF4E8A), Color(0xFFFF9A3C), Color(0xFFE0245E), Color(0xFF6A1B9A)),
    listOf(Color(0xFF1E88E5), Color(0xFF00BFA5), Color(0xFF5E35B1), Color(0xFF0D47A1)),
    listOf(Color(0xFF00C853), Color(0xFF00B8D4), Color(0xFF7C4DFF), Color(0xFF1A237E)),
    listOf(Color(0xFFD500F9), Color(0xFFFF4081), Color(0xFF651FFF), Color(0xFF4A148C)),
    listOf(Color(0xFFFFB300), Color(0xFFFF5252), Color(0xFFF06292), Color(0xFF6D2E46)),
)

@Composable
internal fun ReplayYearButton(year: Int, onClick: () -> Unit) {
    val accessibilityLabel = stringResource(R.string.replay_open_accessibility, year)
    val reduceMotion = LocalReduceMotion.current
    val transition = rememberInfiniteTransition(label = "replay-year-roll")
    val clock = transition.animateFloat(
        initialValue = 0f,
        targetValue = if (reduceMotion) 0f else 2400f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "replay-year-clock",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        Modifier.height(34.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFB52F61), Color(0xFF6F35B8), Color(0xFF1B7C91))))
            .drawBehind {
                if (!reduceMotion) {
                    val loopTime = clock.value
                    val center = loopTime / 2400f * size.width
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.34f), Color.Transparent),
                            Offset(center - Spacing.step18.toPx(), 0f),
                            Offset(center + Spacing.step18.toPx(), size.height),
                        ),
                    )
                }
            }
            .graphicsLayer {
                val loopTime = clock.value
                val pulse = if (reduceMotion) 0f else sin(loopTime / 2400f * 2f * Math.PI).toFloat() * 0.025f
                val scale = if (pressed) 0.96f else 1f + pulse
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = accessibilityLabel }
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val label = "REPLAY ’${(year % 100).toString().padStart(2, '0')}"
        label.forEachIndexed { index, char ->
            Text(
                char.toString(),
                Modifier.graphicsLayer {
                    val loopTime = clock.value
                    val glyphTime = ((loopTime - index * 52f) % 2400f + 2400f) % 2400f
                    val enter = (glyphTime / 420f).coerceIn(0f, 1f)
                    val from = if (index % 2 == 0) -1f else 1f
                    if (!reduceMotion && glyphTime < 420f) {
                        translationY = from * size.height * (1f - enter) * 0.9f
                        alpha = enter
                        val scale = 0.82f + enter * 0.18f + sin(enter * Math.PI).toFloat() * 0.06f
                        scaleX = scale
                        scaleY = scale
                    }
                },
                color = Color.White,
                style = TrosicType.chip,

                letterSpacing = 0.15.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(4.dp))
        TrosicIcon(
            "play",
            modifier = Modifier.graphicsLayer {
                val pulse = if (reduceMotion) 0f else sin(clock.value / 2400f * 2f * Math.PI).toFloat() * 0.1f
                scaleX = 1f + pulse
                scaleY = 1f + pulse
            },
            size = 13.dp,
            tint = Color.White,
            filled = true,
        )
    }
}

@Composable
internal fun AnimatedWelcomeGradient(modifier: Modifier = Modifier, motion: Boolean) {
    val transition = rememberInfiniteTransition(label = "welcome-mesh")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motion) WelcomePalettes.size.toFloat() else 0f,
        animationSpec = infiniteRepeatable(
            tween(WelcomePalettes.size * 3600, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "welcome-palette-cycle",
    )
    val driftState = transition.animateFloat(
        initialValue = if (motion) -0.3f else 0.5f,
        targetValue = if (motion) 1.3f else 0.5f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse),
        label = "welcome-mesh-drift",
    )
    Box(
        modifier.fillMaxSize().drawBehind {
            val phase = phaseState.value
            val index = floor(phase).toInt().coerceIn(0, WelcomePalettes.lastIndex)
            val blend = phase - index
            val first = WelcomePalettes[index]
            val second = WelcomePalettes[(index + 1) % WelcomePalettes.size]
            val colors = first.indices.map { lerp(first[it], second[it], blend) }
            val drift = driftState.value
            drawRect(Brush.linearGradient(colors, Offset(size.width * (0.15f + drift * 0.2f), 0f), Offset(size.width * (0.85f - drift * 0.2f), size.height)))
            val radius = size.minDimension * 0.75f
            drawCircle(
                Brush.radialGradient(listOf(colors[0].copy(alpha = 0.66f), Color.Transparent), Offset(size.width * (0.18f + drift * 0.42f), size.height * 0.18f), radius),
                radius,
                Offset(size.width * (0.18f + drift * 0.42f), size.height * 0.18f),
            )
            drawCircle(
                Brush.radialGradient(listOf(colors[2].copy(alpha = 0.58f), Color.Transparent), Offset(size.width * (0.82f - drift * 0.3f), size.height * 0.84f), radius),
                radius,
                Offset(size.width * (0.82f - drift * 0.3f), size.height * 0.84f),
            )
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.38f))))
        },
    )
}
