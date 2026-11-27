package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The release grid's paging rules.
 *
 * The requirement is "each tap loads the next batch and it keeps going until nothing is left, so
 * the user can't miss any release". That is a termination claim, and termination claims are
 * exactly where paging ships half-working: a loop that stops one page early hides releases, and
 * only a listener who knows the discography would notice.
 */
class ReleasePagingTest {

    private fun album(id: String, title: String, year: String?, type: AlbumType? = AlbumType.ALBUM) =
        Album(id = id, title = title, type = type, releaseDate = year)

    private fun page(vararg entries: Triple<String, String?, String?>): List<Album> =
        entries.mapIndexed { index, (title, year, type) ->
            album(
                id = "$title-$index",
                title = title,
                year = year,
                type = when (type) {
                    "single" -> AlbumType.SINGLE
                    "ep" -> AlbumType.EP
                    else -> AlbumType.ALBUM
                },
            )
        }

    // ---- whose song is it ----

    @Test
    fun `a track counts for every artist credited on it`() {
        // The favourites row says "N songs in your Favorites" for this artist. A collaboration
        // the listener thinks of as this artist's has to count, and Deezer does not always put
        // this artist first.
        val track = Track(
            id = "1",
            title = "Together",
            artists = listOf(Artist(id = "guest", name = "Guest"), Artist(id = "host", name = "Host")),
        )
        assertTrue(track.isBy("guest"))
        assertTrue(track.isBy("host"))
        assertFalse(track.isBy("someone-else"))
        assertFalse("a blank id must not match everything", track.isBy(""))
    }

    // ---- the seeded first page ----

    @Test
    fun `a first page that is all seed overlap still offers more`() {
        // The grid is seeded from pageArtist, and the discography is read from offset zero, so
        // page one legitimately repeats the seed. If that ended the loop, every release the seed
        // did not happen to include would be unreachable.
        val seeded = ReleasePaging.complete(page(Triple("A", "2020-01-01", null)))
            .copy(canLoadMore = true, consumed = 0)
        val afterOverlap = seeded.withPage(page(Triple("A", "2020-01-01", null)))
        assertEquals("the overlap added nothing", 1, afterOverlap.countOf(ReleaseFilter.ALL))
        assertTrue("but the first page is allowed to overlap, so more may follow", afterOverlap.canLoadMore)
        assertEquals("consumed advances, so start cannot re-read this page", 1, afterOverlap.consumed)

        val afterNew = afterOverlap.withPage(page(Triple("B", "2021-01-01", null)))
        assertEquals(2, afterNew.countOf(ReleaseFilter.ALL))
        assertTrue(afterNew.canLoadMore)
    }

    @Test
    fun `a malformed first page stops even from a seed`() {
        // The overlap exemption is for releases that are already loaded, not for entries the
        // client cannot read. A page of unusable entries is a bad answer, and continuing would
        // keep asking for the next page of a discography that is not answering properly.
        val seeded = ReleasePaging.complete(page(Triple("A", "2020-01-01", null)))
            .copy(canLoadMore = true, consumed = 0)
        val malformed = listOf(Album(id = "", title = "", releaseDate = null))
        assertFalse(seeded.withPage(malformed).canLoadMore)
    }

    @Test
    fun `an empty first page stops even from a seed`() {
        // The exemption is for overlap, not for an empty answer: a real empty page means the
        // end, and the button has to go.
        val seeded = ReleasePaging.complete(page(Triple("A", "2020-01-01", null)))
            .copy(canLoadMore = true, consumed = 0)
        assertFalse(seeded.withPage(emptyList()).canLoadMore)
    }

    @Test
    fun `a later all duplicate page still stops`() {
        // Past the first page the old rule holds: a page of duplicates is the tail of a
        // discography, and the button must disappear rather than loop.
        val paging = ReleasePaging()
            .withPage(page(Triple("A", "2020-01-01", null)))
            .withPage(page(Triple("B", "2021-01-01", null)))
        assertFalse(paging.withPage(page(Triple("A", "2020-01-01", null))).canLoadMore)
    }

    // ---- termination ----

    @Test
    fun `paging stops when a page adds nothing new`() {
        val paging = ReleasePaging()
            .withPage(page(Triple("A", "2020-01-01", null)))
            .withPage(page(Triple("B", "2021-01-01", null)))
            .withPage(emptyList())
        assertFalse("an empty page is the end", paging.canLoadMore)
        assertEquals(listOf("B", "A"), paging.releases.map { it.title })
    }

    @Test
    fun `a page of only duplicates ends the paging, not just an empty one`() {
        // The tail of a discography repeats as Deezer paginates over shifting catalogue. If a
        // duplicate-only page were treated as "more exists", the button would never disappear and
        // every tap would re-request the same page for ever.
        val paging = ReleasePaging()
            .withPage(page(Triple("A", "2020-01-01", null)))
            .withPage(page(Triple("A", "2020-01-01", null)))
        assertFalse("a page that adds nothing is the end", paging.canLoadMore)
        assertEquals(1, paging.releases.size)
    }

    @Test
    fun `a short page does not end paging and does not skip entries`() {
        // The classic off-by-one: 20 items returned from a requested 50 must advance `start` by
        // 20, not by 50, or 30 releases are silently unreachable.
        val first = page(*Array(20) { i -> Triple("Release $i", "2020-01-01", null) }.toList().toTypedArray())
        val paging = ReleasePaging().withPage(first)
        assertTrue("a short page is not evidence of the end", paging.canLoadMore)
        assertEquals(20, nextPageStart(paging))

        val second = paging.withPage(page(*Array(20) { i -> Triple("Later $i", "2021-01-01", null) }.toList().toTypedArray()))
        assertEquals("start advances by what arrived, not by the page size", 40, nextPageStart(second))
    }

    @Test
    fun `nextPageStart counts raw entries, duplicates included`() {
        // consumed counts what arrived; releases.size is after dedupe. Using the deduped size would
        // re-request entries that were already read.
        val paging = ReleasePaging()
            .withPage(page(Triple("A", "2020-01-01", null), Triple("A", "2020-01-01", null)))
        assertEquals("two raw entries arrived", 2, nextPageStart(paging))
        assertEquals("but only one release was kept", 1, paging.releases.size)
    }

    // ---- chipts filter the whole list ----

    @Test
    fun `every chip filters everything loaded, not just the last page`() {
        val paging = ReleasePaging()
            .withPage(page(Triple("Album One", "2015-01-01", null)))
            .withPage(page(Triple("Single One", "2018-01-01", "single")))
            .withPage(page(Triple("EP One", "2019-01-01", "ep")))
        assertEquals(3, paging.countOf(ReleaseFilter.ALL))
        assertEquals(1, paging.countOf(ReleaseFilter.ALBUM))
        assertEquals(1, paging.countOf(ReleaseFilter.SINGLE))
        assertEquals(1, paging.countOf(ReleaseFilter.EP))
        assertEquals(listOf("Single One"), paging.of(ReleaseFilter.SINGLE).map { it.title })
    }

    @Test
    fun `a chip may be empty while another has entries`() {
        val paging = ReleasePaging().withPage(page(Triple("Album One", "2015-01-01", null)))
        assertEquals(0, paging.countOf(ReleaseFilter.SINGLE))
        assertEquals(1, paging.countOf(ReleaseFilter.ALBUM))
    }

    // ---- ordering ----

    @Test
    fun `newest first survives a page boundary`() {
        // A later page can contain an older release; the merged list must still be ordered, not
        // "everything so far, then everything new".
        val paging = ReleasePaging()
            .withPage(page(Triple("Newer", "2021-01-01", null)))
            .withPage(page(Triple("Older", "2010-01-01", null)))
        assertEquals(listOf("Newer", "Older"), paging.releases.map { it.title })
    }

    @Test
    fun `undated releases sort last across pages too`() {
        val paging = ReleasePaging()
            .withPage(page(Triple("Undated", null, null)))
            .withPage(page(Triple("Dated", "2019-01-01", null)))
        assertEquals(listOf("Dated", "Undated"), paging.releases.map { it.title })
    }

    // ---- featured and malformed ----

    @Test
    fun `featured appearances never enter the paging list`() {
        val paging = ReleasePaging().withPage(
            listOf(
                album("1", "Own", "2020-01-01"),
                Album(id = "2", title = "Guest", type = AlbumType.FEATURED, releaseDate = "2020-01-01"),
            ),
        )
        assertEquals(listOf("Own"), paging.releases.map { it.title })
    }

    @Test
    fun `a page with no usable entries ends paging`() {
        val paging = ReleasePaging().withPage(listOf(Album(id = "", title = "", releaseDate = null)))
        assertTrue(paging.isEmpty)
        assertFalse("nothing usable arrived, so nothing is left", paging.canLoadMore)
    }

    // ---- a full sequence, as the presenter drives it ----

    @Test
    fun `a discography pages to completion and the button disappears`() {
        var paging = ReleasePaging()
        // Three pages: 2, then 1, then nothing. The last returns fewer than asked for, which must
        // not by itself end paging.
        paging = paging.withPage(page(Triple("A", "2015-01-01", null), Triple("B", "2016-01-01", null)))
        assertTrue(paging.canLoadMore)
        paging = paging.withPage(page(Triple("C", "2017-01-01", "single")))
        assertTrue("a short page is not the end", paging.canLoadMore)
        paging = paging.withPage(emptyList())
        assertFalse("now there is nothing left, so Show more must disappear", paging.canLoadMore)
        assertEquals(3, paging.releases.size)
        assertEquals(listOf("C", "B", "A"), paging.releases.map { it.title })
        assertEquals(3, paging.consumed)
        assertEquals(3, nextPageStart(paging))
    }

    @Test
    fun `a complete list is offered without further paging`() {
        val paging = ReleasePaging.complete(
            listOf(album("1", "B", "2020-01-01"), album("2", "A", "2019-01-01")),
        )
        assertFalse(paging.canLoadMore)
        assertEquals(listOf("B", "A"), paging.releases.map { it.title })
    }
}
