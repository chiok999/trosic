package app.trosic.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentPaletteTest {
    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val c = value.toDouble()
            return if (c <= .04045) c / 12.92 else Math.pow((c + .055) / 1.055, 2.4)
        }
        return .2126 * channel(color.red) + .7152 * channel(color.green) + .0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
    }

    @Test
    fun `each appearance offers seven distinct accents`() {
        for (dark in listOf(true, false)) {
            val choices = accentChoices(dark)
            assertEquals(7, choices.size)
            assertEquals(7, choices.map { it.id }.distinct().size)
        }
    }

    @Test
    fun `dark palette contains its seven approved accent values`() {
        assertEquals(
            listOf(0xFFA238FFL, 0xFF3F6BE0L, 0xFFE0483BL, 0xFFF2A93BL, 0xFF2FA05AL, 0xFF1E9A94L, 0xFF3F9BE0L),
            accentChoices(true).map { it.brand.toArgb().toLong() and 0xFFFFFFFFL },
        )
    }

    @Test
    fun `light palette contains its seven approved accent values`() {
        assertEquals(
            listOf(0xFF7B2FE6L, 0xFFA82C97L, 0xFFB82B59L, 0xFFC0392BL, 0xFF1F8149L, 0xFF117E7AL, 0xFF2A55C8L),
            accentChoices(false).map { it.brand.toArgb().toLong() and 0xFFFFFFFFL },
        )
    }

    @Test
    fun `every accent meets page and chosen ink contrast`() {
        for (dark in listOf(true, false)) {
            val page = if (dark) Color(0xFF0E0D12) else Color(0xFFF5F5F8)
            accentChoices(dark).forEach { palette ->
                assertTrue("${palette.id} page contrast", contrast(palette.brand, page) >= 3.0)
                assertTrue("${palette.id} button ink contrast", contrast(palette.brand, palette.onBrand) >= 4.5)
                assertTrue("${palette.id} selected-filter text", contrast(palette.selectedFilter, palette.onSelectedFilter) >= 4.5)
            }
        }
    }

    @Test
    fun `bright dark accents switch button ink from white to dark`() {
        assertEquals(Color.White, accentPalette("violet", true).onBrand)
        assertEquals(Color(0xFF17151E), accentPalette("gold", true).onBrand)
        assertEquals(Color(0xFF0E0D12), accentPalette("coral", true).onBrand)
    }

    @Test
    fun `palette provides the selected filter tint and translucent wash`() {
        val palette = accentPalette("teal", true)
        assertEquals(26f / 255f, palette.brandWash.alpha, .001f)
        assertTrue(palette.selectedFilter.red > palette.brand.red)
        assertFalse(palette.selectedFilter == palette.brand)
    }

    @Test
    fun `unknown ids safely use the first accent for that appearance`() {
        assertEquals(accentPalette("violet", true), accentPalette("unknown", true))
        assertEquals(accentPalette("violet", false), accentPalette("unknown", false))
    }

    @Test
    fun `preview settings persist independent dark and light accent choices`() {
        val store = source("TrosicPreviewStore.kt")
        assertTrue(store.contains("darkAccentId: String = \"violet\""))
        assertTrue(store.contains("lightAccentId: String = \"violet\""))
        assertTrue(store.contains("put(\"darkAccent\", value.darkAccentId)"))
        assertTrue(store.contains("put(\"lightAccent\", value.lightAccentId)"))
    }

    @Test
    fun `appearance settings change the selected palette and feed theme tokens`() {
        val overlays = source("DesignOverlays.kt")
        val screens = source("DesignScreens.kt")
        assertTrue(overlays.contains("SettingsColumnRow(title = \"Accent colour\""))
        assertTrue(overlays.contains("accentChoices(appearanceDark)"))
        assertTrue(screens.contains("accentPalette("))
        assertTrue(screens.contains("LocalTrosicColors provides baseColors.copy("))
        assertTrue(screens.contains("onBrand = currentAccent.onBrand"))
        assertTrue(screens.contains("brandFill = currentAccent.brand"))
    }

    private fun source(name: String): String =
        java.io.File("src/main/java/app/trosic/ui/$name").readText()
}
