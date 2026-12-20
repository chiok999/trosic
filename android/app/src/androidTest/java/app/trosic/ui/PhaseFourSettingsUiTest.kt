package app.trosic.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.trosic.core.deezer.SettingsTheme
import org.junit.Rule
import org.junit.Test

class PhaseFourSettingsUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun downloadsPageExplainsTheEncryptedOfflineLibrary() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicSettingsPage(title = "Downloads", onBack = {}) {
                    DownloadsSettingsContent()
                }
            }
        }

        listOf(
            "Saved inside Trosic as encrypted, app-private audio.",
            "not exported audio files",
        ).forEach { compose.onNodeWithText(it, substring = true).assertExists() }
    }

    @Test
    fun localMusicPageShowsPlannedFolderFilterAndRescanOptions() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.LIGHT) {
                TrosicSettingsPage(title = "Local music", onBack = {}) {
                    LocalMusicSettingsContent()
                }
            }
        }

        listOf(
            "Local music is not wired up yet",
            "All audio folders",
            "Choose folders",
            "Filter non-music audio",
            "Rescan library",
            "This page does not scan or play device audio.",
        ).forEach { compose.onNodeWithText(it, substring = true).assertExists() }
    }

    @Test
    fun storagePageShowsCacheLimitReadoutsAndDisabledClearActions() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicSettingsPage(title = "Storage", onBack = {}) {
                    StorageSettingsContent(cacheSizeMb = 200L, onCacheSizeMb = {})
                }
            }
        }

        listOf(
            "Song cache limit",
            "200 MB",
            "Audio cache and offline saves",
            "Metadata cache",
            "Clear song cache",
            "Clear image cache",
            "Cache clearing is not wired up to this page yet.",
            "Image-cache clearing is not wired up yet.",
        ).forEach { compose.onNodeWithText(it, substring = true).assertExists() }
    }
}
