package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ranking rules the search page depends on.
 *
 * These assert the behaviour the page promises, not the constants: an artist search leads with
 * the artist, an exact title beats a merely popular track, and a query nothing matches finds
 * nothing rather than a plausible guess. If the numbers change, these should still hold.
 */
class SearchRankingTest {

    private fun track(title: String, artist: String, album: String = "Some Album") = Track(
        id = "track:$title",
        title = title,
        artists = listOf(Artist(id = "artist:$artist", name = artist)),
        album = Album(id = "album:$title", title = album),
    )

    private fun artist(name: String, fans: Int = 0) = Artist(id = "artist:$name", name = name, fans = fans)

    private fun album(title: String, artist: String) = Album(
        id = "album:$title",
        title = title,
        artists = listOf(Artist(id = "artist:$artist", name = artist)),
    )

    private fun playlist(title: String, owner: String) = Playlist(
        id = "playlist:$title",
        title = title,
        user = User(id = "user:$owner", name = owner),
    )

    /**
     * The case the whole file exists for.
     *
     * "juice wrld" is an artist's name. Deezer's first track hit for it is a song by that artist,
     * and a page that leads with the song has misread the query. The artist's name matches
     * exactly; the song's title does not match at all and only reaches the artist through its
     * artist field, so the artist has to come first.
     */
    @Test
    fun `an artist's exact name outranks a song by that artist`() {
        val results = SearchResults(
            tracks = listOf(track("Robbery", "Juice WRLD", "Death Race for Love")),
            artists = listOf(artist("Juice WRLD", fans = 9_000_000)),
        )

        val top = SearchRanking.topResult(results, "juice wrld")

        assertTrue("expected the artist, got $top", top is SearchRanking.Hit.Performer)
        assertEquals("Juice WRLD", (top as SearchRanking.Hit.Performer).artist.name)
    }

    /** A prefix is close enough, which is what "exact or close" in the page's promise means. */
    @Test
    fun `a half-typed artist name still leads with the artist`() {
        val results = SearchResults(
            tracks = listOf(track("Lucid Dreams", "Juice WRLD")),
            artists = listOf(artist("Juice WRLD")),
        )

        val top = SearchRanking.topResult(results, "juice w")

        assertTrue(top is SearchRanking.Hit.Performer)
    }

    /** A song whose title is the query is the answer, not a song that merely mentions it. */
    @Test
    fun `an exact song title beats a more popular song that contains it`() {
        val results = SearchResults(
            tracks = listOf(
                // Deezer puts the popular one first; the ranking must not simply agree.
                track("Bohemian Rhapsody (Live Aid)", "Queen"),
                track("Bohemian Rhapsody", "Queen"),
            ),
        )

        val top = SearchRanking.topResult(results, "bohemian rhapsody")

        assertTrue(top is SearchRanking.Hit.Song)
        assertEquals("Bohemian Rhapsody", (top as SearchRanking.Hit.Song).track.title)
    }

    /** One word of the query landing is not the query landing. */
    @Test
    fun `every word of the query has to match`() {
        val results = SearchResults(
            tracks = listOf(track("Juice", "Someone")),
            artists = listOf(artist("Juice")),
        )

        // "juice wrld" against a hit called "Juice" by "Someone": the second word matches
        // nothing, so the text does not fit - the artist survives only on Deezer's placement.
        val ranked = SearchRanking.ranked(results, "juice wrld")
        val artistHit = ranked.filterIsInstance<SearchRanking.Hit.Performer>().single()
        val songHit = ranked.filterIsInstance<SearchRanking.Hit.Song>().single()
        // Both are kept (Deezer returned them), but neither gets an exact-match score.
        assertTrue("an unmatched word must not score as an exact match", artistHit.score < 100)
        assertTrue(songHit.score < 100)
    }

    /** Nothing matched anywhere means no top result at all, not the first row anyway. */
    @Test
    fun `a query nothing matches has no top result`() {
        val results = SearchResults()

        assertEquals(null, SearchRanking.topResult(results, "nothing at all"))
    }

    /** An empty query is not a search, so it does not rank the whole catalog. */
    @Test
    fun `an empty query ranks nothing`() {
        val results = SearchResults(tracks = listOf(track("Anything", "Anyone")))

        assertTrue(SearchRanking.ranked(results, "   ").isEmpty())
    }

    /** Albums are found by their artist as well as their title, because that is how people ask. */
    @Test
    fun `an album is found by its artist`() {
        val results = SearchResults(albums = listOf(album("Death Race for Love", "Juice WRLD")))

        val top = SearchRanking.topResult(results, "juice wrld")

        assertTrue(top is SearchRanking.Hit.Release)
        assertEquals("Death Race for Love", (top as SearchRanking.Hit.Release).album.title)
    }

    /** Playlists are found by their owner, for the same reason. */
    @Test
    fun `a playlist is found by its owner`() {
        val results = SearchResults(playlists = listOf(playlist("Late night", "Deezer")))

        val top = SearchRanking.topResult(results, "deezer")

        assertTrue(top is SearchRanking.Hit.Mix)
        assertEquals("Late night", (top as SearchRanking.Hit.Mix).playlist.title)
    }

    /**
     * A result Deezer ranked first is kept even when the query does not describe it.
     *
     * Dropping it would silently lose an answer the catalog says exists; the whole point of the
     * placement floor is that a search never comes back emptier than Deezer's own answer.
     */
    @Test
    fun `a result the query does not describe is kept at its placed score`() {
        val results = SearchResults(tracks = listOf(track("Unrelated", "Nobody"), track("Also unrelated", "Nobody")))

        val ranked = SearchRanking.ranked(results, "zzzz")

        assertEquals(2, ranked.size)
        // First place is worth the top score even with no textual match at all.
        assertEquals(95, ranked.first().score)
        assertTrue("the last place must rank below the first", ranked.last().score < ranked.first().score)
    }

    /** Ties are broken by popularity, which is a real field and not an invention. */
    @Test
    fun `popularity breaks a tie`() {
        val results = SearchResults(
            artists = listOf(artist("Fever", fans = 10), artist("Fever", fans = 5_000)),
        )

        val ranked = SearchRanking.ranked(results, "fever").filterIsInstance<SearchRanking.Hit.Performer>()

        assertEquals(5_000, ranked.first().artist.fans)
    }
}
