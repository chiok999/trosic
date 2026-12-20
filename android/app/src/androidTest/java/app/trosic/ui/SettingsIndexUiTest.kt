package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
                        TrosicSettingsDestinationPage(selected) { destination.value = null }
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
                    TrosicSettingsDestinationPage(selected) { destination.value = null }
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
