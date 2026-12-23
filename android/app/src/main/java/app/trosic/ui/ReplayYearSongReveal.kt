package app.trosic.ui

// Song-reveal choreography ported from the supplied BitChord Replay reference.
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * The number-one song: a sleeve with its back turned spins faster and faster,
 * lands face up on the chorus, and the record slides out of it.
 *
 * Takes the artwork as [sleeve] rather than a URL, so this file knows nothing
 * of where pictures come from.
 */
@Composable
fun SongRevealStage(
    title: String,
    artist: String,
    playsLine: String,
    reveal: Long,
    accent: Color,
    confetti: List<Color>,
    modifier: Modifier = Modifier,
    sleeve: @Composable (size: Dp, round: Boolean) -> Unit,
) {
    val clock = LocalSlideClock.current
    // One tick each time the spinning sleeve shows a new face, so the hand
    // feels it speed up, then the landing.
    if (!clock.reduceMotion) {
        for (half in 1..SPIN_HALF_TURNS) {
            val p = (half / SPIN_HALF_TURNS.toFloat()).toDouble().pow(1.0 / SPIN_CURVE)
            clock.beat(SPIN_START + ((reveal - SPIN_START) * p).toLong(), Haptic.Tick)
        }
    }
    clock.beat(reveal, Haptic.Slam)
    clock.beat(reveal + 700, Haptic.Tap)

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val side = minOf(215.dp, maxWidth * 0.66f, maxHeight * 0.9f)
            Shockwave(reveal, accent, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().shake(clock, reveal), contentAlignment = Alignment.Center) {
                MysterySleeve(side, reveal, accent)
                Record(side, reveal) { sleeve(side * 0.38f, true) }
                RevealedSleeve(side, reveal, accent) { sleeve(side, false) }
            }
            DepthConfetti(reveal + 30, confetti, Modifier.fillMaxSize(), seed = 8)
        }
        Spectrum(reveal, accent, Modifier.fillMaxWidth().height(52.dp))
        Spacer(Modifier.height(10.dp))
        SpringText(
            title,
            start = reveal + 300,
            style = TextStyle(
                fontSize = 44.sp,
                lineHeight = 46.sp,
                fontWeight = FontWeight.W900,
                letterSpacing = (-1.2).sp,
                color = Color.White,
            ),
            modifier = Modifier.fillMaxWidth(),
            maxLines = 2,
        )
        SpringText(
            artist,
            start = reveal + 700,
            style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.W600, color = accent),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            playsLine,
            style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.W500, color = Color.White),
            modifier = Modifier.enter(clock, reveal + 1_100),
        )
    }
}

/** The back of the sleeve, turning over and over until the reveal. */
@Composable
private fun MysterySleeve(side: Dp, reveal: Long, accent: Color) {
    val clock = LocalSlideClock.current
    Box(Modifier.size(side), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.elapsed()
            if (clock.reduceMotion || t >= reveal) return@Canvas
            val u = window(t, SPIN_START, reveal - SPIN_START)
            // Rings closing in as the spin builds.
            for (i in 1..3) {
                drawCircle(
                    color = accent.copy(alpha = 0.3f * u),
                    radius = size.width * (0.6f + i * 0.11f - 0.44f * u),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = clock.elapsed()
                    alpha = if (t < reveal) window(t, 200, 300) else 0f
                    if (clock.reduceMotion) return@graphicsLayer
                    val turned = window(t, SPIN_START, reveal - SPIN_START).pow(SPIN_CURVE) * 180f * SPIN_HALF_TURNS
                    // Folded into -90..90: every face that comes round is the
                    // front of a blank sleeve, so the "?" never reads backwards.
                    rotationY = (turned + 90f) % 180f - 90f
                    rotationX = sin(t / 480f) * 6f
                    cameraDistance = 14f * density
                    val arriving = 0.45f + 0.55f * easeOutCubic(window(t, 200, 800))
                    scaleX = arriving
                    scaleY = arriving
                }
                .drawBehind {
                    val corner = CornerRadius(10.dp.toPx())
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF25404C), Color(0xFF0C1420))), cornerRadius = corner)
                    drawRoundRect(Color.White.copy(alpha = 0.35f), cornerRadius = corner, style = Stroke(1.5.dp.toPx()))
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("?", style = TextStyle(fontSize = 110.sp, fontWeight = FontWeight.W900, color = Color.White))
        }
    }
}

/** The record, spinning, sliding out to the right once the sleeve has landed. */
@Composable
private fun Record(side: Dp, reveal: Long, label: @Composable () -> Unit) {
    val clock = LocalSlideClock.current
    Box(
        Modifier
            .size(side * 0.96f)
            .graphicsLayer {
                val t = clock.elapsed()
                alpha = if (t >= reveal) 1f else 0f
                val out = if (clock.reduceMotion) 1f else spring(t - reveal - 350, 1.3f, 0.72f)
                translationX = side.toPx() * 0.35f * out
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (!clock.reduceMotion) rotationZ = (clock.elapsed() - reveal) * 0.2f
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                drawCircle(Color(0xFF0B0B0F), radius)
                var groove = radius * 0.45f
                while (groove < radius - 3.dp.toPx()) {
                    drawCircle(Color.White.copy(alpha = 0.07f), groove, style = Stroke(0.6.dp.toPx()))
                    groove += 3.5.dp.toPx()
                }
                // The light on the vinyl, which is what shows it turning.
                val clear = Color.White.copy(alpha = 0f)
                val shine = Color.White.copy(alpha = 0.22f)
                drawCircle(Brush.sweepGradient(listOf(clear, shine, clear, clear, shine, clear, clear)), radius)
            }
            label()
        }
    }
}

/** The sleeve itself: swings round to face, glows on the beat, catches the light once. */
@Composable
private fun RevealedSleeve(side: Dp, reveal: Long, accent: Color, art: @Composable () -> Unit) {
    val clock = LocalSlideClock.current
    Box(
        Modifier
            .size(side)
            .graphicsLayer {
                val t = clock.elapsed()
                alpha = if (clock.reduceMotion) window(t, reveal, 300) else if (t >= reveal) 1f else 0f
                val out = if (clock.reduceMotion) 1f else spring(t - reveal - 350, 1.3f, 0.72f)
                translationX = -side.toPx() * 0.22f * out
                if (clock.reduceMotion) return@graphicsLayer
                val landed = spring(t - reveal, 1.7f, 0.5f)
                rotationY = 89f * (1f - landed)
                cameraDistance = 14f * density
                val s = 1f + 0.025f * beatPulse(t, reveal)
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val pulse = if (clock.reduceMotion) 0f else beatPulse(clock.elapsed(), reveal)
                drawCircle(
                    Brush.radialGradient(
                        0f to accent.copy(alpha = 0.55f + 0.3f * pulse),
                        1f to accent.copy(alpha = 0f),
                        radius = size.width * 0.85f,
                    ),
                    radius = size.width * 0.85f,
                )
            }
            .drawWithContent {
                drawContent()
                val p = window(clock.elapsed(), reveal + 450, 700)
                if (clock.reduceMotion || p <= 0f || p >= 1f) return@drawWithContent
                val x = -size.width + 3f * size.width * easeInOutCubic(p)
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0f)),
                        start = Offset(x - size.width * 0.25f, 0f),
                        end = Offset(x + size.width * 0.25f, size.height * 0.5f),
                    ),
                )
            },
    ) {
        art()
    }
}

/**
 * Bars under the sleeve, moving with [beatPulse]. Decoration, not a reading of
 * the audio.
 */
@Composable
private fun Spectrum(reveal: Long, color: Color, modifier: Modifier) {
    val clock = LocalSlideClock.current
    Canvas(modifier) {
        val t = clock.elapsed()
        val shown = window(t, reveal - 100, 300)
        if (shown <= 0f) return@Canvas
        val seconds = if (clock.reduceMotion) 0f else t / 1000f
        val pulse = if (clock.reduceMotion) 0f else beatPulse(t, reveal)
        val step = size.width / SPECTRUM_BARS
        val bar = step * 0.55f
        for (i in 0 until SPECTRUM_BARS) {
            val v = abs(sin(i * 0.9f + seconds * 8f) * sin(i * 0.23f - seconds * 4.3f + PI.toFloat() / 5f))
            val tall = 3.dp.toPx() + (size.height - 3.dp.toPx()) * v * (0.3f + 0.7f * pulse) * shown
            drawRoundRect(
                color = color.copy(alpha = 0.9f * shown),
                topLeft = Offset(i * step + (step - bar) / 2f, (size.height - tall) / 2f),
                size = Size(bar, tall),
                cornerRadius = CornerRadius(bar / 2f),
            )
        }
    }
}

private const val SPIN_START = 500L
private const val SPIN_HALF_TURNS = 5
private const val SPIN_CURVE = 2.6f
private const val SPECTRUM_BARS = 40
