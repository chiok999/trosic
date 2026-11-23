package app.trosic.core.deezer

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two endpoints that serve lyrics, and the fallback between them.
 *
 * Most of what can go wrong here is invisible: a track with no lyrics is the common answer and
 * has to read as "nothing to show" rather than as a failure, a line with no duration is ordinary
 * and used to throw, and which of the two endpoints answered decides whether the sheet is
 * synchronised at all.
 */
class LyricsSheetTest {

    private fun api(http: FakeHttp): DeezerApi {
        val api = DeezerApi(http)
        api.arl = "arl-value"
        return api
    }

    // Every pipe call is preceded by the token call that feeds its Authorization header, so the
    // two are always queued together below.

    @Test
    fun `the pipe api's synchronised lines become a sheet`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("""{"jwt":"the-jwt"}""")
        http.enqueueBody(
            """
            {"data":{"track":{"id":"track-1","isExplicit":true,"lyrics":{
              "id":"lyrics-1",
              "copyright":"2011 Somebody",
              "writers":"Somebody, Else",
              "text":"plain first line\nplain second line",
              "synchronizedLines":[
                {"lrcTimestamp":"[00:01.20]","line":"  first line  ","milliseconds":1200,"duration":2400},
                {"lrcTimestamp":"[00:03.60]","line":"second line","milliseconds":3600}
              ]}}}}
            """.trimIndent(),
        )

        val sheet = api(http).lyricsFull("12345")

        assertEquals("lyrics-1", sheet.id)
        assertEquals("Somebody, Else", sheet.writers)
        assertEquals("2011 Somebody", sheet.copyright)
        assertEquals(true, sheet.isExplicit)
        assertEquals("plain first line\nplain second line", sheet.unsyncedLyrics)
        assertTrue(sheet.isLoaded)
        assertTrue(sheet.isSynced)
        assertEquals(2, sheet.syncedLyrics.size)
        assertEquals(1200L, sheet.syncedLyrics[0].offsetMs)
        assertEquals(2400L, sheet.syncedLyrics[0].durationMs)
        assertEquals("  first line  ", sheet.syncedLyrics[0].text)
        // A line that runs until the next one starts carries no duration of its own.
        assertNull(sheet.syncedLyrics[1].durationMs)
        assertEquals("[00:03.60]", sheet.syncedLyrics[1].lrcTimestamp)

        val pipe = http.request(1)
        assertEquals("https://pipe.deezer.com/api/", pipe.url)
        assertEquals("Bearer the-jwt", pipe.headers["Authorization"])
        assertTrue(pipe.body!!.contains("\"operationName\":\"SynchronizedTrackLyrics\""))
        assertTrue(pipe.body!!.contains("\"trackId\":\"12345\""))
        assertTrue(pipe.body!!.contains("query SynchronizedTrackLyrics(\$trackId: String!)"))
    }

    @Test
    fun `a track with no lyrics falls through to the legacy gateway`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("""{"jwt":"the-jwt"}""")
        http.enqueueBody("""{"data":{"track":{"id":"track-1","lyrics":null}}}""")
        http.enqueueResults(
            """{"LYRICS_ID":"77","LYRICS_WRITERS":"Nobody","LYRICS_TEXT":"just the words"}""",
        )

        val sheet = api(http).lyrics("12345")

        assertNull(sheet.errorMessage)
        assertTrue(sheet.isLoaded)
        assertFalse(sheet.isSynced)
        assertEquals("just the words", sheet.unsyncedLyrics)
        assertEquals("Nobody", sheet.writers)
        assertEquals("song.getLyrics", http.methodOf(2))
    }

    @Test
    fun `the legacy sheet drops a line with no time to be drawn against`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("""{"jwt":"the-jwt"}""")
        http.enqueueBody("""{"data":{"track":{"lyrics":null}}}""")
        http.enqueueResults(
            """{"LYRICS_TEXT":"words","LYRICS_SYNC_JSON":[
                 {"line":"timed","milliseconds":1000,"duration":500},
                 {"line":"untimed"},
                 {"milliseconds":2000,"duration":500}
               ]}""",
        )

        val sheet = api(http).lyrics("1")

        assertEquals(1, sheet.syncedLyrics.size)
        assertEquals("timed", sheet.syncedLyrics[0].text)
        // One line is not a synchronised sheet, whatever it arrived in.
        assertFalse(sheet.isSynced)
    }

    @Test
    fun `both endpoints refusing reports the pipe's reason`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("""{"jwt":"the-jwt"}""")
        http.enqueueBody("""{"errors":[{"message":"track not found"}]}""")
        http.enqueueResults("{}", error = """[{"DATA_ERROR":"No lyrics"}]""")

        val sheet = api(http).lyrics("999")

        assertEquals("track not found", sheet.errorMessage)
        assertFalse(sheet.isLoaded)
    }

    @Test
    fun `an empty pipe answer is not an error, just nothing to show`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("""{"jwt":"the-jwt"}""")
        http.enqueueBody("""{"data":{"track":{"id":"t","isExplicit":false,"lyrics":{}}}}""")
        http.enqueueResults("""{"LYRICS_ID":null,"LYRICS_TEXT":null}""")

        val sheet = api(http).lyrics("1")

        assertFalse(sheet.isLoaded)
        assertNull(sheet.errorMessage)
    }
}
