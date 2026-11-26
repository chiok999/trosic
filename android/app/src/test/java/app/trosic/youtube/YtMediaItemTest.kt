package app.trosic.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue-entry mapping.
 *
 * `MediaItem` and `MediaMetadata` are plain value types in media3 and need no Android runtime,
 * so the mapping that decides what a user sees on their lock screen is checkable here. That
 * matters because the failure mode is silent: a track that plays but shows no artist, or the
 * wrong artwork, still plays.
 */
class YtMediaItemTest {

    private fun track(
        videoId: String = "dQw4w9WgXcQ",
        title: String = "A Song",
        artists: List<String> = listOf("An Artist"),
        duration: Int? = 213,
        thumb: String? = "https://lh3.googleusercontent.com/cover.jpg",
    ) = YtTrack(
        videoId = videoId,
        title = title,
        artists = artists,
        durationSeconds = duration,
        thumbnailUrl = thumb,
    )

    @Test
    fun `the video id is the media id, so a queue replays without a signed url`() {
        // The URL expires in about six hours; the id does not. Persisting the id is what lets a
        // restored queue still work tomorrow.
        val item = YtMediaItem.forTrack(track(videoId = "abc123"))
        assertEquals("abc123", item.mediaId)
    }

    @Test
    fun `the uri is a marker, never the stream`() {
        val item = YtMediaItem.forTrack(track())
        assertEquals("yt-media", item.localConfiguration?.uri?.scheme)
        assertFalse(
            "a signed URL must never end up here - it would expire in the queue",
            item.localConfiguration?.uri.toString().orEmpty().contains("googlevideo"),
        )
    }

    @Test
    fun `a queued item is recognised as this route's and nothing else is`() {
        assertTrue(YtMediaItem.videoIdOf(YtMediaItem.forTrack(track(videoId = "xyz"))) == "xyz")

        val deezer = androidx.media3.common.MediaItem.Builder()
            .setMediaId("12345")
            .setUri("trosic-stream://track?id=12345")
            .build()
        assertNull("a Deezer item must not be mistaken for a YouTube one", YtMediaItem.videoIdOf(deezer))
    }

    @Test
    fun `title artist and artwork reach the metadata`() {
        // This is what the phone shows: notification, lock screen, queue row. A track with no
        // artist line reads as broken even while it plays.
        val item = YtMediaItem.forTrack(track(title = "Song Title", artists = listOf("A", "B")))
        val metadata = item.mediaMetadata
        assertEquals("Song Title", metadata.title)
        assertEquals("A, B", metadata.artist)
        assertEquals(
            "https://lh3.googleusercontent.com/cover.jpg",
            metadata.artworkUri?.toString(),
        )
    }

    @Test
    fun `a track with no artwork has no artwork rather than an empty uri`() {
        val item = YtMediaItem.forTrack(track(thumb = null))
        assertNull(item.mediaMetadata.artworkUri)
    }

    @Test
    fun `a playlist row with no artists does not show a blank artist line`() {
        // artistLine is null when YouTube Music listed none. YouTube search returns playlist and
        // album rows that legitimately have no artist, and an empty string would render as a
        // gap where a name should be.
        val item = YtMediaItem.forTrack(track(artists = emptyList()))
        assertNull(item.mediaMetadata.artist)
    }

    @Test
    fun `duration is carried when known and absent when not`() {
        assertEquals(213_000L, YtMediaItem.forTrack(track(duration = 213)).mediaMetadata.durationMs)
        assertNull(
            "no duration means unknown, not zero - zero would render as a finished track",
            YtMediaItem.forTrack(track(duration = null)).mediaMetadata.durationMs,
        )
    }

    @Test
    fun `a queue keeps its order and reports where playback starts`() {
        val tracks = listOf(track(videoId = "a"), track(videoId = "b"), track(videoId = "c"))
        val (items, start) = YtMediaItem.queue(tracks, startIndex = 1)
        assertEquals(listOf("a", "b", "c"), items.map { it.mediaId })
        assertEquals(1, start)
    }

    @Test
    fun `an out of range start index is clamped rather than crashing`() {
        val tracks = listOf(track(videoId = "a"))
        assertEquals(0, YtMediaItem.queue(tracks, startIndex = 9).second)
        assertEquals(0, YtMediaItem.queue(tracks, startIndex = -3).second)
    }

    @Test
    fun `every item in a queue is marked playable`() {
        val (items, _) = YtMediaItem.queue(listOf(track(), track()), 0)
        assertTrue(items.all { it.mediaMetadata.isPlayable == true })
        assertTrue(
            "nothing here is a browsable container, so the player must not treat one as such",
            items.none { it.mediaMetadata.isBrowsable == true },
        )
    }
}
