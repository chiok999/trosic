package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The browse tree's id scheme and its row mapping.
 *
 * A head unit holds on to ids across process restarts and asks for them again, so the failure
 * this guards against is the ugly one: an id we did not hand out, or one that got truncated in
 * a log line, reaching a service that is also the thing making sound.
 */
class AutoLibraryTest {

    // ------------------------------------------------------------------ ids

    @Test
    fun `every id we hand out parses back to what it was`() {
        assertEquals(AutoTarget.Root, AutoLibrary.parse(AutoLibrary.ROOT))
        assertEquals(AutoTarget.Favourites, AutoLibrary.parse(AutoLibrary.FAVOURITES))
        assertEquals(AutoTarget.Playlists, AutoLibrary.parse(AutoLibrary.PLAYLISTS))
        assertEquals(AutoTarget.Albums, AutoLibrary.parse(AutoLibrary.ALBUMS))
        assertEquals(AutoTarget.Artists, AutoLibrary.parse(AutoLibrary.ARTISTS))
        assertEquals(AutoTarget.Playlist("908622995"), AutoLibrary.parse(AutoLibrary.playlistId("908622995")))
        assertEquals(AutoTarget.Album("302127"), AutoLibrary.parse(AutoLibrary.albumId("302127")))
        assertEquals(AutoTarget.Artist("27"), AutoLibrary.parse(AutoLibrary.artistId("27")))
        assertEquals(AutoTarget.Track("3135556"), AutoLibrary.parse(AutoLibrary.trackId("3135556")))
    }

    @Test
    fun `an id we did not hand out is null, not an exception`() {
        assertNull(AutoLibrary.parse(null))
        assertNull(AutoLibrary.parse(""))
        assertNull(AutoLibrary.parse("nonsense"))
        assertNull(AutoLibrary.parse("album"))
        // A truncated id: the prefix survived, the value did not.
        assertNull(AutoLibrary.parse("album:"))
        assertNull(AutoLibrary.parse("track:"))
    }

    @Test
    fun `an id keeps the characters Deezer puts in one`() {
        // Deezer ids are digits today, but a hash-ish id must survive the round trip rather
        // than being quietly rewritten.
        assertEquals(AutoTarget.Album("a-b_c.d"), AutoLibrary.parse(AutoLibrary.albumId("a-b_c.d")))
    }

    // ------------------------------------------------------------------ rows

    private val album = Album(
        id = "302127",
        title = "Discovery",
        artists = listOf(Artist(name = "Daft Punk")),
        art = ImageDetails(fullUrl = "https://example/cover.jpg"),
    )

    private val playlist = Playlist(
        id = "908622995",
        title = "Flow",
        user = User(name = "listener"),
    )

    private val artist = Artist(id = "27", name = "Daft Punk")

    private val track = Track(
        id = "3135556",
        title = "One More Time",
        artists = listOf(Artist(name = "Daft Punk")),
        playbackDetails = StreamSource(md5Origin = "md5", mediaVersion = "1", trackToken = "tok"),
    )

    @Test
    fun `the root offers the four folders, browsable and not playable`() {
        val rows = AutoLibrary.rootRows()
        assertEquals(
            listOf(
                AutoLibrary.FAVOURITES,
                AutoLibrary.PLAYLISTS,
                AutoLibrary.ALBUMS,
                AutoLibrary.ARTISTS,
            ),
            rows.map { it.id },
        )
        assertTrue(rows.all { it.browsable })
        assertTrue(rows.none { it.playable })
    }

    @Test
    fun `collections become browsable rows with a subtitle where there is one`() {
        val albums = AutoLibrary.albumRows(listOf(album))
        assertEquals("album:302127", albums[0].id)
        assertEquals("Discovery", albums[0].title)
        assertEquals("Daft Punk", albums[0].subtitle)
        assertTrue(albums[0].browsable)

        val playlists = AutoLibrary.playlistRows(listOf(playlist))
        assertEquals("listener", playlists[0].subtitle)

        // An artist has no meaningful subtitle, and inventing one would be wrong.
        assertNull(AutoLibrary.artistRows(listOf(artist))[0].subtitle)
    }

    @Test
    fun `tracks become playable rows`() {
        val rows = AutoLibrary.trackRows(listOf(track))
        assertEquals("track:3135556", rows[0].id)
        assertEquals("One More Time", rows[0].title)
        assertEquals("Daft Punk", rows[0].subtitle)
        assertTrue(rows[0].playable)
        assertFalse(rows[0].browsable)
    }

    @Test
    fun `an entry with no id is dropped rather than shown dead`() {
        // A row on a car dashboard that does nothing when tapped is worse than no row.
        assertTrue(AutoLibrary.albumRows(listOf(album.copy(id = null))).isEmpty())
        assertTrue(AutoLibrary.playlistRows(listOf(playlist.copy(id = null))).isEmpty())
        assertTrue(AutoLibrary.artistRows(listOf(artist.copy(id = null))).isEmpty())
        assertTrue(AutoLibrary.trackRows(listOf(track.copy(id = null))).isEmpty())
    }

    @Test
    fun `a missing title still yields a row, because the id is the useful part`() {
        assertEquals("Untitled album", AutoLibrary.albumRows(listOf(album.copy(title = null)))[0].title)
        assertEquals("Unknown track", AutoLibrary.trackRows(listOf(track.copy(title = null)))[0].title)
    }

    @Test
    fun `a track that cannot be streamed is dropped`() {
        // Deezer offers the tokens only when it is willing to serve the audio; without them
        // the row would be a silence the user has to skip.
        val noTokens = track.copy(playbackDetails = null, playbackDetailsFallback = null)
        assertTrue(AutoLibrary.trackRows(listOf(noTokens)).isEmpty())

        val partial = track.copy(
            playbackDetails = StreamSource(md5Origin = "md5", mediaVersion = null, trackToken = "tok"),
        )
        assertTrue(AutoLibrary.trackRows(listOf(partial)).isEmpty())
    }

    @Test
    fun `a track plays through its fallback when Deezer offers one`() {
        val fallback = StreamSource(md5Origin = "fb-md5", mediaVersion = "2", trackToken = "fb-tok")
        val rows = AutoLibrary.trackRows(
            listOf(track.copy(playbackDetails = null, playbackDetailsFallback = fallback)),
        )
        assertEquals(fallback, rows[0].source)
    }

    @Test
    fun `a fallback row carries the effective stream id beside the fallback tokens`() {
        // The key is derived from the stream id, not the queue id. If a row ever carries
        // the fallback's tokens with the original id, the car plays white noise.
        val fallback = Track(
            id = "916424",
            playbackDetails = StreamSource(md5Origin = "fb-md5", mediaVersion = "9", trackToken = "fb-tok"),
        )
        val row = AutoLibrary.trackRows(
            listOf(track.copy(fallback = fallback, playbackDetailsFallback = fallback.playbackDetails)),
        ).single()
        assertEquals("track:3135556", row.id)
        assertEquals("916424", row.streamTrackId)
        assertEquals(fallback.playbackDetails, row.source)
    }

    @Test
    fun `an ordinary row keeps its own stream id`() {
        val row = AutoLibrary.trackRows(listOf(track)).single()
        assertEquals("3135556", row.streamTrackId)
    }

    @Test
    fun `a folder has no stream source`() {
        assertNull(AutoLibrary.albumRows(listOf(album))[0].source)
        assertNull(AutoLibrary.rootRows()[0].source)
    }

    // ------------------------------------------------------------------ paging

    @Test
    fun `a page is a slice, and past the end is empty`() {
        val items = (0 until 25).toList()
        assertEquals(listOf(0, 1, 2, 3, 4), AutoLibrary.page(items, page = 0, pageSize = 5))
        assertEquals(listOf(5, 6, 7, 8, 9), AutoLibrary.page(items, page = 1, pageSize = 5))
        assertEquals(listOf(20, 21, 22, 23, 24), AutoLibrary.page(items, page = 4, pageSize = 5))
        // A short last page is short, not an error.
        assertEquals(listOf(24), AutoLibrary.page(items, page = 2, pageSize = 12))
        assertTrue(AutoLibrary.page(items, page = 5, pageSize = 5).isEmpty())
    }

    @Test
    fun `a nonsense page request yields nothing rather than a crash`() {
        val items = listOf(1, 2, 3)
        assertTrue(AutoLibrary.page(items, page = 0, pageSize = 0).isEmpty())
        assertTrue(AutoLibrary.page(items, page = -1, pageSize = 5).isEmpty())
    }
}
