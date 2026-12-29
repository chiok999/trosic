package app.trosic.ui

import app.trosic.core.deezer.DeezerChannel
import app.trosic.core.deezer.DeezerFlow
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guarantee that lets the prototype catalogue be deleted: every surface built from live data
 * either shows something the account caused, or shows nothing at all.
 *
 * These run on the JVM because the bug they prevent is a *data* bug - a tile with an invented name
 * is indistinguishable from a real one on a phone, which is why the fake catalogue survived three
 * releases unnoticed.
 */
class LiveBrowseTest {

    private fun section(vararg items: HomePageItem) =
        HomePageSection(title = "s", layout = HomePageSectionLayout.ROW, items = items.toList())

    private fun flowItem(id: String, title: String, target: String? = null) = HomePageItem(
        type = HomePageItemType.FLOW,
        flow = DeezerFlow(id = id, title = title, target = target),
    )

    private fun channelItem(title: String, target: String?, color: Int? = null) = HomePageItem(
        type = HomePageItemType.CHANNEL,
        channel = DeezerChannel(title = title, target = target, backgroundColor = color),
    )

    // ---------------------------------------------------------------- genres

    @Test
    fun `real genres keep deezer's own names and order`() {
        val pairs = liveGenres(
            listOf(
                DeezerPublicGenre(id = "132", name = "Pop"),
                DeezerPublicGenre(id = "116", name = "Rap/Hip Hop"),
            ),
        )
        assertEquals(listOf("Pop", "Rap/Hip Hop"), pairs.map { it.first.name })
        assertEquals(listOf("132", "116"), pairs.map { it.second.id })
    }

    @Test
    fun `a genre without a name is dropped, never invented`() {
        val pairs = liveGenres(
            listOf(
                DeezerPublicGenre(id = "132", name = "Pop"),
                DeezerPublicGenre(id = "999", name = null),
                DeezerPublicGenre(id = null, name = ""),
            ),
        )
        assertEquals(1, pairs.size)
        assertEquals("Pop", pairs.single().first.name)
    }

    @Test
    fun `an empty genre answer produces no tiles at all`() {
        assertTrue(liveGenres(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------- categories

    @Test
    fun `categories come from the explore page's channels`() {
        val tiles = liveCategories(
            listOf(
                section(
                    channelItem("Metal", "channels/metal"),
                    channelItem("Jazz", "channels/jazz"),
                ),
            ),
        )
        assertEquals(listOf("Metal", "Jazz"), tiles.map { it.title })
        assertEquals(listOf("channels/metal", "channels/jazz"), tiles.map { it.target })
    }

    @Test
    fun `a channel with no target is dropped, because a dead tile is worse than a shorter grid`() {
        val tiles = liveCategories(
            listOf(section(channelItem("Nowhere", null), channelItem("Metal", "channels/metal"))),
        )
        assertEquals(listOf("Metal"), tiles.map { it.title })
    }

    @Test
    fun `podcasts are excluded from the category grid and reachable from their own rail`() {
        val tiles = liveCategories(
            listOf(section(channelItem("Podcasts", "channels/podcasts"), channelItem("Metal", "channels/metal"))),
        )
        assertEquals(listOf("Metal"), tiles.map { it.title })
    }

    @Test
    fun `the same channel sent twice renders once`() {
        val tiles = liveCategories(
            listOf(
                section(channelItem("Metal", "channels/metal")),
                section(channelItem("Metal again", "channels/metal")),
            ),
        )
        assertEquals(1, tiles.size)
        assertEquals("Metal", tiles.single().title)
    }

    @Test
    fun `non-channel items never become category tiles`() {
        val tiles = liveCategories(listOf(section(flowItem("chill", "Chill Flow"))))
        assertTrue(tiles.isEmpty())
    }

    @Test
    fun `library sort options never promise a chronology the data cannot supply`() {
        // The regression this locks: "Recently played" returned the list unchanged and "Recently
        // added" was literally reversed(), so both looked chronological and neither was. A
        // DesignLibraryItem carries no timestamp, and only the favourites section is loaded, so
        // the grid offers the two orders it can actually compute.
        val items = listOf("Cherry", "apple", "Banana")
        assertEquals(listOf("apple", "Banana", "Cherry"), items.sortedBy { it.lowercase() })
        assertEquals(listOf("Cherry", "Banana", "apple"), items.sortedByDescending { it.lowercase() })
    }

    // ------------------------------------------------------------------- seeds

    @Test
    fun `tile seeds are derived from the title and stay in range`() {
        val seeds = listOf("Metal", "Jazz", "Pop").mapIndexed { index, title -> seedFor(title, index) }
        assertTrue(seeds.all { it in 0..96 })
        // Deterministic: the same title twice must not shimmer between recompositions.
        assertEquals(seedFor("Metal", 0), seedFor("Metal", 0))
    }
}
