package app.trosic.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onNodeWithContentDescription
import app.trosic.core.deezer.SettingsTheme
import org.junit.Rule
import org.junit.Test

class StartupLoadingUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun browseStartupUsesBrandMarkWithoutAProgressSpinner() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                LoadingScreen()
            }
        }

        compose.onNodeWithContentDescription("Loading Trosic").assertExists()
        compose.onAllNodes(hasProgressBarRangeInfo()).assertCountEquals(0)
    }
}
