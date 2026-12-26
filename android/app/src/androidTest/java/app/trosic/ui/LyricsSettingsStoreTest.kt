package app.trosic.ui

import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LyricsSettingsStoreTest {
    @Test
    fun oldBackdropPreferencesMigrateToTheNewGradientSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("trosic.prototype", android.content.Context.MODE_PRIVATE)
        val original = preferences.getString("trosic.settings.v3", null)
        try {
            preferences.edit {
                putString(
                    "trosic.settings.v3",
                    """{"lyricsBackdropStyle":"titanium","lyricsArtworkBackdrop":false,"lyricsVisual":{"rendererMode":"TITANIUM","selectedPalettePresetId":"album"}}""",
                )
            }
            val upgraded = TrosicPreviewStore(context).readSettings().lyricsVisual
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.TITANIUM, upgraded.rendererMode)
            assertEquals("trosic_midnight", upgraded.selectedPalettePresetId)
        } finally {
            preferences.edit {
                if (original == null) remove("trosic.settings.v3") else putString("trosic.settings.v3", original)
            }
        }
    }

    @Test
    fun lyricsSwitchEnabledSourcesAndPrioritySurviveAStoreReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("trosic.prototype", android.content.Context.MODE_PRIVATE)
        val original = preferences.getString("trosic.settings.v3", null)
        try {
            val store = TrosicPreviewStore(context)
            val expectedOrder = listOf(
                "lrc.red", "Apple Music", "BetterLyrics", "LyricsPlus", "Unison",
                "KuGou", "LRCLIB", "Deezer", "NetEase",
            )
            val expectedEnabled = setOf("lrc.red", "Apple Music", "Deezer")
            store.writeSettings(
                store.readSettings().copy(
                    lyricsEnabled = false,
                    lyricsVisual = store.readSettings().lyricsVisual.copy(
                        rendererMode = app.trosic.ui.amll.model.BackgroundRendererMode.AURORA,
                        selectedPalettePresetId = "custom_42",
                        flowSpeed = 1.7f,
                        fontSizeSp = 35f,
                        showRomanization = false,
                        paletteBrightness = 1.2f,
                        paletteSaturation = 0.8f,
                        customPalettes = listOf(
                            app.trosic.ui.amll.model.PalettePreset(
                                id = "custom_42",
                                name = "Test Gradient",
                                colors = app.trosic.ui.amll.model.PaletteColors(0xFF112233.toInt(), 0xFF223344.toInt(), 0xFF334455.toInt(), 0xFF445566.toInt()),
                                category = app.trosic.ui.amll.model.PaletteCategory.CUSTOM,
                            ),
                        ),
                    ),
                    lyricsEnabledSources = expectedEnabled,
                    lyricsSourceOrder = expectedOrder,
                ),
            )

            val restored = TrosicPreviewStore(context).readSettings()
            assertFalse(restored.lyricsEnabled)
            assertEquals(expectedEnabled, restored.lyricsEnabledSources)
            assertEquals(expectedOrder, restored.lyricsSourceOrder)
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.AURORA, restored.lyricsVisual.rendererMode)
            assertEquals("custom_42", restored.lyricsVisual.selectedPalettePresetId)
            assertEquals(1.7f, restored.lyricsVisual.flowSpeed, 0.0001f)
            assertEquals(35f, restored.lyricsVisual.fontSizeSp, 0.0001f)
            assertFalse(restored.lyricsVisual.showRomanization)
            assertEquals(1.2f, restored.lyricsVisual.paletteBrightness, 0.0001f)
            assertEquals(0.8f, restored.lyricsVisual.paletteSaturation, 0.0001f)
            assertEquals("Test Gradient", restored.lyricsVisual.customPalettes.single().name)
            assertEquals(0xFF445566.toInt(), restored.lyricsVisual.customPalettes.single().colors.c3)
        } finally {
            preferences.edit {
                if (original == null) remove("trosic.settings.v3") else putString("trosic.settings.v3", original)
            }
        }
    }
}
