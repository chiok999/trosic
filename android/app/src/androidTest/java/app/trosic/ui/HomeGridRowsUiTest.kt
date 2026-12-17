package app.trosic.ui

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.fetchSemanticsNode
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Runs the real Home grid composable and checks that a gesture changes only the swiped row. */
class HomeGridRowsUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun swipingFirstArtistRowDoesNotAdvanceSecondRow() {
        val cards = (1..8).map { index ->
            val item = HomePageItem(
                type = HomePageItemType.ARTIST,
                artist = Artist(id = "artist-$index", name = "Artist $index"),
            )
            HomeGridCard(item, "Artist $index", null)
        }
        compose.setContent {
            TrosicTheme {
                HomeArtistGrid(cards = cards, cardWidth = 180.dp, onOpen = {})
            }
        }

        val first = compose.onNodeWithTag("home-grid-row-0")
        val second = compose.onNodeWithTag("home-grid-row-1")
        first.assertExists()
        second.assertExists()
        assertEquals(0f, horizontalPosition(first.fetchSemanticsNode()), 0f)
        assertEquals(0f, horizontalPosition(second.fetchSemanticsNode()), 0f)

        first.performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertTrue("the swiped LazyRow must advance", horizontalPosition(first.fetchSemanticsNode()) > 0f)
        assertEquals("the other LazyRow must keep its own offset", 0f, horizontalPosition(second.fetchSemanticsNode()), 0f)
    }

    private fun horizontalPosition(node: androidx.compose.ui.semantics.SemanticsNode): Float =
        node.config[SemanticsProperties.HorizontalScrollAxisRange].value()
}
