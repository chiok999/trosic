package app.trosic.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.trosic.core.deezer.Album
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.Track
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ArtistPopularRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun titleAndArtistAreTightCenteredAndTheOtherRowFieldsRemain() {
        val played = AtomicInteger()
        val favourited = AtomicInteger()
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                ArtistPopularRow(
                    index = 4,
                    track = Track(
                        id = "track-id",
                        title = "STAY",
                        artists = listOf(Artist(name = "The Kid LAROI"), Artist(name = "Justin Bieber")),
                        album = Album(title = "Album title must not appear"),
                        durationSeconds = 225,
                    ),
                    active = false,
                    favourite = false,
                    onClick = { played.incrementAndGet() },
                    onFavourite = { favourited.incrementAndGet() },
                )
            }
        }

        val title = compose.onNodeWithText("STAY", useUnmergedTree = true)
        val artist = compose.onNodeWithText("The Kid LAROI, Justin Bieber", useUnmergedTree = true)
        val titleBounds = title.fetchSemanticsNode().boundsInRoot
        val artistBounds = artist.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "artist should follow the title without a reserved button-height gap",
            abs(artistBounds.top - titleBounds.bottom) <= 1f,
        )

        val heart = compose.onNodeWithContentDescription("Add to favourites", useUnmergedTree = true)
        val heartBounds = heart.fetchSemanticsNode().boundsInRoot
        val textCenter = (titleBounds.top + artistBounds.bottom) / 2f
        assertTrue(
            "the two-line label should be vertically centered beside the heart and cover",
            abs(heartBounds.center.y - textCenter) <= 1f,
        )

        compose.onAllNodesWithText("Album title must not appear", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("4", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("3:45", useUnmergedTree = true).assertExists()
        heart.performClick()
        compose.runOnIdle {
            assertEquals(1, favourited.get())
            assertEquals(0, played.get())
        }
        title.performClick()
        compose.runOnIdle { assertEquals(1, played.get()) }
    }
}
