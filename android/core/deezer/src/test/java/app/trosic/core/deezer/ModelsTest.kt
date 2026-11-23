package app.trosic.core.deezer

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parsing tests for the gateway models.
 *
 * The fixtures are the shapes `lib/api/definitions.dart` reads, written out here rather than
 * captured from a live account: they include the awkward cases the Dart only survives by
 * accident - a missing `ARTISTS`, a null picture hash, a section Deezer left out - because
 * those are exactly the ones that threw in the app.
 */
class ModelsTest {

    private fun obj(json: String): JsonObject = JsonParser.parseString(json).asJsonObject

    private val song = """
        {
          "SNG_ID": "3135556",
          "SNG_TITLE": "Harder, Better, Faster, Stronger",
          "VERSION": "",
          "DURATION": "224",
          "ALB_ID": "302127",
          "ALB_TITLE": "Discovery",
          "ALB_PICTURE": "2e018122cb723f70faed8081fc63e200",
          "ART_ID": "27",
          "ART_NAME": "Daft Punk",
          "TRACK_NUMBER": "4",
          "DISK_NUMBER": "1",
          "EXPLICIT_LYRICS": "0",
          "LYRICS_ID": "3029624",
          "DATE_ADD": 1600000000,
          "MD5_ORIGIN": "4d5d3f0d0b1a2c3d4e5f60718293a4b5",
          "MEDIA_VERSION": "5",
          "TRACK_TOKEN": "a+b/c=="
        }
    """.trimIndent()

    @Test
    fun `a song object parses into a track`() {
        val track = Track.fromPrivateJson(obj(song))

        assertEquals("3135556", track.id)
        assertEquals("Harder, Better, Faster, Stronger", track.title)
        assertEquals(224, track.durationSeconds)
        assertEquals("3:44", track.durationString)
        assertEquals("302127", track.album?.id)
        assertEquals("Discovery", track.album?.title)
        assertEquals("Daft Punk", track.firstArtistName)
        assertEquals(4, track.trackNumber)
        assertEquals(1, track.diskNumber)
        assertEquals(false, track.explicit)
        assertEquals("3029624", track.lyricsId)
        assertEquals(1600000000, track.addedDate)
        assertFalse(track.favorite!!)
        assertEquals(
            "https://e-cdns-images.dzcdn.net/images/cover/2e018122cb723f70faed8081fc63e200/1000x1000-000000-80-0-0.jpg",
            track.albumArt?.full,
        )
        assertEquals(
            "https://e-cdns-images.dzcdn.net/images/cover/2e018122cb723f70faed8081fc63e200/140x140-000000-80-0-0.jpg",
            track.albumArt?.thumb,
        )
    }

    @Test
    fun `a version is appended to the title, and only when there is one`() {
        val withVersion = Track.fromPrivateJson(obj(song.replace("\"VERSION\": \"\"", "\"VERSION\": \"(Radio Edit)\"")))
        assertEquals("Harder, Better, Faster, Stronger (Radio Edit)", withVersion.title)

        val without = Track.fromPrivateJson(obj(song))
        assertEquals("Harder, Better, Faster, Stronger", without.title)
    }

    @Test
    fun `an explicit flag of 1 is explicit, anything else is not`() {
        assertTrue(Track.fromPrivateJson(obj(song.replace("\"EXPLICIT_LYRICS\": \"0\"", "\"EXPLICIT_LYRICS\": \"1\""))).explicit!!)
        assertFalse(Track.fromPrivateJson(obj(song)).explicit!!)
        // A song object with no flag at all is not explicit, and does not throw.
        assertFalse(Track.fromPrivateJson(obj("""{"SNG_ID":"1"}""")).explicit!!)
    }

    @Test
    fun `a track with no ARTISTS list takes the artist from its own flat fields`() {
        // No ARTISTS key at all: the Dart falls back to parsing the song object as an artist,
        // because some endpoints carry ART_ID/ART_NAME on the track itself.
        val track = Track.fromPrivateJson(obj(song))
        assertEquals(1, track.artists.size)
        assertEquals("27", track.artists[0].id)
        assertEquals("Daft Punk", track.artists[0].name)

        val withList = Track.fromPrivateJson(
            obj(
                song.replace(
                    "\"ART_ID\": \"27\"",
                    "\"ARTISTS\": [{\"ART_ID\": \"27\", \"ART_NAME\": \"Daft Punk\"}, {\"ART_ID\": \"999\", \"ART_NAME\": \"Someone Else\"}]",
                ),
            ),
        )
        assertEquals(2, withList.artists.size)
        assertEquals("Daft Punk, Someone Else", withList.artistString)
    }

    @Test
    fun `stream tokens are grouped, and a fallback replaces them for playback`() {
        val track = Track.fromPrivateJson(obj(song))
        assertEquals("4d5d3f0d0b1a2c3d4e5f60718293a4b5", track.playbackDetails?.md5Origin)
        assertEquals("5", track.playbackDetails?.mediaVersion)
        assertEquals("a+b/c==", track.playbackDetails?.trackToken)
        assertNull(track.fallback)

        val withFallback = Track.fromPrivateJson(
            obj(
                song.replace(
                    "\"MEDIA_VERSION\": \"5\"",
                    "\"MEDIA_VERSION\": \"5\", " +
                        "\"FALLBACK\": {\"SNG_ID\": \"916424\", \"MD5_ORIGIN\": \"fb000000000000000000000000000000\"," +
                        " \"MEDIA_VERSION\": \"9\", \"TRACK_TOKEN\": \"fallbackToken\"}",
                ),
            ),
        )
        assertEquals("916424", withFallback.fallback?.id)
        assertEquals("9", withFallback.playbackDetailsFallback?.mediaVersion)
        assertEquals("fallbackToken", withFallback.playbackDetailsFallback?.trackToken)

        // The player must fetch the fallback's bytes under the fallback's id, while the queue
        // keeps showing the track the user picked.
        val uri = withFallback.deezerStreamUri(quality = 3)?.toUriString()
        assertTrue(uri!!.contains("id=3135556"))
        assertTrue(uri.contains("streamTrackId=916424"))
        assertTrue(uri.contains("trackToken=fallbackToken"))
        assertTrue(uri.contains("mv=9"))
        assertTrue(uri.contains("q=3"))
    }

    @Test
    fun `a track with no usable tokens has no stream uri`() {
        assertNull(Track.fromPrivateJson(obj("""{"SNG_ID":"1"}""")).deezerStreamUri(3))
    }

    @Test
    fun `an album is a single when TYPE is 0 and featured when ROLE_ID is 5`() {
        assertEquals(AlbumType.SINGLE, Album.fromPrivateJson(obj("""{"ALB_ID":"1","TYPE":"0"}""")).type)
        assertEquals(AlbumType.FEATURED, Album.fromPrivateJson(obj("""{"ALB_ID":"1","TYPE":"0","ROLE_ID":5}""")).type)
        assertEquals(AlbumType.ALBUM, Album.fromPrivateJson(obj("""{"ALB_ID":"1","TYPE":"1"}""")).type)
    }

    @Test
    fun `an album with no ARTISTS falls back to ART_NAME`() {
        val album = Album.fromPrivateJson(obj("""{"ALB_ID":"1","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk"}"""))
        assertEquals(1, album.artists.size)
        assertEquals("Daft Punk", album.artists[0].name)
        assertNull(album.artists[0].id)
    }

    @Test
    fun `album tracks come from the sibling SONGS object and add up to its duration`() {
        val album = Album.fromPrivateJson(
            obj("""{"ALB_ID":"1","ALB_TITLE":"Discovery","DIGITAL_RELEASE_DATE":"2001-03-12"}"""),
            songsJson = obj("""{"total":2,"data":[{"SNG_ID":"a","DURATION":"60"},{"SNG_ID":"b","DURATION":"90"}]}"""),
        )
        assertEquals(2, album.tracks.size)
        assertEquals(150, album.durationSeconds)
        assertEquals("2:30", album.durationString)
        assertEquals("2001-03-12", album.releaseDate)
    }

    @Test
    fun `album release date falls back to the physical one`() {
        val album = Album.fromPrivateJson(obj("""{"ALB_ID":"1","PHYSICAL_RELEASE_DATE":"1999-01-01"}"""))
        assertEquals("1999-01-01", album.releaseDate)
    }

    @Test
    fun `an artist reads its radio flag in either spelling and has no picture without a hash`() {
        val withPicture = Artist.fromPrivateJson(obj("""{"ART_ID":"27","ART_NAME":"Daft Punk","SMARTRADIO":1,"ART_PICTURE":"abc","NB_FAN":1234567}"""))
        assertTrue(withPicture.radio!!)
        assertEquals("https://e-cdns-images.dzcdn.net/images/artist/abc/1000x1000-000000-80-0-0.jpg", withPicture.picture?.full)
        assertEquals("1.2M", withPicture.fansString)

        val without = Artist.fromPrivateJson(obj("""{"ART_ID":"27","ART_NAME":"Daft Punk"}"""))
        assertNull(without.picture)
        assertFalse(without.radio!!)
    }

    @Test
    fun `a playlist takes its track count from the songs total and writes hours`() {
        val playlist = Playlist.fromPrivateJson(
            obj("""{"PLAYLIST_ID":"9","TITLE":"Flow","DURATION":3725,"PICTURE_TYPE":"playlist","PLAYLIST_PICTURE":"xyz","NB_SONG":null}"""),
            songsJson = obj("""{"total":42}"""),
        )
        assertEquals(42, playlist.trackCount)
        assertEquals("1:02:05", playlist.durationString)
        assertEquals("https://e-cdns-images.dzcdn.net/images/playlist/xyz/1000x1000-000000-80-0-0.jpg", playlist.image?.full)

        // No PICTURE_TYPE means no picture, rather than a CDN url with "null" in it.
        assertNull(Playlist.fromPrivateJson(obj("""{"PLAYLIST_ID":"9"}""")).image)
    }

    @Test
    fun `a search answer with sections missing still parses the ones that are there`() {
        val results = SearchResults.fromPrivateJson(
            obj(
                """
                {
                  "TRACK": {"data": [{"SNG_ID": "1", "SNG_TITLE": "One"}]},
                  "ALBUM": {"data": [{"ALB_ID": "2", "ALB_TITLE": "Two"}]},
                  "ARTIST": {"data": [{"ART_ID": "3", "ART_NAME": "Three"}]}
                }
                """.trimIndent(),
            ),
        )
        assertEquals(1, results.tracks.size)
        assertEquals("One", results.tracks[0].title)
        assertEquals(1, results.albums.size)
        assertEquals(1, results.artists.size)
        assertTrue(results.playlists.isEmpty())
        assertTrue(results.shows.isEmpty())
        assertFalse(results.isEmpty)
    }

    @Test
    fun `an empty search answer is empty rather than a crash`() {
        assertTrue(SearchResults.fromPrivateJson(obj("{}")).isEmpty)
        assertTrue(SearchResults.fromPrivateJson(null).isEmpty)
    }

    @Test
    fun `a missing picture hash gives no urls instead of a url containing null`() {
        val image = ImageDetails.fromPrivateHash(null)
        assertNull(image.full)
        assertNull(image.thumb)
        assertNull(image.customUrl("300", "300"))
        assertNull(Album.fromPrivateJson(obj("""{"ALB_ID":"1"}""")).art?.full)
    }

    @Test
    fun `an image can be asked for any size`() {
        val image = ImageDetails.fromPrivateHash("abc123")
        assertEquals("https://e-cdns-images.dzcdn.net/images/cover/abc123/300x300-000000-80-0-0.jpg", image.customUrl("300", "300"))
        assertEquals("https://e-cdns-images.dzcdn.net/images/cover/abc123/60x60-000000-90-0-0.jpg", image.customUrl("60", "60", "90"))
    }

    @Test
    fun `fan counts are compacted`() {
        assertEquals("0", compactNumber(0))
        assertEquals("999", compactNumber(999))
        assertEquals("1.2K", compactNumber(1234))
        assertEquals("1K", compactNumber(1000))
        assertEquals("1.5M", compactNumber(1500000))
        assertEquals("1.5B", compactNumber(1500000000))
        assertEquals("", compactNumber(null))
    }

    @Test
    fun `a home page drops the sections and items it cannot draw`() {
        val home = HomePage.fromPrivateJson(
            obj(
                """
                {
                  "sections": [
                    {"title": "Ads", "layout": "ads", "items": []},
                    {"title": "Made for you", "layout": "horizontal-grid", "target": "/channel/mix", "hasMoreItems": true,
                     "items": [
                       {"type": "playlist", "data": {"PLAYLIST_ID": "9", "TITLE": "Flow"}},
                       {"type": "user", "data": {}},
                       {"type": "album", "data": {"ALB_ID": "302127", "ALB_TITLE": "Discovery", "ART_NAME": "Daft Punk"}}
                     ]},
                    {"title": "Genres", "layout": "grid",
                     "items": [
                       {"type": "channel", "title": "Rock", "id": "152", "target": "/channel/rock",
                        "background_color": "#5a1420", "data": {"logo": "logo.png"},
                        "pictures": [{"MD5": "pichash", "TYPE": "misc"}],
                        "logo_image": {"MD5": "logohash", "TYPE": "misc"}}
                     ]}
                  ]
                }
                """.trimIndent(),
            ),
        )

        assertEquals(2, home.sections.size)
        assertEquals(HomePageSectionLayout.ROW, home.sections[0].layout)
        assertEquals("/channel/mix", home.sections[0].pagePath)
        assertTrue(home.sections[0].hasMore)
        // The "user" item is dropped, the other two survive.
        assertEquals(2, home.sections[0].items.size)
        assertEquals(HomePageItemType.PLAYLIST, home.sections[0].items[0].type)
        assertEquals("Flow", home.sections[0].items[0].title)
        assertEquals(HomePageItemType.ALBUM, home.sections[0].items[1].type)
        assertEquals("Daft Punk", home.sections[0].items[1].subtitle)

        assertEquals(HomePageSectionLayout.GRID, home.sections[1].layout)
        val channel = home.sections[1].items[0].channel
        assertEquals("152", channel?.id)
        assertEquals("channel/rock", channel?.target)
        assertEquals(0xFF5A1420.toInt(), channel?.backgroundColor)
        assertEquals("https://e-cdns-images.dzcdn.net/images/misc/pichash/1000x1000-000000-80-0-0.jpg", channel?.backgroundImage?.full)
        assertEquals("logo.png", channel?.logo)
    }

    @Test
    fun `a channel colour is ARGB, and defaults to black`() {
        val black = DeezerChannel.fromPrivateJson(obj("""{"id":"1","background_color":"#000000"}"""))
        assertEquals(0xFF000000.toInt(), black.backgroundColor)
        val missing = DeezerChannel.fromPrivateJson(obj("""{"id":"1"}"""))
        assertEquals(0xFF000000.toInt(), missing.backgroundColor)
        val unparseable = DeezerChannel.fromPrivateJson(obj("""{"id":"1","background_color":"not-a-colour"}"""))
        assertNull(unparseable.backgroundColor)
    }

    @Test
    fun `a show episode carries its direct url and its show`() {
        val episode = ShowEpisode.fromPrivateJson(
            obj(
                """
                {"EPISODE_ID":"7","EPISODE_TITLE":"Ep 7","DURATION":"1800",
                 "EPISODE_DIRECT_STREAM_URL":"https://cdn/ep7.mp3",
                 "SHOW_ID":"3","SHOW_NAME":"The Show","SHOW_ART_MD5":"showhash"}
                """.trimIndent(),
            ),
        )
        assertEquals("7", episode.id)
        assertEquals("30:00", episode.durationString)
        assertEquals("https://cdn/ep7.mp3", episode.url)
        assertEquals("The Show", episode.show?.name)
        assertEquals("https://e-cdns-images.dzcdn.net/images/talk/showhash/1000x1000-000000-80-0-0.jpg", episode.show?.art?.full)
    }

    @Test
    fun `a deezer link type is matched case and whitespace insensitively`() {
        assertEquals(DeezerLinkType.ALBUM, DeezerLinkResponse.typeFromString("Album"))
        assertEquals(DeezerLinkType.PLAYLIST, DeezerLinkResponse.typeFromString(" playlist "))
        assertNull(DeezerLinkResponse.typeFromString("radio"))
        assertNull(DeezerLinkResponse.typeFromString(null))
    }

    @Test
    fun `a smart track list takes its cover from a nested object`() {
        val list = SmartTrackList.fromPrivateJson(
            obj("""{"SMARTTRACKLIST_ID":"st1","TITLE":"Daily Mix","SUBTITLE":"Because you listened","COVER":{"MD5":"cov","TYPE":"cover"}}"""),
            songsJson = obj("""{"total":50,"data":[{"SNG_ID":"1","DURATION":"100"}]}"""),
        )
        assertEquals("st1", list.id)
        assertEquals(50, list.trackCount)
        assertEquals(1, list.tracks.size)
        assertTrue(list.cover?.full!!.contains("/cover/cov/"))
    }
}
