package app.trosic.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRegistryTest {

    private fun entry(
        trackId: String = "3135556",
        effectiveTrackId: String = trackId,
        lrcUriString: String? = "content://media/external/file/42",
        format: String? = "FLAC",
    ) = DownloadedTrack(
        trackId = trackId,
        effectiveTrackId = effectiveTrackId,
        title = "Song",
        artist = "Singer",
        album = "Record",
        artworkUrl = "https://cdn.example/cover.jpg",
        uriString = "content://media/external/audio/media/7",
        lrcUriString = lrcUriString,
        fileName = "Song.flac",
        relativePath = "Music/Trosic/Singer/Record",
        sizeBytes = 31_457_280L,
        quality = 9,
        format = format,
        downloadedAt = 1_767_225_600_000L,
    )

    @Test
    fun `entries survive a json round trip`() {
        val entries = listOf(
            entry(),
            entry(
                trackId = "999",
                effectiveTrackId = "555",
                lrcUriString = null,
                format = null,
            ),
        )

        val restored = DownloadRegistry.parseEntries(DownloadRegistry.serializeEntries(entries))

        assertEquals(entries, restored)
    }

    @Test
    fun `an empty registry serialises and reads back empty`() {
        assertEquals(emptyList<DownloadedTrack>(), DownloadRegistry.parseEntries("[]"))
        assertEquals(
            emptyList<DownloadedTrack>(),
            DownloadRegistry.parseEntries(DownloadRegistry.serializeEntries(emptyList())),
        )
    }

    @Test
    fun `missing or corrupt documents read as no downloads yet`() {
        assertTrue(DownloadRegistry.parseEntries(null).isEmpty())
        assertTrue(DownloadRegistry.parseEntries("").isEmpty())
        assertTrue(DownloadRegistry.parseEntries("   ").isEmpty())
        assertTrue(DownloadRegistry.parseEntries("{not json").isEmpty())
        assertTrue(DownloadRegistry.parseEntries("""{"tracks":[]}""").isEmpty())
    }
}
