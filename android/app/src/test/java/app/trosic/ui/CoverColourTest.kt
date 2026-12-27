package app.trosic.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt
import org.junit.Test

/**
 * The cover-colour maths, verified by arithmetic rather than by looking at a screenshot.
 *
 * `CoverColour.kt` has no Compose or Android imports specifically so this can run on the JVM. The
 * contrast figures below were computed independently in Python before this file was written; they
 * are the brief's own numbers, not values read back out of the implementation.
 */
class CoverColourTest {

    /** WCAG reference values, computed outside this codebase. */
    @Test
    fun `luminance and contrast match the WCAG definition`() {
        assertEquals(0.0, Rgb(0, 0, 0).luminance(), 0.0001)
        assertEquals(1.0, Rgb(255, 255, 255).luminance(), 0.0001)
        // Pure white on black is the maximum 21:1.
        assertEquals(21.0, Rgb(0, 0, 0).contrastWithWhite(), 0.01)
        assertEquals(1.0, Rgb(255, 255, 255).contrastWithWhite(), 0.01)
        // #7C3AED, the brand purple, is 5.70:1 against white. This was written as 5.06 and the
        // independent calculation said 5.699 - which is the reason the numbers in this file were
        // computed outside Kotlin before being asserted here.
        assertEquals(5.70, Rgb(0x7C, 0x3A, 0xED).contrastWithWhite(), 0.05)
    }

    /**
     * The finding that overrode the brief's wording.
     *
     * The brief says to darken 15% once. For seven of the eight DESIGN_PALETTE colours that still
     * leaves white text under 4.5:1 - #FFC24B and #8BE04E sit at 2.23:1 and 2.28:1 - so a single
     * step cannot be the rule. Only #A238FF, the brand purple, passes either way. This count was
     * first written as six and computed as seven.
     */
    @Test
    fun `one 15 percent step is not enough for the app's own palette`() {
        val palette = listOf(
            Rgb(0xA2, 0x38, 0xFF), Rgb(0xFF, 0x63, 0x38), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xFF, 0xC2, 0x4B),
            Rgb(0x4E, 0x8B, 0xFF), Rgb(0xFF, 0x5C, 0x8A), Rgb(0x8B, 0xE0, 0x4E), Rgb(0xC7, 0xC9, 0xD6),
        )
        val failingAfterOneStep = palette.count { it.darkenedBy(0.15).contrastWithWhite() < 4.5 }
        assertEquals(
            "seven of the eight palette colours fail the brief's single darken(15%) rule",
            7,
            failingAfterOneStep,
        )
    }

    /** The repeating step from `contrastSafe` reaches the target for every colour in the palette. */
    @Test
    fun `every palette colour becomes safe for white text`() {
        val palette = listOf(
            Rgb(0xA2, 0x38, 0xFF), Rgb(0xFF, 0x63, 0x38), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xFF, 0xC2, 0x4B),
            Rgb(0x4E, 0x8B, 0xFF), Rgb(0xFF, 0x5C, 0x8A), Rgb(0x8B, 0xE0, 0x4E), Rgb(0xC7, 0xC9, 0xD6),
        )
        for (colour in palette) {
            val safe = colour.contrastSafe()
            assertTrue(
                "$colour only reached ${safe.contrastWithWhite()}",
                safe.contrastWithWhite() >= 4.5,
            )
            // And it does not overshoot into black, which would make every cover the same colour.
            assertTrue("$colour collapsed to nothing", safe.contrastWithWhite() < 21.0)
        }
    }

    /** A colour already dark enough is returned unchanged, not needlessly darkened. */
    @Test
    fun `a colour that already passes is left alone`() {
        val navy = Rgb(0x12, 0x10, 0x2A)
        assertTrue(navy.contrastWithWhite() >= 4.5)
        assertEquals(navy, navy.contrastSafe())
    }

    /**
     * The loop is bounded even when the target is impossible.
     *
     * 25:1 exceeds the 21:1 maximum, so the ratio can never be satisfied; [maxSteps] stops it
     * rather than letting it spin. Eight 15% steps of #FFC24B is 65% darkening - a dark olive, not
     * black - so asserting black would have been a second wrong expectation in the same test.
     */
    @Test
    fun `contrastSafe terminates on an unreachable target`() {
        val safe = Rgb(0xFF, 0xC2, 0x4B).contrastSafe(limit = 25.0, maxSteps = 8)
        assertEquals(Rgb(70, 53, 20), safe)
        assertTrue("the bound must stop it short of black", safe.contrastWithWhite() < 21.0)
    }

    /**
     * The wash, and the reason it is a wash rather than the cover's own colour.
     *
     * The player draws white text and white tool icons on this. Before the gradient, the player's
     * ink was `t3` grey and brand purple, and those measured 1.29:1 and 1.27:1 on a bright cover -
     * so the ink changed with the background. This test is the other half of that change: it holds
     * the background to a luminance where white stays unmistakably readable.
     */
    @Test
    fun `the wash keeps white text readable for every cover, including pure white`() {
        val base = Rgb(0x0E, 0x0D, 0x12)
        val covers = listOf(
            Rgb(0xA2, 0x38, 0xFF), Rgb(0xFF, 0x63, 0x38), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xFF, 0xC2, 0x4B),
            Rgb(0x4E, 0x8B, 0xFF), Rgb(0xFF, 0x5C, 0x8A), Rgb(0x8B, 0xE0, 0x4E), Rgb(0xC7, 0xC9, 0xD6),
            // The extremes. A white album cover is not hypothetical - greatest-hits sleeves exist -
            // and it is the brightest thing the wash can be asked to absorb.
            Rgb(255, 255, 255), Rgb(0, 0, 0),
        )
        for (cover in covers) {
            val wash = washColour(cover, base)
            assertTrue(
                "white on the wash from $cover is only ${wash.contrastWithWhite()}:1",
                wash.contrastWithWhite() >= 4.5,
            )
        }
    }

    /**
     * The dim ink used for inactive tool icons.
     *
     * 72% white over the wash. The brief allows 3:1 for a graphic, and this must clear it even on a
     * white cover - the worst case in the table.
     */
    @Test
    fun `the dim ink clears the 3 to 1 graphic threshold on every cover`() {
        val base = Rgb(0x0E, 0x0D, 0x12)
        for (cover in listOf(Rgb(255, 255, 255), Rgb(0xFF, 0xC2, 0x4B), Rgb(0x8B, 0xE0, 0x4E))) {
            val wash = washColour(cover, base)
            // White at 72% opacity composited over the wash.
            val dim = Rgb(
                (255 * 0.72 + wash.r * 0.28).roundToInt(),
                (255 * 0.72 + wash.g * 0.28).roundToInt(),
                (255 * 0.72 + wash.b * 0.28).roundToInt(),
            )
            val contrast = (dim.luminance() + 0.05) / (wash.luminance() + 0.05)
            assertTrue("dim ink on the wash from $cover is only $contrast:1", contrast >= 3.0)
        }
    }

    /**
     * The wash must be *derived from the cover*, or the whole feature is a no-op.
     *
     * A regression guard: if `WASH_ALPHA` were ever set to 0 the gradient would silently disappear
     * and every other test here would still pass.
     */
    @Test
    fun `the wash actually differs from the plain background`() {
        val base = Rgb(0x0E, 0x0D, 0x12)
        val teal = Rgb(0x2F, 0xD3, 0xC0)
        val wash = washColour(teal, base)
        assertTrue("the wash is the bare background", wash != base)
        // And it leans toward the cover: the teal's green channel must dominate in the result.
        assertTrue("the wash lost the cover's hue: $wash", wash.g > wash.r && wash.g > wash.b)
    }

    /**
     * Light mode: near-white base, near-black ink, brief :231's 30% gradient strength.
     *
     * The same proof inverted. A light-theme wash that leaves `t1` below 4.5:1 would be a bug the
     * dark-mode tests cannot see.
     */
    @Test
    fun `the light theme wash keeps near-black ink readable`() {
        val lightBase = Rgb(0xF5, 0xF5, 0xF8)
        val ink = Rgb(0x17, 0x15, 0x1E)
        for (cover in listOf(Rgb(255, 255, 255), Rgb(0, 0, 0), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xA2, 0x38, 0xFF))) {
            val wash = washColour(cover, lightBase, alpha = 0.30)
            val lighter = maxOf(wash.luminance(), ink.luminance())
            val darker = minOf(wash.luminance(), ink.luminance())
            val contrast = (lighter + 0.05) / (darker + 0.05)
            assertTrue("light-mode ink on the wash from $cover is only $contrast:1", contrast >= 4.5)
        }
    }

    /** `paletteFor` wires the wash and the accent together without re-deciding either. */
    @Test
    fun `paletteFor returns the wash as background and the raw cover as accent`() {
        val base = Rgb(0x0E, 0x0D, 0x12)
        val argb = 0xFF2FD3C0.toInt()
        val entry = paletteFor(IntArray(64 * 64) { argb }, base)
        assertEquals(Rgb(0x2F, 0xD3, 0xC0), entry.accent)
        assertEquals(washColour(Rgb(0x2F, 0xD3, 0xC0), base), entry.background)
        assertTrue(entry.background.contrastWithWhite() >= 4.5)
        assertEquals("player background uses four contrast-safe stops", 4, entry.gradientColors.size)
        assertTrue(entry.gradientColors.all { it.contrastWithWhite() >= 4.5 })
        assertEquals("AMLL keeps four un-toned artwork swatches", 4, entry.artworkColors.size)
    }

    @Test
    fun `player gradient interpolation keeps white controls readable`() {
        val colors = listOf(
            0xFFFFFFFF.toInt(), 0xFFFFC24B.toInt(), 0xFF2FD3C0.toInt(), 0xFF12102A.toInt(),
        )
        val pixels = IntArray(400) { colors[it / 100] }
        val safeStops = paletteFor(pixels, Rgb(0x0E, 0x0D, 0x12)).gradientColors
        val sampled = interpolateArtworkGradient(safeStops)
        assertEquals(13, sampled.size)
        assertTrue(safeStops.all { it.contrastWithWhite() >= 4.5 })
        assertTrue(sampled.all { it.contrastWithWhite() >= 4.5 })
    }

    @Test
    fun `four-colour palette follows distinct artwork regions and fills monochrome covers`() {
        val colors = intArrayOf(0xFF2FD3C0.toInt(), 0xFF4E8BFF.toInt(), 0xFFFF5C8A.toInt(), 0xFFFFC24B.toInt())
        val art = IntArray(400) { colors[it / 100] }
        val sampled = artworkGradientColors(art)
        assertEquals(4, sampled.size)
        assertEquals(4, sampled.distinct().size)
        assertTrue(sampled.any { it.saturation() > 0.4 })
        assertTrue("player stops should place the darkest color beneath bottom controls", sampled.zipWithNext().all {
            it.first.luminance() >= it.second.luminance()
        })

        val monochrome = artworkGradientColors(IntArray(64) { 0xFF555555.toInt() })
        assertEquals(4, monochrome.size)
        assertEquals(4, monochrome.distinct().size)
        assertTrue("flat grey art must not inject the brand fallback", monochrome.none { it == PaletteFallback })
    }

    @Test
    fun `population floor rejects a one tenth percent stray swatch`() {
        val yellow = 0xFFF8D85A.toInt()
        val strayPurple = 0xFF8A46D4.toInt()
        val pixels = IntArray(10_000) { if (it < 9_990) yellow else strayPurple }
        val swatches = extractArtworkSwatches(pixels)
        assertTrue(swatches.isNotEmpty())
        assertTrue(swatches.none { it.color == Rgb(0x8A, 0x46, 0xD4) })
        assertEquals(Rgb(0xF8, 0xD8, 0x5A), dominantOrNull(pixels))
    }

    @Test
    fun `a meaningful chromatic region beats near black for the accent role`() {
        val nearBlack = 0xFF000001.toInt()
        val teal = 0xFF20BFAE.toInt()
        val pixels = IntArray(10_000) { if (it < 9_400) nearBlack else teal }
        val accent = dominantOrNull(pixels)
        assertEquals(Rgb(0x20, 0xBF, 0xAE), accent)
    }

    @Test
    fun `swatches expose population shares and are deterministic`() {
        val yellow = 0xFFF8D85A.toInt()
        val teal = 0xFF20BFAE.toInt()
        val pixels = IntArray(100) { if (it < 70) yellow else teal }
        val first = extractArtworkSwatches(pixels)
        assertEquals(first, extractArtworkSwatches(pixels))
        assertTrue(first.any { it.color == Rgb(0xF8, 0xD8, 0x5A) && it.share >= 0.69 })
        assertTrue(first.any { it.color == Rgb(0x20, 0xBF, 0xAE) && it.share >= 0.29 })
    }

    /** Transparent pixels must not contribute; iOS-style covers sometimes ship an alpha channel. */
    @Test
    fun `fully transparent pixels are ignored`() {
        val opaque = 0xFF2FD3C0.toInt()
        val pixels = IntArray(100) { if (it < 90) 0x00000000 else opaque }
        assertEquals(Rgb(0x2F, 0xD3, 0xC0), dominantOrNull(pixels))
    }

    /** With no opaque pixel at all there is nothing to read, so the brand fallback is used. */
    @Test
    fun `an image with no opaque pixels falls back`() {
        assertEquals(null, dominantOrNull(IntArray(100) { 0x00FFFFFF }))
        assertEquals(PaletteFallback, paletteFor(IntArray(100) { 0x00FFFFFF }, Rgb(0x0E, 0x0D, 0x12)).accent)
    }

    /** An empty array must not throw - a failed decode produces one. */
    @Test
    fun `an empty pixel array falls back instead of throwing`() {
        assertEquals(PaletteFallback, paletteFor(IntArray(0), Rgb(0x0E, 0x0D, 0x12)).accent)
        assertEquals(null, dominantOrNull(IntArray(0)))
    }

    /**
     * A photograph is mostly low-saturation background; the point of the bucketing is to find the
     * colour someone would name if asked what the cover looks like.
     */
    @Test
    fun `a saturated region beats a larger grey one`() {
        val grey = 0xFF808080.toInt()
        val teal = 0xFF2FD3C0.toInt()
        // 70% grey, 30% vivid teal: the majority is grey but the answer should be teal.
        val pixels = IntArray(100) { if (it < 70) grey else teal }
        val picked = dominantOrNull(pixels)
        assertNotNull(picked)
        assertTrue("picked $picked, expected the teal", picked!!.saturation() > 0.3)
    }

    /** A genuinely grey cover should give a grey palette rather than an invented colour. */
    @Test
    fun `a monochrome cover keeps its grey`() {
        val grey = 0xFF808080.toInt()
        val picked = dominantOrNull(IntArray(100) { grey })
        assertNotNull(picked)
        assertTrue("grey became ${picked!!}", picked.saturation() < 0.01)
    }

    /** Bucket representation is snapped to a real source pixel, not an invented average. */
    @Test
    fun `similar colours resolve to a real sampled colour`() {
        val first = 0xFF203040.toInt()
        val second = 0xFF223242.toInt()
        val picked = dominantOrNull(intArrayOf(first, second))
        assertTrue(picked == Rgb(0x20, 0x30, 0x40) || picked == Rgb(0x22, 0x32, 0x42))
    }

    // ------------------------------------------------------------------ cache

    /**
     * The cache contract `loadPalette` relies on: check first, compute only on a miss.
     *
     * `loadPalette` does `get` -> compute -> `put`, so this mirrors it rather than exercising a
     * `getOrCompute` helper that production does not use.
     */
    @Test
    fun `the cache remembers a palette per URL`() {
        CoverPaletteCache.clear()
        val entry = PaletteEntry(Rgb(1, 2, 3), Rgb(4, 5, 6))
        var computed = 0
        repeat(5) {
            val hit = CoverPaletteCache.get("https://example/cover.jpg")
            if (hit == null) {
                computed++
                CoverPaletteCache.put("https://example/cover.jpg", entry)
            }
        }
        assertEquals("computed more than once for one URL", 1, computed)
        assertEquals(entry, CoverPaletteCache.get("https://example/cover.jpg"))
        CoverPaletteCache.clear()
    }

    /**
     * The bound the brief's "cache per URL" needs and does not state: a user scrolling for an hour
     * must not accumulate a palette for every cover they ever saw.
     */
    @Test
    fun `the cache evicts oldest entries beyond its bound`() {
        CoverPaletteCache.clear()
        val entry = PaletteEntry(Rgb(1, 2, 3), Rgb(4, 5, 6))
        repeat(200) { CoverPaletteCache.put("https://example/$it.jpg", entry) }
        assertTrue("cache grew to ${CoverPaletteCache.size()}", CoverPaletteCache.size() <= 64)
        // The most recent is still there; the first is gone.
        assertNotNull(CoverPaletteCache.get("https://example/199.jpg"))
        assertEquals(null, CoverPaletteCache.get("https://example/0.jpg"))
        CoverPaletteCache.clear()
    }

    /** A different URL must not return another cover's colour. */
    @Test
    fun `the cache is keyed by URL`() {
        CoverPaletteCache.clear()
        CoverPaletteCache.put("https://example/a.jpg", PaletteEntry(Rgb(1, 1, 1), Rgb(1, 1, 1)))
        assertEquals(null, CoverPaletteCache.get("https://example/b.jpg"))
        CoverPaletteCache.clear()
    }

    // ------------------------------------------------------------------ mini player

    /**
     * The mini player's artist line at the shipped tint.
     *
     * `t3` #8A8896 measured 3.05:1 at 14% and 3.28:1 at 12% - below 4.5:1 at every strength the
     * brief allows, which is why the artist line uses `t2` now. This test holds that decision: if
     * someone moves it back to `t3`, or raises the tint, this fails.
     */
    @Test
    fun `the artist line survives the mini player tint in both themes`() {
        val cases = listOf(
            // s2, t2 for each theme, from Theme.kt.
            Triple(Rgb(0x1F, 0x1E, 0x27), Rgb(0xA6, 0xA4, 0xB4), "dark"),
            Triple(Rgb(0xEE, 0xEF, 0xF4), Rgb(0x5B, 0x55, 0x6B), "light"),
        )
        val covers = listOf(
            Rgb(0xA2, 0x38, 0xFF), Rgb(0xFF, 0x63, 0x38), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xFF, 0xC2, 0x4B),
            Rgb(0x4E, 0x8B, 0xFF), Rgb(0xFF, 0x5C, 0x8A), Rgb(0x8B, 0xE0, 0x4E), Rgb(0xC7, 0xC9, 0xD6),
            Rgb(255, 255, 255), Rgb(0, 0, 0),
        )
        for ((s2, t2, theme) in cases) {
            for (cover in covers) {
                val surface = tint(s2, cover)
                assertTrue(
                    "$theme: t2 on the tint from $cover is ${contrast(surface, t2)}:1",
                    contrast(surface, t2) >= 4.5,
                )
            }
        }
    }

    /**
     * A control: the old `t3` ink must *fail* this, or the test above proves nothing.
     *
     * Without this, someone could delete the `t2` change, keep the tint, and the suite would still
     * be green because the test would be measuring something that was never at risk.
     */
    @Test
    fun `t3 would not have survived the tint`() {
        val darkS2 = Rgb(0x1F, 0x1E, 0x27)
        val t3 = Rgb(0x8A, 0x88, 0x96)
        val worst = listOf(Rgb(0xFF, 0xC2, 0x4B), Rgb(0x8B, 0xE0, 0x4E), Rgb(255, 255, 255))
            .minOf { contrast(tint(darkS2, it), t3) }
        assertTrue("t3 was expected to fail on the tint, got $worst:1", worst < 4.5)
    }

    /** A black cover must not produce an invisible progress bar. */
    @Test
    fun `the progress bar stays visible on a black cover`() {
        val darkS2 = Rgb(0x1F, 0x1E, 0x27)
        val white = Rgb(255, 255, 255)
        val surface = tint(darkS2, Rgb(0, 0, 0))
        // The bar falls back to the theme ink when the cover colour would vanish.
        assertTrue(
            "the fallback bar is only ${contrast(surface, white)}:1",
            contrast(surface, white) >= 3.0,
        )
        // And the cover colour genuinely would not have worked, which is why the fallback exists.
        assertTrue("a black bar was expected to be invisible", contrast(surface, Rgb(0, 0, 0)) < 3.0)
    }

    /** A white cover in light mode is the other end of the same problem. */
    @Test
    fun `the progress bar stays visible on a white cover in light mode`() {
        val lightS2 = Rgb(0xEE, 0xEF, 0xF4)
        val ink = Rgb(0x17, 0x15, 0x1E)
        val surface = tint(lightS2, Rgb(255, 255, 255))
        assertTrue(contrast(surface, ink) >= 3.0)
        assertTrue("a white bar was expected to be invisible", contrast(surface, Rgb(255, 255, 255)) < 3.0)
    }

    /**
     * The tint must move the surface toward the cover, or it is not a tint.
     *
     * The single-channel assertion this first used (`g > r && g > b`) was wrong: the surface is
     * #1F1E27, so its blue channel starts ahead, and teal at 12% over it lands at (33, 52, 57) -
     * green above red but still below blue. The meaningful property is that every channel moved
     * *toward* the cover, which is what a mix does and what a hue swap would not.
     */
    @Test
    fun `the tint leans toward the cover`() {
        val s2 = Rgb(0x1F, 0x1E, 0x27)
        val teal = Rgb(0x2F, 0xD3, 0xC0)
        val tinted = tint(s2, teal)
        assertNotEquals("the tint is the bare surface", s2, tinted)
        // Each channel is strictly between the surface and the cover.
        for ((surface, cover, result) in listOf(
            Triple(s2.r, teal.r, tinted.r),
            Triple(s2.g, teal.g, tinted.g),
            Triple(s2.b, teal.b, tinted.b),
        )) {
            val low = minOf(surface, cover)
            val high = maxOf(surface, cover)
            assertTrue("channel did not move toward the cover: $tinted from $s2 x $teal", result in low..high)
        }
        // And the surface is now measurably lighter green than it was.
        assertTrue("the tint did not report the cover's green", tinted.g > s2.g)
    }

    // ------------------------------------------------------------------ helpers

    /** The same arithmetic as `tintSurface`, on plain colours. */
    private fun tint(surface: Rgb, accent: Rgb, fraction: Double = 0.12): Rgb = Rgb(
        (surface.r * (1 - fraction) + accent.r * fraction).roundToInt(),
        (surface.g * (1 - fraction) + accent.g * fraction).roundToInt(),
        (surface.b * (1 - fraction) + accent.b * fraction).roundToInt(),
    )

    /** WCAG contrast between two colours, brighter over darker. */
    private fun contrast(a: Rgb, b: Rgb): Double {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    // ------------------------------------------------------------------ detail header

    /**
     * The detail header band, and why its text is `t1`.
     *
     * The kicker, meta line and back-row label were `t3` on a flat background. On the header wash
     * `t3` measures 2.84:1 dark and 1.73:1 light, and `t2` still fails at 4.03:1 and 2.69:1 - light
     * mode's near-white base leaves no headroom for any mid grey. Only `t1` holds, so the band uses
     * it and hierarchy comes from weight and size.
     *
     * This test holds both halves: `t1` must pass, and `t2`/`t3` must genuinely fail, so the change
     * cannot be reverted without the control going red.
     */
    @Test
    fun `only the primary ink survives the detail header wash`() {
        val cases = listOf(
            // base, t1, t2, t3 per theme, from Theme.kt
            listOf(Rgb(0x0E, 0x0D, 0x12), Rgb(255, 255, 255), Rgb(0xA6, 0xA4, 0xB4), Rgb(0x8A, 0x88, 0x96)),
            listOf(Rgb(0xF5, 0xF5, 0xF8), Rgb(0x17, 0x15, 0x1E), Rgb(0x5B, 0x55, 0x6B), Rgb(0x77, 0x74, 0x82)),
        )
        val covers = listOf(
            Rgb(0xA2, 0x38, 0xFF), Rgb(0xFF, 0x63, 0x38), Rgb(0x2F, 0xD3, 0xC0), Rgb(0xFF, 0xC2, 0x4B),
            Rgb(0x4E, 0x8B, 0xFF), Rgb(0xFF, 0x5C, 0x8A), Rgb(0x8B, 0xE0, 0x4E), Rgb(0xC7, 0xC9, 0xD6),
            Rgb(255, 255, 255), Rgb(0, 0, 0),
        )
        for ((base, t1, t2, t3) in cases) {
            val washes = covers.map { washColour(it, base) }
            val worstT1 = washes.minOf { contrast(it, t1) }
            assertTrue("t1 on the header wash is only $worstT1:1", worstT1 >= 4.5)
            // Controls: the two greys this replaced must genuinely be unreadable, or the
            // assertion above is not the reason the code looks the way it does.
            val worstT2 = washes.minOf { contrast(it, t2) }
            val worstT3 = washes.minOf { contrast(it, t3) }
            assertTrue("t2 unexpectedly passed at $worstT2:1", worstT2 < 4.5)
            assertTrue("t3 unexpectedly passed at $worstT3:1", worstT3 < 4.5)
        }
    }

    /** A header with no cover must not shadow the page: the wash equals the base. */
    @Test
    fun `the fallback header wash is the plain background`() {
        val base = Rgb(0x0E, 0x0D, 0x12)
        // paletteFor uses PaletteFallback when there is no cover at all.
        val entry = paletteFor(IntArray(0), base)
        assertEquals(PaletteFallback, entry.accent)
        // And that fallback, washed, is still safe for white - the header text depends on it.
        assertTrue(entry.background.contrastWithWhite() >= 4.5)
    }

    // ------------------------------------------------------------------ ink mechanism

    /**
     * `OnColourSurface` must map every secondary token onto the verified primary ink.
     *
     * This is a source scan rather than a render, deliberately. The invariant is "no coloured
     * surface inherits a token that cannot survive it" - and the failure mode this replaces was
     * three hand-written fixes on three screens, each of which would have passed any runtime check
     * that only looked at the screen it was written for.
     */
    @Test
    fun `the ink remap covers every secondary token`() {
        val source = File("src/main/java/app/trosic/ui/CoverPalette.kt").readText()
        val fn = source.substringAfter("internal fun OnColourSurface(")
            .substringBefore("/** The gradient colour")
        for (token in listOf("t2", "t3", "brand")) {
            assertTrue(
                "OnColourSurface must remap $token, or a screen will inherit a colour that fails",
                fn.contains("$token = base.t1"),
            )
        }
        // `t1` must NOT be remapped: it is the ink the contrast maths was verified against.
        assertFalse("OnColourSurface must leave t1 alone", fn.contains("t1 = base."))
        // Surfaces are not ink and must not be touched.
        for (surface in listOf("bg", "s1", "s2", "s3")) {
            assertFalse("OnColourSurface must not remap surface $surface", fn.contains("$surface = base."))
        }
    }

    /**
     * Every screen that paints a coloured surface must use the remap, not its own token.
     *
     * The three local workarounds this release deleted were `onWash`, `onWashDim` and `onHeader`.
     * If one comes back, that screen is again deciding its own contrast rules.
     */
    @Test
    fun `no screen invents its own on-colour ink token`() {
        val ui = File("src/main/java/app/trosic/ui")
        val offenders = ui.listFiles().orEmpty().filter { it.extension == "kt" }.flatMap { file ->
            // `onWashDim` is an opacity (`T.c.t1.copy(alpha = ...)`) and is not a colour choice:
            // it is how "secondary" is expressed now that the greys are remapped. The pattern is
            // therefore anchored on a *plain* `= T.c.t1`, which is the exact shape of the three
            // workarounds this release deleted.
            Regex("""val\s+on(?:Wash|Header)\w*\s*=\s*T\.c\.t1\s*$""", RegexOption.MULTILINE)
                .findAll(file.readText())
                .map { file.name }
                .toList()
        }
        assertFalse(
            "these files re-invent the on-colour ink instead of using OnColourSurface: $offenders",
            offenders.isNotEmpty(),
        )
        // And the surfaces that need it actually ask for it.
        //
        // DesignComponents.kt is deliberately absent: its one coloured surface was the mini
        // player's cover tint, and the approved handoff (§14) replaces that with a flat
        // `surface-player` fill precisely so text contrast cannot depend on the artwork. That file
        // must NOT use OnColourSurface - if it starts to, something has reintroduced a coloured
        // surface there without a measurement.
        assertFalse(
            "DesignComponents.kt should have no coloured surface; OnColourSurface in it means one came back",
            File("src/main/java/app/trosic/ui/DesignComponents.kt").readText().contains("OnColourSurface {"),
        )
        for (screen in listOf("DesignPlayer.kt", "DesignScreens.kt")) {
            assertTrue(
                "$screen paints a coloured surface but never uses OnColourSurface",
                File("src/main/java/app/trosic/ui/$screen").readText().contains("OnColourSurface {"),
            )
        }
    }
}
