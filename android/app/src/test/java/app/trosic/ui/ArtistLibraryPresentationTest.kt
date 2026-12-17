package app.trosic.ui

import app.trosic.core.deezer.Artist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistLibraryPresentationTest {
    @Test
    fun everyReturnedArtistIsPresentedInOrderIncludingArtistsWithoutIds() {
        val artists = listOf(
            Artist(id = "11", name = "First"),
            Artist(id = "22", name = "Second"),
            Artist(id = null, name = "Third"),
            Artist(id = "44", name = "Fourth"),
        )

        val items = libraryArtistItems(artists)

        assertEquals(artists.size, items.size)
        assertEquals(listOf("First", "Second", "Third", "Fourth"), items.map { it.title })
        assertEquals(listOf("artist:11", "artist:22", "artist-search:2", "artist:44"), items.map { it.id })
        assertTrue(items.all { it.kind == DesignLibraryItem.Kind.ARTIST })
    }
}
