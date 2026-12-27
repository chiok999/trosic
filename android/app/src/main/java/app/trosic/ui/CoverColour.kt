package app.trosic.ui

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
 * under 4.5, darken by another 15%". That rule is measurably insufficient: one 15% pass still
 * leaves seven of the eight palette colours under 4.5:1, two of them under 2.30:1. So
 * [contrastSafe] applies the brief's 15% step repeatedly until the ratio is actually met, which
 * satisfies its intent and its wording at once.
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

    /** Legacy HSL-style saturation, 0..1. Swatch selection uses perceptual OkLab chroma instead. */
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
internal data class PaletteEntry(
    val background: Rgb,
    val accent: Rgb,
    /** Contrast-toned stops for the player, ordered from light to dark. */
    val gradientColors: List<Rgb> = listOf(accent),
    /** Un-toned artwork swatches for AMLL, ordered from light to dark. */
    val artworkColors: List<Rgb> = gradientColors,
)

/**
 * The colour used when there is no cover, or the cover could not be read.
 *
 * Not a palette guess: it is the brand purple the app already uses, so a missing palette is
 * invisible rather than a different-looking screen.
 */
internal val PaletteFallback = Rgb(0x7C, 0x3A, 0xED)

/** A representative colour selected from artwork and the fraction of opaque pixels it covers. */
internal data class ArtworkSwatch(val color: Rgb, val share: Double)

/**
 * Picks representative artwork swatches with population-aware, perceptual scoring.
 *
 * The RGB444 buckets keep work bounded. Each bucket is represented by its real sample pixel
 * nearest its mean (rather than by a synthetic average), then ranked using OkLab lightness/chroma
 * and population. A 2% floor suppresses resampling noise; a vivid colour may enter at 0.5% but still
 * has to earn its place through a square-root population score. Near-black and near-white pixels
 * are not considered vivid merely because HSV saturation is unstable at the extremes.
 */
internal fun extractArtworkSwatches(pixels: IntArray, count: Int = 4): List<ArtworkSwatch> {
    if (count <= 0 || pixels.isEmpty()) return emptyList()

    val bucketCounts = IntArray(BUCKETS)
    val sumR = IntArray(BUCKETS)
    val sumG = IntArray(BUCKETS)
    val sumB = IntArray(BUCKETS)
    var opaque = 0
    for (pixel in pixels) {
        if (((pixel ushr 24) and 0xFF) < 128) continue
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        val index = bucketIndex(r, g, b)
        bucketCounts[index]++
        sumR[index] += r
        sumG[index] += g
        sumB[index] += b
        opaque++
    }
    if (opaque == 0) return emptyList()

    // Snap each bucket mean to a real opaque sample. This avoids emitting edge-blend colours that
    // are mathematical averages but do not actually occur in the sampled artwork.
    val nearestPixel = IntArray(BUCKETS) { -1 }
    val nearestDistance = DoubleArray(BUCKETS) { Double.POSITIVE_INFINITY }
    for (pixel in pixels) {
        if (((pixel ushr 24) and 0xFF) < 128) continue
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        val index = bucketIndex(r, g, b)
        val n = bucketCounts[index]
        val dr = r - sumR[index].toDouble() / n
        val dg = g - sumG[index].toDouble() / n
        val db = b - sumB[index].toDouble() / n
        val distance = dr * dr + dg * dg + db * db
        if (distance < nearestDistance[index]) {
            nearestDistance[index] = distance
            nearestPixel[index] = pixel
        }
    }

    val all = (0 until BUCKETS).mapNotNull { index ->
        val population = bucketCounts[index]
        if (population == 0) null else {
            val pixel = nearestPixel[index]
            val color = Rgb((pixel ushr 16) and 0xFF, (pixel ushr 8) and 0xFF, pixel and 0xFF)
            val lab = color.toOkLab()
            val chroma = sqrt(lab.a * lab.a + lab.b * lab.b)
            val share = population.toDouble() / opaque
            SwatchCandidate(ArtworkSwatch(color, share), lab.l, chroma, index)
        }
    }
    if (all.isEmpty()) return emptyList()

    val chromatic = all.filter { it.chroma >= MIN_CHROMA && it.lightness in MIN_VIVID_L..MAX_VIVID_L }
    val eligible = all.filter { candidate ->
        val minShare = if (candidate.chroma > HIGH_CHROMA) MIN_VIVID_SHARE else MIN_SHARE
        candidate.swatch.share >= minShare && when {
            candidate in chromatic -> true
            chromatic.isEmpty() -> true // genuinely monochrome art still gets a neutral palette
            else -> candidate.swatch.share >= DOMINANT_NEUTRAL_SHARE
        }
    }
    // Even extremely sparse/noisy artwork gets a useful answer, but only from its largest real
    // region; this is not the old fallback to every one-pixel bucket.
    val pool = eligible.ifEmpty { listOf(all.maxWith(compareBy<SwatchCandidate> { it.swatch.share }.thenBy { -it.bucket })) }
    val remaining = pool.toMutableList()
    val chosen = mutableListOf<SwatchCandidate>()
    while (chosen.size < count && remaining.isNotEmpty()) {
        // Keep the accent role recognisably chromatic when a meaningful (>=5%) color region exists;
        // later swatches still include a dominant neutral when it contributes substantial area.
        val accentPool = if (chosen.isEmpty()) remaining.filter {
            it.swatch.share >= 0.05 && it.chroma >= 0.08 && it.lightness in MIN_VIVID_L..MAX_VIVID_L
        }.ifEmpty { remaining } else remaining
        val next = accentPool.maxWithOrNull(
            compareBy<SwatchCandidate> { candidate ->
                val base = sqrt(candidate.swatch.share) * (0.25 + candidate.chroma)
                if (chosen.isEmpty()) base else {
                    val nearest = chosen.minOf { colorDistance(candidate.swatch.color, it.swatch.color) }
                    base * (0.25 + (nearest / 0.20).coerceIn(0.0, 1.0))
                }
            }.thenBy { it.swatch.share }.thenBy { -it.bucket },
        ) ?: break
        remaining.remove(next)
        if (chosen.none { colorDistance(it.swatch.color, next.swatch.color) < MIN_SWATCH_DISTANCE }) {
            chosen += next
        }
    }
    return chosen.map { it.swatch }
}

private data class SwatchCandidate(
    val swatch: ArtworkSwatch,
    val lightness: Double,
    val chroma: Double,
    val bucket: Int,
)

private const val BUCKETS = 16 * 16 * 16
private const val MIN_CHROMA = 0.03
private const val HIGH_CHROMA = 0.15
private const val MIN_VIVID_L = 0.12
private const val MAX_VIVID_L = 0.95
private const val MIN_SHARE = 0.02
private const val MIN_VIVID_SHARE = 0.005
private const val DOMINANT_NEUTRAL_SHARE = 0.40
private const val MIN_SWATCH_DISTANCE = 0.045

private fun bucketIndex(r: Int, g: Int, b: Int): Int = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)

internal fun dominantOrNull(pixels: IntArray): Rgb? = extractArtworkSwatches(pixels, 1).firstOrNull()?.color

/** Brand fallback retained for call sites that require a non-null cover colour. */
internal fun pickDominant(pixels: IntArray): Rgb = dominantOrNull(pixels) ?: PaletteFallback

private data class OkLab(val l: Double, val a: Double, val b: Double)

private fun Rgb.toOkLab(): OkLab {
    fun linear(channel: Int): Double {
        val value = channel / 255.0
        return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }
    val r = linear(r)
    val g = linear(g)
    val b = linear(b)
    val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return OkLab(
        0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
    )
}

private fun colorDistance(a: Rgb, b: Rgb): Double {
    val x = a.toOkLab()
    val y = b.toOkLab()
    val dl = x.l - y.l
    val da = x.a - y.a
    val db = x.b - y.b
    return sqrt(dl * dl + da * da + db * db)
}

private fun okLabToRgb(l: Double, a: Double, b: Double): Rgb {
    fun linear(ll: Double, aa: Double, bb: Double): DoubleArray {
        val lr = ll + 0.3963377774 * aa + 0.2158037573 * bb
        val mr = ll - 0.1055613458 * aa - 0.0638541728 * bb
        val sr = ll - 0.0894841775 * aa - 1.2914855480 * bb
        val lc = lr * lr * lr
        val mc = mr * mr * mr
        val sc = sr * sr * sr
        return doubleArrayOf(
            4.0767416621 * lc - 3.3077115913 * mc + 0.2309699292 * sc,
            -1.2684380046 * lc + 2.6097574011 * mc - 0.3413193965 * sc,
            -0.0041960863 * lc - 0.7034186147 * mc + 1.7076147010 * sc,
        )
    }
    fun fits(rgb: DoubleArray) = rgb.all { it in 0.0..1.0 }
    var scale = 1.0
    var rgb = linear(l, a, b)
    if (!fits(rgb)) {
        var lo = 0.0
        var hi = 1.0
        repeat(16) {
            val mid = (lo + hi) * 0.5
            if (fits(linear(l, a * mid, b * mid))) lo = mid else hi = mid
        }
        scale = lo
        rgb = linear(l, a * scale, b * scale)
    }
    fun encoded(value: Double): Int {
        val channel = value.coerceIn(0.0, 1.0)
        val srgb = if (channel <= 0.0031308) 12.92 * channel else 1.055 * channel.pow(1.0 / 2.4) - 0.055
        return (srgb * 255).roundToInt().coerceIn(0, 255)
    }
    return Rgb(encoded(rgb[0]), encoded(rgb[1]), encoded(rgb[2]))
}

private fun lightness(color: Rgb): Double = color.toOkLab().l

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
 * How much of the cover colour is mixed into the player background.
 *
 * Not the brief's `darken(35%)` of the cover itself, and the reason is measured rather than
 * aesthetic. The player draws its own labels, clock times and tool icons on its background, and
 * those are not white: `t3` is #8A8896 and the brand purple accent is #7C3AED. Solving the 4.5:1
 * rule backwards from them, the background may not exceed luminance 0.0114 - while the untouched
 * background is already 0.0042. A background painted with darken(35%) of any real cover sits at
 * luminance 0.05-0.18 and drops that purple icon to 1.27:1.
 *
 * The brief's own answer to this is §4's player design, which re-inks the controls to white. Doing
 * the two together is what makes the gradient legible: with white ink the only rule left is the
 * brief's own gradient, and this constant is the brief's 35% applied as an alpha over `bg` so the
 * wash stays dark enough to be a background rather than a colour block.
 */
internal const val WASH_ALPHA = 0.35

/**
 * The wash colour for the player background.
 *
 * [base] is the theme background the player would have used before this existed: near-black in dark
 * mode, near-white in light mode. Mixing the cover into it, rather than replacing it, is what keeps
 * the result a *background*: a full-strength cover colour is a colour block, and white text on it
 * ranges from 1.6:1 to 4.6:1 depending on the album. Mixed at [WASH_ALPHA] the result stays within
 * about a factor of two of the base's luminance, which is a visible wash and not a new screen.
 *
 * Light mode is covered by the same arithmetic: the base is near-white, the ink is `t1` near-black,
 * and every cover tested - including pure white and pure black - keeps above 7.9:1.
 */
internal fun washColour(dominant: Rgb, base: Rgb, alpha: Double = WASH_ALPHA): Rgb {
    val faded = dominant.darkenedBy(GRADIENT_DARKEN)
    return Rgb(
        (base.r * (1 - alpha) + faded.r * alpha).roundToInt().coerceIn(0, 255),
        (base.g * (1 - alpha) + faded.g * alpha).roundToInt().coerceIn(0, 255),
        (base.b * (1 - alpha) + faded.b * alpha).roundToInt().coerceIn(0, 255),
    )
}

/**
 * The palette a cover produces.
 *
 * [PaletteEntry.background] is the wash the player paints ([washColour]); [PaletteEntry.accent]
 * keeps the cover's own bright colour, for a progress bar or a tint where no text sits on top.
 *
 * This used to return `contrastSafe()` of the darkened cover, which guarantees white text and
 * nothing else - the brief's rule is written for white, and the player's ink is not white.
 */
internal fun paletteFor(pixels: IntArray, base: Rgb): PaletteEntry {
    val swatches = extractArtworkSwatches(pixels, 4)
    val accent = swatches.firstOrNull()?.color ?: PaletteFallback
    val artStops = completeGradient(swatches.map { it.color }.ifEmpty { listOf(PaletteFallback) }, 4)
        .sortedByDescending(::lightness)
    val playerStops = artStops.map(::contrastSafeStop).sortedByDescending(::lightness)
    return PaletteEntry(
        background = washColour(accent, base),
        accent = accent,
        gradientColors = playerStops,
        artworkColors = artStops,
    )
}

/**
 * Four distinct, population-qualified artwork swatches for the player and lyrics backgrounds.
 * Stops are ordered light-to-dark so the player's bottom controls land over the darkest region.
 * Sparse and monochrome covers are completed with same-hue OkLab lightness variants.
 */
internal fun artworkGradientColors(pixels: IntArray, count: Int = 4): List<Rgb> {
    if (count <= 0) return emptyList()
    val swatches = extractArtworkSwatches(pixels, count).map { it.color }
    return completeGradient(swatches.ifEmpty { listOf(PaletteFallback) }, count)
        .sortedByDescending(::lightness)
}

/** Lowers only OkLab lightness as needed so white player controls remain legible on each stop. */
private fun contrastSafeStop(color: Rgb): Rgb {
    if (color.contrastWithWhite() >= 4.5) return color
    val lab = color.toOkLab()
    var safe = 0.0
    var unsafe = lab.l
    repeat(18) {
        val candidateL = (safe + unsafe) * 0.5
        val candidate = okLabToRgb(candidateL, lab.a, lab.b)
        if (candidate.contrastWithWhite() >= 4.5) safe = candidateL else unsafe = candidateL
    }
    return okLabToRgb(safe, lab.a, lab.b)
}

/** Creates smooth shortest-hue-arc OkLCH samples for Compose's otherwise sRGB-interpolated brush. */
internal fun interpolateArtworkGradient(colors: List<Rgb>, stepsPerSegment: Int = 4): List<Rgb> {
    if (colors.size < 2 || stepsPerSegment <= 0) return colors
    val result = ArrayList<Rgb>((colors.size - 1) * stepsPerSegment + 1)
    for (index in 0 until colors.lastIndex) {
        val first = colors[index].toOkLab()
        val second = colors[index + 1].toOkLab()
        val firstChroma = sqrt(first.a * first.a + first.b * first.b)
        val secondChroma = sqrt(second.a * second.a + second.b * second.b)
        val firstHueRaw = atan2(first.b, first.a) * 180.0 / PI
        val secondHueRaw = atan2(second.b, second.a) * 180.0 / PI
        val firstHue = if (firstChroma < 0.015) secondHueRaw else firstHueRaw
        val secondHue = if (secondChroma < 0.015) firstHue else secondHueRaw
        val hueDelta = (secondHue - firstHue + 540.0) % 360.0 - 180.0
        for (step in 0 until stepsPerSegment) {
            val amount = step.toDouble() / stepsPerSegment
            val hue = (firstHue + hueDelta * amount) * PI / 180.0
            val chroma = firstChroma + (secondChroma - firstChroma) * amount
            val light = first.l + (second.l - first.l) * amount
            result += contrastSafeStop(okLabToRgb(light, chroma * cos(hue), chroma * sin(hue)))
        }
    }
    result += contrastSafeStop(colors.last())
    return result
}

private fun completeGradient(source: List<Rgb>, count: Int): List<Rgb> {
    val result = source.take(count).toMutableList()
    var variant = 1
    while (result.size < count) {
        val original = source[(result.size - source.size).mod(source.size)]
        val lab = original.toOkLab()
        val direction = if (variant % 2 == 0) 1.0 else -1.0
        val offset = 0.075 * ((variant + 1) / 2).coerceAtMost(3)
        val generated = okLabToRgb(
            l = (lab.l + direction * offset).coerceIn(0.08, 0.92),
            a = lab.a,
            b = lab.b,
        )
        result += generated
        variant++
    }
    return result
}
