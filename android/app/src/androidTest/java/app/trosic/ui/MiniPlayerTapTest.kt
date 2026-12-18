package app.trosic.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.trosic.core.deezer.SettingsTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MiniPlayerTapTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tapsAcrossTheCardOpenThePlayer() {
        val opened = AtomicInteger()
        showPlayer(onOpen = { opened.incrementAndGet() })

        val card = compose.onNodeWithContentDescription("Open player", useUnmergedTree = true)
        card.performTouchInput { click(Offset(width * 0.05f, height * 0.5f)) } // cover area
        compose.runOnIdle { assertEquals("cover tap opens player", 1, opened.get()) }

        card.performTouchInput { click(Offset(width * 0.35f, height * 0.5f)) } // title/artist area
        compose.runOnIdle { assertEquals("title tap opens player", 2, opened.get()) }

        card.performTouchInput { click(Offset(width * 0.50f, height * 0.96f)) } // progress/card edge
        compose.runOnIdle { assertEquals("progress-area tap opens player", 3, opened.get()) }
    }

    @Test
    fun transportButtonsKeepTheirOwnActions() {
        val opened = AtomicInteger()
        val liked = AtomicInteger()
        val playPause = AtomicInteger()
        val next = AtomicInteger()
        showPlayer(
            onOpen = { opened.incrementAndGet() },
            onLike = { liked.incrementAndGet() },
            onPlayPause = { playPause.incrementAndGet() },
            onNext = { next.incrementAndGet() },
        )

        compose.onNodeWithContentDescription("Add to favourites").performClick()
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithContentDescription("Next track").performClick()

        compose.runOnIdle {
            assertEquals("heart must not open the player", 0, opened.get())
            assertEquals(1, liked.get())
            assertEquals(1, playPause.get())
            assertEquals(1, next.get())
        }
    }

    private fun showPlayer(
        onOpen: () -> Unit,
        onLike: () -> Unit = {},
        onPlayPause: () -> Unit = {},
        onNext: () -> Unit = {},
    ) {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                TrosicMiniPlayer(
                    title = "Current track",
                    artist = "Current artist",
                    progress = 0.4f,
                    playing = true,
                    liked = false,
                    onOpen = onOpen,
                    onLike = onLike,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                )
            }
        }
    }
}
