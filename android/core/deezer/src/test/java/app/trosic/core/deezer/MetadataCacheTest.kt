package app.trosic.core.deezer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The instant-on cache, and the timestamp that decides whether it may be used.
 *
 * `MetadataSnapshot.savedAt` defaults to 0 and `isStale` compares it against the wall clock, so a
 * snapshot written without it reads as three days old the moment it is written. `BrowsePresenter`
 * built its snapshot without the field for months: the cache was written on every home load and
 * then discarded on every read, so a feature documented as "instant-on launch" never once ran. No
 * test caught it because nothing asserted the freshness of what the presenter writes.
 *
 * These tests cover both halves: the type behaves, and a snapshot that round-trips through the
 * cache is usable straight away.
 */
class MetadataCacheTest {

    private fun tempFile(): File =
        File.createTempFile("trosic-metadata", ".json").also { it.deleteOnExit() }

    @Test
    fun `a snapshot written now is not stale`() {
        val snapshot = MetadataSnapshot(savedAt = System.currentTimeMillis())
        assertFalse("a snapshot with a current timestamp must be usable", snapshot.isStale)
    }

    @Test
    fun `a snapshot with no timestamp is always stale`() {
        // This is the shape the presenter used to build, and it is what made the cache dead.
        val snapshot = MetadataSnapshot(homeSections = emptyList())
        assertEquals(0L, snapshot.savedAt)
        assertTrue(
            "savedAt 0 must be stale - otherwise a missing timestamp would silently mean 'fresh " +
                "forever', which is the worse failure",
            snapshot.isStale,
        )
    }

    @Test
    fun `a snapshot round-trips through the cache and is still fresh`() {
        val cache = MetadataCache(tempFile())
        val written = MetadataSnapshot(
            homeSections = listOf(
                CachedHomeSection(title = "Made for you", layout = "grid", pagePath = null, items = emptyList()),
            ),
            favouriteIds = listOf("1", "2"),
            savedAt = System.currentTimeMillis(),
        )
        cache.save(written)

        val read = cache.load()
        assertTrue("the cache returned nothing", read != null)
        assertEquals(1, read!!.homeSections.size)
        assertEquals(listOf("1", "2"), read.favouriteIds)
        assertFalse("the snapshot the presenter writes must be usable immediately", read.isStale)
    }

    @Test
    fun `update merges into the current snapshot instead of replacing untouched parts`() {
        val cache = MetadataCache(tempFile())
        cache.save(
            MetadataSnapshot(
                homeSections = listOf(CachedHomeSection(title = "Mixes", layout = "grid", pagePath = null)),
                savedAt = System.currentTimeMillis(),
            ),
        )

        cache.update { current ->
            (current ?: MetadataSnapshot()).copy(
                libraryAlbums = listOf(CachedAlbum(id = "1", title = "Kept", artist = null, imageUrl = null, fans = null)),
                savedAt = System.currentTimeMillis(),
            )
        }

        val loaded = cache.load()
        assertEquals("Mixes", loaded?.homeSections?.single()?.title)
        assertEquals("Kept", loaded?.libraryAlbums?.single()?.title)
    }

    @Test
    fun `a snapshot without a home block still reads its library`() {
        val file = tempFile()
        file.writeText(
            """{"library":{"albums":[{"i":"1","ti":"Kept"}]},"savedAt":${System.currentTimeMillis()}}""",
        )

        val loaded = MetadataCache(file).load()

        assertEquals("Kept", loaded?.libraryAlbums?.single()?.title)
    }

    @Test
    fun `library favourite dates survive a round trip for recently added sorting`() {
        val cache = MetadataCache(tempFile())
        cache.save(
            MetadataSnapshot(
                libraryAlbums = listOf(
                    CachedAlbum(id = "1", title = "A", artist = null, imageUrl = null, fans = null, favoriteDate = "2024-03-01"),
                ),
                libraryArtists = listOf(
                    CachedArtist(id = "2", name = "B", imageUrl = null, fans = null, favoriteDate = "2023-01-02"),
                ),
                libraryPlaylists = listOf(
                    CachedPlaylist(id = "3", title = "C", imageUrl = null, trackCount = 4, favoriteDate = "2025-06-07"),
                ),
                savedAt = System.currentTimeMillis(),
            ),
        )

        val loaded = cache.load()

        assertEquals("2024-03-01", loaded?.libraryAlbums?.single()?.favoriteDate)
        assertEquals("2023-01-02", loaded?.libraryArtists?.single()?.favoriteDate)
        assertEquals("2025-06-07", loaded?.libraryPlaylists?.single()?.favoriteDate)
    }
}
