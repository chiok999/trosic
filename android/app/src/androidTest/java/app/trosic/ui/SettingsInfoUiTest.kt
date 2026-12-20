package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.trosic.BuildConfig
import app.trosic.core.deezer.SettingsTheme
import org.junit.Rule
import org.junit.Test

class SettingsInfoUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun importPageOnlyPromisesPlaylistImportIsComingSoon() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicSettingsPage(title = "Import", onBack = {}) {
                    ImportSettingsContent()
                }
            }
        }
        compose.onNodeWithText("Playlist imports from Spotify, YouTube Music, and other sources are coming soon.").assertExists()
    }

    @Test
    fun languagePageOnlyPromisesOptionsAreComingSoon() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.LIGHT) {
                TrosicSettingsPage(title = "Language", onBack = {}) {
                    LanguageSettingsContent()
                }
            }
        }
        compose.onNodeWithText("Language options are coming soon.").assertExists()
    }

    @Test
    fun aboutPageShowsRequestedCreditsLicenseLinksAndVersionInBothThemes() {
        val theme = mutableStateOf(SettingsTheme.DARK)
        compose.setContent {
            TrosicTheme(theme = theme.value) {
                TrosicSettingsPage(title = "About", onBack = {}) {
                    AboutSettingsContent()
                }
            }
        }
        assertAboutContent()

        compose.runOnIdle { theme.value = SettingsTheme.LIGHT }
        assertAboutContent()
    }

    private fun assertAboutContent() {
        compose.onNodeWithText("A Deezer client for your own account").assertExists()
        compose.onNodeWithText("Credits").assertExists()
        compose.onNodeWithText("Sonora; ReFreezer and Freezer by DJDoubleD.").assertExists()
        compose.onNodeWithText("Open-source licenses").assertExists()
        compose.onNodeWithText("GPL-3.0").assertExists()
        compose.onNodeWithText("View GPL-3.0 license").assertExists()
        compose.onNodeWithText("GitHub").assertExists()
        compose.onNodeWithText("Report a bug").assertExists()
        compose.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").assertExists()
    }
}
