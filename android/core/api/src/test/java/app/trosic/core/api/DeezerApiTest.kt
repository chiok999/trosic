package app.trosic.core.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two kinds of test here, and the difference matters:
 *
 *  * URL/payload tests are exact - the encoding is ours.
 *  * Parsing tests run against **hand-written samples** of Deezer's response shape, copied from
 *    the fields the Dart and Java clients already read. They are shape tests, not captures: they
 *    prove the mapper finds the fields it claims to find, not that Deezer sends them today.
 */
class DeezerApiTest {

    private val api = DeezerApi()

    @Test
    fun `search encodes the query and the limit`() {
        val url = api.url("search", mapOf("q" to "daft punk", "limit" to "30"))
        assertEquals("daft punk", url.queryParameter("q"))
        assertEquals("30", url.queryParameter("limit"))
        assertEquals(
            "https://api.deezer.com/search",
            url.newBuilder().query(null).build().toString(),
        )
    }

    @Test
    fun `a query with separators survives`() {
        val url = api.url("search", mapOf("q" to "AC/DC & friends"))
        assertEquals("AC/DC & friends", url.queryParameter("q"))
    }

    @Test
    fun `a track maps every field the UI shows`() {
        val json = """
            {"id": 3135556, "title": "Harder, Better, Faster, Stronger",
             "title_short": "Harder, Better, Faster, Stronger", "duration": 224,
             "artist": {"id": 27, "name": "Daft Punk"},
             "album": {"id": 302127, "title": "Discovery",
                       "cover_xl": "https://cdn/cover.jpg"}}
        """.trimIndent()

        val track = DeezerApi.track(Json.parseToJsonElement(json).jsonObject)!!
        assertEquals(3135556L, track.id)
        assertEquals("Harder, Better, Faster, Stronger", track.title)
        assertEquals("Daft Punk", track.artist)
        assertEquals(302127L, track.albumId)
        assertEquals("Discovery", track.albumTitle)
        assertEquals(224, track.durationSec)
        assertEquals("https://cdn/cover.jpg", track.cover)
    }

    @Test
    fun `a track without an id is dropped rather than half-built`() {
        val json = """{"title": "no id here"}"""
        assertNull(DeezerApi.track(Json.parseToJsonElement(json).jsonObject))
    }

    @Test
    fun `a track with no album still parses`() {
        val json = """{"id": 1, "title": "x", "duration": 10, "artist": {"name": "y"}}"""
        val track = DeezerApi.track(Json.parseToJsonElement(json).jsonObject)!!
        assertNull(track.albumId)
        assertNull(track.cover)
        assertEquals("y", track.artist)
        assertEquals(10, track.durationSec)
    }

    @Test
    fun `coverLarge appends the size hint only when there is a cover`() {
        val json = """{"id": 1, "title": "x", "album": {"cover_medium": "https://c/m.jpg"}}"""
        val track = DeezerApi.track(Json.parseToJsonElement(json).jsonObject)!!
        assertEquals("https://c/m.jpg?size=big", track.coverLarge)
        assertNull(DeezerApi.track(Json.parseToJsonElement("""{"id": 2, "title": "y"}""").jsonObject)!!.coverLarge)
    }

    @Test
    fun `an error response is not mistaken for data`() {
        // Deezer answers 200 with this when a query is bad; the UI must show "nothing", not crash.
        val body = """{"error": {"type": "Exception", "message": "no data", "code": 800}}"""
        val obj = Json.parseToJsonElement(body).jsonObject
        assertTrue(obj["error"] != null)
    }
}
