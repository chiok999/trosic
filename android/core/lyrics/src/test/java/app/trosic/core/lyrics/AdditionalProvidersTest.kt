package app.trosic.core.lyrics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdditionalProvidersTest {
    private val query = LyricsQuery(
        title = "Night Drive",
        artist = "The Comets",
        album = "Late Roads",
        durationMs = 200_000L,
    )

    @Test
    fun `betterlyrics reads its TTML payload and sends title artist duration and album`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyrics-api.boidu.dev",
            """{"title":"Night Drive","artist":"The Comets","duration":200,"lyrics":"<tt><body><div><p begin=\"1.0\"><span begin=\"1.0\" end=\"1.4\">N</span><span begin=\"1.4\" end=\"2.0\">ight</span></p></div></body></tt>"}""",
        )

        val hit = BetterLyricsProvider(http).search(query).single()
        val request = http.requestTo("lyrics-api.boidu.dev")

        assertTrue(request.url.contains("/getLyrics?"))
        assertTrue(request.url.contains("s=Night%20Drive"))
        assertTrue(request.url.contains("a=The%20Comets"))
        assertTrue(request.url.contains("d=200"))
        assertTrue(request.url.contains("al=Late%20Roads"))
        assertTrue(hit.wordSynced)
        assertEquals("BetterLyrics", hit.source)
        assertEquals("https://lyrics-api.boidu.dev/", hit.attribution?.url)
    }

    @Test
    fun `betterlyrics parses raw TTML without requiring response metadata`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyrics-api.boidu.dev",
            """<tt><body><div><p begin="1.0" end="3.0"><span begin="1.0" end="2.0">Night Drive</span></p></div></body></tt>""",
        )

        val hit = BetterLyricsProvider(http).search(query).single()

        assertEquals(query.title, hit.title)
        assertEquals(query.artist, hit.artist)
        assertTrue(hit.wordSynced)
    }

    @Test
    fun `lyricsplus keeps API word timing from its structured response`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyricsplus.prjktla.my.id",
            """{"lyrics":[{"time":1000,"duration":2000,"text":"Night drive","syllabus":[{"time":1000,"duration":500,"text":"Night "},{"time":1500,"duration":1000,"text":"drive"}]}]}""",
        )

        val hit = LyricsPlusProvider(http).search(query.copy(isrc = "USUG11904206")).single()

        assertEquals("LyricsPlus", hit.source)
        assertEquals("https://lyricsplus.prjktla.my.id/", hit.attribution?.url)
        assertEquals("Night drive", hit.lines.single().text)
        assertEquals(listOf("Night", "drive"), hit.lines.single().words.map { it.text })
        assertTrue(hit.wordSynced)
        assertTrue(http.urls().any { it.contains("/v2/lyrics/get?") && it.contains("isrc=USUG11904206") })
    }

    @Test
    fun `unison rejects unsuccessful envelopes and does not parse their data`() = runTest {
        val http = FakeHttp().apply {
            answer(
                "unison.boidu.dev",
                """{"success":false,"data":{"song":"Night Drive","artist":"The Comets","format":"lrc","syncType":"linesync","lyrics":"[00:01.00]Not a result"}}""",
            )
        }

        assertTrue(UnisonProvider(http).search(query).isEmpty())
    }

    @Test
    fun `unison plain sync type becomes untimed lines`() = runTest {
        val http = FakeHttp().apply {
            answer(
                "unison.boidu.dev",
                """{"success":true,"data":{"song":"Night Drive","artist":"The Comets","format":"lrc","syncType":"plain","lyrics":"First line\\nSecond line"}}""",
            )
        }

        val hit = UnisonProvider(http).search(query).single()

        assertTrue(hit.lines.isEmpty())
        assertEquals(listOf("First line", "Second line"), hit.plain.lines())
    }

    @Test
    fun `unison LRC response follows BitChord host and the declared sync type`() = runTest {
        val http = FakeHttp()
        http.answer(
            "unison.boidu.dev",
            """{"success":true,"data":{"format":"lrc","syncType":"linesync","lyrics":"[00:01.00]Night drive\n[00:03.00]Empty road"}}""",
        )

        val hit = UnisonProvider(http).search(query).single()

        assertEquals("Unison", hit.source)
        assertEquals(2, hit.lines.size)
        assertFalse(hit.wordSynced)
        assertEquals(1_000L, hit.lines.first().startMs)
        assertEquals("https://unison.boidu.dev", hit.attribution?.url)
        assertTrue(http.urls().single().contains("https://unison.boidu.dev/lyrics?"))
        assertTrue(http.urls().single().contains("album=Late%20Roads"))
        assertTrue(http.urls().single().contains("duration=200"))
    }
}
