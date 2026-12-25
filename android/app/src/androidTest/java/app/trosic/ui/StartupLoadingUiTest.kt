package app.trosic.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import app.trosic.core.deezer.SettingsTheme
import org.junit.Rule
import org.junit.Test

class StartupLoadingUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun browseStartupShowsTheStaticBrandMark() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                LoadingScreen()
            }
        }

        compose.onNodeWithContentDescription("Loading Trosic").fetchSemanticsNode()
    }
}
