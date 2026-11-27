package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The artist page's release rules: the type split, the dedupe and the ordering.
 *
 * These are arithmetic and set logic over a list, so they are checked here rather than by looking
 * at a screenshot. The three failures this guards against are all silent on screen:
 *
 *  * an **EP** rendered under Albums, because the gateway's `TYPE` field has no EP value and an
 *    EP that falls through to the default becomes a full album;
 *  * a **featured appearance** rendered as a release, which fills the page with other artists'
 *    records;
 *  * **duplicate releases** from regional variants, which push the real newest release off the
 *    first row.
 */
class ArtistDiscographyTest {

    private fun album(
        id: String,
        title: String,
        releaseDate: String? = null,
        type: AlbumType? = AlbumType.ALBUM,
    ) = Album(id = id, title = title, type = type, releaseDate = releaseDate)

    // ---- the type split ----

    @Test
    fun `ep is its own bucket and does not fall through to albums`() {
        // The bug this exists for: AlbumType had no EP, so a Deezer "ep" parsed as ALBUM and the
        // Singles and EPs row came up empty while Albums filled with EPs.
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "A Full Record", "2020-01-01", AlbumType.ALBUM),
                album("2", "A Single", "2021-01-01", AlbumType.SINGLE),
                album("3", "An EP", "2022-01-01", AlbumType.EP),
            ),
        )
        assertEquals(listOf("A Full Record"), discography.albums.map { it.title })
        // Newest first: the EP is 2022 and the single 2021, so the EP leads.
        assertEquals(listOf("An EP", "A Single"), discography.singlesAndEps.map { it.title })
        assertEquals(listOf("A Single"), discography.of(ReleaseKind.SINGLE).map { it.title })
        assertEquals(listOf("An EP"), discography.of(ReleaseKind.EP).map { it.title })
    }

    @Test
    fun `record_type is read before the gateway TYPE field`() {
        // Both spellings can be present at once. record_type is the public API's word and is the
        // more specific of the two, so it wins; TYPE == "0" only decides when record_type is absent.
        val ep = Album.fromPrivateJson(gatewayAlbum(recordType = "ep", type = "0"))
        assertEquals(AlbumType.EP, ep.type)

        val gatewayOnly = Album.fromPrivateJson(gatewayAlbum(recordType = null, type = "0"))
        assertEquals(AlbumType.SINGLE, gatewayOnly.type)

        val neither = Album.fromPrivateJson(gatewayAlbum(recordType = null, type = null))
        assertEquals(AlbumType.ALBUM, neither.type)
    }

    @Test
    fun `a featured appearance is not a release`() {
        // ROLE_ID 5 means "this artist is on someone else's record". It belongs in neither list,
        // whatever record_type says, because the page is the artist's own discography.
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Own Album", "2020-01-01"),
                album("2", "Someone Else's", "2021-01-01", AlbumType.FEATURED),
            ),
        )
        assertEquals(listOf("Own Album"), discography.all.map { it.title })
        assertTrue(discography.singlesAndEps.isEmpty())
    }

    @Test
    fun `every AlbumType has a defined bucket, so adding one cannot be forgotten`() {
        // This is the test that would have caught the compile error in this very file: AlbumType
        // gained EP and `kindOf` did not handle it, so the Kotlin `when` stopped being
        // exhaustive. Enumerating the values here means a new one fails a test rather than a
        // build, and the failure names the value.
        for (value in AlbumType.entries) {
            val album = Album(id = "1", title = value.name, type = value)
            val kind = ArtistDiscography.kindOf(album)
            when (value) {
                AlbumType.FEATURED -> assertNull("$value must not be drawn as a release", kind)
                AlbumType.ALBUM -> assertEquals(ReleaseKind.ALBUM, kind)
                AlbumType.SINGLE -> assertEquals(ReleaseKind.SINGLE, kind)
                AlbumType.EP -> assertEquals(ReleaseKind.EP, kind)
            }
        }
    }

    // ---- dedupe ----

    @Test
    fun `title and year identify a release, so regional variants collapse`() {
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Perception", "2017-09-01"),
                album("2", "Perception", "2017-09-01"),
                album("3", "Perception (Deluxe)", "2017-09-01"),
            ),
        )
        assertEquals(
            "the same title and year is one release; a deluxe edition is not",
            listOf("Perception", "Perception (Deluxe)"),
            discography.all.map { it.title },
        )
    }

    @Test
    fun `the same title in a different year is a different release`() {
        // Deduping on title alone would delete a legitimate re-release or a live album.
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Live", "2015-01-01"),
                album("2", "Live", "2019-01-01"),
            ),
        )
        assertEquals(2, discography.albums.size)
    }

    @Test
    fun `dedupe ignores case and extra whitespace`() {
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "  The   Search ", "2019-01-01"),
                album("2", "the search", "2019-01-01"),
            ),
        )
        assertEquals(1, discography.albums.size)
    }

    @Test
    fun `an entry with no title or no id is not a release`() {
        // Neither can be drawn or opened, so drawing an empty row would be the only alternative.
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "", "2020-01-01"),
                album("", "No Id", "2020-01-01"),
                album("3", "Real", "2020-01-01"),
            ),
        )
        assertEquals(listOf("Real"), discography.all.map { it.title })
    }

    // ---- ordering ----

    @Test
    fun `newest first, and an unknown date sorts last`() {
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Undated", null),
                album("2", "Older", "2014-01-01"),
                album("3", "Newest", "2025-06-01"),
                album("4", "Middle", "2019-01-01"),
            ),
        )
        assertEquals(
            "an unknown date is not evidence of a new record, so it must not lead the row",
            listOf("Newest", "Middle", "Older", "Undated"),
            discography.albums.map { it.title },
        )
    }

    @Test
    fun `oldest first puts unknown dates last too`() {
        val releases = ArtistDiscography.from(
            listOf(
                album("1", "Undated", null),
                album("2", "Older", "2014-01-01"),
                album("3", "Newest", "2025-06-01"),
            ),
        ).albums.sortedWith(ArtistDiscography.OLDEST_FIRST)
        assertEquals(listOf("Older", "Newest", "Undated"), releases.map { it.title })
    }

    @Test
    fun `releases sharing a year are ordered by title, so the order is stable`() {
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Zebra", "2020-01-01"),
                album("2", "Alpha", "2020-05-01"),
                album("3", "Mike", "2020-09-01"),
            ),
        )
        assertEquals(listOf("Alpha", "Mike", "Zebra"), discography.albums.map { it.title })
    }

    // ---- year parsing ----

    @Test
    fun `a Deezer placeholder year is treated as unknown`() {
        // "0000-00-00" arrives on some catalogue entries and is not a date.
        assertNull(ArtistDiscography.yearOf("0000-00-00"))
        assertNull(ArtistDiscography.yearOf(null))
        assertNull(ArtistDiscography.yearOf(""))
        assertNull(ArtistDiscography.yearOf("19"))
        assertEquals(2019, ArtistDiscography.yearOf("2019-03-29"))
        assertEquals(2019, ArtistDiscography.yearOf("2019"))
    }

    // ---- the whole thing over a realistic list ----

    @Test
    fun `an artist page list splits, dedupes and orders in one pass`() {
        // Shaped like an NF discography: albums, EPs, singles, a duplicate and a guest slot.
        val discography = ArtistDiscography.from(
            listOf(
                album("1", "Perception", "2017-09-01", AlbumType.ALBUM),
                album("2", "Perception", "2017-09-01", AlbumType.ALBUM),
                album("3", "The Search", "2019-07-26", AlbumType.ALBUM),
                album("4", "Clouds", "2021-03-26", AlbumType.EP),
                album("5", "Lost", "2021-03-26", AlbumType.EP),
                album("6", "Hope", "2023-04-07", AlbumType.ALBUM),
                album("7", "Let You Down", "2017-01-01", AlbumType.SINGLE),
                album("8", "Guest Spot", "2020-01-01", AlbumType.FEATURED),
                album("9", "Mansion", "2015-03-31", AlbumType.ALBUM),
            ),
        )
        assertEquals(
            listOf("Hope", "The Search", "Perception", "Mansion"),
            discography.albums.map { it.title },
        )
        assertEquals(listOf("Clouds", "Lost", "Let You Down"), discography.singlesAndEps.map { it.title })
        assertEquals(7, discography.all.size)
        assertTrue(discography.all.none { it.title == "Guest Spot" })
    }

    /** A minimal gateway-shaped album object, for the parser test. */
    private fun gatewayAlbum(recordType: String?, type: String?): com.google.gson.JsonObject =
        com.google.gson.JsonObject().apply {
            addProperty("ALB_ID", "1")
            addProperty("ALB_TITLE", "A Release")
            recordType?.let { addProperty("record_type", it) }
            type?.let { addProperty("TYPE", it) }
        }
}
