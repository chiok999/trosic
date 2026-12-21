package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.lyrics.LyricsPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AmllLyricsScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dedicatedLyricsScreenShowsTrackAndNoLyricsState() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Night Drive", subtitle = "The Comets")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = PreviewSettings(),
                    onPreview = {},
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("Night Drive").fetchSemanticsNode()
        compose.onNodeWithText("No lyrics found").fetchSemanticsNode()
    }

    @Test
    fun extendedGradientStyleAndPaletteCanBeSelected() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Gradient track", subtitle = "Trosic")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = preview.value,
                    onPreview = { preview.value = it },
                    onBack = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Lyrics & Background Settings").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithTag("gradient-style-list").performScrollToNode(hasText("Linear"))
        compose.onNodeWithText("Linear").performClick()
        compose.runOnIdle {
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.LINEAR, preview.value.lyricsVisual.rendererMode)
        }
        compose.onNodeWithTag("palette-category-list").performScrollToNode(hasText("Trosic"))
        compose.onNodeWithContentDescription("Palette category Trosic").performClick()
        compose.onNodeWithTag("palette-preset-list").performScrollToNode(hasText("Trosic Midnight"))
        compose.onNodeWithText("Trosic Midnight").performClick()
        compose.runOnIdle { assertEquals("trosic_midnight", preview.value.lyricsVisual.selectedPalettePresetId) }
    }

    @Test
    fun settingsControlChangesBackdropSelection() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Real track", subtitle = "Real artist")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = preview.value,
                    onPreview = { preview.value = it },
                    onBack = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Lyrics & Background Settings").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithText("Mesh").performClick()
        compose.runOnIdle {
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.MESH, preview.value.lyricsVisual.rendererMode)
        }
    }
}
