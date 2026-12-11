package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditRowsTest {

    private fun credit(name: String, role: String, id: String? = null) =
        Credit(name = name, role = role, artistId = id)

    // ------------------------------------------------------------------ sections

    @Test
    fun theSectionsAreTheReferencesFourInItsOrder() {
        assertEquals(
            listOf(
                CreditSection.PERFORMANCE,
                CreditSection.WRITING,
                CreditSection.PRODUCTION,
                CreditSection.SOURCE,
            ),
            CreditSection.entries.toList(),
        )
        assertEquals("Performed by", CreditSection.PERFORMANCE.heading)
        assertEquals("Written by", CreditSection.WRITING.heading)
        assertEquals("Produced by", CreditSection.PRODUCTION.heading)
    }

    @Test
    fun writingRolesGoToWriting() {
        for (role in listOf("Composer", "Lyricist", "Writer", "Author", "Arranger", "Translator", "Adapter")) {
            assertEquals(role, CreditSection.WRITING, CreditSection.of(role))
        }
    }

    @Test
    fun productionRolesGoToProduction() {
        // The reference matches on stems, so every spelling of a job lands in one section.
        for (role in listOf(
            "Producer", "Co-producer", "Executive producer", "Mixer", "Mixing engineer",
            "Mastering engineer", "Recording engineer", "Engineer", "Programmer", "Editor",
        )) {
            assertEquals(role, CreditSection.PRODUCTION, CreditSection.of(role))
        }
    }

    @Test
    fun sourceRolesGoToSource() {
        for (role in listOf("Publisher", "Music publisher", "Label", "Distributor", "Copyright")) {
            assertEquals(role, CreditSection.SOURCE, CreditSection.of(role))
        }
    }

    @Test
    fun anUnknownRoleIsAPerformanceBecauseInstrumentsAndVoicesAre() {
        for (role in listOf("Performer", "Guitar", "Bass guitar", "Vocals", "Drums", "", "Nonsense")) {
            assertEquals(role, CreditSection.PERFORMANCE, CreditSection.of(role))
        }
    }

    @Test
    fun sectionMatchingIgnoresCase() {
        assertEquals(CreditSection.PRODUCTION, CreditSection.of("MASTERING ENGINEER"))
        assertEquals(CreditSection.WRITING, CreditSection.of("composer"))
    }

    // ------------------------------------------------------------------ grouping

    @Test
    fun onePersonWithSeveralRolesIsOneRow() {
        val rows = creditRows(
            listOf(
                credit("Bob Ludwig", "Mastering engineer"),
                credit("Bob Ludwig", "Engineer"),
            ),
        )
        assertEquals(1, rows.size)
        assertEquals(listOf("Mastering engineer", "Engineer"), rows.single().roles)
    }

    @Test
    fun twoSpellingsOfOneJobAreNotShownTwice() {
        // "Mixer" and "Mixing engineer" are the same job, so the row must not say it twice.
        val rows = creditRows(
            listOf(
                credit("Manny Marroquin", "Mixer"),
                credit("Manny Marroquin", "Mixing engineer"),
            ),
        )
        assertEquals(2, rows.single().roles.size)
    }

    @Test
    fun onePersonCanAppearInTwoSections() {
        // A writer who also produced is two rows: the sections mean different things.
        val rows = creditRows(
            listOf(
                credit("Nile Rodgers", "Composer"),
                credit("Nile Rodgers", "Producer"),
            ),
        )
        assertEquals(2, rows.size)
        assertEquals(CreditSection.WRITING, rows[0].section)
        assertEquals(CreditSection.PRODUCTION, rows[1].section)
    }

    @Test
    fun twoPeopleOfOneNameStayApartWhenTheirIdsDiffer() {
        // The reference's rule: named alike, told apart by id.
        val rows = creditRows(
            listOf(
                credit("John Smith", "Guitar", id = "1"),
                credit("John Smith", "Drums", id = "2"),
            ),
        )
        assertEquals(2, rows.size)
    }

    @Test
    fun aBlankNameIsDroppedRatherThanDrawn() {
        val rows = creditRows(listOf(credit("  ", "Composer"), credit("Real Person", "Composer")))
        assertEquals(listOf("Real Person"), rows.map { it.name })
    }

    @Test
    fun rowsComeBackInSectionOrder() {
        val rows = creditRows(
            listOf(
                credit("A Publisher", "Publisher"),
                credit("A Producer", "Producer"),
                credit("A Writer", "Composer"),
                credit("A Player", "Guitar"),
            ),
        )
        assertEquals(
            listOf(
                CreditSection.PERFORMANCE,
                CreditSection.WRITING,
                CreditSection.PRODUCTION,
                CreditSection.SOURCE,
            ),
            rows.map { it.section },
        )
    }

    // ------------------------------------------------------------------ the track's artists

    @Test
    fun theTracksArtistsLeadThePerformers() {
        val rows = creditRows(
            listOf(credit("Nile Rodgers", "Composer")),
            listOf(Artist(id = "27", name = "Daft Punk")),
        )
        assertEquals("Daft Punk", rows.first().name)
        assertEquals(CreditSection.PERFORMANCE, rows.first().section)
        assertEquals("27", rows.first().artistId)
    }

    @Test
    fun withNoCreditsAtAllTheArtistsAreStillShown() {
        // A song with nobody else credited still says who performed it.
        val rows = creditRows(emptyList(), listOf(Artist(id = "27", name = "Daft Punk")))
        assertEquals(1, rows.size)
        assertEquals(listOf("Performed by"), rows.single().roles)
    }

    @Test
    fun withOtherCreditsTheLeadIsLabelledAsTheMainArtist() {
        val rows = creditRows(
            listOf(credit("Nile Rodgers", "Composer")),
            listOf(Artist(name = "Daft Punk")),
        )
        assertEquals(listOf("Main artist"), rows.first().roles)
    }

    @Test
    fun anArtistAlreadyCreditedIsNotAddedTwice() {
        val rows = creditRows(
            listOf(credit("Daft Punk", "Performer", id = "27")),
            listOf(Artist(id = "27", name = "Daft Punk")),
        )
        assertEquals(1, rows.count { it.name == "Daft Punk" })
    }

    @Test
    fun anArtistAlreadyCreditedWithoutIdsIsMatchedByName() {
        val rows = creditRows(
            listOf(credit("Daft Punk", "Performer")),
            listOf(Artist(name = "Daft Punk")),
        )
        assertEquals(1, rows.count { it.name == "Daft Punk" })
    }

    @Test
    fun theArtistsSectionComesFirstEvenWhenCreditsWereGivenInAnotherOrder() {
        val rows = creditRows(
            listOf(credit("A Writer", "Composer"), credit("A Player", "Guitar")),
            listOf(Artist(name = "The Band")),
        )
        assertEquals("The Band", rows.first().name)
    }

    @Test
    fun anArtistWithNoNameIsSkipped() {
        val rows = creditRows(emptyList(), listOf(Artist(id = "5", name = null)))
        assertTrue(rows.isEmpty())
    }

    @Test
    fun theRoleLineJoinsWithCommas() {
        val row = CreditRow(CreditSection.PRODUCTION, "X", listOf("Producer", "Engineer"))
        assertEquals("Producer, Engineer", row.roleLine)
    }
}
