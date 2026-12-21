package app.trosic.ui.amll.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradientLibraryTest {
    @Test
    fun libraryContainsEveryStyleAndStableUniquePresetIds() {
        assertEquals(12, BackgroundRendererMode.entries.size)
        assertEquals(PaletteLibrary.ALBUM_ID, PaletteLibrary.presets.first().id)
        assertEquals(PaletteLibrary.presets.size, PaletteLibrary.presets.map { it.id }.distinct().size)
        assertTrue(PaletteLibrary.categories.contains(PaletteCategory.TROSIC))
        assertTrue(PaletteLibrary.presets.any { it.name == "Trosic Midnight" })
        assertNotNull(PaletteLibrary.find("amll_isolation_default"))
    }

    @Test
    fun everyRendererModeHasAnEmbeddedShaderSource() {
        val shaderSources = listOf(
            app.trosic.ui.amll.graphics.AmllBackgroundShaders.ISOLATION_FRAGMENT,
            app.trosic.ui.amll.graphics.AmllBackgroundShaders.TITANIUM_FRAGMENT,
            app.trosic.ui.amll.graphics.AmllBackgroundShaders.MESH_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.LINEAR_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.HALO_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.PRISM_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.AURORA_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.SILK_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.LIQUID_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.ORBS_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.NEBULA_FRAGMENT,
            app.trosic.ui.amll.graphics.ExtraBackgroundShaders.TIDES_FRAGMENT,
        )
        assertEquals(BackgroundRendererMode.entries.size, shaderSources.count(String::isNotBlank))
    }

    @Test
    fun generatedDraftCanBeSavedEditedAndDeletedWithoutLeavingDraftsBehind() {
        val colors = PaletteColors(0xFF102030.toInt(), 0xFF203040.toInt(), 0xFF304050.toInt(), 0xFF405060.toInt())
        val initial = LyricSettings()
        val draft = CustomPalettes.putDraft(initial, "Test", colors)
        assertEquals(PaletteLibrary.DRAFT_ID, draft.selectedPalettePresetId)
        assertEquals(colors, CustomPalettes.draftOf(draft)?.colors)

        val editedColors = colors.withCorner(2, 0xFFABCDEF.toInt())
        val edited = CustomPalettes.updateColors(draft, PaletteLibrary.DRAFT_ID, editedColors)
        val saved = CustomPalettes.saveDraft(edited, nowMs = 42L)
        assertEquals("custom_42", saved.selectedPalettePresetId)
        assertEquals(editedColors, saved.customPalettes.single().colors)
        assertNotEquals(PaletteLibrary.DRAFT_ID, saved.customPalettes.single().id)

        val deleted = CustomPalettes.delete(saved, "custom_42")
        assertTrue(deleted.customPalettes.isEmpty())
        assertEquals(PaletteLibrary.ALBUM_ID, deleted.selectedPalettePresetId)
    }
}
