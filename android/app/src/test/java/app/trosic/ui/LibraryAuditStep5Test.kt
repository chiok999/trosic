package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins for the Library audit's step 5 (missing features, plus the adjacent leftovers M11, M12,
 * L1-L4, L6, L7), in the source-reading style of [LibraryAuditStep4Test]: the behaviours are
 * Compose and presenter wiring, so the guard is that the wiring stays the shape that produces
 * them. The presenter's own behaviour (push/back, rename preservation) is covered in
 * `LibraryStep5PresenterTest` on the core side.
 */
class LibraryAuditStep5Test {
    private val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
    private val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()
    private val offline = File("src/main/java/app/trosic/ui/OfflineExperience.kt").readText()
    private val presenter = File("../core/deezer/src/main/java/app/trosic/core/deezer/BrowsePresenter.kt").readText()
    private val models = File("../core/deezer/src/main/java/app/trosic/core/deezer/Models.kt").readText()

    private fun libraryScreen(): String =
        screens.substringAfter("private fun LibraryDesignScreen(")
            .substringBefore("private fun LibrarySearchField(")

    @Test
    fun `switching profile or signing out wipes the library caches`() {
        val switch = presenter.substringAfter("suspend fun selectFamilyProfile")
            .substringBefore("suspend fun restoreFamilyProfile")
        assertTrue(switch.contains("libraryCache.clear()"))
        assertTrue(switch.contains("clearLibraryDiskCache()"))
        val signOut = presenter.substringAfter("fun signOut()")
            .substringBefore("The home tab")
        assertTrue(signOut.contains("clearLibraryDiskCache()"))
    }

    @Test
    fun `signing out clears the listening history`() {
        val signOut = screens.substringAfter("onSignOut = {").substringBefore("presenter.signOut()")
        assertTrue(signOut.contains("store.clearHistory()"))
        assertTrue(signOut.contains("recentHistory = emptyList()"))
    }

    @Test
    fun `favourite tracks from the card is a pushed page`() {
        assertTrue(screens.contains("showFavourites(fromLibraryCard = true)"))
        assertTrue(screens.contains("favouritesState.originTab == BrowseTab.LIBRARY"))
        assertTrue(presenter.contains("stack.addLast(_state.value)"))
        assertTrue(presenter.contains("val originTab: BrowseTab = BrowseTab.FAVOURITES"))
        // The dead branch's exact shape, not the bare word: the comment above it legitimately
        // names the id it removed.
        assertFalse(
            screens.substringAfter("fun openLibraryItem").substringBefore("fun removeLibraryGridItem")
                .contains("\"top-tracks\" ->"),
        )
    }

    @Test
    fun `creating a playlist asks for a name first`() {
        assertFalse(screens.contains("createPlaylist(\"New playlist\")"))
        assertTrue(screens.contains("AccountPlaylistNameDialog"))
        assertTrue(screens.contains("presenter.reloadLibrarySection(LibrarySection.PLAYLISTS)"))
    }

    @Test
    fun `grid cards long-press into rename, delete and remove`() {
        assertTrue(components.contains("onLongClick: (() -> Unit)? = null"))
        assertTrue(components.contains("combinedClickable"))
        assertTrue(screens.contains("\"Rename playlist\""))
        assertTrue(screens.contains("\"Delete playlist\""))
        assertTrue(screens.contains("\"Remove from library\""))
        assertTrue(presenter.contains("suspend fun renamePlaylist"))
        assertTrue(presenter.contains("suspend fun deleteOwnPlaylist"))
        assertTrue(presenter.contains("suspend fun setArtistSaved"))
    }

    @Test
    fun `the library pulls to refresh and its errors carry retry`() {
        assertTrue(libraryScreen().contains("PullToRefreshBox("))
        assertTrue(screens.contains("onRetry = onRefresh"))
        assertTrue(screens.contains("\"Retry\""))
    }

    @Test
    fun `recently added sorts on the saved date`() {
        assertTrue(libraryScreen().contains("\"Recently added\" -> content.sortedByDescending"))
        val playlist = models.substringAfter("data class Playlist(")
        assertTrue(playlist.contains("favoriteDate = json.optString(\"DATE_FAVORITE\")"))
        assertTrue(screens.contains("favoriteDate = album.favoriteDate"))
        assertTrue(screens.contains("favoriteDate = playlist.favoriteDate"))
        assertTrue(screens.contains("favoriteDate = artist.favoriteDate"))
    }

    @Test
    fun `the downloads tile shows the real downloaded count`() {
        val items = screens.substringAfter("private fun libraryItems(")
            .substringBefore("internal fun libraryArtistItems(")
        assertTrue(items.contains("DesignLibraryItem.Kind.PEACH"))
        assertTrue(items.contains("\"No downloads yet\""))
        assertTrue(items.contains("downloaded tracks"))
    }

    @Test
    fun `the offline library lists device playlists and says why it is empty`() {
        assertTrue(offline.contains("items(playlists, key = { it.id })"))
        assertTrue(offline.contains("Allow access to see the music on this device"))
        assertTrue(offline.contains("Looking for music on this device"))
        assertTrue(offline.contains("internal fun SheetActionRow"))
    }

    @Test
    fun `offline new playlist creates, and tiles grow instead of clipping`() {
        assertTrue(offline.contains("onClick = { showCreate = true }"))
        assertTrue(offline.contains("CreatePlaylistDialog("))
        assertFalse(offline.contains(".height(122.dp)"))
        assertTrue(offline.contains("heightIn(min = 122.dp)"))
    }

    @Test
    fun `chips announce selection and the sort pill announces itself`() {
        assertTrue(components.contains("selected = chipSelected"))
        assertTrue(screens.contains("\"Sort order: \$sort\""))
    }

    @Test
    fun `the library search field can be cleared and its cursor is visible`() {
        val field = screens.substringAfter("private fun LibrarySearchField(")
            .substringBefore("private fun AccountPlaylistNameDialog(")
        assertTrue(field.contains("cursorBrush = SolidColor"))
        assertTrue(field.contains("replace(0, length, \"\")"))
        assertTrue(field.contains("ImeAction.Search"))
    }
}
