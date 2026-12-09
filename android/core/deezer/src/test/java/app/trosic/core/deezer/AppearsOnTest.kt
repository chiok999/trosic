package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearsOnTest {

    private fun album(title: String, artists: List<String>, id: String = "1") =
        Album(id = id, title = title, artists = artists.map { Artist(name = it) })

    @Test
    fun theFeaturedRoleIsTheOneSonoraNames() {
        // client.rs:104. Role 0 is the artist's own releases, which the page already shows.
        assertEquals(5, AppearsOn.FEATURED_ROLE)
        assertEquals(100, AppearsOn.APPEARANCES)
    }

    @Test
    fun aCleanAndAnExplicitEditionOfOneReleaseAreKeptOnce() {
        // Same title, same artists - that is exactly what the two editions share.
        val albums = listOf(
            album("Random Access Memories", listOf("Daft Punk"), id = "1"),
            album("Random Access Memories", listOf("Daft Punk"), id = "2"),
        )
        assertEquals(listOf("1"), AppearsOn.dedupe(albums).map { it.id })
    }

    @Test
    fun theDedupeIgnoresCase() {
        val albums = listOf(
            album("Discovery", listOf("Daft Punk"), id = "1"),
            album("DISCOVERY", listOf("daft punk"), id = "2"),
        )
        assertEquals(1, AppearsOn.dedupe(albums).size)
    }

    @Test
    fun twoReleasesOfOneTitleByDifferentArtistsAreBothKept() {
        // "Greatest Hits" exists dozens of times over. Title alone would collapse them.
        val albums = listOf(
            album("Greatest Hits", listOf("Queen"), id = "1"),
            album("Greatest Hits", listOf("ABBA"), id = "2"),
        )
        assertEquals(2, AppearsOn.dedupe(albums).size)
    }

    @Test
    fun severalArtistsOnOneReleaseAreOneKey() {
        val albums = listOf(
            album("Get Lucky", listOf("Daft Punk", "Pharrell Williams"), id = "1"),
            album("Get Lucky", listOf("Daft Punk", "Pharrell Williams"), id = "2"),
        )
        assertEquals(1, AppearsOn.dedupe(albums).size)
    }

    @Test
    fun anUntitledReleaseDoesNotCollapseWithEveryOtherUntitledOne() {
        val albums = listOf(
            album("", listOf("A"), id = "1"),
            album("", listOf("B"), id = "2"),
        )
        assertEquals(2, AppearsOn.dedupe(albums).size)
    }

    @Test
    fun theOrderOfDeezersAnswerIsKept() {
        val albums = listOf(
            album("C", listOf("X"), id = "3"),
            album("A", listOf("X"), id = "1"),
            album("B", listOf("X"), id = "2"),
        )
        assertEquals(listOf("3", "1", "2"), AppearsOn.dedupe(albums).map { it.id })
    }

    @Test
    fun anEmptyAnswerIsAnEmptyListRatherThanAnError() {
        assertEquals(emptyList<Album>(), AppearsOn.dedupe(emptyList()))
    }
}
