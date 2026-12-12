package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The surface treatments: grain and glow.
 *
 * These are the first purely decorative things the app has, which makes them the easiest to get
 * subtly wrong - a texture that crawls, a tile that is smoother than it should be, a strength that
 * turns texture into dirt. The generator is pure, so all of that is testable without a device.
 */
class SurfaceTextureTest {

    // ------------------------------------------------------------------ generator

    @Test
    fun `the tile is the size it claims`() {
        assertEquals(GRAIN_TILE_PX * GRAIN_TILE_PX, grainTile().size)
        assertEquals(8 * 8, grainTile(size = 8).size)
    }

    @Test
    fun `every value is a legal alpha`() {
        // Out of range here is not a crash - it is a silently wrong colour after packing.
        assertTrue("alphas must stay in 0..255", grainTile().all { it in 0..GRAIN_MAX_ALPHA })
    }

    @Test
    fun `the same seed gives the same texture`() {
        // The grain is baked once and tiled. If this were not stable, the texture would crawl
        // between recompositions.
        assertEquals(grainTile().toList(), grainTile().toList())
        assertEquals(grainTile(seed = 7).toList(), grainTile(seed = 7).toList())
    }

    @Test
    fun `different seeds give different textures`() {
        assertFalse(grainTile(seed = 1).contentEquals(grainTile(seed = 2)))
    }

    @Test
    fun `the noise actually varies`() {
        // A tile that is mostly one value is a flat wash, not grain - it would look like a dirty
        // screen rather than like texture. The high byte of an LCG should use most of the range.
        val values = grainTile()
        val distinct = values.toHashSet().size
        assertTrue("expected a spread of values, got $distinct distinct", distinct > 128)
        val mean = values.average()
        assertTrue("mean should sit near the middle of the range, was $mean", mean in 100.0..155.0)
    }

    @Test
    fun `the tile does not repeat within itself`() {
        // A visible repeat in a 128px tile becomes a visible grid once tiled across a hero.
        val row = grainTile(size = 128).copyOfRange(0, 128)
        assertTrue("a row must not be one repeated value", row.toHashSet().size > 64)
    }

    @Test
    fun `a zero size is rejected rather than returning nothing`() {
        // Silent emptiness would render as no texture at all, which is a bug you cannot see.
        var threw = false
        try {
            grainTile(size = 0)
        } catch (expected: IllegalArgumentException) {
            threw = true
        }
        assertTrue("a zero-sized tile must be rejected", threw)
    }

    // ------------------------------------------------------------------ strengths

    @Test
    fun `no surface is grained hard enough to become dirt`() {
        // Above roughly 8% the texture starts reading as noise on the image rather than as paper.
        for (strength in GrainStrength.entries) {
            assertTrue(
                "$strength at ${strength.alpha} is too strong for a background surface",
                strength.alpha in 0f..0.08f,
            )
        }
    }

    @Test
    fun `the hero is the strongest and the header the weakest`() {
        // The hero is the largest flat colour on any screen; the header band is the thinnest.
        assertTrue(GrainStrength.Hero.alpha > GrainStrength.Player.alpha)
        assertTrue(GrainStrength.Player.alpha > GrainStrength.Header.alpha)
    }

    // ------------------------------------------------------------------ glow

    @Test
    fun `the glow sits mostly above the page`() {
        // A glow centred inside the page would light the middle of the content instead of the top
        // edge, which reads as a smudge over a card rather than as light behind the page.
        assertTrue("centre must start above the top edge", PageGlow.centreYFraction < 0f)
        assertTrue("radius must reach into the page", PageGlow.radiusFraction in 0.5f..1.5f)
    }

    @Test
    fun `the glow is subtle`() {
        assertTrue("a glow above 30% stops being ambient", PageGlow.alpha <= 0.30f)
    }
}
