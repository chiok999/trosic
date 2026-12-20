package app.trosic.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.trosic.core.deezer.SettingsTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReplaysUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun replayTitleChangesWithRangeAndResetClearsOnlyReplayRecords() {
        val now = System.currentTimeMillis()
        val history = mutableStateOf(
            listOf(
                replayRecord("track-1", "Morning Light", now),
                replayRecord("track-1", "Morning Light", now + 1L),
            ),
        )
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicReplaySettingsPage(
                    onBack = {},
                    history = history.value,
                    onReset = { history.value = emptyList() },
                )
            }
        }

        compose.onNodeWithText("Replay · This week").fetchSemanticsNode()
        compose.onNodeWithText("6").fetchSemanticsNode()
        compose.onNodeWithText("Plays").fetchSemanticsNode()
        compose.onNodeWithText("Songs").fetchSemanticsNode()
        compose.onNodeWithText("Artists").fetchSemanticsNode()
        compose.onNodeWithText("Morning Light").fetchSemanticsNode()
        compose.onNodeWithText("Top artists").fetchSemanticsNode()
        compose.onNodeWithText("Counted on this device").fetchSemanticsNode()

        compose.onNodeWithText("All time").performScrollTo().performClick()
        compose.onNodeWithText("Replay · All time").fetchSemanticsNode()
        compose.onNodeWithText("Reset Replay data").performScrollTo().performClick()
        compose.onNodeWithText("This removes Replay records saved on this device. It does not clear your recently played list.").fetchSemanticsNode()
        compose.onNodeWithText("Reset").performClick()

        compose.runOnIdle { assertEquals(emptyList<ReplayListen>(), history.value) }
        compose.onNodeWithText("Your Replay will appear here after you listen to music.").fetchSemanticsNode()
    }

    private fun replayRecord(trackId: String, title: String, timestamp: Long) = ReplayListen(
        trackId = trackId,
        title = title,
        artistNames = listOf("Aster"),
        albumId = "album-1",
        albumTitle = "First Album",
        genreId = 132,
        artworkUrl = null,
        durationSeconds = 180,
        playedAtEpochMs = timestamp,
    )
}
