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
    fun `lrc red follows BitChord search json ISRC and TTML flow`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/search.json",
            """{"hits":[
                {"isrc":"GBUM71100986","title":"Bohemian Rhapsody (Operatic Section / 2011 A Cappella Mix)","artist":"Queen","duration":64.969},
                {"isrc":"GBUM71029604","title":"Bohemian Rhapsody (Remastered 2011)","artist":"Queen","album":"A Night at the Opera","duration":356.52},
                {"isrc":"GBCEG0100046","title":"Bohemian Rhapsody (Live)","artist":"Queen","duration":352.04}
            ],"next":"p24"}""",
        )
        http.answer(
            "/s/GBUM71029604.ttml",
            """<tt><body><div><p begin="1.0" end="3.0"><span begin="1.0" end="1.5">Bohemian </span><span begin="1.5" end="2.0">Rhapsody</span></p></div></body></tt>""",
        )
        val query = LyricsQuery("Bohemian Rhapsody", "Queen", durationMs = 355_000L)

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals("lrc.red", hit.source)
        assertEquals("GBUM71029604", http.urls().last().substringAfter("/s/").substringBefore(".ttml"))
        assertEquals("Bohemian Rhapsody (Remastered 2011)", hit.title)
        assertTrue(hit.wordSynced)
        assertTrue(http.requestTo("/search.json").url.contains("q=Bohemian%20Rhapsody%20Queen"))
    }

    @Test
    fun `lrc red accepts shared credited artist and soundtrack suffix in the captured search shape`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/search.json",
            """{"hits":[
                {"isrc":"INS181303031","title":"Tum Hi Ho (From \"Aashiqui 2\")","artist":"Arijit Singh","album":"Aashiqui 2","duration":261.974},
                {"isrc":"INS181303860","title":"Tum Hi Ho (Remix)","artist":"Arijit Singh","duration":237.338},
                {"isrc":"GB8KE2422340","title":"Tum Hi Ho","artist":"Imazee","duration":163.699}
            ],"next":null}""",
        )
        http.answer(
            "/s/INS181303031.ttml",
            """<tt><body><div><p begin="1.0" end="3.0">Tum Hi Ho</p></div></body></tt>""",
        )
        val query = LyricsQuery("Tum Hi Ho", "Mithoon, Arijit Singh", durationMs = 262_000L)

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals("INS181303031", http.urls().last().substringAfter("/s/").substringBefore(".ttml"))
        assertEquals("Arijit Singh", hit.artist)
    }

    @Test
    fun `lrc red rejects wrong artist version and duration before requesting a TTML document`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/search.json",
            """{"hits":[
                {"isrc":"GBCEG0100046","title":"Bohemian Rhapsody (Live)","artist":"Queen","duration":352.04},
                {"isrc":"GB8KE2422340","title":"Bohemian Rhapsody","artist":"Imazee","duration":355.0}
            ]}""",
        )
        val query = LyricsQuery("Bohemian Rhapsody", "Queen", durationMs = 355_000L)

        assertTrue(LrcRedProvider(http).search(query).isEmpty())
        assertEquals(1, http.urlsTo("/search.json").size)
        assertTrue(http.urls().none { it.endsWith(".ttml") })
    }

    @Test
    fun `lrc red never turns malformed ISRC values into document paths`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/search.json",
            """{"hits":[{"isrc":"../../search.json","title":"Night Drive","artist":"The Comets","duration":200.0}]}""",
        )

        assertTrue(LrcRedProvider(http).search(query).isEmpty())
        assertTrue(http.urls().none { "/s/" in it })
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
