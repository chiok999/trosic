package app.trosic.core.deezer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditsTest {

    private fun obj(json: String) = JsonParser.parseString(json.trimIndent()).asJsonObject

    private val daftPunk = Artist(id = "27", name = "Daft Punk")
    private val pharrell = Artist(id = "1296", name = "Pharrell Williams")

    // ------------------------------------------------------------------ the role table

    @Test
    fun theTableIsTheWholeDdexSet() {
        // 321 is Sonora's count at the commit this was generated from. A hand copy loses
        // entries silently; this number is what makes that visible.
        assertEquals(321, DdexRoles.ALL.size)
        assertEquals(321, DdexRoles.ALL.toSet().size)
    }

    @Test
    fun aCamelCaseCodeBecomesWords() {
        assertEquals("Mastering engineer", DdexRoles.words("masteringengineer"))
        assertEquals("Mastering second engineer", DdexRoles.words("MasteringSecondEngineer"))
        assertEquals("Composer", DdexRoles.words("composer"))
        assertEquals("Composer lyricist", DdexRoles.words("composerlyricist"))
    }

    @Test
    fun anAcronymRunningIntoAWordKeepsItselfTogether() {
        // The reference's own example: the last capital of A+R starts the next word.
        assertEquals("A+R administrator", DdexRoles.words("A+RAdministrator"))
    }

    @Test
    fun lookupIgnoresCase() {
        assertEquals(DdexRoles.words("Composer"), DdexRoles.words("composer"))
        assertEquals(DdexRoles.words("Composer"), DdexRoles.words("COMPOSER"))
    }

    @Test
    fun aKeyThatIsNotADdexRoleIsRefused() {
        assertNull(DdexRoles.words("notarole"))
        assertNull(DdexRoles.words(""))
    }

    // ------------------------------------------------------------------ creditsOf

    @Test
    fun deezersOwnKeysOverrideTheTable() {
        val credits = creditsOf(
            obj(
                """{"SNG_CONTRIBUTORS":{
                     "main_artist":["Daft Punk"],
                     "author":["Nile Rodgers"],
                     "featured_artist":["Pharrell Williams"]}}""",
            ),
            listOf(daftPunk),
        )
        assertEquals(listOf("Lyricist", "Featured artist"), credits.drop(1).map { it.role })
        assertEquals(listOf("Nile Rodgers", "Pharrell Williams"), credits.drop(1).map { it.name })
    }

    @Test
    fun aDdexKeyBecomesItsWords() {
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"main_artist":["A"],"masteringengineer":["Bob Ludwig"]}}"""),
            listOf(Artist(name = "A")),
        )
        assertEquals("Mastering engineer", credits.last().role)
        assertEquals("Bob Ludwig", credits.last().name)
    }

    @Test
    fun theTracksOwnArtistsLeadAndKeepTheirIds() {
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"main_artist":["Daft Punk"],"composer":["Thomas Bangalter"]}}"""),
            listOf(daftPunk),
        )
        assertEquals("Daft Punk", credits.first().name)
        assertEquals("Main artist", credits.first().role)
        assertEquals("27", credits.first().artistId)
    }

    @Test
    fun guestsAreFeaturedNotMain() {
        // Deezer lists only the lead under main_artist; everyone else is a guest.
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"main_artist":["Daft Punk"],"composer":["X"]}}"""),
            listOf(daftPunk, pharrell),
        )
        val roles = credits.associate { it.name to it.role }
        assertEquals("Main artist", roles["Daft Punk"])
        assertEquals("Featured artist", roles["Pharrell Williams"])
    }

    @Test
    fun withNoMainArtistListEveryArtistLeads() {
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"composer":["X"]}}"""),
            listOf(daftPunk, pharrell),
        )
        assertTrue(credits.take(2).all { it.role == "Main artist" })
    }

    @Test
    fun theArtistKeyThatRepeatsTheTrackIsDropped() {
        // Deezer's `artist` list restates the track's artists, once by name and once as the
        // joined line. Keeping both would print the artists three times under Performer. The
        // joined line only counts as a restatement when every name on it is one of the track's
        // artists, so the artists here are the two the line actually names.
        val credits = creditsOf(
            obj(
                """{"SNG_CONTRIBUTORS":{
                     "main_artist":["Daft Punk"],
                     "artist":["Daft Punk","Daft Punk, Pharrell Williams"],
                     "composer":["Thomas Bangalter"]}}""",
            ),
            listOf(daftPunk, pharrell),
        )
        val performers = credits.filter { it.role == "Performer" }
        assertTrue("no restated performer should survive: $performers", performers.isEmpty())
        assertTrue(credits.any { it.name == "Thomas Bangalter" })
    }

    @Test
    fun aPerformerWhoIsNotOneOfTheTracksArtistsSurvives() {
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"artist":["Nathan East"],"composer":["X"]}}"""),
            listOf(daftPunk),
        )
        assertTrue(credits.any { it.name == "Nathan East" && it.role == "Performer" })
    }

    @Test
    fun aTrackWithNoContributorsHasNoCredits() {
        assertTrue(creditsOf(obj("""{"SNG_ID":"1"}"""), listOf(daftPunk)).isEmpty())
        // Contributors that say nothing beyond the main artists also yield nothing: the row
        // above already credits them.
        assertTrue(
            creditsOf(obj("""{"SNG_CONTRIBUTORS":{"main_artist":["Daft Punk"]}}"""), listOf(daftPunk)).isEmpty(),
        )
    }

    @Test
    fun namesAndRolesAreDecodedOfEntities() {
        val credits = creditsOf(
            obj("""{"SNG_CONTRIBUTORS":{"main_artist":["X"],"composer":["Simon &amp; Garfunkel"]}}"""),
            listOf(Artist(name = "X")),
        )
        assertEquals("Simon & Garfunkel", credits.last().name)
    }

    // ------------------------------------------------------------------ namesTrackArtists

    @Test
    fun aJoinedArtistLineIsARestatementOfItsParts() {
        val artists = listOf(Artist(name = "Earth"), Artist(name = "Wind"), Artist(name = "Fire"))
        assertTrue(namesTrackArtists("Earth, Wind & Fire", artists))
        assertTrue(namesTrackArtists("Earth", artists))
        assertFalse(namesTrackArtists("Earth, Wind & Fire feat. Someone", artists))
    }

    @Test
    fun theLongestNameIsStrippedFirst() {
        // "Earth, Wind & Fire" must be consumed whole; stripping "Fire" first would leave
        // "Earth, Wind & " and that still has letters in it.
        val artists = listOf(Artist(name = "Fire"), Artist(name = "Earth, Wind & Fire"))
        assertTrue(namesTrackArtists("Earth, Wind & Fire", artists))
    }

    @Test
    fun matchingIgnoresCase() {
        assertTrue(namesTrackArtists("DAFT PUNK", listOf(Artist(name = "Daft Punk"))))
        assertTrue(namesTrackArtists("Daft Punk", listOf(Artist(name = "daft punk"))))
    }

    @Test
    fun doubleSpacingIsNotAJoinedArtistLine() {
        // The reference strips names and only accepts separators in what remains, so a line
        // that differs by spacing is not recognised as a restatement. Pinned so the rule is
        // not quietly loosened: an over-eager match would drop a genuinely different credit.
        assertFalse(namesTrackArtists("Daft  Punk", listOf(Artist(name = "Daft Punk"))))
    }
}
