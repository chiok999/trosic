package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What each provider asks for and what it makes of the answer.
 *
 * Every test runs against [FakeHttp], so what is really being pinned is the part that breaks
 * silently: the URL and its parameters, which field of the answer becomes the sheet, and the
 * cases where "the host said no" has to read as an empty answer rather than as a failure.
 */
class ProvidersTest {

    private val query = LyricsQuery(
        title = "Night Drive",
        artist = "The Comets",
        album = "Late Roads",
        durationMs = 200_000L,
        trackId = "3135556",
    )

    // --------------------------------------------------------------------------- LRCLIB

    @Test
    fun `lrclib is asked for the title, artist, album and length`() = runTest {
        val http = FakeHttp()
        http.answer("lrclib.net", "[]")

        LrcLibProvider(http).search(query)

        val request = http.requestTo("lrclib.net")
        assertTrue(request.url, request.url.startsWith("https://lrclib.net/api/search?"))
        assertTrue(request.url, request.url.contains("track_name=Night%20Drive"))
        assertTrue(request.url, request.url.contains("artist_name=The%20Comets"))
        assertTrue(request.url, request.url.contains("album_name=Late%20Roads"))
        assertTrue(request.url, request.url.contains("duration=200"))
        assertEquals(LYRICS_USER_AGENT, request.headers["User-Agent"])
    }

    @Test
    fun `lrclib is not told about an album or a length it cannot use`() = runTest {
        val http = FakeHttp()
        http.answer("lrclib.net", "[]")

        LrcLibProvider(http).search(query.copy(album = "  ", durationMs = null))

        val url = http.requestTo("lrclib.net").url
        assertFalse(url, url.contains("album_name"))
        assertFalse(url, url.contains("duration="))
    }

    @Test
    fun `an lrclib synced sheet becomes lines and its plain sheet stays plain`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lrclib.net",
            """
            [{"trackName":"Night Drive","artistName":"The Comets","albumName":"Late Roads",
              "duration":200,
              "syncedLyrics":"[00:01.00]Headlights\n[00:04.50]Empty road",
              "plainLyrics":"Headlights\nEmpty road","instrumental":false}]
            """.trimIndent(),
        )

        val hit = LrcLibProvider(http).search(query).single()

        assertEquals("LRCLIB", hit.source)
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals("Late Roads", hit.album)
        assertEquals(200_000L, hit.durationMs)
        assertEquals(2, hit.lines.size)
        assertEquals(1000L, hit.lines[0].startMs)
        assertEquals("Headlights", hit.lines[0].text)
        assertEquals("Headlights\nEmpty road", hit.plain)
        assertFalse(hit.instrumental)
    }

    @Test
    fun `an lrclib length with a fraction is rounded, not dropped`() = runTest {
        val http = FakeHttp()
        http.answer("lrclib.net", """[{"trackName":"Night Drive","duration":193.5}]""")

        assertEquals(193_500L, LrcLibProvider(http).search(query).single().durationMs)
    }

    @Test
    fun `a host that says no is an empty answer, not a failure`() = runTest {
        val http = FakeHttp()
        http.fail("lrclib.net", 429)

        assertTrue(LrcLibProvider(http).search(query).isEmpty())
    }

    @Test
    fun `an lrclib answer that is not a list is an empty answer`() = runTest {
        val http = FakeHttp()
        http.answer("lrclib.net", """{"error":"rate limited"}""")

        assertTrue(LrcLibProvider(http).search(query).isEmpty())
    }

    // --------------------------------------------------------------------------- NetEase

    private val neteaseSearch = """
        {"result":{"songs":[
          {"id":1,"name":"Night Drive","duration":200000,"artists":[{"name":"The Comets"}],
           "album":{"name":"Late Roads"}},
          {"id":2,"name":"Night Drive (Live)","duration":350000,"artists":[{"name":"The Comets"}]},
          {"id":3,"name":"Night Drive","duration":201500,
           "artists":[{"name":"The Comets"},{"name":"A Guest"}]},
          {"id":4,"name":"Something Else","duration":120000,"artists":[{"name":"The Comets"}]},
          {"id":5,"name":"Night Drive","duration":198000,"artists":[{"name":"The Comets"}]}
        ]}}
    """.trimIndent()

    @Test
    fun `netease asks for the three songs whose length is closest`() = runTest {
        val http = FakeHttp()
        http.answer("/api/search/get", neteaseSearch)
        http.answer("/api/song/lyric/v1", """{"lrc":{"lyric":"[00:01.00]Headlights"}}""")

        val hits = NeteaseProvider(http).search(query)

        // 200000, 201500 and 198000 are the three nearest to 200 s; the live cut and the other
        // song are not worth a request. A set, because the three are asked concurrently.
        val asked = http.urlsTo("/api/song/lyric/v1")
            .map { it.substringAfter("id=").substringBefore('&') }
        assertEquals(setOf("1", "3", "5"), asked.toSet())
        assertEquals(3, hits.size)
        assertEquals("NetEase", hits[0].source)
        assertEquals("The Comets", hits[0].artist)
    }

    @Test
    fun `netease prefers the word-timed sheet over the plain one`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/api/search/get",
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000}]}}""",
        )
        http.answer(
            "/api/song/lyric/v1",
            """{"lrc":{"lyric":"[00:01.00]Headlights on"},
                "yrc":{"lyric":"[1000,2000](0,600,0)Head(600,700,0)lights(1300,700,0) on"}}""",
        )

        val hit = NeteaseProvider(http).search(query).single()

        assertTrue(hit.wordSynced)
        assertEquals(1, hit.lines.size)
        assertEquals("Headlights on", hit.lines[0].text)
        val words = hit.lines[0].words
        assertEquals(3, words.size)
        assertEquals(1000L, words[0].startMs)
        assertEquals(1600L, words[0].endMs)
        assertEquals("Head", words[0].text)
    }

    @Test
    fun `netease reads the writing credits out of the sheet`() {
        val sheet = """
            [00:00.00]Night Drive
            {"c":[{"tx":"作词: A One / B Two"}]}
            {"c":[{"tx":"作曲：C Three"}]}
            {"c":[{"tx":"编曲: Not A Writer"}]}
            {"c":[{"tx":"no colon here"}]}
        """.trimIndent()

        assertEquals(listOf("A One", "B Two", "C Three"), NeteaseProvider(FakeHttp()).writersOf(sheet))
    }

    @Test
    fun `the netease pure music flag makes an instrumental`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/api/search/get",
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000}]}}""",
        )
        http.answer(
            "/api/song/lyric/v1",
            """{"pureMusic":true,"lrc":{"lyric":"[00:01.00]Headlights"}}""",
        )

        val hit = NeteaseProvider(http).search(query).single()

        assertTrue(hit.instrumental)
        assertTrue(hit.lines.isEmpty())
        assertEquals(2, grade(hit, query))
    }

    @Test
    fun `a netease song with no verse at all is not a hit`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/api/search/get",
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000}]}}""",
        )
        http.answer("/api/song/lyric/v1", """{"lrc":{"lyric":""}}""")

        assertTrue(NeteaseProvider(http).search(query).isEmpty())
    }

    // --------------------------------------------------------------------------- KuGou

    /**
     * A KuGou search answer for songs of the given lengths in seconds.
     *
     * Built by concatenation rather than as one raw string: Kotlin's raw strings cannot nest, so
     * a `"""` inside a `"""` ends the outer one.
     */
    private fun kugouSearch(vararg seconds: Long, album: String = "Late Roads"): String {
        val songs = seconds.mapIndexed { index, length ->
            "{\"hash\":\"hash$index\",\"songname\":\"Night Drive\",\"singername\":\"The Comets\"," +
                "\"album_name\":\"$album\",\"duration\":$length}"
        }.joinToString(",")
        return "{\"data\":{\"info\":[$songs]}}"
    }

    @Test
    fun `kugou unpacks a word-timed sheet out of the download`() = runTest {
        val http = FakeHttp()
        http.answer("/api/v3/search/song", kugouSearch(200))
        http.answer("lyrics.kugou.com/search", """{"candidates":[{"id":7,"accesskey":"key","krctype":2}]}""")
        http.answer(
            "lyrics.kugou.com/download",
            "{\"content\":\"" + packKrc("[1000,2000]<0,600,0>Head<600,700,0>lights") + "\"}",
        )

        val hit = KugouProvider(http).search(query).single()

        assertEquals("KuGou", hit.source)
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals("Late Roads", hit.album)
        assertEquals(200_000L, hit.durationMs)
        assertTrue(hit.wordSynced)
        assertEquals("Headlights", hit.lines[0].text)
        assertEquals(1000L, hit.lines[0].words[0].startMs)
        assertEquals("Head", hit.lines[0].words[0].text)
        assertEquals("lights", hit.lines[0].words[1].text)
    }

    @Test
    fun `kugou asks for the word-timed sheet first and stops at two`() = runTest {
        val http = FakeHttp()
        http.answer("/api/v3/search/song", kugouSearch(200))
        http.answer(
            "lyrics.kugou.com/search",
            """{"candidates":[{"id":1,"accesskey":"a","krctype":1},
                              {"id":2,"accesskey":"b","krctype":2},
                              {"id":3,"accesskey":"c","krctype":2},
                              {"id":4,"accesskey":"d","krctype":1}]}""",
        )
        http.answer(
            "lyrics.kugou.com/download",
            "{\"content\":\"" + packKrc("[1000,500]<0,500,0>Word") + "\"}",
        )

        KugouProvider(http).search(query)

        // krctype 2 is the word-timed sheet, and two downloads per song is the limit. The two
        // are fetched one after the other, so the order here is ours to assert.
        val ids = http.urlsTo("lyrics.kugou.com/download").map { it.substringAfter("id=").substringBefore('&') }
        assertEquals(listOf("2", "3"), ids)
    }

    @Test
    fun `an unreadable kugou sheet is skipped, not fatal`() = runTest {
        val http = FakeHttp()
        http.answer("/api/v3/search/song", kugouSearch(200))
        http.answer("lyrics.kugou.com/search", """{"candidates":[{"id":7,"accesskey":"key","krctype":2}]}""")
        http.answer("lyrics.kugou.com/download", """{"content":"not base64 at all!!"}""")

        assertTrue(KugouProvider(http).search(query).isEmpty())
    }

    @Test
    fun `kugou only asks about the songs whose length is closest`() = runTest {
        val http = FakeHttp()
        http.answer("/api/v3/search/song", kugouSearch(200, 210, 190, 195, 900))
        http.answer("lyrics.kugou.com/search", """{"candidates":[]}""")

        KugouProvider(http).search(query)

        val asked = http.urlsTo("lyrics.kugou.com/search")
            .map { it.substringAfter("duration=").toLong() }.toSet()
        // Four songs is the limit, and the 900 s cut is the one left out.
        assertEquals(setOf(200_000L, 210_000L, 190_000L, 195_000L), asked)
    }

    @Test
    fun `an empty album name is not reported as an album`() = runTest {
        val http = FakeHttp()
        http.answer("/api/v3/search/song", kugouSearch(200, album = ""))
        http.answer("lyrics.kugou.com/search", """{"candidates":[{"id":7,"accesskey":"k","krctype":2}]}""")
        http.answer(
            "lyrics.kugou.com/download",
            "{\"content\":\"" + packKrc("[1000,500]<0,500,0>Word") + "\"}",
        )

        assertNull(KugouProvider(http).search(query).single().album)
    }

    // --------------------------------------------------------------------------- Deezer

    @Test
    fun `a deezer sheet becomes a hit carrying the query's own metadata`() = runTest {
        val http = FakeHttp()
        http.answer("auth.deezer.com", """{"jwt":"the-jwt"}""")
        http.answer(
            "pipe.deezer.com",
            """{"data":{"track":{"id":"3135556","lyrics":{
                 "writers":"Somebody",
                 "text":"Headlights",
                 "synchronizedLines":[{"line":" Headlights ","milliseconds":1000,"duration":2000}]}}}}""",
        )

        val hit = DeezerProvider(DeezerApi(http)).search(query).single()

        assertEquals("Deezer", hit.source)
        assertEquals(100, hit.trust)
        // The sheet is the app's own, so its metadata is the query's rather than the answer's.
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals("Late Roads", hit.album)
        assertEquals(200_000L, hit.durationMs)
        assertEquals(1, hit.lines.size)
        assertEquals(1000L, hit.lines[0].startMs)
        assertEquals(3000L, hit.lines[0].endMs)
        assertEquals("Headlights", hit.lines[0].text)
        assertEquals("Headlights", hit.plain)
        assertEquals(listOf("Somebody"), hit.writers)
    }

    @Test
    fun `deezer is not asked without a track id`() = runTest {
        val http = FakeHttp()

        assertTrue(DeezerProvider(DeezerApi(http)).search(query.copy(trackId = null)).isEmpty())
        assertTrue(http.urls().isEmpty())
    }

    @Test
    fun `a track deezer has no lyrics for is an empty answer`() = runTest {
        val http = FakeHttp()
        http.answer("auth.deezer.com", """{"jwt":"the-jwt"}""")
        http.answer("pipe.deezer.com", """{"data":{"track":{"id":"3135556","lyrics":null}}}""")
        http.answer("gw-light.php", """{"results":{"LYRICS_TEXT":null}}""")

        assertTrue(DeezerProvider(DeezerApi(http)).search(query).isEmpty())
    }
}
