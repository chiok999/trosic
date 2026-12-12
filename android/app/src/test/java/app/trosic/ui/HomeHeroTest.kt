package app.trosic.ui

import java.io.File
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero's decisions, tested where they are decidable.
 *
 * The hero is the first thing anyone sees, and it is the first surface painted from a cover rather
 * than from the brand purple. Its failure modes are not crashes - they are an invisible play
 * button, a fan that reads as a rendering bug, or a "personal" hero built from nothing.
 */
class HomeHeroTest {

    // ------------------------------------------------------------------ covers

    @Test
    fun `covers keep their order and drop blanks`() {
        val covers = heroCovers(listOf("https://a/1.jpg", null, "https://a/2.jpg", "  ", "https://a/3.jpg"))
        assertEquals(listOf("https://a/1.jpg", "https://a/2.jpg", "https://a/3.jpg"), covers)
    }

    @Test
    fun `only https covers are used`() {
        // The palette loader refuses anything that is not https (CoverPalette.kt:50). Handing it a
        // plain-http or file url would simply return null after a wasted round trip.
        val covers = heroCovers(listOf("http://a/1.jpg", "file:///tmp/x.jpg", "https://a/2.jpg"))
        assertEquals(listOf("https://a/2.jpg"), covers)
    }

    @Test
    fun `the same cover twice is shown once`() {
        // A feed repeats covers constantly (one album, several cards). A fan of the same sleeve
        // three times looks like a bug, not like a mix.
        val covers = heroCovers(listOf("https://a/1.jpg", "https://a/1.jpg", "https://a/2.jpg"))
        assertEquals(listOf("https://a/1.jpg", "https://a/2.jpg"), covers)
    }

    @Test
    fun `a fan is never padded to three with a placeholder`() {
        // Two real covers stay two. The third would have to be invented, and an invented cover
        // renders as a grey square - indistinguishable from a failed load.
        assertEquals(2, heroCovers(listOf("https://a/1.jpg", "https://a/2.jpg")).size)
        assertEquals(1, heroCovers(listOf("https://a/1.jpg")).size)
        assertEquals(0, heroCovers(listOf(null, "")).size)
    }

    @Test
    fun `at most three covers are taken`() {
        assertEquals(3, heroCovers(listOf("https://a/1.jpg", "https://a/2.jpg", "https://a/3.jpg", "https://a/4.jpg")).size)
    }

    // ------------------------------------------------------------------ the approved surface

    @Test
    fun `the feature uses the flat charcoal surface and its own ink`() {
        // §10: a flat charcoal surface with a 1 dp border. §4 forbids gradients on the page and
        // says text contrast must not depend on the artwork - which is exactly what the previous
        // cover-wash hero did, and why it needed OnColourSurface to rescue its ink.
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val hero = source.substringAfter("private fun HomeHero(")
            .substringBefore("@Composable\nprivate fun HomeCategoryGrid")
        assertTrue("the feature must paint T.c.feature", hero.contains("T.c.feature"))
        assertTrue("its border must be T.c.featureLine", hero.contains("T.c.featureLine"))
        assertTrue("its primary ink must be T.c.onFeature", hero.contains("T.c.onFeature"))
        assertTrue("its secondary ink must be T.c.onFeatureMuted", hero.contains("T.c.onFeatureMuted"))
    }

    @Test
    fun `the feature paints no gradient and needs no on-colour remap`() {
        // A flat surface cannot move its own contrast, so the OnColourSurface wrapper is not just
        // unnecessary here - using it would hide a gradient if one came back.
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val hero = source.substringAfter("private fun HomeHero(")
            .substringBefore("@Composable\nprivate fun HomeCategoryGrid")
        assertFalse("a flat surface must not paint a gradient", hero.contains("Brush.verticalGradient") || hero.contains("Brush.linearGradient"))
        assertFalse("no wash means no remap", hero.contains("OnColourSurface"))
        assertFalse("and no cover-derived palette", hero.contains("rememberCoverPalette"))
    }

    @Test
    fun `the play control is the handoff's forty-two dp disc`() {
        // 42 dp visible in a 44 dp target, per §10 - and the spec's is smaller than the 64 dp the
        // previous hero used, because the feature is now a bounded card rather than a full-bleed
        // banner.
        assertEquals(42f, FLOW_PLAY_DISC_DP, 0.01f)
    }
}
