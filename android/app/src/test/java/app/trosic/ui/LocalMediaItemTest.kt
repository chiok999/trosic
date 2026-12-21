package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

        val item = localMediaItemFor(track)

        assertEquals("content", item.localConfiguration?.uri?.scheme)
        assertEquals(track.uri, item.mediaId)
        assertEquals(track.title, item.mediaMetadata.title?.toString())
        assertEquals(track.artist, item.mediaMetadata.artist?.toString())
        assertEquals(track.album, item.mediaMetadata.albumTitle?.toString())
        assertNotNull(item.mediaMetadata.artworkUri)
    }
}
