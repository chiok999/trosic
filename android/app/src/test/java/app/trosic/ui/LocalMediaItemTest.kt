package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalMediaItemTest {
    @Test
    fun mediaItemRetainsDeviceContentUriAndLocalMetadata() {
        val track = LocalTrack(
            uri = "content://media/external/audio/media/42",
            title = "Local song",
            artist = "Local artist",
            album = "Local album",
            durationMs = 210_000,
            artworkUri = "content://media/external/audio/media/42/albumart",
            path = "/storage/emulated/0/Music/Local song.flac",
            trackNumber = 3,
        )

        val item = localMediaItemDataFor(track)

        assertEquals("content", item.uri.substringBefore(':'))
        assertEquals(track.uri, item.uri)
        assertEquals(track.title, item.title)
        assertEquals(track.artist, item.artist)
        assertEquals(track.album, item.album)
        assertEquals(track.artworkUri, item.artworkUri)
    }
}
