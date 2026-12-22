package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * DZ1 — the accent does something: the measured deezer.com button.
 *
 * The reference measurement (deezer.com, 4 Nov 2026) gives the button its form: a purple fill
 * (#A238FF) with white bold text, a hollow variant with a #555257 border, radius 12, padding 9x20.
 * The app previously drew the *inverse* of that — a white primary button with dark ink, radius
 * 23 — so the brand colour appeared on almost nothing a user touches.
 *
 * Two values cannot be copied literally and this test says why:
 *   - the fill reads `brandFill`, not `brand`, because the detail page's Play/Save row sits inside
 *     `OnColourSurface`, which remaps `brand` to ink (`t1`). A fill read from `brand` would paint
 *     white on the wash;
 *   - the hollow border is `controlBorder`: #555257 is 2.52:1 on the dark page, under the 3:1 this
 *     project requires for an essential control boundary, so dark uses the next measured neutral,
 *     #6F6D71 (3.78:1). Light keeps #555257, which is 7.07:1 on #F5F5F8.
 */
class AccentButtonTest {

    private val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()
    private val theme = File("src/main/java/app/trosic/ui/Theme.kt").readText()
    private val coverPalette = File("src/main/java/app/trosic/ui/CoverPalette.kt").readText()

    private fun codeOf(text: String): String = text.lines()
        .map { it.trimStart() }
        .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
        .joinToString("\n")

    private val button: String = components
        .substringAfter("internal fun TrosicButton(")
        .substringBefore("@Composable\ninternal fun TrosicToggle")

    @Test
    fun `the solid button is the brand fill with white bold ink and radius twelve`() {
        assertTrue("the solid fill must read brandFill, not brand", button.contains("solid -> T.c.brandFill"))
        assertTrue("the solid ink must be onBrand (white)", button.contains("color = if (solid) T.c.onBrand"))
        assertTrue("the icon tint follows the same ink", button.contains("tint = if (solid) T.c.onBrand"))
        assertTrue("the measured radius is 12 (the 12 dp control step)", button.contains("val shape = RoundedCornerShape(Radius.control)"))
        assertFalse("the old 23 dp pill must not come back", button.contains("RoundedCornerShape(23.dp)"))
        assertFalse("the old white primary must not come back", button.contains("solid -> T.c.t1"))
    }

    @Test
    fun `the hollow button is transparent with the measured border and shares the padding`() {
        assertTrue("hollow must be a transparent fill", button.contains("else -> Color.Transparent"))
        assertTrue("hollow border reads controlBorder", button.contains("else -> T.c.controlBorder"))
        assertTrue("the measured horizontal padding is 20", button.contains("padding(horizontal = Spacing.xl)"))
        assertTrue("the 46 dp target floor is kept", button.contains(".heightIn(min = 46.dp)"))
    }

    @Test
    fun `brandFill is not remapped by OnColourSurface and controlBorder is`() {
        val onColour = codeOf(coverPalette)
            .substringAfter("internal fun OnColourSurface(")
            .substringBefore("internal fun PaletteEntry.backgroundColour")
        assertFalse(
            "OnColourSurface must leave brandFill alone - a fill inside a wash must stay purple",
            onColour.contains("brandFill ="),
        )
        assertTrue(
            "the hollow border is an essential boundary, so it becomes ink on a wash",
            onColour.contains("controlBorder = base.t1"),
        )
    }

    @Test
    fun `the tokens hold the measured values`() {
        val dark = theme.substringAfter("private val DarkTokens = TrosicColors(")
        val light = theme.substringAfter("private val LightTokens = TrosicColors(")
        assertTrue("dark brandFill is the measured #A238FF", dark.contains("brandFill = Color(0xFFA238FF)"))
        assertTrue("light brandFill is the light brand", light.contains("brandFill = Color(0xFF7B2FE6)"))
        assertTrue("dark controlBorder is #6F6D71", dark.contains("controlBorder = Color(0xFF6F6D71)"))
        assertTrue("light controlBorder is the measured #555257", light.contains("controlBorder = Color(0xFF555257)"))
    }

    @Test
    fun `the contrast numbers justify both departures`() {
        // White on the measured primary clears 4.5:1 — the reference's solid button is copyable.
        assertTrue(
            "white on #A238FF measures ${Rgb(0xA2, 0x38, 0xFF).contrastWithWhite()}",
            Rgb(0xA2, 0x38, 0xFF).contrastWithWhite() >= 4.5,
        )
        // The literal #555257 fails the 3:1 boundary rule on the dark page — so it is not used there.
        assertTrue(
            "#555257 must fail 3:1 on the dark page for the fix to have a reason",
            contrast(Rgb(0x55, 0x52, 0x57), Rgb(0x0E, 0x0D, 0x12)) < 3.0,
        )
        assertTrue(
            "the dark controlBorder #6F6D71 must clear 3:1 on the dark page",
            contrast(Rgb(0x6F, 0x6D, 0x71), Rgb(0x0E, 0x0D, 0x12)) >= 3.0,
        )
        assertTrue(
            "#555257 must clear 4.5:1 on the light page",
            contrast(Rgb(0x55, 0x52, 0x57), Rgb(0xF5, 0xF5, 0xF8)) >= 4.5,
        )
    }

    private fun contrast(a: Rgb, b: Rgb): Double {
        val la = a.luminance()
        val lb = b.luminance()
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `every solid button call site still uses the shared component`() {
        val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        assertEquals("the remaining solid call sites use the shared component", 3, Regex("""TrosicButton\([^\n]*solid = true""").findAll(screens).count())
    }
}
