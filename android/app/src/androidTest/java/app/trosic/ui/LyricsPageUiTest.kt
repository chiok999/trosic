package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.lyrics.LyricsPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LyricsPageUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dedicatedLyricsPageShowsTrackAndHasIndependentBackNavigation() {
        val left = mutableStateOf(false)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicLyricsPage(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Night Drive", subtitle = "The Comets")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = PreviewSettings(),
                    onPreview = {},
                    onBack = { left.value = true },
                )
            }
        }

        compose.onNodeWithText("Lyrics", useUnmergedTree = true).fetchSemanticsNode()
        compose.onNodeWithText("Night Drive").fetchSemanticsNode()
        compose.onNodeWithText("No lyrics found").fetchSemanticsNode()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertTrue(left.value) }
    }

    @Test
    fun settingsControlChangesBackdropSelection() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicLyricsPage(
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

        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Lyrics appearance").fetchSemanticsNode()
        compose.onNodeWithText("Mesh").performClick()
        compose.runOnIdle { assertEquals(LyricsBackdropStyle.MESH, preview.value.lyricsBackdropStyle) }
    }
}
