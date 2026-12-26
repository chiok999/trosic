package app.trosic.core.lyrics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcRedProviderTest {
    private val bohemianSearch = """
        {"hits":[
        {"isrc":"GBUM71100986","title":"Bohemian Rhapsody (Operatic Section / 2011 A Cappella Mix)","artist":"Queen","duration":64.969},
        {"isrc":"GBUM71029604","title":"Bohemian Rhapsody (Remastered 2011)","artist":"Queen","album":"A Night at the Opera","duration":356.52},
        {"isrc":"GBCEG0100046","title":"Bohemian Rhapsody (Live)","artist":"Queen","album":"Live Killers","duration":352.04}
        ],"next":"p24"}
    """.trimIndent()

    private val tumHiHoSearch = """
        {"hits":[
        {"isrc":"INS181303031","title":"Tum Hi Ho (From \"Aashiqui 2\")","artist":"Arijit Singh","album":"Aashiqui 2","duration":261.974},
        {"isrc":"INS181303860","title":"Tum Hi Ho (Remix)","artist":"Arijit Singh","duration":237.338},
        {"isrc":"GB8KE2422340","title":"Tum Hi Ho","artist":"Imazee","duration":163.699}
        ],"next":null}
    """.trimIndent()

    // Recorded TTML excerpt used by BitChord's LrcRedTest for ISRC USUG11904206. Keep the
    // namespaces, metadata, timings, and background lane intact.
    private val recordedTtml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal"
         xmlns:ttm="http://www.w3.org/ns/ttml#metadata" lrc:timing="Word" xml:lang="en"><head><metadata>
        <ttm:agent type="person" xml:id="v1"><ttm:name type="full">Vocal 1</ttm:name></ttm:agent>
        <sourceMetadata xmlns="http://lrc.red/lyric-ttml-internal"><translations/>
        <audio lyricOffset="1.115" role="spatial"/></sourceMetadata></metadata></head><body dur="3:20.046">
        <div begin="2:19.610" end="2:23.809" lrc:songPart="Verse"><p begin="2:19.610" end="2:23.809" lrc:key="L27" ttm:agent="v1"><span begin="2:19.610" end="2:19.899">I'm</span> <span begin="2:19.899" end="2:20.059">just</span> <span begin="2:20.059" end="2:20.353">calling</span> <span begin="2:20.353" end="2:20.726">back</span> <span begin="2:20.726" end="2:20.906">to</span> <span begin="2:20.906" end="2:21.228">let</span> <span begin="2:21.228" end="2:21.445">you</span> <span begin="2:21.445" end="2:22.261">know</span> <span ttm:role="x-bg"><span begin="2:21.720" end="2:22.154">(Back</span> <span begin="2:22.154" end="2:22.295">to</span> <span begin="2:22.295" end="2:22.706">let</span> <span begin="2:22.706" end="2:22.889">you</span> <span begin="2:22.889" end="2:23.809">know)</span></span></p></div>
        </body></tt>
    """.trimIndent()

    private val minimalTtml = """
        <tt><body><div><p begin="1.0" end="3.0">
            <span begin="1.0" end="1.5">Example</span>
        </p></div></body></tt>
    """.trimIndent()

    @Test
    fun `search selects the matching recording before fetching its validated ISRC document`() = runTest {
        val http = FakeHttp().apply {
            answer("/search.json", bohemianSearch)
            answer("/s/GBUM71029604.ttml", minimalTtml)
        }
        val query = LyricsQuery("Bohemian Rhapsody", "Queen", durationMs = 355_000L)

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals(
            "https://lrc.red/search.json?q=Bohemian%20Rhapsody%20Queen",
            http.requestTo("/search.json").url,
        )
        assertEquals("https://lrc.red/s/GBUM71029604.ttml", http.urls().last())
        assertEquals("Bohemian Rhapsody (Remastered 2011)", hit.title)
        assertTrue(hit.wordSynced)
    }

    @Test
    fun `a known ISRC goes straight to its validated document`() = runTest {
        val http = FakeHttp().apply {
            answer("/s/USUG11904206.ttml", recordedTtml)
        }
        val query = LyricsQuery(
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_000L,
            isrc = " usug11904206 ",
        )

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals(listOf("https://lrc.red/s/USUG11904206.ttml"), http.urls())
        assertEquals("Blinding Lights", hit.title)
        assertTrue(hit.wordSynced)
    }

    @Test
    fun `a valid ISRC is tried even when the text metadata is empty`() = runTest {
        val http = FakeHttp().apply {
            answer("/s/USUG11904206.ttml", recordedTtml)
        }

        val hit = LrcRedProvider(http).search(LyricsQuery(title = "", artist = "", isrc = "USUG11904206"))
            .single()

        assertEquals(listOf("https://lrc.red/s/USUG11904206.ttml"), http.urls())
        assertEquals("", hit.title)
    }

    @Test
    fun `shared artist and soundtrack suffix pass while wrong recording candidates do not`() = runTest {
        val http = FakeHttp().apply {
            answer("/search.json", tumHiHoSearch)
            answer("/s/INS181303031.ttml", minimalTtml)
        }
        val query = LyricsQuery("Tum Hi Ho", "Mithoon, Arijit Singh", durationMs = 262_000L)

        val hit = LrcRedProvider(http).search(query).single()

        assertEquals("INS181303031", http.urls().last().substringAfter("/s/").substringBefore(".ttml"))
        assertEquals("Arijit Singh", hit.artist)
    }

    @Test
    fun `wrong version artist and duration do not cause a sheet request`() = runTest {
        val http = FakeHttp().apply {
            answer(
                "/search.json",
                """{"hits":[
                    {"isrc":"GBCEG0100046","title":"Bohemian Rhapsody (Live)","artist":"Queen","duration":352.04},
                    {"isrc":"GB8KE2422340","title":"Bohemian Rhapsody","artist":"Imazee","duration":355.0}
                ]}""",
            )
        }

        val result = LrcRedProvider(http).search(
            LyricsQuery("Bohemian Rhapsody", "Queen", durationMs = 355_000L),
        )

        assertTrue(result.isEmpty())
        assertEquals(1, http.urlsTo("/search.json").size)
        assertTrue(http.urls().none { it.endsWith(".ttml") })
    }

    @Test
    fun `only a well formed ISRC becomes a document path`() {
        assertEquals(
            "https://lrc.red/s/GBUM71029604.ttml",
            LrcRedProvider.documentUrl(" gbum71029604 "),
        )
        assertNull(LrcRedProvider.documentUrl("../search.json?q=x"))
        assertNull(LrcRedProvider.documentUrl(""))
    }
}
