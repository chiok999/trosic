package app.trosic.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlayerCoverSwipeUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `cover swipes route to previous next and minimize once each`() {
        val previous = AtomicInteger()
        val next = AtomicInteger()
        val minimize = AtomicInteger()
        showGestureTarget(previous, next, minimize)
        val cover = compose.onNodeWithTag("player-cover-gesture-target")

        cover.performTouchInput { swipeLeft() }
        cover.performTouchInput { swipeRight() }
        cover.performTouchInput { swipeDown() }

        compose.runOnIdle {
            assertEquals(1, next.get())
            assertEquals(1, previous.get())
            assertEquals(1, minimize.get())
        }
    }

    @Test
    fun `disabled cover cannot dispatch gestures`() {
        val previous = AtomicInteger()
        val next = AtomicInteger()
        val minimize = AtomicInteger()
        showGestureTarget(previous, next, minimize, enabled = false)

        compose.onNodeWithTag("player-cover-gesture-target").performTouchInput { swipeLeft() }

        compose.runOnIdle {
            assertEquals(0, previous.get())
            assertEquals(0, next.get())
            assertEquals(0, minimize.get())
        }
    }

    private fun showGestureTarget(
        previous: AtomicInteger,
        next: AtomicInteger,
        minimize: AtomicInteger,
        enabled: Boolean = true,
    ) {
        compose.setContent {
            Box(
                Modifier
                    .size(240.dp)
                    .playerCoverSwipeGestures(
                        trackId = "track-1",
                        enabled = enabled,
                        thresholdPx = 72f,
                        onPrevious = { previous.incrementAndGet() },
                        onNext = { next.incrementAndGet() },
                        onMinimize = { minimize.incrementAndGet() },
                    )
                    .testTag("player-cover-gesture-target"),
            )
        }
    }
}
