package app.trosic.ui

import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import app.trosic.core.deezer.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * §12 and §13: the two grids on the home screen.
 *
 * Two kinds of test here, and they are not the same kind of claim.
 *
 *  - **Selection** is a pure function, so it is tested as one. The rules that matter are the
 *    honesty rules: a grid exists only because the feed contained such a row, it never invents a
 *    heading, and it never promotes a mixed row or a row that cannot fill itself.
 *  - **Geometry and colour** are tested as arithmetic and measured contrast, not by looking at
 *    them. A portrait height or a scrim opacity that only says the right thing in a comment is
 *    how the previous hero ended up needing `OnColourSurface` to rescue its ink.
 *
 * What these do *not* prove: how the screen looks. Nothing but a device can.
 */
class HomeGridsTest {

    // ------------------------------------------------------------------ fixtures

    private fun artist(name: String, id: String = name) = HomePageItem(
        type = HomePageItemType.ARTIST,
        artist = app.trosic.core.deezer.Artist(id = id, name = name),
    )

    private fun artistMissingId(name: String) = HomePageItem(
        type = HomePageItemType.ARTIST,
        artist = app.trosic.core.deezer.Artist(id = null, name = name),
    )

    private fun playlist(title: String, id: String = title) = HomePageItem(
        type = HomePageItemType.PLAYLIST,
        playlist = Playlist(id = id, title = title),
    )

    private fun album(title: String) = HomePageItem(
        type = HomePageItemType.ALBUM,
        album = app.trosic.core.deezer.Album(id = title, title = title),
    )

    private fun row(title: String?, vararg items: HomePageItem) =
        HomePageSection(title = title, layout = HomePageSectionLayout.GRID, items = items.toList())

    // ------------------------------------------------------------------ selection

    @Test
    fun `the saved artist profile list is adapted in full for the circular Home rail`() {
        val artists = (1..7).map { index ->
            app.trosic.core.deezer.Artist(id = "id-$index", name = "Artist $index")
        }
        val items = favoriteArtistHomeItems(artists)
        assertEquals(7, items.size)
        assertEquals(artists, items.map { it.artist })
        assertTrue(items.all { it.type == HomePageItemType.ARTIST })
    }

    @Test
    fun `an id-less saved artist remains visible for the rail fallback`() {
        val items = favoriteArtistHomeItems(listOf(app.trosic.core.deezer.Artist(name = "No ID")))
        assertEquals(1, items.size)
        assertEquals("No ID", items.single().title)
    }

    @Test
    fun `an artist row becomes the artists grid`() {
        val grid = homeArtistGrid(listOf(row("Your favourite artists", artist("Juice WRLD"), artist("The Weeknd"))))
        assertEquals(HomeGridKind.ARTISTS, grid?.kind)
        // The heading is the section's own title, never a constant from the UI.
        assertEquals("Your favourite artists", grid?.title)
        assertEquals(listOf("Juice WRLD", "The Weeknd"), grid?.cards?.map { it.title })
    }

    @Test
    fun `a section named differently is still the artists grid`() {
        // "Derive the presentation from what the section actually contains, not from what it is
        // called" (docs/home-phase3-plan.md §2). Matching titles would silently drop the grid the
        // day Deezer renames the row.
        val grid = homeArtistGrid(listOf(row("Artists you play", artist("A"), artist("B"))))
        assertEquals("Artists you play", grid?.title)
        assertEquals(2, grid?.cards?.size)
    }

    @Test
    fun `no artist row means no artists grid - not an empty one`() {
        // The whole point of the no-invented-data rule: the document's heading appears only when
        // the feed supplies a matching section. An empty grid under a heading would be the app
        // asserting a section it does not have.
        assertNull(homeArtistGrid(emptyList()))
        assertNull(homeArtistGrid(listOf(row("Albums for you", album("A"), album("B")))))
    }

    @Test
    fun `a mixed row is not promoted to a portrait grid`() {
        // One artist among five albums is a feed artefact, not an artists section. The grid needs
        // at least half of the row to be eligible, so this stays a plain rail.
        val mixed = row("Picks", artist("A"), artist("B"), album("X"), album("Y"), album("Z"))
        assertNull(homeArtistGrid(listOf(mixed)))
    }

    @Test
    fun `an artist with no id cannot fill a portrait`() {
        // isOpenable is false without an id, and a card that cannot be opened is a dead tap.
        val row = row("Artists", artist("A"), artistMissingId("B"))
        assertNull(homeArtistGrid(listOf(row)))
    }

    @Test
    fun `a row that cannot fill two cards is left to the rails`() {
        // Two cards is the minimum. One portrait alone in a two-column grid reads as a rendering
        // fault, so the row stays where it was instead of being promoted.
        val oneReal = row("Artists", artist("A"), artist("A"), artist("A"))
        assertNull(homeArtistGrid(listOf(oneReal)))
    }

    @Test
    fun `duplicate artists are drawn once`() {
        val grid = homeArtistGrid(listOf(row("Artists", artist("A"), artist("A"), artist("B"))))
        assertEquals(listOf("A", "B"), grid?.cards?.map { it.title })
    }

    @Test
    fun `multi-row display splits the feed sequence into two ordered row lists`() {
        val cards = (1..8).map { index ->
            val item = artist("Artist $index")
            HomeGridCard(item, item.title!!, item.imageUrl)
        }
        val rows = homeGridRows(cards)
        assertEquals(2, rows.size)
        assertEquals(listOf("Artist 1", "Artist 2", "Artist 3", "Artist 4"), rows[0].map { it.title })
        assertEquals(listOf("Artist 5", "Artist 6", "Artist 7", "Artist 8"), rows[1].map { it.title })
        assertEquals(cards, rows.flatten())
    }

    @Test
    fun `one-row display keeps the existing card order`() {
        val cards = (1..2).map { index ->
            val item = artist("Artist $index")
            HomeGridCard(item, item.title!!, item.imageUrl)
        }
        assertEquals(listOf(cards), homeGridRows(cards))
    }

    @Test
    fun `playlists are moods and artists are not`() {
        val grid = homeMoodGrid(listOf(row("Made for your mood", playlist("Chill"), playlist("Workout"))))
        assertEquals(HomeGridKind.MOODS, grid?.kind)
        assertEquals(listOf("Chill", "Workout"), grid?.cards?.map { it.title })
        // An album is a release, not a mood. Drawing one as a mood tile would be a category the
        // feed never asserted.
        assertNull(homeMoodGrid(listOf(row("Moods", album("A"), album("B")))))
    }

    @Test
    fun `saved artist feed duplicate is suppressed while unrelated artist rows remain`() {
        val saved = listOf(
            app.trosic.core.deezer.Artist(id = "saved-a", name = "Saved A"),
            app.trosic.core.deezer.Artist(id = "saved-b", name = "Saved B"),
            app.trosic.core.deezer.Artist(id = "saved-c", name = "Saved C"),
        )
        val duplicate = row("Your favourite artists", artist("Saved A", "saved-a"), artist("Saved B", "saved-b"))
        val editorial = row("Artists you play", artist("Other A", "other-a"), artist("Other B", "other-b"))
        val mixedEditorial = row("Artist picks", artist("Saved A", "saved-a"), album("Release"))

        assertEquals(
            listOf(editorial, mixedEditorial),
            homeRailSections(listOf(duplicate, editorial, mixedEditorial), emptyList(), saved),
        )
    }

    @Test
    fun `the two grids never take the same row`() {
        // One generous row must not fill both slots, so the mood selection is told which section
        // the artists grid consumed - and told by index, not by equality, because two identical
        // sections in one feed are possible and an equality check would drop both.
        val sections = listOf(
            row("Artists", artist("A"), artist("B")),
            row("Moods", playlist("Chill"), playlist("Workout")),
        )
        val artists = homeArtistGrid(sections)
        val moods = homeMoodGrid(sections, artists)
        assertEquals(0, artists?.index)
        assertEquals(1, moods?.index)
        assertNotEquals(artists?.index, moods?.index)
    }

    @Test
    fun `an excluded index is skipped even when it qualifies`() {
        // The exclusion is by position, so a feed that sends the same qualifying row twice cannot
        // have both copies silently dropped by an equality check.
        val sections = listOf(
            row("Moods", playlist("Chill"), playlist("Workout")),
            row("Moods", playlist("Chill"), playlist("Workout")),
        )
        assertEquals(0, homeGrid(sections, HomeGridKind.MOODS, HOME_MOOD_TYPES)?.index)
        assertEquals(1, homeGrid(sections, HomeGridKind.MOODS, HOME_MOOD_TYPES, excluded = setOf(0))?.index)
    }

    @Test
    fun `the grids take their rows off the feed and leave the order alone`() {
        val artists = row("Artists", artist("A"), artist("B"))
        val moods = row("Moods", playlist("Chill"), playlist("Workout"))
        val other = row("New releases", album("X"), album("Y"))
        val sections = listOf(artists, moods, other)
        val artistGrid = homeArtistGrid(sections)
        val moodGrid = homeMoodGrid(sections, artistGrid)
        val rails = homeRailSections(sections, listOf(artistGrid, moodGrid))
        // The one row left is the one no grid consumed, and it kept its position in the list.
        assertEquals(listOf("New releases"), rails.map { it.title })
    }

    @Test
    fun `a blank row title disqualifies the section`() {
        // The heading has to come from somewhere, and the only honest source is the feed.
        assertNull(homeArtistGrid(listOf(row(null, artist("A"), artist("B")))))
        assertNull(homeArtistGrid(listOf(row("   ", artist("A"), artist("B")))))
    }

    // ------------------------------------------------------------------ geometry

    @Test
    fun `the portraits are 1_14 to 1 and 152 tall at the reference width`() {
        // §12: "target around 173 x 152". 173 / 1.14 = 151.75, which is the document's own
        // rounding - so the test allows that and only that.
        val height = homeArtistImageHeight(homeColumnWidth(390f))
        assertEquals(173f, homeColumnWidth(390f), 0.01f)
        assertEquals(152f, height, 0.5f)
        assertEquals(173f / 152f, HOME_ARTIST_ASPECT, 0.03f)
    }

    @Test
    fun `the mood tiles are 1_84 to 1 and 94 tall at the reference width`() {
        val height = homeMoodTileHeight(homeColumnWidth(390f))
        assertEquals(94f, height, 0.5f)
    }

    @Test
    fun `the grids stay inside the page at every width the checklist names`() {
        // §24: no horizontal overflow at 320, 360, 390 or 412. Two columns plus the 8 dp gap plus
        // both gutters must equal the page width exactly, so the grid can never be one pixel wider
        // than the screen it is drawn on.
        for (width in listOf(320f, 360f, 390f, 412f, 440f)) {
            val gutter = if (width <= 359f) 16f else 18f
            val column = homeColumnWidth(width)
            assertEquals(width, column * 2 + 8f + gutter * 2, 0.01f)
            assertTrue("column must be positive at $width", column > 0f)
        }
    }

    @Test
    fun `the artwork boxes only ever get shorter as the screen narrows`() {
        // The ratios are fixed, so this is really a check that the height is derived from the
        // width and not pinned: a pinned height is what overflowed at 320.
        val wide = homeArtistImageHeight(homeColumnWidth(412f))
        val reference = homeArtistImageHeight(homeColumnWidth(390f))
        val narrow = homeArtistImageHeight(homeColumnWidth(320f))
        assertTrue(wide > reference && reference > narrow)
        assertEquals(140f, homeColumnWidth(320f), 0.01f)
    }

    // ------------------------------------------------------------------ colour

    @Test
    fun `the mood scrim keeps white text legible over any artwork`() {
        // Measured, not asserted from the constant. A pure white photograph is the worst case for
        // a white title; at 60 % black the composite is #666 and the ratio is 5.74:1, over the
        // 4.5:1 the handoff requires for normal text. A lighter scrim fails - which is the point
        // of also checking the control value below.
        assertTrue("60 % must clear 4.5:1", contrastOverScrim(MOOD_SCRIM_ALPHA) >= 4.5)
        assertTrue("the value must not be oversized either", MOOD_SCRIM_ALPHA <= 0.65f)
        // Control: 40 % black over pure white is #999, which cannot carry white text. This proves
        // the assertion above is sensitive to the number rather than true by construction.
        assertTrue(contrastOverScrim(0.4f) < 4.5)
    }

    private fun contrastOverScrim(alpha: Float): Double {
        // Worst case: white artwork, white title. Composite luminance is all three channels equal.
        val v = 1.0 - alpha.toDouble()
        fun lin(c: Double) = if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        fun lum(c: Double) = 0.2126 * lin(c) + 0.7152 * lin(c) + 0.0722 * lin(c)
        val white = lum(1.0)
        val scrimmed = lum(v)
        return (white + 0.05) / (scrimmed + 0.05)
    }

    // ------------------------------------------------------------------ source checks

    @Test
    fun `the grids paint no page gradient`() {
        // §4 forbids gradients on the page; §13 allows exactly one, a local scrim inside a tile.
        // So there is precisely one gradient in this file and it is inside the mood tile.
        val source = File("src/main/java/app/trosic/ui/HomeGrids.kt").readText()
        val gradients = Regex("""Brush\.\w+Gradient""").findAll(source).count()
        assertEquals("only the mood tile's local scrim may use a gradient", 1, gradients)
        val tile = source.substringAfter("private fun MoodTile(").substringBefore("internal const val MOOD_SCRIM_ALPHA")
        assertTrue("the one gradient must live in the mood tile", tile.contains("Brush.verticalGradient"))
    }

    @Test
    fun `no section heading is hardcoded in the grid code`() {
        // The headings belong to the feed. If either literal appears in this file, a heading has
        // been invented somewhere - which is the exact regression the catalogue deletion closed.
        val code = File("src/main/java/app/trosic/ui/HomeGrids.kt")
            .readLines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")
        assertFalse(code.contains("Your favourite artists"))
        assertFalse(code.contains("Made for your mood"))
    }

    @Test
    fun `the content column is capped before it fills`() {
        // A `widthIn(max = ...)` written AFTER `fillMaxWidth()` caps nothing: the fill pins the
        // width to the parent and the cap has nothing left to constrain. This shipped as a silent
        // no-op in the first version of this screen's tablet treatment - it compiled, it ran, and
        // a 900 dp window still drew a 900 dp feature. The order is the whole fix, so the order is
        // what gets asserted.
        val grid = File("src/main/java/app/trosic/ui/HomeGrids.kt").readText()
        assertTrue(
            "the grid section must cap before filling",
            grid.contains("widthIn(max = maxContentWidth).fillMaxWidth()"),
        )
        assertFalse(
            "a fill before the cap silently overrides it",
            grid.contains("fillMaxWidth()\n            .widthIn(max = maxWidth)"),
        )
        val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        assertTrue(
            "the home content column must cap before filling",
            screens.contains("widthIn(max = HOME_CONTENT_MAX_WIDTH).fillMaxWidth()"),
        )
        assertFalse(
            "no home column may fill before it caps",
            screens.contains("fillMaxWidth().widthIn(max = HOME_CONTENT_MAX_WIDTH)") ||
                screens.contains("fillMaxWidth()\n                    .widthIn(max = HOME_CONTENT_MAX_WIDTH)"),
        )
        // The cap is spent, not decorative: the grids, the feature row and the rails all read it.
        assertTrue(
            "the cap must be the document's 440, not a number the layout happens to fit",
            HOME_CONTENT_MAX_WIDTH.value == 440f,
        )
    }

    @Test
    fun `the filter chip keeps a fixed visible height inside a legal target`() {
        // §11: visible 34, target 44, and "a selected-state change must not alter dimensions".
        // 34 + 5 + 5 = 44 exactly, so the extra target is spent outside the pill.
        assertEquals(44f, HomeSpacing.chipHeight.value + HomeSpacing.chipTargetPad.value * 2, 0.01f)
        assertEquals(34f, HomeSpacing.chipHeight.value, 0.01f)
    }
}
