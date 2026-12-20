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
    fun `lrc red checks recording metadata and parses Apple TTML word timing`() = runTest {
        val http = FakeHttp()
        http.answer(
            "search.json",
            """{"hits":[{"isrc":"USABC1234567","title":"Night Drive","artist":"The Comets","album":"Late Roads","duration":200.0}]}""",
        )
        http.answer(
            "USABC1234567.ttml",
            """<tt><body><div><p begin="1.0" end="3.0"><span begin="1.0" end="1.5">Night </span><span begin="1.5" end="2.0">drive</span></p></div></body></tt>""",
        )

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals("lrc.red", hit.source)
        assertEquals("Night Drive", hit.title)
        assertTrue(hit.wordSynced)
        assertEquals("https://lrc.red/s/USABC1234567.ttml", http.urls().last())
    }

    @Test
    fun `lrc red rejects a different recording instead of trusting search rank`() = runTest {
        val http = FakeHttp()
        http.answer(
            "search.json",
            """{"hits":[{"isrc":"USABC1234567","title":"Night Drive (Live)","artist":"The Comets","duration":200.0}]}""",
        )

        assertTrue(LrcRedProvider(http).search(query).isEmpty())
        assertEquals(1, http.requests.size)
    }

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
    fun `betterlyrics rejects returned metadata for a different title`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyrics-api.boidu.dev",
            """{"title":"Night Drive (Live)","artist":"The Comets","lyrics":"[00:01.00]Live version"}""",
        )

        assertTrue(BetterLyricsProvider(http).search(query).isEmpty())
    }

    @Test
    fun `lyricsplus keeps API word timing from its structured response`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyricsplus.prjktla.my.id",
            """{"title":"Night Drive","artist":"The Comets","duration":200,"lyrics":[{"time":1000,"duration":2000,"text":"Night drive","syllabus":[{"time":1000,"duration":500,"text":"Night "},{"time":1500,"duration":1000,"text":"drive"}]}]}""",
        )

        val hit = LyricsPlusProvider(http).search(query).single()

        assertEquals("LyricsPlus", hit.source)
        assertEquals("https://lyricsplus.prjktla.my.id/", hit.attribution?.url)
        assertEquals("Night drive", hit.lines.single().text)
        assertTrue(hit.wordSynced)
        assertTrue(http.urls().any { it.contains("/v2/lyrics/get?") })
    }

    @Test
    fun `unison LRC response is line synced and keeps the matched title`() = runTest {
        val http = FakeHttp()
        http.answer(
            "unison.betterlyrics.org",
            """{"success":true,"data":{"videoId":"unison-track","song":"Night Drive","artist":"The Comets","format":"lrc","syncType":"linesync","lyrics":"[00:01.00]Night drive\n[00:03.00]Empty road","submitter":{"keyId":"listener-1","displayName":"Listener"}}}""",
        )

        val hit = UnisonProvider(http).search(query).single()

        assertEquals("Unison", hit.source)
        assertEquals(2, hit.lines.size)
        assertFalse(hit.wordSynced)
        assertEquals(1_000L, hit.lines.first().startMs)
        assertEquals("https://unison.betterlyrics.org/song/unison-track", hit.attribution?.url)
        assertEquals("Listener", hit.attribution?.contributorName)
        assertEquals("https://unison.betterlyrics.org/curator/listener-1", hit.attribution?.contributorUrl)
    }
}
