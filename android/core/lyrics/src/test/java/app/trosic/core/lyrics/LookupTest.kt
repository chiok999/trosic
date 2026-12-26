package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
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
        var lastQuery: LyricsQuery? = null
            private set

        override suspend fun search(query: LyricsQuery): List<LyricsHit> {
            asked++
            lastQuery = query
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
    fun `search strips packaging and featured credits before fanning out`() = runTest {
        val featuredQuery = LyricsQuery(
            title = "Night Drive (Official Music Video) feat. Guest",
            artist = "The Comets - Topic",
            durationMs = 200_000L,
        )
        val provider = Fake("LRCLIB") { listOf(sheet("LRCLIB", "Headlights")) }

        LyricsLookup(listOf(provider)).search(featuredQuery)

        assertEquals("Night Drive", provider.lastQuery?.title)
        assertEquals("The Comets", provider.lastQuery?.artist)
    }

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

        LyricsLookup(listOf(byName, byId)).search(query.copy(title = "   ", trackId = "42"))

        assertEquals(1, byId.asked)
        assertEquals(0, byName.asked)
    }

    @Test
    fun `local cache identity is never passed as a Deezer track id`() = runTest {
        val deezer = Fake("Deezer", trust = 100, answersByIdOnly = true)
        val byName = Fake("LRCLIB")
        val local = query.copy(trackId = null, cacheKey = "local:content://media/42:lyrics")

        LyricsLookup(listOf(deezer, byName)).search(local)

        assertEquals(1, deezer.asked)
        assertEquals(null, deezer.lastQuery?.trackId)
        assertEquals(1, byName.asked)
        assertEquals("local:content://media/42:lyrics", LyricsLookup.keyFor(local))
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
    fun `word timed lrc red result does not skip another enabled provider`() = runTest {
        val lrcRed = Fake("lrc.red") { listOf(sheet("lrc.red", "Headlights", words = true)) }
        val binimum = Fake("Apple Music") { listOf(sheet("Apple Music", "Headlights altered", words = true)) }

        val result = LyricsLookup(listOf(lrcRed, binimum)).search(query)

        assertEquals(1, lrcRed.asked)
        assertEquals(1, binimum.asked)
        assertEquals(listOf("lrc.red", "Apple Music"), result.map { it.source })
    }

    @Test
    fun `a failed Binimum identification is not repeated by its provider job`() = runTest {
        val http = FakeHttp().apply { answer("lyrics-api.binimum.org", """{"results":[]}""") }

        assertTrue(LyricsLookup(listOf(BinimumProvider(http))).search(query).isEmpty())
        assertEquals(1, http.urlsTo("lyrics-api.binimum.org").size)
    }

    @Test
    fun `recording identification is shared and both Apple sources reuse the same TTML document`() = runBlocking {
        val http = FakeHttp().apply {
            answer(
                "lyrics-api.binimum.org",
                """{"results":[{"track_name":"Night Drive","artist_name":"The Comets","album_name":"Late Roads","duration":200,"isrc":"USUG11904206","lyricsUrl":"https://lrc.red/s/USUG11904206.ttml"}]}""",
            )
            answer(
                "/s/USUG11904206.ttml",
                """<tt><body><div><p begin=\"1.0\" end=\"190.0\"><span begin=\"1.0\" end=\"2.0\">Headlights</span></p><p begin=\"190.0\" end=\"192.0\"><span begin=\"190.0\" end=\"192.0\">again</span></p></div></body></tt>""",
            )
        }
        val lookup = LyricsLookup(listOf(LrcRedProvider(http), BinimumProvider(http)))

        val hits = lookup.search(query)

        assertTrue(http.requestTo("lyrics-api.binimum.org").url.contains("track=Night%20Drive"))
        assertEquals("Requests: ${http.urls()}", 1, http.urlsTo("/s/USUG11904206.ttml").size)
        assertEquals("USUG11904206", hits.single().isrc)
        assertTrue(hits.single().wordSynced)
    }

    @Test
    fun `a selected word timed answer cancels lower priority provider work`() = runTest {
        val slowStarted = CompletableDeferred<Unit>()
        val slowCancelled = CompletableDeferred<Unit>()
        val preferred = Fake("Preferred") {
            slowStarted.await()
            listOf(sheet("Preferred", "Headlights", words = true))
        }
        val lower = Fake("Lower") {
            slowStarted.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                slowCancelled.complete(Unit)
            }
        }

        val outcome = LyricsLookup(listOf(preferred, lower)).lookup(query)

        assertTrue(outcome is LyricsOutcome.Found)
        assertEquals("Preferred", (outcome as LyricsOutcome.Found).hit.source)
        slowCancelled.await()
    }

    @Test
    fun `settings source selection and ordering control only the providers asked`() = runTest {
        val deezer = Fake("Deezer") { listOf(plain("Deezer", "Deezer text")) }
        val apple = Fake("lrc.red") { listOf(plain("lrc.red", "Apple text")) }
        val disabled = Fake("LRCLIB") { listOf(plain("LRCLIB", "fallback")) }
        val settings = LyricsPreferences(
            enabledSources = setOf("Deezer", "lrc.red"),
            sourceOrder = listOf("lrc.red", "Deezer"),
        )

        val ranked = LyricsLookup(listOf(deezer, disabled, apple)).search(query, settings)

        assertEquals(listOf("lrc.red", "Deezer"), ranked.map { it.source })
        assertEquals(1, deezer.asked)
        assertEquals(1, apple.asked)
        assertEquals(0, disabled.asked)
    }

    @Test
    fun `disabled lyrics switch contacts no source`() = runTest {
        val provider = Fake("Deezer") { listOf(plain("Deezer", "lyrics")) }
        val outcome = LyricsLookup(listOf(provider)).lookup(query, LyricsPreferences(enabled = false))

        assertTrue(outcome is LyricsOutcome.Disabled)
        assertEquals(0, provider.asked)
    }

    @Test
    fun `default provider inventory follows the Apple-first source priority`() {
        val providers = LyricsLookup.defaultProviders(FakeHttp(), DeezerApi(FakeHttp()))
        val expected = listOf(
            "lrc.red", "Apple Music", "BetterLyrics", "LyricsPlus", "Unison",
            "KuGou", "LRCLIB", "Deezer", "NetEase",
        )
        assertEquals(expected, providers.map { it.name })
        assertEquals(expected, LyricsLookup(providers).priority)
        assertEquals(
            listOf(false, false, false, false, false, false, false, true, false),
            providers.map { it.answersByIdOnly },
        )
        assertEquals(
            listOf(true, true, false, false, false, false, false, false, false),
            providers.map { it.answersByIsrcOnly },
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
    fun `a source disabled after a cached hit is no longer displayed`() = runTest {
        val cache = LyricsCache(MemoryStore(), this)
        val deezer = Fake("Deezer") { listOf(sheet("Deezer", "Headlights")) }
        val apple = Fake("lrc.red") { emptyList() }
        val lookup = LyricsLookup(listOf(deezer, apple), cache = cache)
        val initial = LyricsPreferences(enabledSources = setOf("Deezer", "lrc.red"))
        val onlyApple = initial.copy(enabledSources = setOf("lrc.red"))

        assertTrue(lookup.lookup(query, initial) is LyricsOutcome.Found)
        assertTrue(lookup.lookup(query, onlyApple) is LyricsOutcome.NotFound)
        assertEquals(1, deezer.asked)
        assertEquals(2, apple.asked)
    }

    @Test
    fun `disabling online lookup serves cache and never contacts providers on a miss`() = runTest {
        val cache = LyricsCache(MemoryStore(), this)
        val provider = Fake("Deezer") { listOf(sheet("Deezer", "Headlights")) }
        val lookup = LyricsLookup(listOf(provider), cache = cache)
        assertTrue(lookup.lookup(query) is LyricsOutcome.Found)

        val cached = lookup.lookup(query, LyricsPreferences(onlineLookupEnabled = false))
        assertTrue(cached is LyricsOutcome.Found && cached.cached)
        val miss = lookup.lookup(query.copy(title = "Unknown"), LyricsPreferences(onlineLookupEnabled = false))
        assertTrue(miss is LyricsOutcome.NotFound)
        assertEquals(1, provider.asked)
    }

    @Test
    fun `lookup starts providers together but honors source order before selecting`() = runTest {
        val slowAnswer = CompletableDeferred<List<LyricsHit>>()
        val slowStarted = CompletableDeferred<Unit>()
        val fastStarted = CompletableDeferred<Unit>()
        val slow = Fake("Slow") {
            slowStarted.complete(Unit)
            slowAnswer.await()
        }
        val fast = Fake("Fast") {
            fastStarted.complete(Unit)
            listOf(sheet("Fast", "Headlights", words = true))
        }
        val lookup = LyricsLookup(listOf(slow, fast))
        val firstUpdate = CompletableDeferred<LyricsOutcome>()
        val job = launch { lookup.lookup(query) { update -> firstUpdate.complete(update) } }

        slowStarted.await()
        fastStarted.await()
        assertTrue(!firstUpdate.isCompleted)

        slowAnswer.complete(emptyList())
        val selected = firstUpdate.await()
        assertTrue(selected is LyricsOutcome.Found)
        assertEquals("Fast", (selected as LyricsOutcome.Found).hit.source)
        job.join()
    }

    @Test
    fun `lookup survives its screen collector and reopening shares the in flight request`() = runTest {
        val started = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<List<LyricsHit>>()
        val provider = Fake("Slow") {
            started.complete(Unit)
            answer.await()
        }
        val lookup = LyricsLookup(listOf(provider), sessionScope = this)
        val firstSession = checkNotNull(lookup.observe(query))
        val screenCollector = launch { firstSession.collect {} }

        started.await()
        screenCollector.cancelAndJoin()
        val reopened = checkNotNull(lookup.observe(query))
        assertEquals(1, provider.asked)

        answer.complete(listOf(sheet("Slow", "Headlights")))
        val outcome = reopened.filterNotNull().first()
        assertTrue(outcome is LyricsOutcome.Found)
        assertEquals(1, provider.asked)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `cached lyrics are emitted before a pending provider finishes`() = runTest {
        val cache = LyricsCache(MemoryStore(), this)
        val cachedHit = sheet("Fast", "Headlights")
        val signature = setOf("Fast", "Slow", "@order:Fast|Slow")
        cache.write(
            key = LyricsLookup.keyFor(query),
            hit = cachedHit,
            answered = setOf("Fast"),
            enabled = signature,
        )
        val waiting = CompletableDeferred<List<LyricsHit>>()
        val slow = Fake("Slow") { waiting.await() }
        val lookup = LyricsLookup(listOf(Fake("Fast"), slow), cache = cache)
        val updates = mutableListOf<LyricsOutcome>()
        val job = launch { lookup.lookup(query) { updates += it } }

        runCurrent()
        assertTrue(updates.firstOrNull() is LyricsOutcome.Found)
        assertEquals(cachedHit, (updates.first() as LyricsOutcome.Found).hit)
        assertTrue(job.isActive)

        waiting.complete(listOf(sheet("Slow", "Brighter Road", words = true)))
        job.join()
        assertTrue(updates.last() is LyricsOutcome.Found)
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
