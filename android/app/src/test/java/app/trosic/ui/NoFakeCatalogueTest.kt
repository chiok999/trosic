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

    private fun offendersFor(regex: Regex, label: (String) -> String = { it }): List<String> =
        uiSources().mapNotNull { file ->
            val text = codeOf(file)
            regex.find(text)?.let { match -> "${file.name}: ${label(match.value)}" }
        }

    @Test
    fun `no hardcoded DESIGN catalogue list is introduced`() {
        // The primitive `DESIGN_PALETTE` is design language, not account data, and is allowed.
        // Everything else in this namespace was fabricated content.
        val forbidden = Regex(
            """\bDESIGN_(TRACKS|PLAYLISTS|ARTISTS|FAVOURITE_ARTISTS|HOME_MADE|MIXES|FRESH_PICKS|NEW_RELEASES|PODCASTS|GENRES|CATEGORIES|EXPLORE_TILES|LIBRARY_ITEMS|HOME_MODES|MOODS|CHARTS)\b""",
        )
        val offenders = offendersFor(forbidden)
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
        val offenders = offendersFor(Regex("curated by", RegexOption.IGNORE_CASE))
        assertFalse("an attributed curator reappeared in: $offenders", offenders.isNotEmpty())
    }

    @Test
    fun `the deleted fabricated statistics string is gone`() {
        val offenders = offendersFor(Regex("""3h 12m"""))
        assertFalse("the invented hero stat is back in: $offenders", offenders.isNotEmpty())
    }

    @Test
    fun `the library does not offer a sort it cannot compute`() {
        // A sort is a promise about ordering. The Library sort cycled through "Recently played" and
        // "Recently added" with nothing behind them - one returned the list unchanged, the other
        // reversed() - so they are gone until DesignLibraryItem carries a timestamp.
        //
        // This targets the *sort cycle* only. "Recently played" is also the name of a real home
        // mode and of the history copy in Settings, and both are legitimate: a blanket search
        // would flag them. What must not come back is a chronological label in the library sort.
        val sources = uiSources()
        val screen = sources.firstOrNull { it.name == "DesignScreens.kt" }
        assertFalse("DesignScreens.kt not found; this guard would pass vacuously", screen == null)

        val code = codeOf(screen!!)
        val cycle = Regex("""librarySort = when \(librarySort\)""").find(code)
        assertFalse("the library sort cycle is gone; update this guard", cycle == null)

        // The cycle's own body: everything from the match to the closing brace of the `when`.
        val body = code.substring(cycle!!.range.first).take(400)
        val offenders = Regex("""Recently (played|added)""").findAll(body).map { it.value }.toList()
        assertFalse(
            "a chronological library sort is offered again with no timestamps to back it: $offenders",
            offenders.isNotEmpty(),
        )
    }

    @Test
    fun `deleted preview settings cannot be silently re-added without wiring`() {
        // Crossfade, gapless, data saver, the cache-limit slider and the notification toggles were
        // removed because nothing read them: they were switches that changed no behaviour. If one
        // of these names returns, it must come with the code that honours it - and this test is
        // the reminder to wire it in the same change.
        val forbidden = Regex(
            """\b(crossfade|gapless|dataSaver|cacheLimit|notifyNewMusic|notifyPlaylistUpdates|personalised)\b""",
            RegexOption.IGNORE_CASE,
        )
        val offenders = offendersFor(forbidden) { it }
        assertFalse(
            "a setting with no implementation is back in: $offenders",
            offenders.isNotEmpty(),
        )
    }

    @Test
    fun `search suggestions are searched queries, not listening history`() {
        // The search screen used to offer "Recent plays" as its suggestion list: tapping a song
        // title ran a search *for that title*, which finds songs named that and not the track the
        // user played. A suggestion that was never searched is a remembered guess.
        //
        // The two lists are separate now, and this guard keeps them that way: the suggestion rows
        // must be drawn from `searches`, and history rows must offer a play rather than a search.
        val sources = uiSources()
        val screen = sources.firstOrNull { it.name == "DesignScreens.kt" }
        assertFalse("DesignScreens.kt not found; this guard would pass vacuously", screen == null)

        val code = codeOf(screen!!)
        // The overlay still takes a real query list...
        val signature = Regex("""searches: List<RecentSearch>""").find(code)
        assertFalse(
            "the search overlay no longer takes real queries; update this guard",
            signature == null,
        )
        // ...and history rows no longer trigger a search by title.
        val offenders = Regex("""pressScale\(\.97f, \{ onRecent\(listen\.title\) \}\)""")
            .findAll(code).map { it.value }.toList()
        assertFalse(
            "a recent-play row searches for its own title again in: $offenders",
            offenders.isNotEmpty(),
        )
    }
}
