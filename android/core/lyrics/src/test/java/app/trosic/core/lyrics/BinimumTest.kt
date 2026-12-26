package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Apple Music source.
 *
 * The part worth pinning is the choice between two sheets for the same song and the refusal to
 * fetch one insecurely. This is the most trusted provider in the list, so a mistake here does not
 * show up as a missing sheet - it shows up as the wrong sheet winning.
 */
class BinimumTest {

    private val query = LyricsQuery(
        title = "Night Drive",
        artist = "The Comets",
        album = "Late Roads",
        durationMs = 200_000L,
    )

    private val timedSheet = """
        <tt xmlns="http://www.w3.org/ns/ttml">
          <body><div>
            <p begin="00:01.000" end="00:02.000">
              <span begin="00:01.000" end="00:01.500">Night</span><span begin="00:01.500" end="00:02.000"> drive</span>
            </p>
          </div></body>
        </tt>
    """.trimIndent()

    private val untimedSheet = """
        <tt xmlns="http://www.w3.org/ns/ttml">
          <body><div><p>Night drive</p></div></body>
        </tt>
    """.trimIndent()

    private fun catalog(vararg results: String) = """{"results":[${results.joinToString(",")}]}"""

    private fun result(timing: String, url: String) = """
        {"track_name":"Night Drive","artist_name":"The Comets","album_name":"Late Roads",
         "duration":200,"isrc":"USUG11904206","timing_type":"$timing","lyricsUrl":"$url"}
    """.trimIndent()

    @Test
    fun `it is the most trusted source in the list`() {
        val provider = BinimumProvider(FakeHttp())

        assertEquals("Apple Music", provider.name)
        assertEquals(180, provider.trust)
        // Above Deezer's own catalogue (100), which is the whole point: a syllable-timed sheet
        // from a different master still beats a line-timed one from the right one.
        assertTrue(provider.trust > DeezerProvider(DeezerApi(FakeHttp())).trust)
    }

    @Test
    fun `the first strict recording match is fetched without ranking timing_type`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyrics-api.binimum.org",
            catalog(result("line", "https://lyrics.example.com/line.ttml")),
        )
        http.answer("line.ttml", untimedSheet)

        val hits = BinimumProvider(http).search(query)

        assertEquals(1, http.urlsTo("line.ttml").size)
        assertTrue(hits.single().lines.isEmpty())
        assertEquals("Night drive", hits.single().plain)
    }

    @Test
    fun `the catalogue answer's own metadata is what comes back`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", catalog(result("syllable", "https://lyrics.example.com/s.ttml")))
        http.answer("s.ttml", timedSheet)

        val hit = BinimumProvider(http).search(query).single()

        assertEquals("Apple Music", hit.source)
        assertEquals(180, hit.trust)
        assertEquals("Night Drive", hit.title)
        assertEquals("The Comets", hit.artist)
        assertEquals("Late Roads", hit.album)
        assertEquals("https://lyrics-api.binimum.org/", hit.attribution?.url)
        // The catalogue reports seconds; the model speaks milliseconds.
        assertEquals(200_000L, hit.durationMs)
    }

    @Test
    fun `the identification request uses the supplied album and does not silently retry`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", """{"results":[]}""")

        assertTrue(BinimumProvider(http).search(query).isEmpty())

        val asked = http.urlsTo("lyrics-api.binimum.org")
        assertEquals(1, asked.size)
        assertTrue(asked.single().contains("album=Late%20Roads"))
    }

    @Test
    fun `a different title in catalogue metadata is rejected before fetching its sheet`() = runTest {
        val http = FakeHttp()
        http.answer(
            "lyrics-api.binimum.org",
            catalog(result("word", "https://lyrics.example.com/live.ttml").replace("Night Drive", "Night Drive (Live)")),
        )
        http.answer("live.ttml", timedSheet)

        assertTrue(BinimumProvider(http).search(query).isEmpty())
        assertTrue(http.urlsTo("live.ttml").isEmpty())
    }

    @Test
    fun `a sheet that is not served over https is never fetched`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", catalog(result("word", "http://insecure.example.com/s.ttml")))
        http.answer("insecure.example.com", timedSheet)

        val hits = BinimumProvider(http).search(query)

        assertTrue(hits.isEmpty())
        // The point is the request that was *not* made.
        assertTrue(http.urlsTo("insecure.example.com").isEmpty())
    }

    @Test
    fun `a sheet with no timing comes back as plain text rather than being dropped`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", catalog(result("line", "https://lyrics.example.com/s.ttml")))
        http.answer("s.ttml", untimedSheet)

        val hit = BinimumProvider(http).search(query).single()

        assertTrue(hit.lines.isEmpty())
        assertEquals("Night drive", hit.plain)
    }

    @Test
    fun `an empty catalogue is an empty answer`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", """{"results":[]}""")

        assertTrue(BinimumProvider(http).search(query).isEmpty())
    }

    @Test
    fun `a known ISRC is the only Binimum identification parameter`() = runTest {
        val http = FakeHttp().apply {
            answer("lyrics-api.binimum.org", catalog(result("word", "https://lyrics.example.com/s.ttml")))
            answer("s.ttml", timedSheet)
        }

        val hit = BinimumProvider(http).search(query.copy(isrc = "USUG11904206")).single()

        val request = http.requestTo("lyrics-api.binimum.org").url
        assertTrue(request.contains("isrc=USUG11904206"))
        assertTrue(!request.contains("track="))
        assertTrue(!request.contains("artist="))
        assertTrue(!request.contains("duration="))
        assertEquals("USUG11904206", hit.isrc)
    }

    @Test
    fun `an invalid ISRC is not sent as a recording lookup parameter`() = runTest {
        val http = FakeHttp().apply {
            answer("lyrics-api.binimum.org", catalog(result("word", "https://lyrics.example.com/s.ttml")))
            answer("s.ttml", timedSheet)
        }

        BinimumProvider(http).search(query.copy(isrc = "../USUG11904206")).single()

        val request = http.requestTo("lyrics-api.binimum.org").url
        assertTrue(request.contains("track=Night%20Drive"))
        assertTrue(!request.contains("isrc="))
    }

    @Test
    fun `a catalogue that says no is an empty answer, not a failure`() = runTest {
        val http = FakeHttp()
        http.fail("lyrics-api.binimum.org", 404)

        assertTrue(BinimumProvider(http).search(query).isEmpty())
    }

    @Test
    fun `the search asks for the title, artist, album and length`() = runTest {
        val http = FakeHttp()
        http.answer("lyrics-api.binimum.org", """{"results":[]}""")

        BinimumProvider(http).search(query)

        val request = http.requestTo("lyrics-api.binimum.org")
        assertTrue(request.url, request.url.startsWith("https://lyrics-api.binimum.org/?"))
        assertTrue(request.url, request.url.contains("track=Night%20Drive"))
        assertTrue(request.url, request.url.contains("artist=The%20Comets"))
        assertTrue(request.url, request.url.contains("duration=200"))
        assertEquals(LYRICS_USER_AGENT, request.headers["User-Agent"])
    }
}
