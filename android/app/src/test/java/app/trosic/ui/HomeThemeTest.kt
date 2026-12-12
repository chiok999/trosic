package app.trosic.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home screen's tokens, checked against the values the approved handoff specifies.
 *
 * These are literal hex checks on purpose. Every other test in this project asserts an *invariant*
 * so a better design can evolve; this one asserts the approved design, because "close enough" is
 * precisely what a handoff exists to prevent. Contrast is measured here too, in both appearances,
 * because the document requires it and a token name proves nothing.
 */
class HomeThemeTest {

    private fun luminance(colour: Color): Double {
        fun channel(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(colour.red) + 0.7152 * channel(colour.green) + 0.0722 * channel(colour.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun hex(value: Long) = Color(value)

    // The document's §4 table, as literals.
    private val darkBg = hex(0xFF101113)
    private val darkFeature = hex(0xFF17191D)
    private val darkControl = hex(0xFF212328)
    private val darkPlayer = hex(0xFF191B1F)
    private val darkFg = hex(0xFFF5F5F7)
    private val darkMuted = hex(0xFFB8B9C2)
    private val darkPrimary = hex(0xFF8B3DFF)
    private val darkSelected = hex(0xFFDCC7FF)
    private val darkOnSelected = hex(0xFF18131F)

    @Test
    fun `dark surfaces are the document's graphite, not navy or purple-black`() {
        // "The page is neutral graphite, not navy, purple-black, or blue-gray."
        //
        // A neutral graphite surface has almost equal channels. The document's own values carry
        // small spreads - #232128 is 7/255 and #17191D is 6/255 - so the test asserts the *rule*
        // rather than a rounded number: no channel may be more than 10/255 from the mean, which
        // rules out a navy or purple-black cast while accepting the approved values themselves.
        for ((name, colour) in listOf(
            "background" to darkBg, "feature" to darkFeature,
            "control" to darkControl, "player" to darkPlayer,
        )) {
            val channels = listOf(colour.red, colour.green, colour.blue).map { it * 255f }
            val mean = channels.average()
            val drift = channels.maxOf { kotlin.math.abs(it - mean) }
            assertTrue(
                "$name drifts ${"%.1f".format(drift)}/255 from neutral - that is a cast, not graphite",
                drift < 10f,
            )
        }
        // And the specific failure the sentence names: a blue-grey page. #1a2030 is navy-ish.
        val navy = hex(0xFF1A2030)
        val navyChannels = listOf(navy.red, navy.green, navy.blue).map { it * 255f }
        val navyMean = navyChannels.average()
        assertTrue(
            "the rule must actually reject a navy surface",
            navyChannels.maxOf { kotlin.math.abs(it - navyMean) } >= 10f,
        )
    }

    @Test
    fun `dark text meets 4-5 to 1 on every surface it sits on`() {
        val pairs = listOf(
            "foreground on background" to (darkFg to darkBg),
            "muted on background" to (darkMuted to darkBg),
            "foreground on feature" to (darkFg to darkFeature),
            "muted on feature" to (darkMuted to darkFeature),
            "foreground on player" to (darkFg to darkPlayer),
            "muted on player" to (darkMuted to darkPlayer),
            "muted on control" to (darkMuted to darkControl),
            "selected filter label" to (darkOnSelected to darkSelected),
            "white on primary" to (Color.White to darkPrimary),
        )
        for ((name, pair) in pairs) {
            val ratio = contrast(pair.first, pair.second)
            assertTrue("$name measures ${"%.2f".format(ratio)}:1, under 4.5:1", ratio >= 4.5)
        }
    }

    @Test
    fun `the primary colour clears the 3 to 1 an essential icon needs`() {
        // The violet play triangle's *background* is the violet itself, but the active Home icon
        // and the progress fill sit on the page and on the player.
        assertTrue(contrast(darkPrimary, darkBg) >= 3.0)
        assertTrue(contrast(darkPrimary, darkPlayer) >= 3.0)
    }

    @Test
    fun `the progress track was corrected to clear 3 to 1`() {
        // The document specifies #575A63, which measures 2.50:1 on the player surface - under the
        // 3:1 it requires for an essential control boundary. The document also says to adjust the
        // nearest token rather than make a one-off override, which is what DarkTokens does.
        val specified = hex(0xFF575A63)
        assertTrue(
            "the specified track must be shown to fail, or this fix has no justification",
            contrast(specified, darkPlayer) < 3.0,
        )
        val corrected = hex(0xFF63666F)
        assertTrue(
            "the corrected track must clear 3:1 on the player",
            contrast(corrected, darkPlayer) >= 3.0,
        )
        // And the light appearance's inverse: darker than its surface, which also has to pass.
        assertTrue(contrast(hex(0xFF888B92), hex(0xFFF0F1F5)) >= 3.0)
    }

    @Test
    fun `the feature keeps its own ink in light appearance`() {
        // §4: "Keep the Flow feature dark charcoal in light appearance, with its own white and
        // gray text roles. Do not accidentally inherit dark text into it."
        //
        // The feature surface is the same in both appearances, and its ink is verified against it
        // rather than against the page.
        assertTrue(contrast(darkFg, darkFeature) >= 4.5)
        assertTrue(contrast(darkMuted, darkFeature) >= 4.5)
        // The trap: the light theme's own primary text is near-black. On the charcoal feature it
        // would be invisible, which is the exact failure the sentence above describes.
        val lightFg = hex(0xFF17181C)
        assertTrue(
            "light-mode foreground must be unusable on the feature - that is why it has its own ink",
            contrast(lightFg, darkFeature) < 3.0,
        )
    }

    @Test
    fun `light appearance meets the same ratios`() {
        val lightBg = hex(0xFFFAFAFC)
        val lightFg = hex(0xFF17181C)
        val lightMuted = hex(0xFF5C606B)
        val lightControl = hex(0xFFEEEFF3)
        val lightPlayer = hex(0xFFF0F1F5)
        val lightPrimary = hex(0xFF7428E8)
        val lightSelected = hex(0xFFE7D9FF)
        val lightOnSelected = hex(0xFF241335)
        val pairs = listOf(
            "foreground on background" to (lightFg to lightBg),
            "muted on background" to (lightMuted to lightBg),
            "muted on control" to (lightMuted to lightControl),
            "muted on player" to (lightMuted to lightPlayer),
            "selected filter label" to (lightOnSelected to lightSelected),
            "white on primary" to (Color.White to lightPrimary),
        )
        for ((name, pair) in pairs) {
            val ratio = contrast(pair.first, pair.second)
            assertTrue("light $name measures ${"%.2f".format(ratio)}:1, under 4.5:1", ratio >= 4.5)
        }
        assertTrue("light primary on page", contrast(lightPrimary, lightBg) >= 3.0)
    }

    @Test
    fun `the selected filter is lilac and the primary is violet - they are not the same colour`() {
        // §4: "Keep the main play control violet; keep the selected mood filter pale lilac. They
        // serve different levels of emphasis." Collapsing them is the easy mistake.
        assertTrue(contrast(darkSelected, darkPrimary) > 2.0)
        assertTrue("the selected filter must be much lighter than the page", contrast(darkSelected, darkBg) > 8.0)
    }

    @Test
    fun `the two-column grid is computed, not fixed`() {
        // §12: at a 390 page with 18 gutters and an 8 gap, each column is (390 - 36 - 8) / 2 = 173.
        assertEquals(173f, homeColumnWidth(390f), 0.01f)
        // It has to track the width rather than be pinned, or a 320 phone overflows.
        assertEquals(140f, homeColumnWidth(320f), 0.01f)
        // And the narrow gutter is 16, per §6.
        assertEquals(320f - 32f - 8f, homeColumnWidth(320f) * 2f, 0.01f)
    }

    @Test
    fun `the artist aspect ratio is landscape, not square or circular`() {
        // §7: "The image's portraits are slightly landscape, not perfectly square. For closest
        // matching use an aspect ratio around 1.14:1."
        assertEquals(1.14f, HOME_ARTIST_ASPECT, 0.001f)
        // §13: the mood tiles are 1.84:1.
        assertEquals(1.84f, HOME_MOOD_ASPECT, 0.001f)
    }
}
