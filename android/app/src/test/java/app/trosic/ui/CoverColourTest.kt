package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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

    /** The gradient colour the palette hands to the player clears 4.5:1 for every palette colour. */
    @Test
    fun `paletteFor produces a gradient colour safe for white text`() {
        val palette = listOf(
            0xFFA238FF.toInt(), 0xFFFF6338.toInt(), 0xFF2FD3C0.toInt(), 0xFFFFC24B.toInt(),
            0xFF4E8BFF.toInt(), 0xFFFF5C8A.toInt(), 0xFF8BE04E.toInt(), 0xFFC7C9D6.toInt(),
        )
        for (argb in palette) {
            // A 64x64 block of one colour is the simplest honest cover.
            val pixels = IntArray(64 * 64) { argb }
            val entry = paletteFor(pixels)
            assertTrue(
                "gradient from ${Integer.toHexString(argb)} is " +
                    "${entry.background.contrastWithWhite()}:1",
                entry.background.contrastWithWhite() >= 4.5,
            )
        }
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
        assertEquals(PaletteFallback, paletteFor(IntArray(100) { 0x00FFFFFF }).accent)
    }

    /** An empty array must not throw - a failed decode produces one. */
    @Test
    fun `an empty pixel array falls back instead of throwing`() {
        assertEquals(PaletteFallback, paletteFor(IntArray(0)).accent)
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

    /** Colours inside one 16-value bucket average out instead of snapping to the bucket corner. */
    @Test
    fun `similar colours average rather than snapping to a bucket`() {
        val pixels = IntArray(2) { if (it == 0) 0xFF203040.toInt() else 0xFF223242.toInt() }
        val picked = dominantOrNull(pixels)
        assertEquals(Rgb(0x21, 0x31, 0x41), picked)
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
}
