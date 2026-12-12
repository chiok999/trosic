package app.trosic.ui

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

    // ------------------------------------------------------------------ fan geometry

    @Test
    fun `a single cover is straight on`() {
        // Rotating one cover 6 degrees with nothing to fan against reads as a rendering fault.
        assertEquals(listOf(0f to 0f), heroFan(1))
    }

    @Test
    fun `three covers fan symmetrically about the centre`() {
        val fan = heroFan(3)
        assertEquals(3, fan.size)
        // Brief §4B: -6, 0, +6.
        assertEquals(listOf(-6f, 0f, 6f), fan.map { it.first })
        assertEquals(0f, fan[1].second, 0.001f)
        // Equal and opposite, so the fan is centred on the card.
        assertEquals(-fan[0].second, fan[2].second, 0.001f)
        assertTrue("the centre cover must sit in the middle, not be nudged", fan[1].second == 0f)
    }

    @Test
    fun `two covers fan without a centre piece`() {
        val fan = heroFan(2)
        assertEquals(2, fan.size)
        assertEquals(-fan[0].second, fan[1].second, 0.001f)
        // No cover at exactly 0 offset, or it would sit on top of the other.
        assertTrue("two covers must not overlie each other", fan.none { it.second == 0f })
    }

    @Test
    fun `the fan opens outward and symmetrically for any count`() {
        for (count in 1..6) {
            val fan = heroFan(count)
            assertEquals("fan size for $count", count, fan.size)
            if (count > 1) {
                // Rotation and offset must both increase monotonically left to right.
                assertEquals("rotations ascend", fan.map { it.first }.sorted(), fan.map { it.first })
                assertEquals("offsets ascend", fan.map { it.second }.sorted(), fan.map { it.second })
                // Outer covers mirror each other.
                assertEquals(-fan.first().second, fan.last().second, 0.001f)
            }
        }
    }

    // ------------------------------------------------------------------ drift

    @Test
    fun `drift stays inside the gradient`() {
        assertEquals(0f, heroDrift(reduced = false, fraction = -3f), 0.0001f)
        assertEquals(1f, heroDrift(reduced = false, fraction = 4f), 0.0001f)
        assertEquals(0.25f, heroDrift(reduced = false, fraction = 0.25f), 0.0001f)
    }

    @Test
    fun `reduced motion stills the drift rather than resetting it`() {
        // Zero is the gradient's resting state - a different picture. Honouring the setting must
        // not change what the hero looks like, only whether it moves.
        assertEquals(0.5f, heroDrift(reduced = true, fraction = 0f), 0.0001f)
        assertEquals(0.5f, heroDrift(reduced = true, fraction = 0.93f), 0.0001f)
    }

    @Test
    fun `the drift cycle is the brief's twenty seconds`() {
        assertEquals(20_000, HERO_DRIFT_MS)
    }

    @Test
    fun `the play disc is the brief's sixty four dp`() {
        // Up from the 56 dp the flat hero used (DesignScreens.kt:1803).
        assertEquals(64, HERO_PLAY_DISC_DP)
    }

    // ------------------------------------------------------------------ ink

    @Test
    fun `the hero composable chooses theme tokens, never a literal colour`() {
        // The old hero's ink was a literal `Color.White`, which was correct on the flat purple box
        // and is wrong on a cover wash: a white sleeve in light mode washes to nearly white and
        // white ink on it disappears. Nothing else in the app would catch that - it compiles, it
        // runs, and it is only wrong for *some* album covers in *one* theme.
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val hero = source.substringAfter("private fun HomeHero(")
            .substringBefore("@Composable\nprivate fun HomeCategoryGrid")

        val literals = listOf("Color.White", "Color.Black")
        val found = literals.filter { hero.contains(it) }
        assertEquals(
            "HomeHero paints a cover-coloured surface, so its ink must be T.c.t1 and its disc T.c.bg. " +
                "A literal here is invisible on the wrong cover in the wrong theme.",
            emptyList<String>(),
            found,
        )
        // And it must actually ask for the theme's ink, rather than simply dropping the colours.
        assertTrue("HomeHero must draw its ink from T.c.t1", hero.contains("T.c.t1"))
        assertTrue("HomeHero must fill the play disc with T.c.bg", hero.contains("T.c.bg"))
    }

    @Test
    fun `the hero is drawn on an on-colour surface`() {
        // The cover wash is a coloured background. 1.10.29's mechanism is what makes every ink
        // token on it correct; a hero outside it is a fourth per-screen workaround.
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val hero = source.substringAfter("private fun HomeHero(")
            .substringBefore("@Composable\nprivate fun HomeCategoryGrid")
        assertTrue("HomeHero must be wrapped in OnColourSurface", hero.contains("OnColourSurface"))
    }
}
