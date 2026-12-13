package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The static catalogue of invented data must never come back.
 *
 * Three releases shipped a design preview whose shelves held a fixed catalogue: 30 tracks, 16
 * playlists, ten "favourite" artists (with a real person's name as the curator), fake charts,
 * fake new releases, fake podcasts, ten genres, 36 categories and a hero that claimed
 * "60 tracks · 3h 12m" for every account. None of it came from the signed-in session, so it was
 * indistinguishable from real data on a phone - which is exactly why it survived so long.
 *
 * `LiveBrowseTest` proves the live mapping never fabricates. This file proves the deleted
 * catalogue has not been reintroduced, because "the tile looks right" is not a check that can
 * fail a build. A `DESIGN_*` list is the shape the fakes took: a hand-written `List` of names,
 * ids or counts sitting in the UI package next to the real data.
 *
 * Comments are stripped before scanning on purpose. The deletions are *documented* in the doc
 * blocks above the code that replaced them - naming the invented string is how the next reader
 * learns why it must not come back. Only executable code is a regression.
 */
class NoFakeCatalogueTest {

    private val sourceRoot = File("src/main/java")

    private fun uiSources(): List<File> {
        assertFalse("missing source root ${sourceRoot.absolutePath}", !sourceRoot.isDirectory)
        return sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
    }

    /** The file's code with comment lines removed, so prose about a deleted fake never trips it. */
    private fun codeOf(file: File): String =
        file.readLines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")

    /**
     * The rule itself lives in [ScanRules.catalogueOffenders], so `ScanFixturesTest` can prove it
     * still matches a reintroduced `DESIGN_*` list - and still ignores the prose that explains why
     * the lists were deleted.
     */
    private fun catalogueOffenders(): List<String> =
        uiSources().flatMap { file ->
            ScanRules.catalogueOffenders(file.readText()).map { "${file.name}: $it" }
        }

    @Test
    fun `no hardcoded DESIGN catalogue list is introduced`() {
        // The primitive `DESIGN_PALETTE` is design language, not account data, and is allowed.
        // Everything else in this namespace was fabricated content.
        val offenders = catalogueOffenders()
        assertFalse(
            "a static catalogue crept back into the UI: $offenders. " +
                "Build the surface from live Deezer data (LiveBrowse.kt) or show an empty state.",
            offenders.isNotEmpty(),
        )
    }

    @Test
    fun `no curated-by credit names a real person`() {
        // The prototype's playlists credited a real artist as their curator. That is the one
        // deletion that is a privacy problem and not only an honesty problem.
        val offenders = curatedByOffenders()
        assertFalse("an attributed curator reappeared in: $offenders", offenders.isNotEmpty())
    }

    /** The prototype's playlists credited a real artist as their curator. */
    private fun curatedByOffenders(): List<String> = uiSources().mapNotNull { file ->
        val text = codeOf(file)
        val match = Regex("curated by", RegexOption.IGNORE_CASE).find(text) ?: return@mapNotNull null
        "${file.name}: ${match.value}"
    }
}
