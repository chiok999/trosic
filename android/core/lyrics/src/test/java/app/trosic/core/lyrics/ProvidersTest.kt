package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `lrclib tries exact get first with title artist and duration`() = runTest {
        val http = FakeHttp().apply { answer("/api/get", "{}") }

        LrcLibProvider(http).search(query)

        val request = http.requestTo("/api/get")
        assertTrue(request.url.startsWith("https://lrclib.net/api/get?"))
        assertTrue(request.url.contains("track_name=Night%20Drive"))
        assertTrue(request.url.contains("artist_name=The%20Comets"))
        assertTrue(request.url.contains("duration=200"))
        assertFalse(request.url.contains("album_name"))
        assertEquals(LYRICS_USER_AGENT, request.headers["User-Agent"])
        assertEquals(listOf(request.url, "https://lrclib.net/api/search?track_name=Night%20Drive&artist_name=The%20Comets"), http.urls())
    }

    @Test
    fun `lrclib exact synced lyrics return without fuzzy fallback`() = runTest {
        val http = FakeHttp().apply {
            answer(
                "/api/get",
                """{"trackName":"Night Drive","artistName":"The Comets","albumName":"Late Roads","duration":200,"syncedLyrics":"[00:01.00]Headlights\n[00:04.50]Empty road"}""",
            )
        }

        val hit = LrcLibProvider(http).search(query).single()

        assertEquals("LRCLIB", hit.source)
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals("Late Roads", hit.album)
        assertEquals(200_000L, hit.durationMs)
        assertEquals(2, hit.lines.size)
        assertEquals(1_000L, hit.lines.first().startMs)
        assertEquals(1, http.urls().size)
    }

    @Test
    fun `lrclib falls back to the closest search result that has synced lyrics`() = runTest {
        val http = FakeHttp().apply {
            answer("/api/get", "{}")
            answer(
                "/api/search",
                """[{"trackName":"Night Drive","artistName":"The Comets","duration":230,"syncedLyrics":"[00:01.00]Wrong cut"},{"trackName":"Night Drive","artistName":"The Comets","duration":201,"syncedLyrics":"[00:02.00]Right cut"},{"trackName":"Night Drive","duration":200,"plainLyrics":"plain only"}]""",
            )
        }

        val hit = LrcLibProvider(http).search(query).single()

        assertEquals("Right cut", hit.lines.single().text)
        assertTrue(http.urls().first().contains("/api/get?"))
        assertTrue(http.urls().last().contains("/api/search?"))
        assertFalse(http.urls().last().contains("duration="))
    }

    @Test
    fun `lrclib strips title and artist noise before querying`() = runTest {
        val http = FakeHttp().apply {
            answer("/api/get", "{}")
            answer("/api/search", "[]")
        }

        LrcLibProvider(http).search(
            query.copy(title = "Night Drive (Official Video)", artist = "The Comets (Official Audio)"),
        )

        assertTrue(http.urls().first().contains("track_name=Night%20Drive"))
        assertTrue(http.urls().first().contains("artist_name=The%20Comets"))
    }

    @Test
    fun `an lrclib exact duration with a fraction is converted to milliseconds`() = runTest {
        val http = FakeHttp().apply {
            answer("/api/get", """{"trackName":"Night Drive","duration":193.5,"syncedLyrics":"[00:01.00]Line"}""")
        }

        assertEquals(193_500L, LrcLibProvider(http).search(query).single().durationMs)
    }

    @Test
    fun `an lrclib host failure is an empty answer`() = runTest {
        val http = FakeHttp().apply { fail("/api/get", 429) }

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
    fun `netease does not fetch lyrics for a wrong title or artist candidate`() = runTest {
        val http = FakeHttp().apply {
            answer(
                "/api/search/get",
                """{"result":{"songs":[{"id":8,"name":"Different Song","duration":200000,"artists":[{"name":"Another Artist"}] }]}}""",
            )
        }

        assertTrue(NeteaseProvider(http).search(query).isEmpty())
        assertTrue(http.urlsTo("/api/song/lyric/v1").isEmpty())
    }

    @Test
    fun `netease prefers the word-timed sheet over the plain one`() = runTest {
        val http = FakeHttp()
        http.answer(
            "/api/search/get",
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000,"artists":[{"name":"The Comets"}]}]}}""",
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
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000,"artists":[{"name":"The Comets"}]}]}}""",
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
            """{"result":{"songs":[{"id":9,"name":"Night Drive","duration":200000,"artists":[{"name":"The Comets"}]}]}}""",
        )
        http.answer("/api/song/lyric/v1", """{"lrc":{"lyric":""}}""")

        assertTrue(NeteaseProvider(http).search(query).isEmpty())
    }

    // --------------------------------------------------------------------------- KuGou

    private fun kugouSongSearch(vararg songs: Pair<String, Int>): String {
        val entries = songs.joinToString(",") { (hash, duration) ->
            """{"hash":"$hash","duration":$duration}"""
        }
        return """{"data":{"info":[$entries]}}"""
    }

    private fun kugouCandidates(vararg candidates: Pair<String, String>): String {
        val entries = candidates.joinToString(",") { (id, key) ->
            """{"id":"$id","accesskey":"$key"}"""
        }
        return """{"candidates":[$entries]}"""
    }

    private fun kugouDownload(lrc: String) =
        """{"content":"${java.util.Base64.getEncoder().encodeToString(lrc.toByteArray())}"}"""

    @Test
    fun `kugou follows song search lyric candidate and base64 LRC download`() = runTest {
        val http = FakeHttp().apply {
            answer("mobileservice.kugou.com", kugouSongSearch("fingerprint" to 200))
            answer("lyrics.kugou.com/search", kugouCandidates("7" to "key"))
            answer("lyrics.kugou.com/download", kugouDownload("[00:01.00]Headlights\n[03:10.00]Empty road"))
        }

        val hit = KugouProvider(http).search(query).single()

        assertEquals("KuGou", hit.source)
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals(2, hit.lines.size)
        assertFalse(hit.wordSynced)
        assertTrue(http.urls()[0].contains("/api/v3/search/song?"))
        assertTrue(http.urls()[0].contains("keyword=Night%20Drive%20-%20The%20Comets%20Late%20Roads"))
        assertTrue(http.urls()[1].contains("/search?ver=1&man=yes&client=pc&hash=fingerprint"))
        assertTrue(http.urls()[2].contains("/download?fmt=lrc&charset=utf8&client=pc&ver=1&id=7&accesskey=key"))
    }

    @Test
    fun `kugou checks hashes in duration order and then tries keyword fallback`() = runTest {
        val http = FakeHttp().apply {
            answer("mobileservice.kugou.com", kugouSongSearch("nearest" to 200, "within" to 195, "too-far" to 210))
            answer("lyrics.kugou.com/search", """{"candidates":[]}""")
        }

        assertTrue(KugouProvider(http).search(query).isEmpty())

        val searches = http.urlsTo("lyrics.kugou.com/search")
        assertEquals(3, searches.size)
        assertTrue(searches[0].contains("hash=nearest"))
        assertTrue(searches[1].contains("hash=within"))
        assertTrue(searches[2].contains("keyword=Night%20Drive%20-%20The%20Comets%20Late%20Roads"))
        assertTrue(searches[2].contains("duration=200000"))
    }

    @Test
    fun `kugou falls back to keyword lyric search when song search has no usable hash`() = runTest {
        val http = FakeHttp().apply {
            answer("mobileservice.kugou.com", """{"data":{"info":[]}}""")
            answer("lyrics.kugou.com/search", kugouCandidates("9" to "fallback-key"))
            answer("lyrics.kugou.com/download", kugouDownload("[00:01.00]Fallback line"))
        }

        val hit = KugouProvider(http).search(query).single()

        assertTrue(http.urls()[1].contains("keyword=Night%20Drive%20-%20The%20Comets%20Late%20Roads"))
        assertEquals("Fallback line", hit.lines.single().text)
    }

    @Test
    fun `an unreadable kugou base64 download is an empty answer`() = runTest {
        val http = FakeHttp().apply {
            answer("mobileservice.kugou.com", kugouSongSearch("fingerprint" to 200))
            answer("lyrics.kugou.com/search", kugouCandidates("7" to "key"))
            answer("lyrics.kugou.com/download", """{"content":"not base64!!"}""")
        }

        assertTrue(KugouProvider(http).search(query).isEmpty())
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
