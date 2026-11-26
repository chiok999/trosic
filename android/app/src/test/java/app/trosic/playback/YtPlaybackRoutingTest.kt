package app.trosic.playback

import app.trosic.youtube.YtMediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which queue entries belong to the YouTube route.
 *
 * `MediaItem` cannot be constructed here - `setUri` calls `android.net.Uri.parse`, an
 * unimplemented stub off a device - so these test the decision itself rather than the object it
 * is made about. That is deliberate: the decision is a function on [YtMediaItem], and putting it
 * there rather than inline in the factory is what makes it testable at all.
 *
 * The boundary is worth its own tests because there is no error model on the other side of a
 * wrong answer. A Deezer track sent to the YouTube resolver fails with a message about tokens,
 * and the user sees a route that "does not work" for reasons that have nothing to do with
 * either route.
 */
class YtPlaybackRoutingTest {

    /**
     * The routing predicate, as the factory applies it.
     *
     * Reproduced here from the URI string rather than from a `MediaItem`, because the factory's
     * rule is exactly `uri.toString().startsWith("yt-media://")`.
     */
    private fun claims(uri: String): Boolean = uri.startsWith("${YtMediaItem.SCHEME}://")

    @Test
    fun `a youtube queue entry is claimed`() {
        assertTrue(claims("yt-media://dQw4w9WgXcQ"))
    }

    @Test
    fun `a deezer item is not claimed, whatever its id looks like`() {
        // The id shapes overlap in the wild: a Deezer track id and a video id are both opaque
        // strings, so only the scheme may decide this. The id cannot.
        assertFalse(claims("trosic-stream://760024192"))
        assertFalse(claims("https://cdns-preview.dzcdn.net/stream/x.mp3"))
        assertFalse(claims("file:///data/user/0/app.trosic/files/x.mp3"))
        assertFalse(claims("content://media/external/audio/media/42"))
    }

    @Test
    fun `a scheme that merely starts the same way is not claimed`() {
        // `yt-mediax://` must not be claimed. A `startsWith(SCHEME)` without the separator would
        // accept it, which is the classic off-by-one in scheme routing.
        assertFalse(claims("yt-mediax://abc"))
        assertFalse(claims("yt-media:/abc"))
        assertTrue(claims("yt-media://abc"))
    }

    @Test
    fun `the scheme is the one the queue entry builder writes`() {
        val entry =
            YtMediaItem.YtQueueEntry(
                videoId = "dQw4w9WgXcQ",
                title = "A track",
                artist = "An artist",
                artworkUrl = null,
                durationMs = 213_000,
            )
        assertEquals("yt-media://dQw4w9WgXcQ", entry.uri)
        assertTrue("what the builder writes must be what the router claims", claims(entry.uri))
    }

    @Test
    fun `an entry with no artist keeps null rather than an empty string`() {
        // Search returns playlist and album rows that legitimately have no artist. An empty
        // string renders as a gap where a name belongs, so the absence has to survive.
        val entry =
            YtMediaItem.YtQueueEntry(
                videoId = "abc",
                title = "A playlist",
                artist = null,
                artworkUrl = null,
                durationMs = null,
            )
        assertEquals(null, entry.artist)
    }

    @Test
    fun `a blank video id produces a uri the router still claims`() {
        // A malformed entry is still this route's item: it is owed an explanation, not a hand-off
        // to the Deezer resolver. The router claims it, and the resolver then refuses it with a
        // message - which is the behaviour `createMediaSource` relies on.
        val entry =
            YtMediaItem.YtQueueEntry(
                videoId = "",
                title = "Broken",
                artist = null,
                artworkUrl = null,
                durationMs = null,
            )
        assertTrue("a broken YouTube entry must not be routed to Deezer", claims(entry.uri))
        assertTrue("and the resolver must be able to see that it has no id", entry.videoId.isBlank())
    }
}
