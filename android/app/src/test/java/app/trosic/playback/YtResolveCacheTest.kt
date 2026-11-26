package app.trosic.playback

import app.trosic.youtube.YtMediaRequest
import app.trosic.youtube.YtStreamSpec
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Keeping a resolved URL for as long as it is worth keeping.
 *
 * The interesting cases are all at the edges, which is why the clock is injected: a cache whose
 * expiry logic is only tested "now" is a cache whose expiry logic is untested.
 */
class YtResolveCacheTest {

    private val start = Instant.parse("2026-11-26T10:00:00Z")
    private var clock: Instant = start

    private fun cache() = YtResolveCache(now = { clock })

    private fun spec(expiresAt: Instant?): YtStreamSpec =
        YtStreamSpec(
            url = "https://rr1.googlevideo.com/videoplayback?expire=$expiresAt",
            headers = mapOf("User-Agent" to "Firefox/140"),
            expiresAt = expiresAt,
            mimeType = "audio/webm",
            clientProfile = "TVHTML5_SIMPLY",
            media = YtMediaRequest(headers = mapOf("User-Agent" to "Firefox/140")),
        )

    @Test
    fun `a fresh spec is returned and is the same object that was stored`() {
        val cache = cache()
        val stored = spec(start.plus(Duration.ofHours(6)))
        cache.put("v", stored)

        assertSame("a cache must not copy what it stored", stored, cache.get("v"))
    }

    @Test
    fun `an unknown expiry is kept, but only for the short window from when it was stored`() {
        val cache = cache()
        cache.put("v", spec(expiresAt = null))

        assertNotNull("an unknown expiry must still be cacheable", cache.get("v"))

        // The window is measured from the insertion, not from the read. This test earned its
        // keep: the first version of the cache computed the deadline from `now()` inside the
        // predicate, which is true at every instant, so a spec with no expiry lived for ever.
        clock = start.plus(Duration.ofMinutes(29))
        assertNotNull(cache.get("v"))

        clock = start.plus(Duration.ofMinutes(31))
        assertNull("a spec with no known expiry must not live indefinitely", cache.get("v"))
    }

    @Test
    fun `an unknown expiry is measured from insertion, not from the last read`() {
        val cache = cache()
        cache.put("v", spec(expiresAt = null))

        // Reading repeatedly must not extend the deadline - a cache whose entries are kept alive
        // by being looked at never expires, and that is a bug that hides behind passing tests.
        clock = start.plus(Duration.ofMinutes(20))
        assertNotNull(cache.get("v"))
        clock = start.plus(Duration.ofMinutes(29))
        assertNotNull(cache.get("v"))

        clock = start.plus(Duration.ofMinutes(31))
        assertNull("reads must not refresh the deadline", cache.get("v"))
    }

    @Test
    fun `a known expiry is trusted until the margin before it, not until it`() {
        val cache = cache()
        val expires = start.plus(Duration.ofHours(6))
        cache.put("v", spec(expires))

        // Five hours forty-four minutes: fifteen minutes left, still inside the margin.
        clock = start.plus(Duration.ofHours(5)).plus(Duration.ofMinutes(44))
        assertNotNull(cache.get("v"))

        // Five hours forty-six minutes: less than fifteen minutes left, no longer trusted.
        clock = start.plus(Duration.ofHours(5)).plus(Duration.ofMinutes(46))
        assertNull(
            "a URL that expires inside the margin must be re-resolved, not handed to a player",
            cache.get("v"),
        )
    }

    @Test
    fun `an already expired spec is never stored`() {
        val cache = cache()
        cache.put("v", spec(start.minus(Duration.ofMinutes(1))))

        assertEquals("a dead URL must not occupy the cache", 0, cache.size())
        assertNull(cache.get("v"))
    }

    @Test
    fun `evicting a refused URL means the next resolve is not handed the same one`() {
        val cache = cache()
        val stored = spec(start.plus(Duration.ofHours(6)))
        cache.put("v", stored)
        assertNotNull(cache.get("v"))

        cache.evict("v")

        assertNull(
            "a 403 on this URL must not be retried with the same URL from the cache",
            cache.get("v"),
        )
        assertEquals(0, cache.size())
    }

    @Test
    fun `a lookup drops the expired entry rather than leaving it`() {
        val cache = cache()
        cache.put("v", spec(start.plus(Duration.ofMinutes(20))))
        assertEquals(1, cache.size())

        // Past the fifteen-minute margin.
        clock = start.plus(Duration.ofMinutes(6))
        assertNull(cache.get("v"))
        assertEquals("an expired entry is removed on lookup, not merely skipped", 0, cache.size())
    }

    @Test
    fun `videos are independent - one expiring does not touch another`() {
        val cache = cache()
        cache.put("short", spec(start.plus(Duration.ofMinutes(20))))
        cache.put("long", spec(start.plus(Duration.ofHours(6))))

        clock = start.plus(Duration.ofMinutes(10))

        assertNull("the short one is inside its margin", cache.get("short"))
        assertNotNull("the long one is unaffected", cache.get("long"))
    }

    @Test
    fun `a spec with no expiry is not confused with one expiring now`() {
        val cache = cache()
        cache.put("none", spec(expiresAt = null))
        cache.put("now", spec(expiresAt = start))

        assertNotNull("unknown is short-lived, not already dead", cache.get("none"))
        assertNull("an expiry of exactly now is expired", cache.get("now"))
    }
}
