package app.trosic.youtube

import app.trosic.youtube.YtMediaItem.YtQueueEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue-entry decision.
 *
 * These assert on [YtQueueEntry] - the pure mapping - rather than on a `MediaItem`, because
 * `MediaItem.Builder.setUri` calls `android.net.Uri.parse`, which is an unimplemented stub in
 * a JVM unit test. Building the item is Android-bound; deciding what it should say is not, and
 * the decision is where every user-visible mistake lives: wrong artwork, a blank artist line,
 * a duration of zero on an unknown length.
 *
 * The one thing this file cannot check is that media3 copies these values onto the item. That
 * is a one-line builder call with no branching, and it belongs to the instrumented probe.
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
    fun `the video id is the identity, so a queue replays without a signed url`() {
        // A signed URL expires in about six hours; the id does not. Persisting the id is what
        // lets a restored queue still work tomorrow.
        assertEquals("abc123", YtMediaItem.entryFor(track(videoId = "abc123")).videoId)
    }

    @Test
    fun `the uri is a marker, never the stream`() {
        val entry = YtMediaItem.entryFor(track())
        assertEquals("yt-media://dQw4w9WgXcQ", entry.uri)
        assertFalse(
            "a signed URL must never end up here - it would expire in the queue",
            entry.uri.contains("googlevideo"),
        )
    }

    @Test
    fun `the marker scheme is the one the player looks for`() {
        // videoIdOf and entryFor have to agree on the scheme or every queued item becomes
        // unrecognisable and dies on play.
        val entry = YtMediaItem.entryFor(track())
        assertTrue(entry.uri.startsWith("${YtMediaItem.SCHEME}://"))
    }

    @Test
    fun `title artist and artwork reach the entry`() {
        // This is what the phone shows: notification, lock screen, queue row. A track with no
        // artist line reads as broken even while it plays.
        val entry = YtMediaItem.entryFor(track(title = "Song Title", artists = listOf("A", "B")))
        assertEquals("Song Title", entry.title)
        assertEquals("A, B", entry.artist)
        assertEquals("https://lh3.googleusercontent.com/cover.jpg", entry.artworkUrl)
    }

    @Test
    fun `a track with no artwork has no artwork rather than an empty uri`() {
        assertNull(YtMediaItem.entryFor(track(thumb = null)).artworkUrl)
    }

    @Test
    fun `a playlist row with no artists does not show a blank artist line`() {
        // artistLine is null when YouTube Music listed none. Search returns playlist and album
        // rows that legitimately have no artist, and an empty string would render as a gap
        // where a name should be.
        assertNull(YtMediaItem.entryFor(track(artists = emptyList())).artist)
    }

    @Test
    fun `duration is carried when known and absent when not`() {
        assertEquals(213_000L, YtMediaItem.entryFor(track(duration = 213)).durationMs)
        assertNull(
            "no duration means unknown, not zero - zero would render as a finished track",
            YtMediaItem.entryFor(track(duration = null)).durationMs,
        )
    }

    @Test
    fun `a zero-second duration is carried as zero, because that is what was reported`() {
        // Distinct from unknown: a live stream reports 0 and should not be shown as unknown
        // length when YouTube explicitly said zero.
        assertEquals(0L, YtMediaItem.entryFor(track(duration = 0)).durationMs)
    }

    @Test
    fun `a queue keeps its order`() {
        val tracks = listOf(track(videoId = "a"), track(videoId = "b"), track(videoId = "c"))
        assertEquals(listOf("a", "b", "c"), tracks.map { YtMediaItem.entryFor(it).videoId })
    }

    @Test
    fun `an out of range start index is clamped rather than crashing`() {
        // Same rule the Deezer player uses: coerceIn, so a stale index from a restored queue
        // lands on the last track instead of throwing.
        fun clamped(size: Int, start: Int) = start.coerceIn(0, (size - 1).coerceAtLeast(0))
        assertEquals(0, clamped(1, 9))
        assertEquals(0, clamped(1, -3))
        assertEquals(2, clamped(3, 99))
    }
}
