package app.trosic.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * The small surface treatments that make a flat colour read as a *material*.
 *
 * Taken from the project documentation's design system (§4.3): a film-grain overlay on the large
 * coloured surfaces, and a soft ambient glow behind pages. Both are visual only - neither touches
 * layout, the feed, or the player - so they cannot break what already works.
 *
 * The document is written for a web stack and describes a different app; what is used here is the
 * idea, reimplemented against this app's own tokens.
 */

/** Side of the noise tile, in pixels. Tiled, so this is all the memory it costs. */
internal const val GRAIN_TILE_PX = 128

/**
 * Fixed, so the grain is the same texture every launch.
 *
 * A grain that reshuffles itself on every recomposition is not grain, it is static - it would
 * crawl over the screen while the user sits still.
 */
internal const val GRAIN_SEED = 20260_412

/** Peak alpha of one grain speck. Low on purpose: the effect is texture, not contrast. */
internal const val GRAIN_MAX_ALPHA = 255

/**
 * A deterministic tile of grey noise, as packed alpha values 0..255.
 *
 * Pure, so it can be asserted on the JVM: [GRAIN_TILE_PX] squared values, every one inside range,
 * the same values for the same seed, and a spread that is actually noisy rather than flat.
 *
 * A linear congruential generator rather than [kotlin.random.Random] because the sequence is
 * documented and cannot be changed out from under the texture by a library upgrade.
 */
internal fun grainTile(seed: Int = GRAIN_SEED, size: Int = GRAIN_TILE_PX): IntArray {
    require(size > 0) { "a grain tile needs a positive size" }
    val out = IntArray(size * size)
    // Numerical Recipes' constants: the standard 32-bit LCG.
    var state = seed.toLong() and 0xFFFFFFFFL
    for (i in out.indices) {
        state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
        // The high byte, not the low one: an LCG's low bits cycle far too regularly, and regular
        // noise looks like a pattern rather than like grain.
        out[i] = (((state shr 16) and 0xFF).toInt()).coerceIn(0, GRAIN_MAX_ALPHA)
    }
    return out
}

/**
 * How strong the grain is on each surface.
 *
 * Named so the values can be reasoned about instead of appearing as magic numbers at four call
 * sites. The hero gets the most because it is the largest flat colour on the screen; the player
 * gets less because it already carries a gradient and a cover.
 */
internal enum class GrainStrength(val alpha: Float) {
    /** The Home hero. A big, flat, brand-coloured rectangle: the most obviously "printed". */
    Hero(0.055f),

    /** The full player's wash. Subtler - it already has a cover gradient underneath. */
    Player(0.035f),

    /** The detail header band, which is a thin strip and does not need much. */
    Header(0.030f),
}

/**
 * The ambient glow's geometry, as fractions of the page width.
 *
 * Expressed as fractions rather than dp so the glow keeps its proportion on a tablet, which is the
 * one place a fixed radius looks wrong.
 */
internal data class AmbientGlow(val radiusFraction: Float, val centreYFraction: Float, val alpha: Float)

/** One soft purple wash at the top of a page. Behind everything, touching nothing. */
internal val PageGlow = AmbientGlow(radiusFraction = 0.95f, centreYFraction = -0.12f, alpha = 0.20f)

/**
 * A grain overlay, drawn on top of whatever is already in this node.
 *
 * Draws *over* the content rather than under it, which is what makes it read as printed texture
 * instead of as a background. `Overlay` blend mode is the same one the design document uses on the
 * web: it keeps mid-greys neutral and only perturbs the surface they sit on, so a purple hero stays
 * purple rather than washing toward grey.
 *
 * The tile is 128 px and is generated once per process, not per composition and not per frame.
 */
@Composable
internal fun Modifier.grain(strength: GrainStrength, enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val density = LocalDensity.current
    // One bitmap for the whole app. `remember` keyed on nothing would rebuild per call site, so
    // this lives in a top-level cache instead.
    val brush = remember { GrainBrushCache.brush() }
    // The speck size is a physical 1.5 dp, so the texture reads the same on a 320 dpi phone as on
    // a 560 dpi one - a pixel-sized speck disappears on a dense screen.
    val factor = with(density) { 1.5.dp.toPx() } / GRAIN_TILE_PX.toFloat()
    return drawWithContent {
        drawContent()
        // DrawScope.scale, not androidx.compose.ui.draw.scale: this scales the draw, not the node,
        // so the grain cannot change the size of the surface it is painted on.
        scale(factor, factor, pivot = Offset.Zero) {
            drawRect(
                brush = brush,
                alpha = strength.alpha,
                blendMode = BlendMode.Overlay,
            )
        }
    }
}

/**
 * Builds the tile once and keeps it.
 *
 * A 128x128 alpha bitmap is 64 KB - small, but rebuilding it on every recomposition of the hero
 * would be 64 KB of garbage per frame, on a screen that already decodes cover art.
 */
private object GrainBrushCache {
    private var cached: ShaderBrush? = null

    fun brush(): ShaderBrush = cached ?: build().also { cached = it }

    private fun build(): ShaderBrush {
        val alphas = grainTile()
        val pixels = IntArray(alphas.size) {
            // White with the noise as its alpha: `Overlay` needs a colour to blend, and white is
            // the neutral one - it lifts highlights and leaves hues alone.
            val a = alphas[it]
            (a shl 24) or 0x00FFFFFF
        }
        val bitmap = Bitmap.createBitmap(pixels, GRAIN_TILE_PX, GRAIN_TILE_PX, Bitmap.Config.ARGB_8888)
        val image: ImageBitmap = bitmap.asImageBitmap()
        val shader = ImageShader(image, TileMode.Repeated, TileMode.Repeated)
        return ShaderBrush(shader)
    }
}

/**
 * A soft wash of brand colour at the top of a page.
 *
 * Drawn *behind* the content, and only at the top: a glow centred lower would light the middle of
 * the content, which reads as a smudge over a card rather than as light behind the page.
 *
 * Skipped entirely under reduce-motion? No - this does not move, so the setting does not apply.
 * It is static light, not animation.
 */
fun Modifier.pageGlow(colour: Color = Color(0xFFA238FF)): Modifier = drawBehind {
    val radius = size.width * PageGlow.radiusFraction
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(colour.copy(alpha = PageGlow.alpha), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * PageGlow.centreYFraction),
            radius = radius,
        ),
    )
}
