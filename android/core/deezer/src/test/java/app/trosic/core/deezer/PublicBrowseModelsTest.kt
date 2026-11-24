package app.trosic.core.deezer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicBrowseModelsTest {

    private fun objectJson(source: String) = JsonParser.parseString(source).asJsonObject

    @Test
    fun `maps the captured public chart and genre fields without formatting duration`() {
        val response = DeezerPublicExplore.fromResponses(
            tracks = objectJson(
                """{"data":[{"id":3818963601,"title":"Dracula (with JENNIE)","link":"https://www.deezer.com/track/3818963601","duration":209,"explicit_lyrics":true,"position":1,"artist":{"id":134790,"name":"Tame Impala","picture_medium":"https://cdn.example/artist-medium.jpg","picture_xl":"https://cdn.example/artist-xl.jpg"},"album":{"id":910510411,"title":"Dracula (with JENNIE)","cover_medium":"https://cdn.example/cover-medium.jpg","cover_xl":"https://cdn.example/cover-xl.jpg"}}]}""",
            ),
            albums = objectJson("""{"data":[{"id":1125768002,"title":"Rooted","cover_medium":"https://cdn.example/album-medium.jpg","cover_xl":"https://cdn.example/album-xl.jpg","explicit_lyrics":false,"position":1,"artist":{"id":8819084,"name":"Midnight Generation"}}]}"""),
            podcasts = objectJson("""{"data":[{"id":690182,"title":"The Magnus Archives","link":"https://www.deezer.com/show/690182","available":true,"fans":7042,"picture_medium":"https://cdn.example/podcast-medium.jpg","picture_xl":"https://cdn.example/podcast-xl.jpg"}]}"""),
            genres = objectJson("""{"data":[{"id":132,"name":"Pop","picture_medium":"https://cdn.example/genre-medium.jpg","picture_xl":"https://cdn.example/genre-xl.jpg"},{"id":0,"name":"All"}]}"""),
        )

        val track = response.tracks.single()
        assertEquals("3818963601", track.id)
        assertEquals("Dracula (with JENNIE)", track.title)
        assertEquals(209, track.durationValue)
        assertTrue(track.explicitLyrics == true)
        assertEquals("Tame Impala", track.artist?.name)
        assertEquals("https://cdn.example/cover-medium.jpg", track.album?.coverMedium)
        assertEquals("https://cdn.example/cover-xl.jpg", track.album?.coverXl)

        assertEquals("Rooted", response.albums.single().title)
        assertFalse(response.albums.single().explicitLyrics == true)
        assertEquals(7042, response.podcasts.single().fans)
        assertEquals("https://cdn.example/podcast-xl.jpg", response.podcasts.single().pictureXl)
        assertEquals("Pop", response.genres.first().name)
        assertEquals("0", response.genres.last().id)
    }

    @Test
    fun `missing optional values stay null and non-object array entries are skipped`() {
        val tracks = objectJson("""{"data":[null,4,{"id":7,"title":"Minimal"}]}""")
        val empty = objectJson("{}")
        val result = DeezerPublicExplore.fromResponses(
            tracks = tracks,
            albums = empty,
            podcasts = empty,
            genres = empty,
        )

        assertEquals(1, result.tracks.size)
        assertEquals("7", result.tracks.single().id)
        assertNull(result.tracks.single().durationValue)
        assertNull(result.tracks.single().explicitLyrics)
        assertTrue(result.albums.isEmpty())
        assertTrue(result.genres.isEmpty())
    }
}
