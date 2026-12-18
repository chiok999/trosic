package app.trosic.ui

import app.trosic.core.deezer.Album
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import app.trosic.core.deezer.Playlist
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression coverage for the live Home mood grid and saved-artist rail filtering. */
class HomeGridsTest {
    private fun artist(name: String, id: String = name) = HomePageItem(
        type = HomePageItemType.ARTIST,
        artist = Artist(id = id, name = name),
    )

    private fun playlist(title: String, id: String = title) = HomePageItem(
        type = HomePageItemType.PLAYLIST,
        playlist = Playlist(id = id, title = title),
    )

    private fun album(title: String) = HomePageItem(
        type = HomePageItemType.ALBUM,
        album = Album(id = title, title = title),
    )

    private fun row(title: String?, vararg items: HomePageItem) =
        HomePageSection(title = title, layout = HomePageSectionLayout.GRID, items = items.toList())

    @Test
    fun `the saved artist profile list is adapted in full for the circular Home rail`() {
        val artists = (1..7).map { index -> Artist(id = "id-$index", name = "Artist $index") }
        val items = favoriteArtistHomeItems(artists)
        assertEquals(7, items.size)
        assertEquals(artists, items.map { it.artist })
        assertTrue(items.all { it.type == HomePageItemType.ARTIST })
    }

    @Test
    fun `an id-less saved artist remains visible for the rail fallback`() {
        val items = favoriteArtistHomeItems(listOf(Artist(name = "No ID")))
        assertEquals(1, items.size)
        assertEquals("No ID", items.single().title)
    }

    @Test
    fun `playlists form the mood grid using the feed title and at most two cards`() {
        val grid = homeMoodGrid(
            listOf(row("Made for your mood", playlist("Chill"), playlist("Workout"), playlist("Focus"))),
        )
        assertEquals("Made for your mood", grid?.title)
        assertEquals(listOf("Chill", "Workout"), grid?.cards?.map { it.title })
    }

    @Test
    fun `smart tracklists are moods but albums and artists are not`() {
        val smart = HomePageItem(
            type = HomePageItemType.SMARTTRACKLIST,
            smartTrackList = app.trosic.core.deezer.SmartTrackList(id = "s1", title = "For you"),
        )
        assertEquals(
            listOf("For you", "Chill"),
            homeMoodGrid(listOf(row("Mixes", smart, playlist("Chill"))))?.cards?.map { it.title },
        )
        assertNull(homeMoodGrid(listOf(row("Albums", album("A"), album("B")))))
        assertNull(homeMoodGrid(listOf(row("Artists", artist("A"), artist("B")))))
    }

    @Test
    fun `duplicate mood titles are kept once and mixed rows need a majority`() {
        val duplicate = row("Mixes", playlist("Chill", "first"), playlist("Chill", "second"), playlist("Workout"))
        assertEquals(listOf("Chill", "Workout"), homeMoodGrid(listOf(duplicate))?.cards?.map { it.title })

        val mixed = row("Mixed", playlist("Chill"), album("A"), album("B"))
        assertNull(homeMoodGrid(listOf(mixed)))
    }

    @Test
    fun `a mood grid needs two openable titled cards and a nonblank section title`() {
        assertNull(homeMoodGrid(emptyList()))
        assertNull(homeMoodGrid(listOf(row("Albums", album("A"), album("B")))))
        assertNull(homeMoodGrid(listOf(row(null, playlist("A"), playlist("B")))))
        assertNull(homeMoodGrid(listOf(row("   ", playlist("A"), playlist("B")))))
        assertNull(homeMoodGrid(listOf(row("One", playlist("A")))))
        val idless = HomePageItem(type = HomePageItemType.PLAYLIST, playlist = Playlist(title = "No ID"))
        assertNull(homeMoodGrid(listOf(row("No route", idless, playlist("B")))))
    }

    @Test
    fun `saved artist feed duplicate is suppressed while unrelated and mixed rows remain`() {
        val saved = listOf(
            Artist(id = "saved-a", name = "Saved A"),
            Artist(id = "saved-b", name = "Saved B"),
            Artist(id = "saved-c", name = "Saved C"),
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
    fun `the mood section is consumed and remaining feed sections keep their order`() {
        val moods = row("Moods", playlist("Chill"), playlist("Workout"))
        val other = row("New releases", album("X"), album("Y"))
        val sections = listOf(moods, other)
        val grid = homeMoodGrid(sections)
        val rails = homeRailSections(sections, listOf(grid))
        assertEquals(listOf("New releases"), rails.map { it.title })
    }

    @Test
    fun `the mood tiles keep their reference aspect ratio`() {
        assertEquals(1.84f, HOME_MOOD_ASPECT, 0.001f)
    }

    @Test
    fun `the mood scrim keeps white text legible over any artwork`() {
        assertTrue("60 % must clear 4.5:1", contrastOverScrim(MOOD_SCRIM_ALPHA) >= 4.5)
        assertTrue("the value must not be oversized either", MOOD_SCRIM_ALPHA <= 0.65f)
        assertTrue(contrastOverScrim(0.4f) < 4.5)
    }

    @Test
    fun `the grids paint no page gradient or hardcoded section heading`() {
        val source = File("src/main/java/app/trosic/ui/HomeGrids.kt").readText()
        assertEquals("only the mood tile's local scrim may use a gradient", 1, Regex("""Brush\.\w+Gradient""").findAll(source).count())
        val tile = source.substringAfter("private fun MoodTile(").substringBefore("internal const val MOOD_SCRIM_ALPHA")
        assertTrue(tile.contains("Brush.verticalGradient"))

        val code = source.readLines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")
        assertFalse(code.contains("Your favourite artists"))
        assertFalse(code.contains("Made for your mood"))
    }

    @Test
    fun `the content column is capped before it fills`() {
        val grid = File("src/main/java/app/trosic/ui/HomeGrids.kt").readText()
        assertTrue(grid.contains("widthIn(max = maxContentWidth).fillMaxWidth()"))
        assertFalse(grid.contains("fillMaxWidth()\n            .widthIn(max = maxWidth)"))

        val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        assertTrue(screens.contains("widthIn(max = HOME_CONTENT_MAX_WIDTH).fillMaxWidth()"))
        assertFalse(
            screens.contains("fillMaxWidth().widthIn(max = HOME_CONTENT_MAX_WIDTH)") ||
                screens.contains("fillMaxWidth()\n                    .widthIn(max = HOME_CONTENT_MAX_WIDTH)"),
        )
        assertEquals(440f, HOME_CONTENT_MAX_WIDTH.value, 0.01f)
    }

    @Test
    fun `the filter chip keeps a fixed visible height inside a legal target`() {
        assertEquals(44f, HomeSpacing.chipHeight.value + HomeSpacing.chipTargetPad.value * 2, 0.01f)
        assertEquals(34f, HomeSpacing.chipHeight.value, 0.01f)
    }

    private fun contrastOverScrim(alpha: Float): Double {
        val v = 1.0 - alpha.toDouble()
        fun linear(c: Double) = if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        val white = 0.2126 + 0.7152 + 0.0722
        val scrimmed = 0.2126 * linear(v) + 0.7152 * linear(v) + 0.0722 * linear(v)
        return (white + 0.05) / (scrimmed + 0.05)
    }
}
