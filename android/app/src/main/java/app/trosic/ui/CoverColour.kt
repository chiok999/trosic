package app.trosic.ui

import kotlin.math.pow
import kotlin.math.roundToInt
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
 * Cluster first, filter second.
 *
 * 1. 15-bit histogram (bounded work), 2. weighted k-means in OkLab so shades of one colour pool
 * their area, 3. population/chroma/distinctness selection, 4. snap to a real artwork pixel.
 *
 * The previous extractor thresholded each of 4,096 RGB444 buckets separately, so a sky or a face
 * spread over dozens of shades never qualified anywhere and the slots were padded with made-up
 * variants of whatever survived. Thresholds now apply to clusters, whose pooled area is the
 * colour's real share of the cover.
 */
internal fun extractArtworkSwatches(pixels: IntArray, count: Int = 4): List<ArtworkSwatch> {
    if (count <= 0) return emptyList()
    val clusters = clusterCover(pixels)
    if (clusters.isEmpty()) return emptyList()

    fun score(c: Cluster) = c.share.pow(0.6) * (0.04 + c.chroma)
    val eligible = clusters.filter {
        it.share >= MIN_SHARE || (it.chroma > VIVID_CHROMA && it.share >= MIN_VIVID_SHARE)
    }.ifEmpty { listOf(clusters.maxBy { it.share }) }

    // The first colour is the cover's identity: a real chromatic area wins over black or white.
    val identity = eligible.filter { it.share >= 0.05 && it.chroma >= 0.08 }.ifEmpty { eligible }
    val chosen = mutableListOf(identity.maxBy(::score))
    while (chosen.size < count) {
        val next = eligible
            .filter { c -> chosen.all { labDistance(it.lab, c.lab) >= MIN_SWATCH_DISTANCE } }
            .maxByOrNull { c ->
                score(c) * (chosen.minOf { labDistance(it.lab, c.lab) } / 0.25).coerceAtMost(1.0)
            } ?: break
        chosen += next
    }
    val real = snapToPixels(pixels, chosen.map { it.lab })
    return chosen.mapIndexed { i, c -> ArtworkSwatch(real[i], c.share) }
}

private class Cluster(val lab: OkLab, val share: Double) {
    val chroma = sqrt(lab.a * lab.a + lab.b * lab.b)
}

private fun labDistance(x: OkLab, y: OkLab): Double {
    val dl = x.l - y.l
    val da = x.a - y.a
    val db = x.b - y.b
    return sqrt(dl * dl + da * da + db * db)
}

/** Deterministic weighted k-means: same pixels, same answer. */
private fun clusterCover(pixels: IntArray): List<Cluster> {
    val n = IntArray(BINS)
    val sr = IntArray(BINS)
    val sg = IntArray(BINS)
    val sb = IntArray(BINS)
    for (p in pixels) {
        if (p ushr 24 < 128) continue
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        val i = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
        n[i]++
        sr[i] += r
        sg[i] += g
        sb[i] += b
    }
    val used = n.indices.filter { n[it] > 0 }
    if (used.isEmpty()) return emptyList()
    val points = used.map { Rgb(sr[it] / n[it], sg[it] / n[it], sb[it] / n[it]).toOkLab() }
    val weight = DoubleArray(used.size) { n[used[it]].toDouble() }
    val total = weight.sum()

    // Seeds: the biggest bin, then whatever is both sizeable and far from every seed.
    val centres = mutableListOf(points[weight.indices.maxBy { weight[it] }])
    val near = DoubleArray(points.size) { labDistance(points[it], centres[0]) }
    while (centres.size < minOf(CLUSTERS, points.size)) {
        val next = points.indices.maxBy { sqrt(weight[it]) * near[it] * near[it] }
        if (near[next] < 0.02) break
        centres += points[next]
        for (i in points.indices) near[i] = minOf(near[i], labDistance(points[i], points[next]))
    }

    val mass = DoubleArray(centres.size)
    repeat(ITERATIONS) {
        val l = DoubleArray(centres.size)
        val a = DoubleArray(centres.size)
        val b = DoubleArray(centres.size)
        mass.fill(0.0)
        for (i in points.indices) {
            val j = centres.indices.minBy { labDistance(points[i], centres[it]) }
            mass[j] += weight[i]
            l[j] += points[i].l * weight[i]
            a[j] += points[i].a * weight[i]
            b[j] += points[i].b * weight[i]
        }
        for (j in centres.indices) {
            if (mass[j] > 0) centres[j] = OkLab(l[j] / mass[j], a[j] / mass[j], b[j] / mass[j])
        }
    }
    return centres.indices.filter { mass[it] > 0 }.map { Cluster(centres[it], mass[it] / total) }
}

/** Replaces each cluster mean with the nearest colour that really occurs in the artwork. */
private fun snapToPixels(pixels: IntArray, targets: List<OkLab>): List<Rgb> {
    val best = DoubleArray(targets.size) { Double.POSITIVE_INFINITY }
    val found = IntArray(targets.size)
    for (p in pixels.toHashSet()) {
        if (p ushr 24 < 128) continue
        val lab = Rgb((p ushr 16) and 0xFF, (p ushr 8) and 0xFF, p and 0xFF).toOkLab()
        for (i in targets.indices) {
            val d = labDistance(lab, targets[i])
            if (d < best[i]) {
                best[i] = d
                found[i] = p
            }
        }
    }
    return found.map { Rgb((it ushr 16) and 0xFF, (it ushr 8) and 0xFF, it and 0xFF) }
}

private const val BINS = 32 * 32 * 32
private const val CLUSTERS = 12
private const val ITERATIONS = 10
private const val VIVID_CHROMA = 0.09
private const val MIN_SHARE = 0.03
private const val MIN_VIVID_SHARE = 0.008
private const val MIN_SWATCH_DISTANCE = 0.09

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
    val artStops = completeGradient(swatches.ifEmpty { FALLBACK_SWATCHES }, 4)
        .sortedByDescending(::lightness)
    val playerStops = artStops.map(::toneStop).sortedByDescending(::lightness)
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
    val swatches = extractArtworkSwatches(pixels, count)
    return completeGradient(swatches.ifEmpty { FALLBACK_SWATCHES }, count)
        .sortedByDescending(::lightness)
}

/**
 * Soft-knee tone curve, then the contrast guard. Unlike a hard clamp, two different light
 * colours stay two different colours.
 */
private fun toneStop(color: Rgb): Rgb {
    val lab = color.toOkLab()
    val l = if (lab.l <= TONE_KNEE) lab.l else TONE_KNEE + (lab.l - TONE_KNEE) * TONE_SLOPE
    val toned = if (l == lab.l) color else okLabToRgb(l, lab.a, lab.b)
    return contrastSafeStop(toned)
}

private const val TONE_KNEE = 0.45
private const val TONE_SLOPE = 0.18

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

/** Straight OkLab blends: a ramp never passes through a hue that neither of its ends has. */
internal fun interpolateArtworkGradient(colors: List<Rgb>, stepsPerSegment: Int = 4): List<Rgb> {
    if (colors.size < 2 || stepsPerSegment <= 0) return colors
    val result = ArrayList<Rgb>((colors.size - 1) * stepsPerSegment + 1)
    for (index in 0 until colors.lastIndex) {
        val x = colors[index].toOkLab()
        val y = colors[index + 1].toOkLab()
        for (step in 0 until stepsPerSegment) {
            val t = step.toDouble() / stepsPerSegment
            result += contrastSafeStop(
                okLabToRgb(x.l + (y.l - x.l) * t, x.a + (y.a - x.a) * t, x.b + (y.b - x.b) * t),
            )
        }
    }
    result += contrastSafeStop(colors.last())
    return result
}

/** Spare slots become shades of real colours, handed to the biggest areas first. */
private fun completeGradient(swatches: List<ArtworkSwatch>, count: Int): List<Rgb> {
    val source = swatches.take(count)
    val copies = IntArray(source.size) { 1 }
    repeat(count - source.size) {
        val i = source.indices.maxBy { source[it].share / (copies[it] + 0.5) }
        copies[i]++
    }
    return source.indices.flatMap { i ->
        val lab = source[i].color.toOkLab()
        val direction = if (lab.l > 0.45) -1.0 else 1.0
        List(copies[i]) { step ->
            if (step == 0) {
                source[i].color
            } else {
                okLabToRgb((lab.l + direction * step * 0.06).coerceIn(0.0, 1.0), lab.a, lab.b)
            }
        }
    }
}

private val FALLBACK_SWATCHES = listOf(ArtworkSwatch(PaletteFallback, 1.0))

/** Lyrics canvas: large type, so each corner only has to hold white at 3:1. */
internal fun lyricStop(color: Rgb): Rgb {
    val lab = color.toOkLab()
    var l = if (lab.l <= 0.55) lab.l else 0.55 + (lab.l - 0.55) * 0.25
    var out = if (l == lab.l) color else okLabToRgb(l, lab.a, lab.b)
    while (out.contrastWithWhite() < 3.0) {
        l -= 0.01
        out = okLabToRgb(l, lab.a, lab.b)
    }
    return out
}
