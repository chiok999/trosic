package app.trosic.ui.amll.graphics

import android.graphics.Bitmap
import androidx.core.graphics.scale
import android.graphics.Color
import app.trosic.ui.amll.model.PaletteColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Exact port of AMLL packages/core/src/bg-render/palette/color-utilities.ts
 * plus dominant 4-color K-Means palette extraction for album covers.
 */
object AmllColorUtilities {

    fun channelToLinear(value: Float): Float =
        if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

    /**
     * Converts normalized sRGB [0..1] to OkLab [L, a, b].
     * Exact coefficients from packages/core/src/bg-render/palette/color-utilities.ts.
     */
    fun srgbToOkLab(r: Float, g: Float, b: Float): FloatArray {
        val lr = channelToLinear(r.coerceIn(0f, 1f))
        val lg = channelToLinear(g.coerceIn(0f, 1f))
        val lb = channelToLinear(b.coerceIn(0f, 1f))

        val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb).toFloat()
        val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb).toFloat()
        val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb).toFloat()

        return floatArrayOf(
            0.2104542553f * l + 0.793617785f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.428592205f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.808675766f * s,
        )
    }

    fun argbToOkLab(argb: Int): FloatArray =
        srgbToOkLab(
            Color.red(argb) / 255f,
            Color.green(argb) / 255f,
            Color.blue(argb) / 255f,
        )

    fun paletteToOkLabArray(colors: PaletteColors): FloatArray {
        val out = FloatArray(12)
        val ints = colors.toIntList()
        for (i in 0 until 4) {
            val lab = argbToOkLab(ints[i])
            out[i * 3] = lab[0]
            out[i * 3 + 1] = lab[1]
            out[i * 3 + 2] = lab[2]
        }
        return out
    }

    fun paletteToLinearSrgbArray(colors: PaletteColors): FloatArray {
        val out = FloatArray(12)
        val ints = colors.toIntList()
        for (i in 0 until 4) {
            val c = ints[i]
            out[i * 3] = Color.red(c) / 255f
            out[i * 3 + 1] = Color.green(c) / 255f
            out[i * 3 + 2] = Color.blue(c) / 255f
        }
        return out
    }

    fun yToLStar(y: Float): Float =
        if (y <= 216f / 24389f) y * (24389f / 27f) else cbrt(y.toDouble()).toFloat() * 116f - 16f

    /**
     * Dominant 4-color K-Means extraction in OkLab space, mirroring AMLL's
     * `intent = "dominant"` palette pipeline so extracted backgrounds preserve
     * the cover's full color spread without collapsing midtones.
     */
    fun extractDominantPalette(bitmap: Bitmap, fallback: PaletteColors): PaletteColors {
        val scaled = bitmap.scale(48, 48, filter = true)
        val width = scaled.width
        val height = scaled.height
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled != bitmap) scaled.recycle()

        val samples = ArrayList<FloatArray>(pixels.size / 2)
        val rgbSamples = ArrayList<Int>(pixels.size / 2)
        for (i in pixels.indices step 2) {
            val p = pixels[i]
            if (Color.alpha(p) < 128) continue
            samples.add(argbToOkLab(p))
            rgbSamples.add(p)
        }
        if (samples.size < 4) return fallback

        val k = 4
        val rng = Random(pixels.fold(17) { acc, v -> acc * 31 + (v and 0x00FFFFFF) })

        // Deterministic K-Means++ seeding in OkLab for high color diversity
        val centroids = Array(k) { FloatArray(3) }
        val firstIdx = rng.nextInt(samples.size)
        samples[firstIdx].copyInto(centroids[0])

        val minDists = FloatArray(samples.size)
        for (c in 1 until k) {
            var total = 0f
            for (i in samples.indices) {
                var best = Float.MAX_VALUE
                for (prev in 0 until c) {
                    val d = distSq(samples[i], centroids[prev])
                    if (d < best) best = d
                }
                minDists[i] = best
                total += best
            }
            if (total <= 1e-6f) {
                samples[rng.nextInt(samples.size)].copyInto(centroids[c])
            } else {
                var target = rng.nextFloat() * total
                var chosen = samples.lastIndex
                for (i in samples.indices) {
                    target -= minDists[i]
                    if (target <= 0f) {
                        chosen = i
                        break
                    }
                }
                samples[chosen].copyInto(centroids[c])
            }
        }

        val sums = Array(k) { FloatArray(3) }
        val counts = IntArray(k)
        val rgbSums = Array(k) { LongArray(3) }

        repeat(12) {
            for (c in 0 until k) {
                sums[c].fill(0f)
                counts[c] = 0
                rgbSums[c].fill(0L)
            }
            for (i in samples.indices) {
                val s = samples[i]
                var bestIdx = 0
                var bestDist = distSq(s, centroids[0])
                for (c in 1 until k) {
                    val d = distSq(s, centroids[c])
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = c
                    }
                }
                sums[bestIdx][0] += s[0]
                sums[bestIdx][1] += s[1]
                sums[bestIdx][2] += s[2]
                counts[bestIdx]++
                val px = rgbSamples[i]
                rgbSums[bestIdx][0] += Color.red(px)
                rgbSums[bestIdx][1] += Color.green(px)
                rgbSums[bestIdx][2] += Color.blue(px)
            }
            for (c in 0 until k) {
                if (counts[c] > 0) {
                    centroids[c][0] = sums[c][0] / counts[c]
                    centroids[c][1] = sums[c][1] / counts[c]
                    centroids[c][2] = sums[c][2] / counts[c]
                }
            }
        }

        val extracted = IntArray(k) { c ->
            if (counts[c] > 0) {
                val r = (rgbSums[c][0].toFloat() / counts[c]).roundToInt().coerceIn(0, 255)
                val g = (rgbSums[c][1].toFloat() / counts[c]).roundToInt().coerceIn(0, 255)
                val b = (rgbSums[c][2].toFloat() / counts[c]).roundToInt().coerceIn(0, 255)
                clampBrightnessForLyrics(Color.rgb(r, g, b))
            } else {
                fallback.toIntList()[c]
            }
        }

        // Order so brighter highlight sits diagonally across from deepest tone for depth
        val sortedByLuma = extracted.sortedBy {
            val l = 0.2126f * Color.red(it) + 0.7152f * Color.green(it) + 0.0722f * Color.blue(it)
            l
        }
        return PaletteColors(
            c0 = sortedByLuma[1],
            c1 = sortedByLuma[3],
            c2 = sortedByLuma[0],
            c3 = sortedByLuma[2],
        )
    }

    /** Gently prevents near-pure-white extracted pixels from washing out white lyrics. */
    private fun clampBrightnessForLyrics(color: Int): Int {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val maxLuma = 0.62f
        if (luma <= maxLuma) return color
        val factor = maxLuma / luma
        return Color.rgb(
            (r * factor * 255f).roundToInt().coerceIn(0, 255),
            (g * factor * 255f).roundToInt().coerceIn(0, 255),
            (b * factor * 255f).roundToInt().coerceIn(0, 255),
        )
    }

    // ---------------------------------------------------------------------------------
    // OkLab -> sRGB and palette helpers used by the gradient library, the palette
    // generator, the brightness / saturation tuning and the derived UI colours.
    // ---------------------------------------------------------------------------------

    private fun linearToChannel(value: Float): Float {
        val v = value.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) 12.92f * v else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }

    /** OkLab -> linear sRGB (may be out of gamut). Inverse of [srgbToOkLab]. */
    private fun okLabToLinear(l: Float, a: Float, b: Float): FloatArray {
        val lRoot = l + 0.3963377774f * a + 0.2158037573f * b
        val mRoot = l - 0.1055613458f * a - 0.0638541728f * b
        val sRoot = l - 0.0894841775f * a - 1.2914855480f * b
        val ll = lRoot * lRoot * lRoot
        val mm = mRoot * mRoot * mRoot
        val ss = sRoot * sRoot * sRoot
        return floatArrayOf(
            4.0767416621f * ll - 3.3077115913f * mm + 0.2309699292f * ss,
            -1.2684380046f * ll + 2.6097574011f * mm - 0.3413193965f * ss,
            -0.0041960863f * ll - 0.7034186147f * mm + 1.7076147010f * ss,
        )
    }

    private fun inGamut(rgb: FloatArray): Boolean {
        val eps = 0.0005f
        return rgb[0] >= -eps && rgb[0] <= 1f + eps &&
            rgb[1] >= -eps && rgb[1] <= 1f + eps &&
            rgb[2] >= -eps && rgb[2] <= 1f + eps
    }

    /**
     * OkLab -> opaque ARGB. Out-of-gamut colours keep their lightness and hue and give up
     * just enough chroma to fit sRGB, so tuning a palette never shifts its hue.
     */
    fun okLabToArgb(l: Float, a: Float, b: Float): Int {
        val lightness = l.coerceIn(0f, 1f)
        var rgb = okLabToLinear(lightness, a, b)
        if (!inGamut(rgb)) {
            var lo = 0f
            var hi = 1f
            repeat(14) {
                val mid = (lo + hi) * 0.5f
                if (inGamut(okLabToLinear(lightness, a * mid, b * mid))) lo = mid else hi = mid
            }
            rgb = okLabToLinear(lightness, a * lo, b * lo)
        }
        return Color.rgb(
            (linearToChannel(rgb[0]) * 255f).roundToInt().coerceIn(0, 255),
            (linearToChannel(rgb[1]) * 255f).roundToInt().coerceIn(0, 255),
            (linearToChannel(rgb[2]) * 255f).roundToInt().coerceIn(0, 255),
        )
    }

    /** OkLCH (lightness 0..1, chroma, hue in degrees) -> opaque ARGB. */
    fun okLchToArgb(l: Float, c: Float, hueDegrees: Float): Int {
        val h = hueDegrees * (PI / 180.0)
        return okLabToArgb(l, (c * cos(h)).toFloat(), (c * sin(h)).toFloat())
    }

    /** ARGB -> OkLCH as [lightness, chroma, hue in degrees 0..360]. */
    fun argbToOkLch(argb: Int): FloatArray {
        val lab = argbToOkLab(argb)
        val chroma = sqrt(lab[1] * lab[1] + lab[2] * lab[2])
        var hue = (atan2(lab[2].toDouble(), lab[1].toDouble()) * 180.0 / PI).toFloat()
        if (hue < 0f) hue += 360f
        return floatArrayOf(lab[0], chroma, hue)
    }

    /** WCAG relative luminance (0 = black, 1 = white). */
    fun relativeLuminance(argb: Int): Float =
        0.2126f * channelToLinear(Color.red(argb) / 255f) +
            0.7152f * channelToLinear(Color.green(argb) / 255f) +
            0.0722f * channelToLinear(Color.blue(argb) / 255f)

    /** WCAG contrast ratio between two opaque colours (1..21). */
    fun contrastRatio(first: Int, second: Int): Float {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        val hi = maxOf(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    fun meanLuminance(colors: PaletteColors): Float =
        colors.toIntList().map { relativeLuminance(it) }.average().toFloat()

    /** Approximate rendered luminance for readability decisions across the gradient styles. */
    fun backgroundLuminance(colors: PaletteColors, mode: app.trosic.ui.amll.model.BackgroundRendererMode): Float {
        val rendererGain = when (mode) {
            app.trosic.ui.amll.model.BackgroundRendererMode.TITANIUM -> 0.10f
            app.trosic.ui.amll.model.BackgroundRendererMode.MESH -> 0.68f
            app.trosic.ui.amll.model.BackgroundRendererMode.HALO -> 1.20f
            app.trosic.ui.amll.model.BackgroundRendererMode.SILK -> 1.10f
            app.trosic.ui.amll.model.BackgroundRendererMode.AURORA -> 0.65f
            app.trosic.ui.amll.model.BackgroundRendererMode.ORBS -> 0.55f
            app.trosic.ui.amll.model.BackgroundRendererMode.NEBULA -> 0.42f
            else -> 1.0f
        }
        return (meanLuminance(colors) * rendererGain).coerceIn(0f, 1f)
    }

    /** Chooses readable default ink for the chosen palette/style without forcing white on pastels. */
    fun lyricInkColor(colors: PaletteColors, mode: app.trosic.ui.amll.model.BackgroundRendererMode): Int =
        if (backgroundLuminance(colors, mode) > 0.30f) Color.rgb(20, 22, 26) else Color.WHITE

    /** The palette corner with the strongest chroma: the natural source for derived UI tints. */
    fun mostChromatic(colors: PaletteColors): Int =
        colors.toIntList().maxBy { argbToOkLch(it)[1] }

    /**
     * Scales OkLab lightness and chroma of every corner. 1.0 / 1.0 returns the palette untouched
     * (bit-exact), so the defaults never alter a preset or an extracted album palette.
     */
    fun adjustPalette(colors: PaletteColors, brightness: Float, saturation: Float): PaletteColors {
        if (brightness == 1f && saturation == 1f) return colors
        fun adjust(argb: Int): Int {
            val lab = argbToOkLab(argb)
            return okLabToArgb(
                (lab[0] * brightness).coerceIn(0f, 1f),
                lab[1] * saturation,
                lab[2] * saturation,
            )
        }
        return PaletteColors(adjust(colors.c0), adjust(colors.c1), adjust(colors.c2), adjust(colors.c3))
    }

    private fun distSq(a: FloatArray, b: FloatArray): Float {
        val dx = a[0] - b[0]
        val dy = a[1] - b[1]
        val dz = a[2] - b[2]
        return dx * dx + dy * dy + dz * dz
    }
}
