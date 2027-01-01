package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins for the Library grid audit's step 4 (H10, H12, M1-M10), in the source-reading style of
 * [TextFieldOwnershipTest]: the behaviours are Compose wiring, so the guard is that the wiring
 * stays the shape that produces them.
 */
class LibraryAuditStep4Test {
    private val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
    private val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()

    private fun libraryScreen(): String =
        screens.substringAfter("private fun LibraryDesignScreen(")
            .substringBefore("private fun LibrarySearchField(")

    @Test
    fun `filter chips are the real sections`() {
        val items = screens.substringAfter("private fun libraryItems(")
            .substringBefore("internal fun libraryArtistItems(")
        assertTrue(items.contains("\"Albums\", DesignLibraryItem.Kind.EDITORIAL"))
        assertTrue(items.contains("\"Playlists\", DesignLibraryItem.Kind.EDITORIAL"))
        assertFalse(items.contains("\"Added\""))
        assertFalse(items.contains("\"Personal\""))
        assertTrue(screens.contains("\"Artists\", DesignLibraryItem.Kind.ARTIST"))
        assertFalse(screens.contains("\"Other\", DesignLibraryItem.Kind.ARTIST"))
    }

    @Test
    fun `covers are requested tile-sized, not the 140px thumbnail`() {
        assertTrue(screens.contains("customUrl(\"600\", \"600\")"))
        assertFalse(screens.contains(".thumb ?:"))
    }

    @Test
    fun `card notes are formatted and grammatical`() {
        assertTrue(screens.contains("if (fans == 1) \"1 fan\""))
        assertTrue(screens.contains("if (it == 1) \"1 track\" else"))
        // Album notes show the year, extracted from the raw gateway date.
        assertTrue(screens.contains("year.all(Char::isDigit)"))
    }

    @Test
    fun `search matches title and creator, songs included`() {
        val screen = libraryScreen()
        assertTrue(screen.contains("item.title.contains(needle"))
        assertTrue(screen.contains("item.creator.contains(needle"))
        assertFalse(screen.contains("item.creator}"))
        assertTrue(screen.contains("matchingTracks"))
        assertTrue(screen.contains("track.artists.any"))
    }

    @Test
    fun `the library root is a sections page and the count excludes the shortcut doors`() {
        val screen = libraryScreen()
        assertTrue(screen.contains("LibrarySectionRow"))
        assertTrue(screen.contains("openSection"))
        assertTrue(screen.contains("contentCount.toString()"))
        assertFalse(screen.contains("visible.size.toString()"))
        assertFalse(screen.contains("pinned + sorted"))
    }

    @Test
    fun `sorting is collator based so accents file under their base letter`() {
        assertTrue(libraryScreen().contains("Collator.getInstance"))
    }

    @Test
    fun `scroll position is saveable per section, query, sort and folder`() {
        assertTrue(libraryScreen().contains("rememberSaveable(openSection, query, sectionQuery, activeSort, currentFolderId ?: \"\", saver = LazyListState.Saver)"))
    }

    @Test
    fun `library cards do not flash a play button they never honour`() {
        assertTrue(components.contains("showPressPlay: Boolean = true"))
        assertTrue(components.contains("if (pressed && showPressPlay)"))
        val card = screens.substringAfter("private fun LibraryCard(")
        assertTrue(card.contains("showPressPlay = false"))
    }

    @Test
    fun `artist cards centre their text and skip an empty creator line`() {
        val card = screens.substringAfter("private fun LibraryCard(")
        assertTrue(card.contains("val avatarSize = cardWidth"))
        assertTrue(card.contains("if (item.creator.isNotEmpty())"))
        assertFalse(card.contains("minOf(cardWidth, 112.dp)"))
    }
}
