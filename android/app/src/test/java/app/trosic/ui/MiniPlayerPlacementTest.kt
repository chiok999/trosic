package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The browse destinations share one mini player, layered above Search and below modal surfaces. */
class MiniPlayerPlacementTest {
    private val sourceFile = File("src/main/java/app/trosic/ui/DesignScreens.kt")

    @Test
    fun `one shared mini player follows every browse page and the search overlay`() {
        assertTrue("missing ${sourceFile.absolutePath}", sourceFile.isFile)
        val source = sourceFile.readText()
        val mini = source.indexOf("TrosicFloatingMiniPlayer(")
        assertTrue("the shared mini-player call must exist", mini >= 0)
        assertEquals(
            "browse pages must not grow separate mini-player copies",
            1,
            Regex("\\bTrosicFloatingMiniPlayer\\s*\\(").findAll(source).count(),
        )

        listOf(
            "HomeDesignScreen(",
            "ExploreDesignScreen(",
            "FavouritesDesignScreen(",
            "LibraryDesignScreen(",
            "DetailDesignScreen(",
            "ArtistDesignScreen(",
            "SearchDesignOverlay(",
        ).forEach { screen ->
            val screenIndex = source.indexOf(screen)
            assertTrue("$screen must be composed before the shared mini player", screenIndex in 0 until mini)
        }

        val modalSheet = source.indexOf("TrosicBottomSheet(", startIndex = mini)
        val fullPlayer = source.indexOf("TrosicPlayerPage(", startIndex = mini)
        assertTrue("the mini player must remain below modal sheets", modalSheet > mini)
        assertTrue("the mini player must remain below the replacement full player", fullPlayer > mini)
        assertTrue(
            "tapping the shared mini player must open the full player route",
            source.substring(mini, modalSheet).contains("onOpen = { playerOpen = true }"),
        )
    }

    @Test
    fun `the mini player paints the cover palette gradient behind its content`() {
        val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()
        val mini = components
            .substringAfter("internal fun TrosicMiniPlayer(")
            .substringBefore("internal fun BoxScope.TrosicFloatingMiniPlayer(")
        // The same adaptive treatment as the full player's PlayerBackdrop: the cover's
        // palette stops, perceptually interpolated, under a theme veil for contrast.
        assertTrue(mini.contains("rememberCoverPalette(coverUrl)"))
        assertTrue(mini.contains("interpolateArtworkGradient"))
    }

    @Test
    fun `home opens at the top instead of restoring last session's scroll`() {
        // The LazyColumn default state is saveable: after process death it restored the
        // previous offset, and with the wallet item still empty while history loads that
        // landed past the auto-scroll cards. Home's state is a plain remember hoisted to
        // the caller - kept across in-process navigation, fresh (top) on a cold open.
        assertTrue(sourceFile.readText().contains("val homeListState = remember { LazyListState() }"))
        assertTrue(sourceFile.readText().contains("listState = homeListState,"))
        val home = sourceFile.readText()
            .substringAfter("private fun HomeDesignScreen(")
            .substringBefore("private fun HomeCategoryGrid(")
        assertTrue(home.contains("listState: LazyListState = remember { LazyListState() }"))
        assertTrue(home.contains("state = listState,"))
    }

    @Test
    fun `the track actions sheet header shows the track artwork`() {
        val overlays = File("src/main/java/app/trosic/ui/DesignOverlays.kt").readText()
        assertTrue(overlays.contains("coverUrl = track.albumArt?.full"))
    }
}
