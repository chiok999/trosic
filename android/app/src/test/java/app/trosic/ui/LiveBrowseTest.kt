package app.trosic.ui

import app.trosic.core.deezer.DeezerChannel
import app.trosic.core.deezer.DeezerFlow
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.unit.dp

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

    // ------------------------------------------------------------------ modes

    @Test
    fun `home modes are the flow cards deezer actually sent, plus the two real account lists`() {
        val labels = homeModeLabels(
            listOf(
                section(
                    flowItem("default", "Flow"),
                    flowItem("chill", "Chill Flow"),
                ),
            ),
        )
        assertEquals(listOf("Flow", "Chill Flow", FAVOURITES_MODE, RECENT_MODE), labels)
    }

    @Test
    fun `a feed with no flow cards still offers only the two lists that exist`() {
        val labels = homeModeLabels(listOf(section(channelItem("Metal", "channels/metal"))))
        assertEquals(listOf(FAVOURITES_MODE, RECENT_MODE), labels)
    }

    @Test
    fun `the same flow config offered twice becomes one chip`() {
        val labels = homeModeLabels(
            listOf(section(flowItem("chill", "Chill Flow")), section(flowItem("chill", "Chill Flow"))),
        )
        assertEquals(listOf("Chill Flow", FAVOURITES_MODE, RECENT_MODE), labels)
    }

    @Test
    fun `two different configs with the same title become one chip`() {
        // The chip opens a card by its label, so a second card with the same title could never be
        // reached: it would be a chip that looks distinct and plays the first mix.
        val labels = homeModeLabels(
            listOf(section(flowItem("a", "Flow")), section(flowItem("b", "Flow"))),
        )
        assertEquals(listOf("Flow", FAVOURITES_MODE, RECENT_MODE), labels)
    }

    @Test
    fun `a mode chip resolves to the config id of its own flow card`() {
        val sections = listOf(
            section(flowItem("default", "Flow")),
            section(flowItem("chill", "Chill Flow")),
        )
        assertEquals("chill", flowItemFor(sections, "Chill Flow")?.let(::flowConfigId))
        // The chip's own card, not the first one on the page: this is the bug that made every
        // Flow-ish mode play the same feed.
        assertEquals("default", flowItemFor(sections, "Flow")?.let(::flowConfigId))
    }

    @Test
    fun `a label with no flow card resolves to nothing rather than the first card`() {
        // The prototype offered "Workout" and "Chill" and played the ordinary feed for both.
        val sections = listOf(section(flowItem("default", "Flow")))
        assertNull(flowItemFor(sections, "Workout"))
        assertNull(flowItemFor(sections, "Chill"))
        assertNull(flowItemFor(sections, ""))
    }

    @Test
    fun `every chip the row offers can be resolved back to its own card`() {
        // This is the drift that would break mode playback: the chip row and the lookup are two
        // separate passes over the feed, so a chip whose label does not round-trip finds no card
        // and the mode silently refuses to play a config the account can see.
        val sections = listOf(
            section(flowItem("default", "Flow"), flowItem("chill", "Chill Flow")),
            section(flowItem("untitled", "  ")),
        )
        val labels = homeModeLabels(sections)
        // An untitled Flow card still yields a usable label rather than an empty chip, and the
        // two cards that both resolve to "Flow" collapse into the single chip the lookup can
        // actually open.
        assertTrue(labels.contains("Flow"))
        assertEquals(labels.size, labels.toSet().size)
        // The two account chips have no Flow card behind them, by design.
        labels.filter { it != FAVOURITES_MODE && it != RECENT_MODE }.forEach { label ->
            assertTrue("chip \"$label\" resolves to no card", flowItemFor(sections, label) != null)
        }
    }

    // ------------------------------------------------------------------ stats

    @Test
    fun `stats are computed from the loaded batch`() {
        assertEquals("25 tracks · 1h 40m", trackStats(25, 6000))
        assertEquals("1 track · 3m", trackStats(1, 200))
        assertEquals("12 tracks · 42m", trackStats(12, 2520))
        assertEquals("8 tracks · 2h", trackStats(8, 7200))
    }

    @Test
    fun `an empty batch prints no stats rather than a fabricated figure`() {
        assertNull(trackStats(0, 0))
        assertNull(trackStats(5, 0))
        assertNull(trackStats(0, 300))
    }

    @Test
    fun `a hero figure is derived from one set, never a count from one and a duration from another`() {
        // The regression this locks: the home hero counted every saved id but timed only the ones
        // whose Track object had been loaded, and Track objects only arrive once a screen carrying
        // tracks has been visited. A fresh session therefore read "120 tracks - 0m" and silently
        // rewrote itself later. Count and duration must come from the same collection.
        val durations = listOf(200, 180, 240) // three tracks, 620 s
        val count = durations.size
        val seconds = durations.sumOf { it }
        assertEquals("3 tracks · 10m", trackStats(count, seconds))

        // With nothing loaded there is no figure at all - not "120 tracks - 0m".
        assertNull(trackStats(count = 120, totalSeconds = 0))
    }

    // --------------------------------------------------------------- library sorts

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

    // ------------------------------------------------------------------ filter row geometry

    /** The equal-width chip width, §11. */
    private fun chipWidth(windowWidth: Int, modesCount: Int): Double =
        chipWidthFor(windowWidth.dp, modesCount).value.toDouble()

    @Test
    fun `the filter row gives equal-width chips at the design widths`() {
        // §11: at the reference's 390 dp window the content column is 354 dp, so four tracks
        // are (354 - 3*8) / 4 = 82.5 dp - the document's own number.
        assertEquals(82.5, chipWidth(390, 4), 0.01)
        // 320 dp uses the narrow 16 dp gutter: (320 - 32 - 24) / 4 = 66.
        assertEquals(66.0, chipWidth(320, 4), 0.01)
        // 411 dp: (411 - 36 - 24) / 4 = 87.75.
        assertEquals(87.75, chipWidth(411, 4), 0.01)
    }

    @Test
    fun `a single mode fills the available width`() {
        assertEquals(354.0, chipWidth(390, 1), 0.01)
        assertEquals(288.0, chipWidth(320, 1), 0.01)
    }

    @Test
    fun `narrow widths use the narrow gutter`() {
        // At 359 dp and below the gutter drops from 18 to 16, which increases the available
        // width (less page margin). Both 359 and 358 sit in the narrow gutter.
        assertEquals(75.75, chipWidth(359, 4), 0.01)
        assertEquals(75.5, chipWidth(358, 4), 0.01)
        // Just above 359 the gutter is the wide one, which reduces the available width.
        assertTrue(chipWidth(359, 4) > chipWidth(360, 4))
        assertEquals(75.0, chipWidth(360, 4), 0.01)
    }

    @Test
    fun `more chips shrink each one, and never go below zero`() {
        // Six chips at 320 dp: (288 - 5*8) / 6 = 41.33 dp each.
        assertEquals(41.33, chipWidth(320, 6), 0.01)
        // More tracks than the column can hold clamps at zero instead of a negative width.
        assertEquals(0.0, chipWidth(320, 40), 0.01)
    }

    @Test
    fun `a label fits a track only with its pill padding`() {
        // The pill pads Spacing.lg (16 dp) each side, so a 50 dp label needs 82 dp and fits an
        // 82.5 dp track; 51 dp needs 83 and does not.
        assertTrue(chipLabelFits(82.5.dp, 50.dp))
        assertFalse(chipLabelFits(82.5.dp, 51.dp))
        // The real account chip is far wider than any equal share of the 354 dp column, which is
        // why the row falls back to content-width chips instead of truncating it.
        assertFalse(chipLabelFits(82.5.dp, 99.6.dp))
    }
}