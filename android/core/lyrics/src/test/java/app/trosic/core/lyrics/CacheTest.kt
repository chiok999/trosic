package app.trosic.core.lyrics

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cache: what it remembers, what it forgets, and when it touches the file.
 *
 * The cases that matter are the ones where being wrong is invisible. A miss that is not cached
 * costs four requests every time the player opens, forever, and nothing on screen looks
 * different. A hit that ages out too eagerly does the same. And a cache that throws because the
 * file was written by an older build takes the lyrics screen with it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CacheTest {

    /** A store in memory, so a test can read the document the cache would have written. */
    private class MemoryStore(var document: String? = null) : LyricsCacheStore {
        var writes = 0
            private set

        override fun read(): String? = document

        override fun write(document: String) {
            writes++
            this.document = document
        }
    }

    private val sheet = LyricsHit(
        source = "LRCLIB",
        title = "Night Drive",
        artist = "The Comets",
        album = "Late Roads",
        durationMs = 200_000L,
        lines = listOf(
            LyricsLine(
                startMs = 1_000L,
                text = "Headlights",
                endMs = 3_000L,
                background = "ooh",
                words = listOf(LyricsWord(1_000L, 1_600L, "Head"), LyricsWord(1_600L, null, "lights")),
            ),
        ),
        plain = "Headlights",
        writers = listOf("Somebody"),
        attribution = LyricsAttribution(
            name = "Unison",
            url = "https://unison.betterlyrics.org/song/video",
            contributorName = "Listener",
            contributorUrl = "https://unison.betterlyrics.org/curator/key",
        ),
    )

    private fun TestScope.cache(store: LyricsCacheStore, now: Long = 1_000_000L) =
        LyricsCache(store, this, clock = { now })

    @Test
    fun `local cache identity stays separate from a provider track id`() {
        val query = LyricsQuery(
            title = "Night Drive",
            artist = "The Comets",
            trackId = null,
            cacheKey = "local:content://media/external/audio/media/42:lyrics",
        )

        assertEquals("local:content://media/external/audio/media/42:lyrics", LyricsLookup.keyFor(query))
        assertEquals("the comets/night drive", LyricsLookup.keyFor(query.copy(cacheKey = null)))
    }

    @Test
    fun `a stored sheet is read back`() = runTest {
        val store = MemoryStore()
        val cache = cache(store)

        cache.write("3135556:lyrics", sheet)

        val read = cache.read("3135556:lyrics")
        assertEquals(sheet, read?.hit)
        assertFalse(read!!.isMiss)
    }

    @Test
    fun `a miss is stored as a miss, not as nothing`() = runTest {
        val cache = cache(MemoryStore())

        cache.write("1:lyrics", null)

        val read = cache.read("1:lyrics")
        assertTrue(read!!.isMiss)
        assertNull(read.hit)
    }

    @Test
    fun `a track nobody has lyrics for is asked about only once`() = runTest {
        val store = MemoryStore()
        val provider = CountingProvider()
        val lookup = LyricsLookup(listOf(provider), cache = cache(store))
        val query = LyricsQuery(title = "Night Drive", artist = "The Comets", trackId = "9")

        lookup.lookup(query)
        lookup.lookup(query)
        lookup.lookup(query)

        // One fan-out, then two cached misses. Without the cached miss this is twelve requests.
        assertEquals(1, provider.asked)
        assertTrue(lookup.lookup(query) is LyricsOutcome.NotFound)
        assertEquals(1, provider.asked)
    }

    @Test
    fun `a winner is cached and the next lookup asks nobody`() = runTest {
        val store = MemoryStore()
        val provider = CountingProvider(answer = listOf(sheet))
        val lookup = LyricsLookup(listOf(provider), cache = cache(store))
        val query = LyricsQuery(title = "Night Drive", artist = "The Comets", trackId = "7")

        val first = lookup.lookup(query)
        val second = lookup.lookup(query)

        assertEquals(1, provider.asked)
        assertTrue(first is LyricsOutcome.Found)
        assertFalse((first as LyricsOutcome.Found).cached)
        assertTrue((second as LyricsOutcome.Found).cached)
        assertEquals(sheet, second.hit)
    }

    @Test
    fun `a miss ages out in six hours and a sheet in sixty days`() = runTest {
        val store = MemoryStore()
        var now = 1_000_000L
        val cache = LyricsCache(store, this, clock = { now })

        cache.write("miss:lyrics", null)
        cache.write("hit:lyrics", sheet)

        now += 6 * 60 * 60 * 1000L + 1
        assertNull(cache.read("miss:lyrics"))
        assertEquals(sheet, cache.read("hit:lyrics")?.hit)

        now += 60L * 24 * 60 * 60 * 1000L
        assertNull(cache.read("hit:lyrics"))
    }

    @Test
    fun `the write is debounced, so a queue of songs is one file write`() = runTest {
        val store = MemoryStore()
        val cache = cache(store)

        repeat(10) { cache.write("track$it:lyrics", sheet) }
        assertEquals(0, store.writes)

        advanceTimeBy(900)
        runCurrent()
        assertEquals(1, store.writes)
    }

    @Test
    fun `a document survives the trip through the file`() = runTest {
        val store = MemoryStore()
        val first = cache(store)
        first.write("3135556:lyrics", sheet)
        first.save()

        // A second cache over the same document is what a restart of the app is.
        val second = cache(store)
        assertEquals(sheet, second.read("3135556:lyrics")?.hit)
    }

    @Test
    fun `answered providers survive the encoding`() {
        val entry = CachedLyrics(
            5L,
            sheet,
            answered = setOf("Deezer", "LRCLIB"),
            enabled = setOf("Deezer", "LRCLIB", "KuGou"),
        )
        val decoded = LyricsCache.decode(LyricsCache.encode(mapOf("k" to entry))).getValue("k")

        assertEquals(setOf("Deezer", "LRCLIB"), decoded.answered)
        assertEquals(setOf("Deezer", "LRCLIB", "KuGou"), decoded.enabled)
    }

    @Test
    fun `every field the ranking reads survives the encoding`() {
        val decoded = LyricsCache.decode(LyricsCache.encode(mapOf("k" to CachedLyrics(5L, sheet))))

        val back = decoded.getValue("k").hit!!
        assertEquals(sheet.source, back.source)
        assertEquals(sheet.title, back.title)
        assertEquals(sheet.artist, back.artist)
        assertEquals(sheet.album, back.album)
        assertEquals(sheet.durationMs, back.durationMs)
        assertEquals(sheet.plain, back.plain)
        assertEquals(sheet.writers, back.writers)
        assertEquals(sheet.attribution, back.attribution)
        assertEquals(sheet.lines, back.lines)
        // The two that are easy to lose because nothing in this module's own tests needs them.
        assertEquals("ooh", back.lines[0].background)
        assertEquals(2, back.lines[0].words.size)
        assertNull(back.lines[0].words[1].endMs)
    }

    @Test
    fun `a document this build cannot read is an empty cache, not a crash`() = runTest {
        val store = MemoryStore("{not json at all")
        val cache = cache(store)

        assertNull(cache.read("anything"))
        // And it is still usable afterwards, which is the part that matters.
        cache.write("k", sheet)
        assertEquals(sheet, cache.read("k")?.hit)
    }

    @Test
    fun `the cache stops at four hundred tracks`() = runTest {
        val cache = cache(MemoryStore())

        repeat(450) { cache.write("track$it:lyrics", sheet) }

        assertNull(cache.read("track0:lyrics"))
        assertEquals(sheet, cache.read("track449:lyrics")?.hit)
    }

    @Test
    fun `the key is the track id when there is one and the names when there is not`() {
        val query = LyricsQuery(title = "Night Drive", artist = "The Comets", trackId = "3135556")

        assertEquals("3135556:lyrics", LyricsLookup.keyFor(query))
        assertEquals(
            "thecomets/nightdrive",
            LyricsLookup.keyFor(query.copy(trackId = null)),
        )
    }

    /** A provider that counts, so "asked nobody" is an assertion rather than a hope. */
    private class CountingProvider(
        private val answer: List<LyricsHit> = emptyList(),
    ) : LyricsProvider {
        override val name = "Counting"
        override val trust = 0
        var asked = 0
            private set

        override suspend fun search(query: LyricsQuery): List<LyricsHit> {
            asked++
            return answer
        }
    }
}
