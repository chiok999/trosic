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
}
