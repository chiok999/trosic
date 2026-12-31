package app.trosic.ui

import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.Album
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.DeezerChannel
import app.trosic.core.deezer.DeezerFlow
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import app.trosic.core.deezer.Playlist
import app.trosic.core.deezer.Show
import app.trosic.core.deezer.SmartTrackList
import app.trosic.core.deezer.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase D — the rail vocabulary's classification (`docs/phase-d-plan.md`).
 *
 * What this file is: the promises `railPresentation` makes, held as a table the day they are
 * written, before any shape has drawing code. That ordering is the point — a classifier proven on
 * the JVM first means D2–D6 each add a composable to a branch that was already tested, instead of
 * inventing a rule and a drawing in the same release. D2's geometry (`compactRailColumnWidth`,
 * compact-grid row order is tested here with the same arithmetic-not-pixels rule.
 *
 * What this file is **not**: a claim about how a rail looks. Nothing here sees pixels. The two
 * promises that matter most are honesty ones:
 *
 *  - presentation comes from **what a row is** (`layout` + dominant item type + the facts the
 *    items carry), never from what the row is **called** — a rename server-side would otherwise
 *    silently collapse every rail;
 *  - an **unknown** type still draws: `OTHER`, a tie, or no dominant type all fall back to the
 *    card rail, so a card type Deezer adds later can never blank a rail.
 */
class HomeRailsTest {

    // ------------------------------------------------------------------ fixtures

    private fun titled(type: HomePageItemType, title: String, id: String = title): HomePageItem =
        when (type) {
            HomePageItemType.FLOW -> HomePageItem(type, flow = DeezerFlow(id = id, title = title))
            HomePageItemType.SMARTTRACKLIST -> HomePageItem(type, smartTrackList = SmartTrackList(id = id, title = title))
            HomePageItemType.PLAYLIST -> HomePageItem(type, playlist = Playlist(id = id, title = title))
            HomePageItemType.ARTIST -> HomePageItem(type, artist = Artist(id = id, name = title))
            HomePageItemType.CHANNEL -> HomePageItem(type, channel = DeezerChannel(id = id, title = title, target = "channels/$id"))
            HomePageItemType.ALBUM -> HomePageItem(type, album = Album(id = id, title = title))
            HomePageItemType.SHOW -> HomePageItem(type, show = Show(id = id, name = title))
            HomePageItemType.TRACK -> HomePageItem(type, track = Track(id = id, title = title))
            HomePageItemType.RADIO,
            HomePageItemType.USER,
            HomePageItemType.VIDEO_LINK,
            HomePageItemType.OTHER -> HomePageItem(type, rawTitle = title, target = "target/$id", rawType = "mystery")
        }

    /**
     * One top-level declaration's text, from its header to the next top-level declaration.
     *
     * Source checks must not read past the declaration they are checking: later releases append
     * composables to the same file, and a slice that runs to EOF starts asserting on them.
     */
    private fun decl(name: String): String {
        val source = File("src/main/java/app/trosic/ui/HomeRails.kt").readText()
        val start = source.indexOf(name)
        assertTrue("$name is not declared in HomeRails.kt", start >= 0)
        val tail = source.substring(start)
        val next = Regex("""\n(?:/\*\*|@Composable|internal fun|private fun|internal val)""").find(tail, 1)
        return if (next == null) tail else tail.substring(0, next.range.first)
    }

    private fun untitled(type: HomePageItemType) = HomePageItem(type, rawType = "mystery")

    private fun row(title: String?, vararg items: HomePageItem, layout: HomePageSectionLayout = HomePageSectionLayout.ROW) =
        HomePageSection(title = title, layout = layout, items = items.toList())

    private fun threeOf(type: HomePageItemType, layout: HomePageSectionLayout = HomePageSectionLayout.ROW) =
        row("Row", titled(type, "A"), titled(type, "B"), titled(type, "C"), layout = layout)

    // ---------------------------------------------------------------- the table

    @Test
    fun `every item type has a presentation, and the unshaped ones keep the card rail`() {
        // The table from docs/phase-d-plan.md §3, one row per HomePageItemType. It is deliberately
        // exhaustive over the enum: a new item type fails this test until somebody decides what
        // shape it draws, instead of silently joining an existing branch.
        val expected = mapOf(
            HomePageItemType.FLOW to RailPresentation.CARD,
            HomePageItemType.SMARTTRACKLIST to RailPresentation.CARD,
            HomePageItemType.PLAYLIST to RailPresentation.CARD,
            HomePageItemType.ARTIST to RailPresentation.ARTIST_CIRCLES,
            HomePageItemType.CHANNEL to RailPresentation.CARD,
            HomePageItemType.ALBUM to RailPresentation.RELEASE_CARDS,
            HomePageItemType.SHOW to RailPresentation.PODCAST_TILES,
            HomePageItemType.RADIO to RailPresentation.CARD,
            HomePageItemType.TRACK to RailPresentation.NUMBERED_ROWS,
            HomePageItemType.USER to RailPresentation.CARD,
            HomePageItemType.VIDEO_LINK to RailPresentation.CARD,
            HomePageItemType.OTHER to RailPresentation.CARD,
        )
        assertEquals("the table must cover every HomePageItemType", HomePageItemType.entries.toSet(), expected.keys)
        for ((type, presentation) in expected) {
            assertEquals("$type row", presentation, railPresentation(threeOf(type)))
        }
    }

    @Test
    fun `the dominant type decides a row, not a single stray item`() {
        // 2 albums + 1 artist is an album row: one artist among albums does not hijack the shape.
        val albums = row("Row", titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ALBUM, "B"), titled(HomePageItemType.ARTIST, "C"))
        assertEquals(RailPresentation.RELEASE_CARDS, railPresentation(albums))
        val artists = row("Row", titled(HomePageItemType.ARTIST, "A"), titled(HomePageItemType.ARTIST, "B"), titled(HomePageItemType.ALBUM, "C"))
        assertEquals(RailPresentation.ARTIST_CIRCLES, railPresentation(artists))
        // Half is enough (top * 2 >= titled): 3 of 4 tracks dominates.
        val half = row("Row", titled(HomePageItemType.TRACK, "1"), titled(HomePageItemType.TRACK, "2"), titled(HomePageItemType.TRACK, "3"), titled(HomePageItemType.PLAYLIST, "P"))
        assertEquals("3 of 4 tracks is dominant", RailPresentation.NUMBERED_ROWS, railPresentation(half))
        val minority = row("Row", titled(HomePageItemType.TRACK, "1"), titled(HomePageItemType.TRACK, "2"), titled(HomePageItemType.PLAYLIST, "A"), titled(HomePageItemType.PLAYLIST, "B"), titled(HomePageItemType.ALBUM, "X"))
        assertNull("2 of 5 is not dominant", dominantItemType(railTitledItems(minority)))
        assertEquals(RailPresentation.CARD, railPresentation(minority))
    }

    @Test
    fun `a tie or an unknown type keeps the card rail - never a blank rail`() {
        // One album and one artist: no dominant type. One of everything: ditto.
        assertEquals(RailPresentation.CARD, railPresentation(row("Row", titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ARTIST, "B"))))
        assertEquals(
            RailPresentation.CARD,
            railPresentation(row("Row", titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ARTIST, "B"), titled(HomePageItemType.PLAYLIST, "C"))),
        )
        // OTHER is where HomePageItem.fromPrivateJson puts a card type Deezer adds later. It must
        // still produce a rail, not null and not an exception.
        val unknown = row("Row", titled(HomePageItemType.OTHER, "A"), titled(HomePageItemType.OTHER, "B"))
        assertEquals(RailPresentation.CARD, railPresentation(unknown))
        assertNotNull(railPresentation(unknown))
        // A row with an unknown layout maps to ROW at parse time; the classifier only sees ROW.
        assertEquals(RailPresentation.CARD, railPresentation(threeOf(HomePageItemType.OTHER)))
    }

    // ------------------------------------------------------------ the grid rule

    @Test
    fun `a grid row is drawn as a grid whatever its items are`() {
        // The server said "grid". Every type the page contract allows in a grid keeps the grid
        // shape (docs/phase-d-plan.md §2: layout wins over type for grids).
        for (type in HomePageItemType.entries) {
            assertEquals(
                "$type in a GRID row",
                RailPresentation.COMPACT_GRID,
                railPresentation(threeOf(type, HomePageSectionLayout.GRID)),
            )
            assertEquals(
                "$type in a HORIZONTAL_GRID row",
                RailPresentation.COMPACT_GRID,
                railPresentation(threeOf(type, HomePageSectionLayout.HORIZONTAL_GRID)),
            )
        }
    }

    @Test
    fun `a one-item grid is not a grid and falls through to its type`() {
        // COMPACT_GRID_MIN_ITEMS = 2. One tile is not a grid - so the row is shaped by what the one
        // item is, and an ARTIST row of one still draws a circle rather than a one-column grid.
        val oneArtist = row("Row", titled(HomePageItemType.ARTIST, "A"), layout = HomePageSectionLayout.GRID)
        assertEquals(RailPresentation.ARTIST_CIRCLES, railPresentation(oneArtist))
        val oneAlbum = row("Row", titled(HomePageItemType.ALBUM, "A"), layout = HomePageSectionLayout.GRID)
        assertEquals(RailPresentation.RELEASE_CARDS, railPresentation(oneAlbum))
        val oneFlow = row("Row", titled(HomePageItemType.FLOW, "A"), layout = HomePageSectionLayout.GRID)
        assertEquals(RailPresentation.CARD, railPresentation(oneFlow))
        assertEquals(2, COMPACT_GRID_MIN_ITEMS)
    }

    @Test
    fun `two titled items are enough for a grid, and an untitled one does not count`() {
        val two = row("Row", titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ALBUM, "B"), layout = HomePageSectionLayout.GRID)
        assertEquals(RailPresentation.COMPACT_GRID, railPresentation(two))
        val oneTitledOneBlank = row("Row", titled(HomePageItemType.ALBUM, "A"), untitled(HomePageItemType.ALBUM), layout = HomePageSectionLayout.GRID)
        assertEquals("the blank item cannot count toward a grid", RailPresentation.RELEASE_CARDS, railPresentation(oneTitledOneBlank))
    }

    @Test
    fun `large card and highlight layouts are shaped by type like any other row`() {
        // The page contract allows album/playlist/show/video-link in LARGE_CARD and radio in
        // HIGHLIGHT. Neither layout is a grid, so the dominant type decides.
        val largeCardAlbum = row("Row", titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ALBUM, "B"), layout = HomePageSectionLayout.LARGE_CARD)
        assertEquals(RailPresentation.RELEASE_CARDS, railPresentation(largeCardAlbum))
        val highlightRadio = row("Row", titled(HomePageItemType.RADIO, "A"), titled(HomePageItemType.RADIO, "B"), layout = HomePageSectionLayout.HIGHLIGHT)
        assertEquals(RailPresentation.CARD, railPresentation(highlightRadio))
    }

    // ---------------------------------------------------- nothing titled, nothing drawn

    @Test
    fun `a row with no titled item has no presentation and draws nothing`() {
        assertNull("an empty section draws no rail", railPresentation(row("Empty")))
        assertNull("blank titles draw no rail", railPresentation(row("Blank", untitled(HomePageItemType.ALBUM), untitled(HomePageItemType.ARTIST))))
        assertNull(railPresentation(HomePageSection(title = "Empty", layout = HomePageSectionLayout.GRID, items = emptyList())))
        // A blank title cannot even hitch a ride on a grid layout.
        assertNull(railPresentation(row("Blank grid", untitled(HomePageItemType.ALBUM), untitled(HomePageItemType.ALBUM), layout = HomePageSectionLayout.GRID)))
    }

    @Test
    fun `railRowsFor drops the empty rows and keeps the feed order`() {
        val sections = listOf(
            row("One", titled(HomePageItemType.PLAYLIST, "A")),
            row("Empty"),
            row("Two", titled(HomePageItemType.ARTIST, "B"), titled(HomePageItemType.ARTIST, "C")),
            row("Blank", untitled(HomePageItemType.ALBUM)),
        )
        val rows = railRowsFor(sections)
        assertEquals(listOf("One", "Two"), rows.map { it.section.title })
        assertEquals(listOf(RailPresentation.CARD, RailPresentation.ARTIST_CIRCLES), rows.map { it.presentation })
    }

    // ------------------------------------------------------------- never the title

    @Test
    fun `the section title is never an input - renaming a row moves nothing`() {
        // The reference's rail names, applied to rows whose *contents* would not earn those shapes:
        // "Charts" over playlists stays the card rail; the same albums keep RELEASE_CARDS whether
        // the row is called "New releases" or "Row 17".
        val titles = listOf("Charts", "New releases", "Podcasts", "Your favourite artists", "Made for you", "Fresh picks of the week", "Row 17", null, "")
        for (title in titles) {
            assertEquals(
                "albums under the title $title",
                RailPresentation.RELEASE_CARDS,
                railPresentation(row(title, titled(HomePageItemType.ALBUM, "A"), titled(HomePageItemType.ALBUM, "B"))),
            )
            assertEquals(
                "playlists under the title $title",
                RailPresentation.CARD,
                railPresentation(row(title, titled(HomePageItemType.PLAYLIST, "A"), titled(HomePageItemType.PLAYLIST, "B"))),
            )
            assertEquals(
                "shows under the title $title",
                RailPresentation.PODCAST_TILES,
                railPresentation(row(title, titled(HomePageItemType.SHOW, "A"), titled(HomePageItemType.SHOW, "B"))),
            )
        }
    }

    @Test
    fun `the classifier reads no title string at all`() {
        // Source check: the pure half of HomeRails.kt (before the composables) must not touch
        // `section.title` or `item.title` except to ask whether a title is blank - that is the
        // "never the title" rule as a thing a build can fail.
        val source = File("src/main/java/app/trosic/ui/HomeRails.kt").readText()
        val code = source.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        val classifier = code.substringBefore("internal fun railOpens(")
        assertTrue("railTitledItems must still filter on whether a title is blank", classifier.contains(".isNotBlank()"))
        assertFalse("the classifier must not read .title as a value", Regex("""\.title\b(?!\s*\?\.isNotBlank)""").containsMatchIn(classifier))
    }

    // -------------------------------------------------------------------- clicks

    @Test
    fun `railOpens is isOpenable for every item type, populated and not`() {
        // One rule for every shape: an item that cannot be opened runs a search for its title
        // instead of being a dead tap. D1 moves the rule into HomeRails.kt; the table holds it to
        // HomePageItem.isOpenable itself rather than to a copy of the rule.
        for (type in HomePageItemType.entries) {
            assertTrue("$type with an id opens", railOpens(titled(type, "A")))
            assertFalse("$type with nothing to open falls back to search", railOpens(untitled(type)))
        }
        // The two conditions isOpenable uses that are not an id on the type's own object.
        assertTrue(
            "a smart tracklist with tracks but no id still opens",
            railOpens(HomePageItem(HomePageItemType.SMARTTRACKLIST, smartTrackList = SmartTrackList(id = "", title = "T", tracks = listOf(Track(id = "1", title = "x"))))),
        )
        assertTrue(
            "a channel with only a target still opens",
            railOpens(HomePageItem(HomePageItemType.CHANNEL, channel = DeezerChannel(title = "C", target = "channels/metal"))),
        )
    }

    // ---------------------------------------------------------------- source checks

    @Test
    fun `the home rail site dispatches on the classifier, not on a title`() {
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val site = source.substringAfter("itemsIndexed(railRowsFor(railSections)").substringBefore("RailHeader(\"Explore by category\"")
        assertTrue("the rail site must draw from railRowsFor", source.contains("railRowsFor(railSections)"))
        assertTrue("the rail site must branch on railPresentation's output", site.contains("when (row.presentation)"))
        val cardCalls = Regex("""->\s*RailCardRow\(railItems, homeCardWidth, onOpenItem, onSearch\)""").findAll(site).count()
        assertTrue("every shape has its own composable now; only CARD draws the card rail (got $cardCalls)", cardCalls == 1)
        assertTrue(
            "the compact grid must draw through the live-width column formula",
            site.contains("RailCompactGrid(railItems, compactRailColumnWidth(homeWindowWidth), onOpenItem, onSearch)"),
        )
        assertTrue(
            "the artist circles branch must draw RailArtistCircles",
            site.contains("RailPresentation.ARTIST_CIRCLES -> RailArtistCircles(railItems, onOpenItem, onSearch)"),
        )
        assertTrue(
            "the release cards branch must draw RailReleaseCards",
            site.contains("RailPresentation.RELEASE_CARDS -> RailReleaseCards(railItems, onOpenItem, onSearch)"),
        )
        assertTrue(
            "the numbered rows branch must draw RailNumberedRows",
            site.contains("RailPresentation.NUMBERED_ROWS -> RailNumberedRows(railItems, onOpenItem, onSearch, onTrackActions)"),
        )
        assertTrue(
            "the podcast tiles branch must draw RailPodcastTiles",
            site.contains("RailPresentation.PODCAST_TILES -> RailPodcastTiles(railItems, onOpenItem, onSearch)"),
        )
        assertFalse("a title comparison must not choose a shape", site.contains("title =="))
        assertFalse("no section title comparison may drive the rail shape", site.contains("section.title == "))
        // The `when` names every enum value: a shape added to the enum without a branch here is a
        // compile error rather than a silent fall-through.
        for (value in RailPresentation.entries) {
            assertTrue("the rail site must handle ${value.name}", site.contains(value.name))
        }
    }

    @Test
    fun `the card rail kept its geometry and its click rule`() {
        // D1 is meant to be a no-visual-change refactor of the inline rail. These are the numbers
        // and the rule the inline rail had; if the helper drifts from them the release is not a
        // refactor any more. Since D2 the TrosicCard body lives in RailCardTile, shared by the
        // card rail and the compact grid, so both are checked.
        val source = File("src/main/java/app/trosic/ui/HomeRails.kt").readText()
        val row = source.substringAfter("internal fun RailCardRow(").substringBefore("internal fun RailCompactGrid(")
        val tile = source.substringAfter("private fun RailCardTile(").substringBefore("internal fun RailCardRow(")
        assertTrue(row.contains("PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base)"))
        assertTrue(row.contains("Arrangement.spacedBy(Spacing.md)"))
        assertTrue("the card rail draws the shared card tile", row.contains("RailCardTile(item, width, onOpen, onSearch)"))
        assertTrue(tile.contains("TrosicCard("))
        assertTrue(tile.contains("seed = designSeed(item.imageUrl)"))
        assertTrue(tile.contains("large = true"))
        assertTrue(tile.contains("coverUrl = item.imageUrl"))
        assertTrue("the click rule is shared, not re-copied", tile.contains("if (railOpens(item)) onOpen(item) else onSearch(title)"))
        assertFalse("the helper must not branch on a section title", row.contains("section.title"))
        assertFalse("the helper must not branch on a section title", tile.contains("section.title"))
    }

    // ------------------------------------------------------------ D3: artist circles

    @Test
    fun `the artist circle is the phase plan's 112 dp and falls back to a monogram`() {
        assertEquals(112f, ArtistCircleSize.value, 0.01f)
        // The monogram is the ArtistItem rule: first letter of the first two words, uppercased.
        assertEquals("NK", artistInitials("Noah Kahan"))
        assertEquals("AG", artistInitials("Ariana Grande"))
        assertEquals("LP", artistInitials("Linkin Park"))
        assertEquals("D", artistInitials("Drake"))
        assertEquals("TS", artistInitials("  taylor   swift "))
        assertEquals("", artistInitials(""))
        assertEquals("", artistInitials("   "))
        // Three words: still the first two letters, not the last.
        assertEquals("AB", artistInitials("A B C"))
    }

    @Test
    fun `the artist circle rail is a circular portrait with a monogram fallback`() {
        val rail = decl("internal fun RailArtistCircles(")
        val circle = decl("private fun RailArtistCircle(")
        assertTrue(rail.contains("PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base)"))
        assertTrue(rail.contains("Arrangement.spacedBy(Spacing.md)"))
        assertTrue(rail.contains("RailArtistCircle(item, onOpen, onSearch)"))
        assertTrue("the portrait is bounded to the 112 dp circle and clipped round", circle.contains("Modifier.size(ArtistCircleSize).clip(CircleShape)"))
        assertTrue("the monogram is the cover's fallback, behind the photo", circle.contains("DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {"))
        assertTrue(circle.contains("artistInitials(title)"))
        assertTrue("the artist name is printed under the portrait", circle.contains("TrosicType.artistName"))
        assertTrue("the subtitle is shown only when the item carries one", circle.contains("val fans = item.subtitle?.takeIf { it.isNotBlank() }"))
        assertTrue("and is omitted, never invented, when absent", circle.contains("if (fans != null)"))
        assertTrue(circle.contains("TrosicType.artistFans"))
        assertTrue("the shared click rule applies to the circle too", circle.contains("railOpens(item)"))
    }

    // ------------------------------------------------------------ D4: release cards

    @Test
    fun `the release card is the phase plan's 280x120`() {
        assertEquals(280f, ReleaseCardWidth.value, 0.01f)
        assertEquals(120f, ReleaseCardHeight.value, 0.01f)
        assertEquals("the square artwork fills the card's height", 120f, ReleaseCardArtSize.value, 0.01f)
    }

    @Test
    fun `the release year is printed only when the album carries a usable date`() {
        fun album(releaseDate: String?) = HomePageItem(
            HomePageItemType.ALBUM,
            album = Album(id = "1", title = "T", releaseDate = releaseDate),
        )
        assertEquals(2026, railReleaseYear(album("2026-11-05")))
        assertEquals(1994, railReleaseYear(album("1994-05-17")))
        assertNull("no date means no year printed", railReleaseYear(album(null)))
        assertNull("an empty date prints nothing", railReleaseYear(album("")))
        assertNull("a non-date prints nothing", railReleaseYear(album("not a date")))
        assertNull("Deezer's 0000-00-00 unknown is rejected by yearOf", railReleaseYear(album("0000-00-00")))
        assertNull("a non-album item has no release date at all", railReleaseYear(titled(HomePageItemType.ARTIST, "A")))
    }

    @Test
    fun `the release card is a bounded wide card with a square art and no invented badge`() {
        val card = decl("private fun RailReleaseCard(")
        assertTrue("the card is the 280x120 shape", card.contains(".width(ReleaseCardWidth)") && card.contains(".height(ReleaseCardHeight)"))
        assertTrue("the artwork is the square leading-edge tile", card.contains("Modifier.size(ReleaseCardArtSize)"))
        assertTrue("the click is the shared rule", card.contains("railOpens(item)"))
        assertTrue("the year is the guarded wrapper, never a raw date", card.contains("val year = railReleaseYear(item)"))
        assertTrue("the year draws only when present", card.contains("if (year != null)"))
        assertTrue("the artist line is the item's own subtitle", card.contains("item.subtitle?.takeIf { it.isNotBlank() }"))
        assertFalse("no explicit badge on an item with no explicit flag", card.contains("ExplicitBadge"))
        assertFalse("no gradient on the card", card.contains("Gradient") || card.contains("Brush."))
    }

    // ------------------------------------------------------------ D5: numbered rows

    @Test
    fun `numbered rows count from one in feed order and never claim a chart rank`() {
        assertEquals(1, chartRowNumber(0))
        assertEquals(2, chartRowNumber(1))
        assertEquals(3, chartRowNumber(2))
        // Untitled items do not consume a number: numbering runs over the titled list only.
        val section = HomePageSection(
            title = "T",
            layout = HomePageSectionLayout.ROW,
            items = listOf(
                titled(HomePageItemType.TRACK, "One"),
                // No title at all: a track with no SNG_TITLE decodes with a null title.
                HomePageItem(HomePageItemType.TRACK, track = Track(id = "no-title")),
                titled(HomePageItemType.TRACK, "Two"),
                // A blank title is not a title (firstNonBlank drops it), so it must not number.
                HomePageItem(HomePageItemType.TRACK, track = Track(id = "blank", title = "  ")),
                titled(HomePageItemType.TRACK, "Three"),
            ),
        )
        val numbered = numberedRailItems(section)
        assertEquals(listOf("One", "Two", "Three"), numbered.map { it.title })
        assertEquals(listOf(1, 2, 3), numbered.indices.map { chartRowNumber(it) })
    }

    @Test
    fun `the numbered rail is a column of shared numbered rows, with no invented artist target or cap`() {
        val rail = decl("internal fun RailNumberedRows(")
        assertTrue("a vertical run inside the LazyColumn item, not a nested LazyRow", rail.contains("Column(Modifier.fillMaxWidth())"))
        assertTrue(rail.contains("TrosicTrackRow("))
        assertTrue(rail.contains("numbered = chartRowNumber(index)"))
        assertTrue(rail.contains("explicit = track?.explicit == true"))
        assertTrue(rail.contains("coverUrl = item.imageUrl"))
        assertTrue("the click is the shared rule", rail.contains("if (railOpens(item)) onOpen(item) else onSearch(title)"))
        assertTrue("song rows carry the shared more-actions target", rail.contains("onMore = track?.let"))
        assertTrue("the rail is threaded the track-actions opener", rail.contains("onTrackActions: (Track) -> Unit"))
        assertFalse("no artist target: the feed does not guarantee an artist id", rail.contains("onArtist"))
        assertFalse("no cap on the row count (O2)", rail.contains(".take("))
        assertFalse("no chart label is hardcoded", rail.contains("Charts"))
    }

    // ------------------------------------------------------------ D6: podcast tiles

    @Test
    fun `the podcast tile is the phase plan's 140 dp and prints no invented figure`() {
        assertEquals(140f, PodcastTileSize.value, 0.01f)
        val tile = decl("private fun RailPodcastTile(")
        val rail = decl("internal fun RailPodcastTiles(")
        assertTrue("the tile is bounded to 140 dp and clipped to the card radius", tile.contains("Modifier.size(PodcastTileSize).clip(RoundedCornerShape(Radius.card))"))
        assertTrue(tile.contains("DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {"))
        assertTrue("the show name is the only caption", tile.contains("TrosicType.cardTitle"))
        assertTrue(tile.contains("maxLines = 2"))
        assertTrue("the click is the shared rule", tile.contains("railOpens(item)"))
        assertFalse("a show has no count field; printing a figure would be invented", tile.contains("fans"))
        assertFalse("SHOW_DESCRIPTION is prose; it must not be printed under the tile", tile.contains("subtitle"))
        assertTrue(rail.contains("PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base)"))
        assertTrue(rail.contains("Arrangement.spacedBy(Spacing.md)"))
    }

    // ------------------------------------------------------------ D2: compact grid

    @Test
    fun `compact grid columns are derived from the live width, not a fixed 390 number`() {
        // (min(w, 440) - 2*20 gutter - 2*12 gaps) / 3 columns.
        // 390 -> (390-40-24)/3 = 108.67; 360 -> 98.67; 320 -> 85.33; 440 -> 125.33; 900 -> capped at 440
        assertEquals(108.67f, compactRailColumnWidth(390.dp).value, 0.02f)
        assertEquals(98.67f, compactRailColumnWidth(360.dp).value, 0.02f)
        assertEquals(85.33f, compactRailColumnWidth(320.dp).value, 0.02f)
        assertEquals(125.33f, compactRailColumnWidth(440.dp).value, 0.02f)
        assertEquals("a tablet window is capped at the 440 dp content column", 125.33f, compactRailColumnWidth(900.dp).value, 0.02f)
        assertEquals("a nonsense width clamps at zero rather than going negative", 0f, compactRailColumnWidth(0.dp).value, 0.001f)
        assertEquals(3, COMPACT_GRID_COLUMNS_VISIBLE)
        assertEquals(2, COMPACT_GRID_ROWS)
    }

    @Test
    fun `compact grid pairs become independent display rows without losing cards`() {
        val items = (1..7).map { titled(HomePageItemType.ALBUM, "A$it") }
        val rows = railGridRows(items)
        assertEquals(2, rows.size)
        assertEquals(listOf("A1", "A3", "A5", "A7"), rows[0].map { it.title })
        assertEquals(listOf("A2", "A4", "A6"), rows[1].map { it.title })
        assertEquals(items.map { it.title }.toSet(), rows.flatten().map { it.title }.toSet())
        assertTrue(railGridRows(emptyList()).isEmpty())
        assertEquals(listOf("Only"), railGridRows(listOf(titled(HomePageItemType.ALBUM, "Only"))).single().map { it.title })
    }

    @Test
    fun `each compact-grid row owns its own keyed horizontal LazyRow`() {
        val grid = decl("internal fun RailCompactGrid(")
        assertTrue(grid.contains("rows.forEachIndexed { rowIndex, rowItems ->"))
        assertTrue(grid.contains("key(rowIndex)"))
        assertEquals("one LazyRow call site is composed once for each keyed visual row", 1, Regex("LazyRow\\(").findAll(grid).count())
        assertTrue(grid.contains("itemsIndexed(\n                        rowItems"))
        assertTrue(grid.contains("Box(Modifier.width(columnWidth))"))
        assertTrue(grid.contains("Arrangement.spacedBy(Spacing.xs)"))
        assertTrue(grid.contains("RailCardTile(item, columnWidth, onOpen, onSearch)"))
        assertTrue(grid.contains("PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base)"))
        assertTrue(grid.contains("Arrangement.spacedBy(Spacing.md)"))
    }
}
