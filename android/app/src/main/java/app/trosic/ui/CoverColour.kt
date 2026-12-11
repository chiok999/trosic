package app.trosic.ui

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Cover-art colour: the pure half.
 *
 * Deliberately free of Compose and Android imports. Every number that decides what the player and
 * the mini player are coloured with is computed here, as arithmetic on plain ints, so it can be
 * tested on the JVM instead of inferred from a screenshot. The Compose and Coil wiring lives in
 * `CoverPalette.kt` and does nothing but convert.
 *
 * The design brief (§2, trosic-2026-design-direction.md:52-62) asks for a palette pulled from the
 * playing cover, used for a player gradient, a mini-player tint and detail headers, with text that
 * stays readable. Its contrast rule is "if the contrast ratio between the cover colour and white is
 * under 4.5, darken by another 15%". That rule is underspecified and measurably insufficient: one
 * 15% pass leaves six of the eight palette colours under 2.35:1. So [contrastSafe] applies the
 * brief's 15% step repeatedly until the ratio is actually met, which satisfies its intent and its
 * wording at once.
 */

/** An opaque sRGB colour. Separate from Compose's `Color` so the maths has no Android dependency. */
internal data class Rgb(val r: Int, val g: Int, val b: Int) {

    init {
        require(r in 0..255 && g in 0..255 && b in 0..255) { "channel out of range: $this" }
    }

    /** WCAG relative luminance, sRGB, 0..1. */
    fun luminance(): Double =
        0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b)

    /**
     * Contrast ratio against white, 1..21. This is the number the brief's 4.5 refers to: it is the
     * ratio between the text that will be drawn on this colour and the colour itself.
     */
    fun contrastWithWhite(): Double = (1.0 + 0.05) / (luminance() + 0.05)

    /** HSL-style saturation, 0..1. How far the colour is from grey, used to reject muddy pixels. */
    fun saturation(): Double {
        val max = maxOf(r, g, b).toDouble()
        val min = minOf(r, g, b).toDouble()
        if (max <= 0.0) return 0.0
        return (max - min) / max
    }

    /** The brief's "darken by 15%": every channel scaled by `1 - fraction`. */
    fun darkenedBy(fraction: Double): Rgb {
        val keep = 1.0 - fraction
        return Rgb(
            (r * keep).roundToInt().coerceIn(0, 255),
            (g * keep).roundToInt().coerceIn(0, 255),
            (b * keep).roundToInt().coerceIn(0, 255),
        )
    }

    /**
     * This colour, darkened in 15% steps until white text on it has at least [limit] contrast.
     *
     * Terminates by construction: each step moves toward black, whose contrast with white is 21:1,
     * and [maxSteps] bounds it regardless. [maxSteps] exists because a loop that only terminates
     * for a mathematical reason is still a loop; sixteen steps of 15% is 92% darkening, far past
     * the point where any colour is readable.
     */
    fun contrastSafe(limit: Double = 4.5, step: Double = 0.15, maxSteps: Int = 16): Rgb {
        var current = this
        var steps = 0
        while (current.contrastWithWhite() < limit && steps < maxSteps) {
            current = current.darkenedBy(step)
            steps++
        }
        return current
    }

    private fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
}

/** What a cover contributes to the UI. [background] is safe for white text; [accent] is not. */
internal data class PaletteEntry(val background: Rgb, val accent: Rgb)

/**
 * The colour used when there is no cover, or the cover could not be read.
 *
 * Not a palette guess: it is the brand purple the app already uses, so a missing palette is
 * invisible rather than a different-looking screen.
 */
internal val PaletteFallback = Rgb(0x7C, 0x3A, 0xED)

/**
 * Picks the colour a cover "is".
 *
 * Real covers are photographs: thousands of distinct colours, most of them a large area of
 * low-saturation background. Taking the single most common pixel would return grey nearly every
 * time. So colours are quantised into 16×16×16 buckets, buckets covering at least 1% of the opaque
 * pixels are considered, and the one with the most saturated colour wins - population breaks ties
 * so a small vivid logo does not beat a large coloured field. If nothing is saturated enough to
 * qualify, the most common bucket is used, because a genuinely monochrome cover should give a
 * monochrome palette rather than an arbitrary one.
 *
 * Fully transparent pixels are ignored. An image with no opaque pixel at all falls back.
 */
internal fun pickDominant(pixels: IntArray): Rgb = dominantOrNull(pixels) ?: PaletteFallback

internal fun dominantOrNull(pixels: IntArray): Rgb? {
    if (pixels.isEmpty()) return null

    val counts = IntArray(BUCKETS)
    val sumR = IntArray(BUCKETS)
    val sumG = IntArray(BUCKETS)
    val sumB = IntArray(BUCKETS)
    var opaque = 0

    for (pixel in pixels) {
        if (((pixel ushr 24) and 0xFF) < 128) continue
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val index = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        counts[index]++
        sumR[index] += r
        sumG[index] += g
        sumB[index] += b
        opaque++
    }
    if (opaque == 0) return null

    val minimum = maxOf(1, opaque / 100)
    var mostCommon = -1
    var mostCommonCount = -1
    var mostSaturated = -1
    var mostSaturatedValue = -1.0

    for (index in 0 until BUCKETS) {
        val count = counts[index]
        if (count == 0) continue
        if (count > mostCommonCount) {
            mostCommonCount = count
            mostCommon = index
        }
        if (count < minimum) continue
        val candidate = average(index, counts, sumR, sumG, sumB)
        val saturation = candidate.saturation()
        if (saturation < MINIMUM_SATURATION) continue
        if (saturation > mostSaturatedValue) {
            mostSaturatedValue = saturation
            mostSaturated = index
        }
    }

    val chosen = if (mostSaturated >= 0) mostSaturated else mostCommon
    return average(chosen, counts, sumR, sumG, sumB)
}

private fun average(index: Int, counts: IntArray, sumR: IntArray, sumG: IntArray, sumB: IntArray): Rgb {
    val count = counts[index]
    return Rgb(sumR[index] / count, sumG[index] / count, sumB[index] / count)
}

private const val BUCKETS = 16 * 16 * 16
private const val MINIMUM_SATURATION = 0.15

/**
 * Palettes per cover URL, so scrolling never recalculates one.
 *
 * The brief asks for exactly this (trosic-2026-design-direction.md:62). Bounded and access-ordered:
 * a long scroll through forty covers, then back to the top, finds the first ones still cached, and
 * a user who browses for an hour cannot grow it without limit.
 *
 * Hand-written rather than `android.util.LruCache` so it is a plain Kotlin class and its eviction
 * can be tested on the JVM rather than trusted.
 */
internal object CoverPaletteCache {

    private const val MAX_ENTRIES = 64

    private val entries = object : LinkedHashMap<String, PaletteEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PaletteEntry>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(url: String): PaletteEntry? = entries[url]

    @Synchronized
    fun put(url: String, entry: PaletteEntry) {
        entries[url] = entry
    }

    /**
     * The palette for [url], computing and storing it once.
     *
     * [compute] runs outside the lock's useful scope in the sense that it must not itself call back
     * into this cache; it does not, it only reads pixels.
     */
    @Synchronized
    fun getOrCompute(url: String, compute: () -> PaletteEntry): PaletteEntry =
        entries[url] ?: compute().also { entries[url] = it }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun size(): Int = entries.size
}

/**
 * The brief's gradient figure: "cover.darken(35%) at 0%" (trosic-2026-design-direction.md:59).
 *
 * Exposed rather than inlined so the tests and the rendering agree on the number.
 */
internal const val GRADIENT_DARKEN = 0.35

/**
 * The palette a cover produces.
 *
 * Two brief rules apply to the same colour and both are honoured, in order: the gradient starts at
 * [GRADIENT_DARKEN] below the cover colour (:59), and white text on it must clear 4.5:1 (:60). The
 * second is applied with the repeating step from [Rgb.contrastSafe], because one more 15% pass is
 * not always enough.
 *
 * [PaletteEntry.accent] keeps the cover's own bright colour, for a progress bar or a tint where no
 * text sits on top - readable text and a recognisable colour are different requirements.
 */
internal fun paletteFor(pixels: IntArray): PaletteEntry {
    val dominant = dominantOrNull(pixels) ?: PaletteFallback
    return PaletteEntry(
        background = dominant.darkenedBy(GRADIENT_DARKEN).contrastSafe(),
        accent = dominant,
    )
}
