package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsIndexUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun destinationOpensAndBackReturnsToSearchableIndex() {
        val indexVisible = mutableStateOf(true)
        val destination = mutableStateOf<SettingsDestination?>(null)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                if (indexVisible.value) {
                    val selected = destination.value
                    if (selected == null) {
                        TrosicSettingsPage(onBack = { indexVisible.value = false }) {
                            TrosicSettingsIndexScreen { destination.value = it }
                        }
                    } else {
                        TestSettingsDestination(selected) { destination.value = null }
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Playback settings").performClick()
        compose.onNodeWithText("Playback", useUnmergedTree = true).fetchSemanticsNode()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithContentDescription("Search settings").performTextInput("explicit")
        compose.onNodeWithContentDescription("Content settings").fetchSemanticsNode()
        assertEquals(
            0,
            compose.onAllNodesWithContentDescription("Playback settings").fetchSemanticsNodes().size,
        )
        compose.onNodeWithContentDescription("Content settings").performClick()
        compose.onNodeWithText("Content", useUnmergedTree = true).fetchSemanticsNode()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Search settings").fetchSemanticsNode()
    }

    @Test
    fun contentSettingWritesTheExistingExplicitPreference() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicSettingsDestinationPage(
                    destination = SettingsDestination.CONTENT,
                    onBack = {},
                    preview = preview.value,
                    wifiQuality = SettingsFile.QUALITY_MP3_320,
                    mobileQuality = SettingsFile.QUALITY_MP3_128,
                    accountName = null,
                    signedIn = false,
                    familyEnabled = false,
                    familyProfiles = emptyList(),
                    activeProfileId = null,
                    familyProfilesLoading = false,
                    familyProfilesError = null,
                    theme = SettingsTheme.SYSTEM,
                    autoplayEnabled = false,
                    playbackAvailable = false,
                    onTheme = {},
                    onSleepTimer = {},
                    onOpenSubpage = {},
                    onPreview = { preview.value = it },
                    onWifiQuality = {},
                    onMobileQuality = {},
                    onSelectFamilyProfile = {},
                    onSignOut = {},
                )
            }
        }

        compose.onNodeWithText("Allow explicit content").performClick()
        compose.runOnIdle { assertEquals(false, preview.value.explicit) }
    }

    @Test
    fun playbackAndAppearanceControlsWriteTheirExistingPreferences() {
        val preview = mutableStateOf(PreviewSettings())
        val selectedTheme = mutableStateOf(SettingsTheme.SYSTEM)
        val openedSubpage = mutableStateOf<SettingsSubpage?>(null)

        compose.setContent {
            TrosicTheme(theme = SettingsTheme.LIGHT) {
                TrosicSettingsDestinationPage(
                    destination = SettingsDestination.APPEARANCE,
                    onBack = {},
                    preview = preview.value,
                    wifiQuality = SettingsFile.QUALITY_MP3_320,
                    mobileQuality = SettingsFile.QUALITY_MP3_128,
                    accountName = null,
                    signedIn = false,
                    familyEnabled = false,
                    familyProfiles = emptyList(),
                    activeProfileId = null,
                    familyProfilesLoading = false,
                    familyProfilesError = null,
                    theme = selectedTheme.value,
                    autoplayEnabled = false,
                    playbackAvailable = true,
                    onTheme = { selectedTheme.value = it },
                    onSleepTimer = {},
                    onOpenSubpage = { openedSubpage.value = it },
                    onPreview = { preview.value = it },
                    onWifiQuality = {},
                    onMobileQuality = {},
                    onSelectFamilyProfile = {},
                    onSignOut = {},
                )
            }
        }

        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithContentDescription("Dark theme accent Coral").performClick()
        compose.onNodeWithText("Reduce motion").performScrollTo().performClick()
        compose.onNodeWithText("App icons").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(SettingsTheme.DARK, selectedTheme.value)
            assertEquals("coral", preview.value.darkAccentId)
            assertEquals(true, preview.value.reduceMotion)
            assertEquals(SettingsSubpage.APP_ICONS, openedSubpage.value)
        }

    }

    @Test
    fun playbackSettingsWritePlaybackPreferencesAndSleepTimer() {
        val preview = mutableStateOf(PreviewSettings())
        val autoplayEnabled = mutableStateOf(false)
        val sleepMinutes = mutableStateOf<Int?>(null)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicSettingsDestinationPage(
                    destination = SettingsDestination.PLAYBACK,
                    onBack = {},
                    preview = preview.value,
                    wifiQuality = SettingsFile.QUALITY_MP3_320,
                    mobileQuality = SettingsFile.QUALITY_MP3_128,
                    accountName = null,
                    signedIn = false,
                    familyEnabled = false,
                    familyProfiles = emptyList(),
                    activeProfileId = null,
                    familyProfilesLoading = false,
                    familyProfilesError = null,
                    theme = SettingsTheme.DARK,
                    autoplayEnabled = autoplayEnabled.value,
                    playbackAvailable = true,
                    onTheme = {},
                    onSleepTimer = { sleepMinutes.value = it },
                    onOpenSubpage = {},
                    onPreview = {
                        preview.value = it
                        autoplayEnabled.value = it.autoplay
                    },
                    onWifiQuality = {},
                    onMobileQuality = {},
                    onSelectFamilyProfile = {},
                    onSignOut = {},
                )
            }
        }
        compose.onNodeWithText("Autoplay").performClick()
        compose.onNodeWithText("Normalize volume").performClick()
        compose.onNodeWithText("Haptic feedback").performScrollTo().performClick()
        compose.onNodeWithText("30 minutes").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(true, autoplayEnabled.value)
            assertEquals(true, preview.value.normalize)
            assertEquals(false, preview.value.haptics)
            assertEquals(30, sleepMinutes.value)
        }
    }

    @Test
    fun lyricsProviderPageIsAnExplicitPlaceholderWithBackNavigation() {
        val subpage = mutableStateOf<SettingsSubpage?>(null)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                val selected = subpage.value
                if (selected == null) {
                    TrosicSettingsDestinationPage(
                        destination = SettingsDestination.LYRICS,
                        onBack = {},
                        preview = PreviewSettings(),
                        wifiQuality = SettingsFile.QUALITY_MP3_320,
                        mobileQuality = SettingsFile.QUALITY_MP3_128,
                        accountName = null,
                        signedIn = false,
                        familyEnabled = false,
                        familyProfiles = emptyList(),
                        activeProfileId = null,
                        familyProfilesLoading = false,
                        familyProfilesError = null,
                        theme = SettingsTheme.DARK,
                        autoplayEnabled = false,
                        playbackAvailable = false,
                        onTheme = {},
                        onSleepTimer = {},
                        onOpenSubpage = { subpage.value = it },
                        onPreview = {},
                        onWifiQuality = {},
                        onMobileQuality = {},
                        onSelectFamilyProfile = {},
                        onSignOut = {},
                    )
                } else {
                    TrosicSettingsSubpagePage(subpage = selected, onBack = { subpage.value = null })
                }
            }
        }

        compose.onNodeWithText("Lyrics providers").performClick()
        compose.onNodeWithText("Provider priority").fetchSemanticsNode()
        compose.onNodeWithText("1. lrc.red").fetchSemanticsNode()
        compose.onNodeWithText("2. Apple Music via Binimum").fetchSemanticsNode()
        compose.onNodeWithText("5. Unison").performScrollTo().fetchSemanticsNode()
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        compose.onNodeWithText("Enable lyrics").fetchSemanticsNode()
        compose.onNodeWithText("Full-page lyrics appearance").fetchSemanticsNode()
    }

    @Test
    fun searchingForAnOptionFindsItsPageAndAppUpdatesIsAFullPageDestination() {
        val destination = mutableStateOf<SettingsDestination?>(null)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.LIGHT) {
                val selected = destination.value
                if (selected == null) {
                    TrosicSettingsPage(onBack = {}) {
                        TrosicSettingsIndexScreen { destination.value = it }
                    }
                } else {
                    TestSettingsDestination(selected) { destination.value = null }
                }
            }
        }

        compose.onNodeWithContentDescription("Search settings").performTextInput("release notes")
        compose.onNodeWithContentDescription("App updates settings").performClick()
        compose.onNodeWithText("App updates", useUnmergedTree = true).fetchSemanticsNode()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Search settings").fetchSemanticsNode()
    }
}

@androidx.compose.runtime.Composable
private fun TestSettingsDestination(destination: SettingsDestination, onBack: () -> Unit) {
    TrosicSettingsDestinationPage(
        destination = destination,
        onBack = onBack,
        preview = PreviewSettings(),
        wifiQuality = SettingsFile.QUALITY_MP3_320,
        mobileQuality = SettingsFile.QUALITY_MP3_128,
        accountName = null,
        signedIn = false,
        familyEnabled = false,
        familyProfiles = emptyList(),
        activeProfileId = null,
        familyProfilesLoading = false,
        familyProfilesError = null,
        theme = SettingsTheme.SYSTEM,
        autoplayEnabled = false,
        playbackAvailable = false,
        onTheme = {},
        onSleepTimer = {},
        onOpenSubpage = {},
        onPreview = {},
        onWifiQuality = {},
        onMobileQuality = {},
        onSelectFamilyProfile = {},
        onSignOut = {},
    )
}
