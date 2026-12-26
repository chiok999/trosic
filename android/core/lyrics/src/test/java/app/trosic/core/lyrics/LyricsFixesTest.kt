package app.trosic.core.lyrics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regressions for the provider audit: title cleaning, false "error" sheets, order and cache. */
class LyricsFixesTest {

    // ------------------------------------------------------------------ title cleaning

    @Test
    fun `credits come off a title and a different recording stays on it`() {
        assertEquals("STAY", "STAY (with Justin Bieber)".forLyricsSearch())
        assertEquals("Levitating", "Levitating (feat. DaBaby)".forLyricsSearch())
        assertEquals("Levitating", "Levitating (ft. DaBaby)".forLyricsSearch())
        assertEquals("Levitating", "Levitating featuring DaBaby".forLyricsSearch())
        assertEquals("Lose Yourself", "Lose Yourself (From \"8 Mile\" Soundtrack)".forLyricsSearch())
        assertEquals("Night Drive", "Night Drive [Official Video]".forLyricsSearch())
        // A remix or a live cut has other words: asking for the plain title fetches the wrong sheet.
        assertEquals("Blinding Lights (Remix)", "Blinding Lights (Remix)".forLyricsSearch())
        assertEquals("Night Drive [Live]", "Night Drive [Live]".forLyricsSearch())
        // "Within" is a word, not a credit.
        assertEquals("Song (Within Reach)", "Song (Within Reach)".forLyricsSearch())
    }

    @Test
    fun `an edition label can be dropped and a version label cannot`() {
        assertEquals("Wonderwall", "Wonderwall (Remastered)".withoutEditionLabel())
        assertEquals("Bohemian Rhapsody", "Bohemian Rhapsody (Remastered 2011)".withoutEditionLabel())
        assertEquals("Hotel California", "Hotel California - 2013 Remaster".withoutEditionLabel())
        assertNull("Someone Like You (Live at the Royal Albert Hall)".withoutEditionLabel())
        assertNull("Blinding Lights (Remix)".withoutEditionLabel())
        assertNull("Wonderwall".withoutEditionLabel())
    }

    @Test
    fun `an accent does not make it a different song`() {
        val query = LyricsQuery("Titi Me Pregunto", "Bad Bunny", durationMs = 243_000)
        val filed = LyricsHit(
            source = "LRCLIB", title = "Tití Me Preguntó", artist = "Bad Bunny", durationMs = 244_000,
            lines = listOf(LyricsLine(startMs = 0, text = "Ey", endMs = 240_000)),
        )
        assertTrue(matched(query, filed))
        assertTrue(artistsAlike("ROSE", "ROSÉ"))
        // Not looser than that: these are different words.
        assertTrue(fold("アイドル") != fold("アイトル"))
    }

    // ------------------------------------------------------------------ BetterLyrics

    private val ttml = """<tt><body><div><p begin="1.0" end="3.0"><span begin="1.0" end="2.0">WORD</span></p></div></body></tt>"""

    @Test
    fun `a sheet that sings the word terror is lyrics and not an error`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.boidu.dev", """{"ttml":"${ttml.replace("WORD", "terror").replace("\"", "\\\"")}"}""")

        val hit = BetterLyricsProvider(http).search(LyricsQuery("Thriller", "Michael Jackson", durationMs = 3_000)).single()

        assertTrue(hit.wordSynced)
        assertEquals("terror", hit.lines.single().text)
    }

    @Test
    fun `an error envelope and an error notice are still no lyrics`() = runTest {
        val envelope = FakeHttp()
        envelope.answer("lyrics-api.boidu.dev", """{"error":"upstream failed","lyrics":"some text"}""")
        assertTrue(BetterLyricsProvider(envelope).search(LyricsQuery("Song", "Artist")).isEmpty())

        val notice = FakeHttp()
        notice.answer("lyrics-api.boidu.dev", """{"lyrics":"Lyrics not found"}""")
        assertTrue(BetterLyricsProvider(notice).search(LyricsQuery("Song", "Artist")).isEmpty())
    }

    @Test
    fun `betterlyrics asks again by the plain name for a remaster only`() = runTest {
        val http = FakeHttp()
        http.fail("s=Wonderwall%20", 401)
        http.answer("lyrics-api.boidu.dev", ttml)

        val hit = BetterLyricsProvider(http).search(LyricsQuery("Wonderwall (Remastered)", "Oasis", durationMs = 3_000)).single()

        assertEquals(2, http.urlsTo("lyrics-api.boidu.dev").size)
        // The sheet is reported under the title that was asked for, so the cache key is unchanged.
        assertEquals("Wonderwall (Remastered)", hit.title)

        val live = FakeHttp()
        live.fail("lyrics-api.boidu.dev", 401)
        assertTrue(BetterLyricsProvider(live).search(LyricsQuery("Wonderwall (Live)", "Oasis")).isEmpty())
        assertEquals(1, live.urlsTo("lyrics-api.boidu.dev").size)
    }

    // ------------------------------------------------------------------ source order

    private class Fixed(override val name: String, private val words: Boolean, private val empty: Boolean = false) : LyricsProvider {
        override val trust = 0
        var asked = 0
        override suspend fun search(query: LyricsQuery): List<LyricsHit> {
            asked++
            if (empty) return emptyList()
            val word = if (words) listOf(LyricsWord(0, 500, "la")) else emptyList()
            return listOf(
                LyricsHit(
                    source = name, title = query.title, artist = query.artist, durationMs = query.durationMs,
                    lines = listOf(LyricsLine(startMs = 0, text = "la $name", endMs = 900, words = word)),
                ),
            )
        }
    }

    private val query = LyricsQuery("Night Drive", "The Comets", durationMs = 1_000)

    @Test
    fun `word timing outranks source order only while the preference says so`() = runTest {
        val lookup = LyricsLookup(listOf(Fixed("LRCLIB", words = false), Fixed("lrc.red", words = true)))
        val order = listOf("LRCLIB", "lrc.red")
        val enabled = order.toSet()

        val wordFirst = lookup.lookup(query, LyricsPreferences(enabledSources = enabled, sourceOrder = order))
        assertEquals("lrc.red", (wordFirst as LyricsOutcome.Found).hit.source)

        val orderFirst = lookup.lookup(
            query,
            LyricsPreferences(enabledSources = enabled, sourceOrder = order, preferWordSynced = false),
        )
        assertEquals("LRCLIB", (orderFirst as LyricsOutcome.Found).hit.source)
    }

    // ------------------------------------------------------------------ cache revision

    private class MemoryStore : LyricsCacheStore {
        var document: String? = null
        override fun read(): String? = document
        override fun write(document: String) { this.document = document }
    }

    @Test
    fun `an entry written before this revision is asked again`() = runTest {
        val provider = Fixed("LRCLIB", words = false)
        val cache = LyricsCache(MemoryStore(), this)
        // What the broken build stored: "LRCLIB answered, and had nothing".
        cache.write(LyricsLookup.keyFor(query), hit = null, answered = setOf("LRCLIB"), enabled = setOf("LRCLIB", "@order:LRCLIB"))

        val outcome = LyricsLookup(listOf(provider), cache = cache).lookup(query)

        assertEquals(1, provider.asked)
        assertEquals("LRCLIB", (outcome as LyricsOutcome.Found).hit.source)

        // And the entry written now is trusted: the same lookup again asks nobody.
        LyricsLookup(listOf(provider), cache = cache).lookup(query)
        assertEquals(1, provider.asked)
    }
}
