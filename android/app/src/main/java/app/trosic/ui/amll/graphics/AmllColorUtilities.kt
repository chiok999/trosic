package app.trosic.ui.amll.graphics

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.scale
import app.trosic.ui.amll.model.PaletteColors
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt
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

    private fun distSq(a: FloatArray, b: FloatArray): Float {
        val dx = a[0] - b[0]
        val dy = a[1] - b[1]
        val dz = a[2] - b[2]
        return dx * dx + dy * dy + dz * dz
    }
}
