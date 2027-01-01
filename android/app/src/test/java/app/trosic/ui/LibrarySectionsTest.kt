package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins for the Library sections restructure: the root is a clean outline of categories
 * (Sonora's sidebar shape), each opening its own page, instead of every kind dumped into
 * one grid behind filter chips. Behavioural cover for the underlying lists stays in the
 * presenter tests; this guards the wiring that produces the sections shape.
 */
class LibrarySectionsTest {
    private val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
    private val screen = screens.substringAfter("private fun LibraryDesignScreen(")
        .substringBefore("private fun LibrarySearchField(")

    @Test
    fun `the root lists sections with counts instead of a mixed grid`() {
        // Songs is the favourite-tracks door; Albums/Artists/Playlists are category rows.
        assertTrue(screen.contains("LibrarySectionRow(\"heart\", \"Songs\""))
        assertTrue(screen.contains("sectionIcon(category)"))
        assertTrue(screen.contains("sectionCountLabel(category"))
        assertTrue(screen.contains("openSection = category"))
        // No filter chips and no mixed "All" list remain on this screen.
        assertFalse(screen.contains("TrosicChip"))
        assertFalse(screen.contains("libraryFilter"))
        assertFalse(screens.contains("var libraryFilter"))
    }

    @Test
    fun `a category page is pushed with its own search, sort and back`() {
        assertTrue(screen.contains("BackHandler(enabled = openSection != null)"))
        assertTrue(screen.contains("LibrarySortSearchRow(activeSort, sectionQuery"))
        assertTrue(screen.contains("categoryItems"))
        // Pull-to-refresh inside a category refetches only that section.
        assertTrue(screen.contains("onRefreshSection(sectionLibrarySection)"))
        assertTrue(screens.contains("onRefreshSection = presenter::reloadLibrarySection"))
    }

    @Test
    fun `the sort pill is remembered per section`() {
        // Phase D: each category page cycles (and persists) its own sort; the root search
        // pill cycles all three together, labelled by the Albums position.
        assertTrue(screen.contains("val activeSort = sorts[openSection.orEmpty()]"))
        assertTrue(screen.contains("onSortSection(openSection.orEmpty())"))
        assertTrue(screen.contains("onSortAll"))
        assertTrue(screens.contains("librarySortStore.save(section, next)"))
        assertTrue(screens.contains("LibrarySortStore.SECTIONS.associateWith(librarySortStore::sortFor)"))
    }

    @Test
    fun `playlists file into local folders inside their page`() {
        // Phase D: folders are rows on the Playlists page, reached by a stack the back
        // handling pops before it leaves the section; the presenter owns the outline.
        assertTrue(screen.contains("outline.childFolders(currentFolderId)"))
        assertTrue(screen.contains("folderStack = folderStack + folder.id"))
        assertTrue(screen.contains("onCreateFolder"))
        assertTrue(screens.contains("onFolderLongPress = { folderMenuId = it }"))
        assertTrue(screens.contains("presenter.filePlaylist(playlistId, folderId)"))
        assertTrue(screens.contains("presenter.createPlaylistFolder(name, createFolderParentId)"))
        assertTrue(screens.contains("presenter.dissolvePlaylistFolder(folder.id)"))
    }

    @Test
    fun `root search answers grouped by section`() {
        assertTrue(screen.contains("searchGroups"))
        assertTrue(screen.contains("matchingTracks"))
        assertTrue(screen.contains("libraryGrid(group)"))
    }
}
