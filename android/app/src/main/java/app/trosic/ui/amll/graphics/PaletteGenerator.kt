package app.trosic.ui.amll.graphics

import app.trosic.ui.amll.model.PaletteCategory
import app.trosic.ui.amll.model.PaletteColors
import app.trosic.ui.amll.model.PaletteLibrary
import app.trosic.ui.amll.model.PalettePreset
import kotlin.random.Random

/**
 * Endless gradients: builds a harmonious 4-corner palette in OkLCH from a random base hue.
 *
 * Lightness is drawn from four fixed bands (one highlight, one mid, one low, one deep) so every
 * result has depth, and the highlight band tops out at L = 0.60 (about 0.22 relative luminance),
 * which keeps white lyrics above 3:1 contrast on every corner.
 */
object PaletteGenerator {

    private enum class Harmony(val offsets: FloatArray, val jitter: Float) {
        ANALOGOUS(floatArrayOf(0f, 32f, -32f, 64f), 10f),
        COMPLEMENTARY(floatArrayOf(0f, 180f, 20f, 200f), 12f),
        SPLIT(floatArrayOf(0f, 150f, 210f, 24f), 12f),
        TRIADIC(floatArrayOf(0f, 120f, 240f, 30f), 10f),
        TETRADIC(floatArrayOf(0f, 90f, 180f, 270f), 8f),
        DUOTONE(floatArrayOf(0f, 0f, 140f, 140f), 14f),
        MONO(floatArrayOf(0f, 8f, -8f, 14f), 4f),
    }

    private val lightnessBands = listOf(0.50f..0.60f, 0.38f..0.48f, 0.27f..0.36f, 0.15f..0.24f)

    private val hueNames = listOf(
        20f to "Rose", 45f to "Scarlet", 75f to "Amber", 110f to "Golden", 135f to "Lime",
        165f to "Emerald", 200f to "Teal", 235f to "Aqua", 275f to "Azure", 300f to "Indigo",
        325f to "Violet", 360f to "Magenta",
    )

    private val nouns = listOf(
        "Drift", "Bloom", "Haze", "Pulse", "Echo", "Mirage", "Tide", "Glow", "Reverie", "Static",
        "Afterglow", "Cascade", "Daydream", "Ember", "Flux", "Horizon", "Lullaby", "Murmur",
        "Overture", "Prelude", "Ripple", "Serenade", "Shimmer", "Solstice", "Tempo", "Whisper",
    )

    fun generate(rng: Random = Random.Default): PalettePreset {
        val harmony = Harmony.entries[rng.nextInt(Harmony.entries.size)]
        val baseHue = rng.nextFloat() * 360f
        val baseChroma = if (harmony == Harmony.MONO) {
            0.05f + rng.nextFloat() * 0.07f
        } else {
            0.08f + rng.nextFloat() * 0.09f
        }
        val bands = lightnessBands.shuffled(rng)

        val corners = IntArray(4) { i ->
            val hue = wrapHue(baseHue + harmony.offsets[i] + (rng.nextFloat() - 0.5f) * 2f * harmony.jitter)
            val band = bands[i]
            val lightness = band.start + rng.nextFloat() * (band.endInclusive - band.start)
            // Deep tones carry less chroma, like shadows do
            val chroma = baseChroma * (0.55f + 0.75f * (lightness / 0.60f)).coerceAtMost(1.15f)
            AmllColorUtilities.okLchToArgb(lightness, chroma, hue)
        }

        return PalettePreset(
            id = PaletteLibrary.DRAFT_ID,
            name = "${hueName(baseHue)} ${nouns[rng.nextInt(nouns.size)]}",
            colors = PaletteColors(corners[0], corners[1], corners[2], corners[3]),
            category = PaletteCategory.CUSTOM,
        )
    }

    private fun wrapHue(hue: Float): Float = ((hue % 360f) + 360f) % 360f

    private fun hueName(hue: Float): String =
        hueNames.firstOrNull { hue < it.first }?.second ?: hueNames.first().second
}
