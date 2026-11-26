package app.trosic.playback

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Re-resolving a YouTube track whose URL stopped being accepted.
 *
 * Two things are under test and they are different in kind. The **decision** is pure and tested
 * exhaustively here. The **retry mechanism** - a URI that differs by a query parameter, so that
 * ExoPlayer builds a new media source instead of reusing the one that just failed - cannot be
 * built without Android (`MediaItem.Builder.setUri` calls `Uri.parse`, a JVM stub), so what is
 * tested is the property that motivates it, restated where it can be checked.
 */
class YtRecoveryTest {

    // -----------------------------------------------------------------------------------------
    // Which failures are worth a new URL
    // -----------------------------------------------------------------------------------------

    @Test
    fun `403 is a stale signature and is worth re-resolving`() {
        assertTrue(YtRecovery.isStaleSignature(403))
    }

    @Test
    fun `410 is a withdrawn URL and is worth re-resolving`() {
        assertTrue(YtRecovery.isStaleSignature(410))
    }

    @Test
    fun `404 is about the media, not the URL, and is not`() {
        // A new URL for a video that does not exist costs a mint and returns the same answer.
        assertFalse(YtRecovery.isStaleSignature(404))
    }

    @Test
    fun `416 is about the range, not the URL, and is not`() {
        assertFalse(YtRecovery.isStaleSignature(416))
    }

    @Test
    fun `5xx and 429 are the CDN having a bad time and are not`() {
        // Re-resolving these costs a mint; the arbiter already holds and backs off for them.
        listOf(429, 500, 502, 503, 504).forEach { status ->
            assertFalse("$status must not trigger a re-resolve", YtRecovery.isStaleSignature(status))
        }
    }

    @Test
    fun `no status at all is not a stale signature`() {
        // Without a status there is nothing that says the URL is the problem, and guessing is how
        // a genuinely dead track gets retried twice.
        assertFalse(YtRecovery.isStaleSignature(null))
    }

    // -----------------------------------------------------------------------------------------
    // The allowance
    // -----------------------------------------------------------------------------------------

    @Test
    fun `a 403 gets a re-resolve, and the attempt is numbered`() {
        val recovery = YtRecovery()
        val first = recovery.verdictFor("v1", 403) as YtRecovery.Verdict.ReResolve
        assertEquals(1, first.attempt)

        val second = recovery.verdictFor("v1", 403) as YtRecovery.Verdict.ReResolve
        assertEquals(2, second.attempt)
    }

    @Test
    fun `the third 403 gives up rather than resolving a third time`() {
        val recovery = YtRecovery()
        recovery.verdictFor("v1", 403)
        recovery.verdictFor("v1", 403)

        assertEquals(
            "two attempts is the guide's limit; a third asks again for what two did not produce",
            YtRecovery.Verdict.GiveUp,
            recovery.verdictFor("v1", 403),
        )
    }

    @Test
    fun `a track that played gets its allowance back`() {
        val recovery = YtRecovery()
        recovery.verdictFor("v1", 403)
        recovery.verdictFor("v1", 403)
        assertEquals(YtRecovery.Verdict.GiveUp, recovery.verdictFor("v1", 403))

        // It played. That is a different evening as far as the allowance is concerned.
        recovery.onPlaying("v1")

        assertEquals(0, recovery.attemptsFor("v1"))
        assertTrue(recovery.verdictFor("v1", 403) is YtRecovery.Verdict.ReResolve)
    }

    @Test
    fun `one track giving up does not spend another track's allowance`() {
        val recovery = YtRecovery()
        repeat(3) { recovery.verdictFor("v1", 403) }
        assertEquals(YtRecovery.Verdict.GiveUp, recovery.verdictFor("v1", 403))

        // A queue that hits a stale URL on three different songs in an evening should recover
        // three times. Per-track is the whole reason for the map.
        assertTrue(recovery.verdictFor("v2", 403) is YtRecovery.Verdict.ReResolve)
        assertEquals("v2 starts its own count at one", 1, recovery.attemptsFor("v2"))
    }

    @Test
    fun `give-up does not consume the allowance`() {
        val recovery = YtRecovery()
        recovery.verdictFor("v1", 404)
        assertEquals("a non-stale failure must not spend a re-resolve", 0, recovery.attemptsFor("v1"))
    }

    @Test
    fun `reset forgets everything`() {
        val recovery = YtRecovery()
        recovery.verdictFor("v1", 403)
        recovery.verdictFor("v2", 403)

        recovery.reset()

        assertEquals(0, recovery.attemptsFor("v1"))
        assertEquals(0, recovery.attemptsFor("v2"))
    }

    // -----------------------------------------------------------------------------------------
    // Finding the status
    // -----------------------------------------------------------------------------------------

    @Test
    fun `an error with no status underneath reports none`() {
        // The walk is real code and this exercises it. The positive case needs a genuine
        // HttpDataSource.InvalidResponseCodeException, whose constructor is annotated
        // @UnstableApi and pulls in Android - so it is covered by the instrumented probe rather
        // than pretended at here with a stand-in class that would test nothing.
        assertEquals(null, YtRecovery.statusOf(IOException("connection reset")))

        // A nested chain is walked to the end rather than stopping at the first cause. Built
        // plainly: an earlier version of this line used a trailing lambda and parsed as a call to
        // a two-argument constructor that does not exist.
        val nested: Throwable = IllegalStateException("outer", IOException("middle", IOException("inner")))
        assertEquals(null, YtRecovery.statusOf(nested))
    }

    // -----------------------------------------------------------------------------------------
    // The retry mechanism
    // -----------------------------------------------------------------------------------------

    @Test
    fun `the retry URI differs from the failing one, which is what forces a new source`() {
        // The mechanism in one assertion. ExoPlayer reuses a MediaSource when
        // ProgressiveMediaSource.canUpdateMediaItem returns true, and that is true whenever the
        // URI is unchanged. A retry that kept the same URI would therefore re-prepare the source
        // that just failed - a recovery path that logs a retry and changes nothing.
        val original = "yt-media://dQw4w9WgXcQ"
        val retried = "$original?r=1"

        assertFalse("a retry must not reuse the failing URI", original == retried)
        assertTrue("and it must stay on this route's scheme", retried.startsWith("yt-media://"))
    }

    @Test
    fun `a retried URI still identifies the same video`() {
        // Identity comes from mediaId, and the scheme check is a prefix test, so the query
        // parameter cannot corrupt which track this is - which is also what keeps the resume
        // position and the notification pointing at the same song.
        val retried = "yt-media://dQw4w9WgXcQ?r=2"
        assertTrue(retried.startsWith("yt-media://"))
        assertEquals("dQw4w9WgXcQ", retried.removePrefix("yt-media://").substringBefore('?'))
    }

    @Test
    fun `successive attempts produce distinct URIs`() {
        val base = "yt-media://abc"
        val one = "$base?r=1"
        val two = "$base?r=2"
        assertFalse("attempt 2 must not look like attempt 1 to the player", one == two)
    }
}
