package app.trosic.ui

import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LyricsSettingsStoreTest {
    @Test
    fun lyricsSwitchEnabledSourcesAndPrioritySurviveAStoreReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("trosic.prototype", android.content.Context.MODE_PRIVATE)
        val original = preferences.getString("trosic.settings.v3", null)
        try {
            val store = TrosicPreviewStore(context)
            val expectedOrder = listOf(
                "lrc.red", "Apple Music", "BetterLyrics", "LyricsPlus", "Deezer",
                "LRCLIB", "NetEase", "KuGou", "Unison",
            )
            val expectedEnabled = setOf("lrc.red", "Apple Music", "Deezer")
            store.writeSettings(
                store.readSettings().copy(
                    lyricsEnabled = false,
                    lyricsBackdropStyle = LyricsBackdropStyle.MESH,
                    lyricsArtworkBackdrop = false,
                    lyricsEnabledSources = expectedEnabled,
                    lyricsSourceOrder = expectedOrder,
                ),
            )

            val restored = TrosicPreviewStore(context).readSettings()
            assertFalse(restored.lyricsEnabled)
            assertEquals(LyricsBackdropStyle.MESH, restored.lyricsBackdropStyle)
            assertFalse(restored.lyricsArtworkBackdrop)
            assertEquals(expectedEnabled, restored.lyricsEnabledSources)
            assertEquals(expectedOrder, restored.lyricsSourceOrder)
        } finally {
            preferences.edit {
                if (original == null) remove("trosic.settings.v3") else putString("trosic.settings.v3", original)
            }
        }
    }
}
