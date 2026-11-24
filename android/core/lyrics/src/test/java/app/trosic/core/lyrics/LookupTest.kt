package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fan-out: every provider asked at once, and what happens to the ones that misbehave.
 *
 * The interesting cases are all failures, because a lookup that shows nothing when one host is
 * down is the bug nobody reports - the screen just stays empty and looks like a song with no
 * lyrics.
 *
 * Every fake sheet here runs to 192 s of a 200 s track on purpose: the ranker grades a sheet that
 * stops before 60 % of the song as truncated, and a fixture that quietly trips that rule looks
 * exactly like a provider that answered nothing.
 */
class LookupTest {

    private val query = LyricsQuery(title = "Night Drive", artist = "The Comets", durationMs = 200_000L)

    /** A provider that answers from a list, optionally badly, and counts how often it is asked. */
    private class Fake(
        override val name: String,
        override val trust: Int = 0,
        override val answersByIdOnly: Boolean = false,
        private val answer: suspend () -> List<LyricsHit> = { emptyList() },
    ) : LyricsProvider {
        var asked = 0
            private set

        override suspend fun search(query: LyricsQuery): List<LyricsHit> {
            asked++
            return answer()
        }
    }

    private fun line(start: Long, text: String, words: Boolean) = LyricsLine(
        startMs = start,
        text = text,
        endMs = start + 2_000,
        words = if (words) listOf(LyricsWord(start, start + 500, text)) else emptyList(),
    )

    /** A synced sheet that spans the track, word-timed on request. */
    private fun sheet(source: String, text: String, words: Boolean = false) = LyricsHit(
        source = source,
        title = "Night Drive",
        artist = "The Comets",
        durationMs = 200_000L,
        lines = listOf(line(1_000L, text, words), line(190_000L, "$text again", words)),
    )

    /** A plain sheet: no timing, so two of them need different text or they are one sheet. */
    private fun plain(source: String, text: String) = LyricsHit(
        source = source,
        title = "Night Drive",
        artist = "The Comets",
        durationMs = 200_000L,
        plain = text,
    )

    @Test
    fun `every provider is asked and the answers are ranked together`() = runTest {
        val lineTimed = Fake("LineTimed") { listOf(sheet("LineTimed", "Headlights")) }
        val wordTimed = Fake("WordTimed") { listOf(sheet("WordTimed", "Headlights", words = true)) }

        val ranked = LyricsLookup(listOf(lineTimed, wordTimed)).search(query)

        assertEquals(1, lineTimed.asked)
        assertEquals(1, wordTimed.asked)
        // A word-timed sheet outranks a line-timed one: the screen can follow it syllable by
        // syllable, and nothing is lost by preferring it.
        assertEquals(listOf("WordTimed", "LineTimed"), ranked.map { it.source })
    }

    @Test
    fun `a provider that throws is an empty answer`() = runTest {
        val broken = Fake("Broken") { throw IllegalStateException("host said something odd") }
        val good = Fake("Good") { listOf(sheet("Good", "Headlights")) }

        val ranked = LyricsLookup(listOf(broken, good)).search(query)

        assertEquals(1, broken.asked)
        assertEquals(listOf("Good"), ranked.map { it.source })
    }

    @Test
    fun `a provider that never answers is dropped once the budget is gone`() = runTest {
        val forever = CompletableDeferred<List<LyricsHit>>()
        val slow = Fake("Slow") { forever.await() }
        val good = Fake("Good") { listOf(sheet("Good", "Headlights")) }

        val ranked = LyricsLookup(listOf(slow, good), timeoutMs = 50).search(query)

        assertEquals(listOf("Good"), ranked.map { it.source })
    }

    @Test
    fun `a query with no title asks only the providers that work by id`() = runTest {
        val byId = Fake("Deezer", trust = 100, answersByIdOnly = true)
        val byName = Fake("LRCLIB")

        LyricsLookup(listOf(byName, byId)).search(query.copy(title = "   "))

        assertEquals(1, byId.asked)
        assertEquals(0, byName.asked)
    }

    @Test
    fun `nobody having a sheet is an empty answer, not an error`() = runTest {
        assertTrue(LyricsLookup(listOf(Fake("Quiet"))).search(query).isEmpty())
    }

    @Test
    fun `the priority list breaks a tie between two equally good sheets`() = runTest {
        val first = Fake("First") { listOf(plain("First", "Headlights on the empty road")) }
        val second = Fake("Second") { listOf(plain("Second", "Headlights, and nothing else")) }

        // Two plain sheets of the same song score identically, so the provider order decides.
        assertEquals(
            listOf("First", "Second"),
            LyricsLookup(listOf(first, second)).search(query).map { it.source },
        )
        assertEquals(
            listOf("Second", "First"),
            LyricsLookup(listOf(second, first)).search(query).map { it.source },
        )
    }

    @Test
    fun `the default list asks the catalogue first and leaves musixmatch out`() {
        val providers = LyricsLookup.defaultProviders(FakeHttp(), DeezerApi(FakeHttp()))

        assertEquals(
            listOf("Deezer", "Apple Music", "LRCLIB", "NetEase", "KuGou"),
            providers.map { it.name },
        )
        assertEquals(
            listOf("Deezer", "Apple Music", "LRCLIB", "NetEase", "KuGou"),
            LyricsLookup(providers).priority,
        )
        assertEquals(
            listOf(true, false, false, false, false),
            providers.map { it.answersByIdOnly },
        )
    }
    /** A cache document in memory; no file or dispatcher is needed to test the ask set. */
    private class MemoryStore : LyricsCacheStore {
        var document: String? = null
        override fun read(): String? = document
        override fun write(document: String) { this.document = document }
    }

    @Test
    fun `an answered miss is not asked again but a failed provider is`() = runTest {
        val store = MemoryStore()
        val cache = LyricsCache(store, this)
        var calls = 0
        val flaky = Fake("Flaky") {
            if (calls++ == 0) throw IllegalStateException("host down") else listOf(sheet("Flaky", "Headlights"))
        }
        val quiet = Fake("Quiet") { emptyList() }
        val lookup = LyricsLookup(listOf(quiet, flaky), cache = cache)

        assertTrue(lookup.lookup(query) is LyricsOutcome.NotFound)
        assertEquals(1, quiet.asked)
        assertEquals(1, flaky.asked)

        // Quiet gave a real empty answer, so it is not asked again. Flaky failed, so it is.
        val second = lookup.lookup(query)
        assertTrue(second is LyricsOutcome.Found)
        assertEquals("Flaky", (second as LyricsOutcome.Found).hit.source)
        assertEquals(1, quiet.asked)
        assertEquals(2, flaky.asked)
    }

    @Test
    fun `a cached hit is served without asking anyone again`() = runTest {
        val cache = LyricsCache(MemoryStore(), this)
        val provider = Fake("Good") { listOf(sheet("Good", "Headlights")) }
        val lookup = LyricsLookup(listOf(provider), cache = cache)

        val first = lookup.lookup(query)
        val second = lookup.lookup(query)

        assertTrue((first as LyricsOutcome.Found).cached.not())
        assertTrue((second as LyricsOutcome.Found).cached)
        assertEquals(1, provider.asked)
        assertEquals(first.hit, second.hit)
    }

}
