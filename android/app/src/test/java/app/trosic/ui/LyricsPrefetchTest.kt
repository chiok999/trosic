package app.trosic.ui

import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsOutcome
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.core.lyrics.LyricsProvider
import app.trosic.core.lyrics.LyricsQuery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Playing a track warms its lyrics ([prefetchLyrics]) so the lyrics page never starts cold.
 *
 * The warm-up and the page must build the identical query - same cache identity, same lookup
 * session - or the page would start a second provider walk while the first is still running.
 * These tests pin the query shape, the single shared walk, and the guards that keep a disabled
 * or title-less track from touching the network at play time.
 */
class LyricsPrefetchTest {

    /** Counts walks and optionally holds each one open so mid-flight attachment can be tested. */
    private class CountingProvider(
        private val gate: CompletableDeferred<Unit>? = null,
    ) : LyricsProvider {
        // First in DEFAULT_LYRICS_SOURCE_ORDER, so default preferences select it.
        override val name: String = "lrc.red"
        override val trust: Int = 0

        @Volatile
        var calls = 0

        override suspend fun search(query: LyricsQuery): List<LyricsHit> {
            calls++
            gate?.await()
            return emptyList()
        }
    }

    private fun harness(gate: CompletableDeferred<Unit>? = null): Triple<CountingProvider, CoroutineScope, LyricsLookup> {
        val provider = CountingProvider(gate)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val lookup = LyricsLookup(providers = listOf(provider), sessionScope = scope)
        return Triple(provider, scope, lookup)
    }

    private fun awaitCondition(description: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue(description, condition())
    }

    // ---- the shared query shape ----

    @Test
    fun `catalogue track ids pass through as the deezer id`() {
        val query = lyricsQueryFor(trackId = "12345", title = "Song", artist = "Artist", durationMs = 200_000L)
        assertEquals("12345", query.trackId)
        assertNull(query.cacheKey)
        assertEquals(200_000L, query.durationMs)
        assertEquals("Song", query.title)
        assertEquals("Artist", query.artist)
    }

    @Test
    fun `local media ids become a cache key, never a deezer id`() {
        // A content:// URI fed to the id-only provider would ask Deezer for lyrics of a
        // "track" that does not exist; the local identity belongs in cacheKey instead.
        val query = lyricsQueryFor(
            trackId = "content://media/external/audio/42",
            title = "Local Song",
            artist = "Local Artist",
            durationMs = 180_000L,
        )
        assertNull(query.trackId)
        assertEquals("local:content://media/external/audio/42:lyrics", query.cacheKey)
    }

    @Test
    fun `unknown durations stay unknown`() {
        val query = lyricsQueryFor(trackId = "12345", title = "Song", artist = "Artist", durationMs = 0L)
        assertNull(query.durationMs)
    }

    // ---- the warm-up itself ----

    @Test
    fun `prefetch starts the walk and the lyrics page attaches to the same session`() {
        val gate = CompletableDeferred<Unit>()
        val (provider, scope, lookup) = harness(gate)
        try {
            prefetchLyrics(
                lookup = lookup,
                trackId = "12345",
                title = "Song",
                artist = "Artist",
                durationMs = 200_000L,
                preferences = LyricsPreferences(),
            )
            awaitCondition("prefetch must start the provider walk immediately") { provider.calls == 1 }

            // The lyrics page opening mid-flight: same query, same preferences, same session.
            val page = lookup.observe(
                lyricsQueryFor("12345", "Song", "Artist", 200_000L),
                LyricsPreferences(),
            ) ?: error("session-owned lookup must hand back a flow")

            gate.complete(Unit)
            val outcome = runBlocking { withTimeout(10_000) { page.first { it != null } } }
            assertTrue("a provider with no sheet answers NotFound", outcome is LyricsOutcome.NotFound)

            // Grace period for a wrongly-started second walk to register its call.
            Thread.sleep(300)
            assertEquals("the page must attach to the prefetch, not walk again", 1, provider.calls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `disabled lyrics are never prefetched`() {
        val (provider, scope, lookup) = harness()
        try {
            prefetchLyrics(
                lookup = lookup,
                trackId = "12345",
                title = "Song",
                artist = "Artist",
                durationMs = 200_000L,
                preferences = LyricsPreferences(enabled = false),
            )
            Thread.sleep(300)
            assertEquals("off means off: no provider walk at play time", 0, provider.calls)

            // The lookup itself is fine - only the guard stopped the walk. Enabling lyrics
            // (the page opening with them on) still fetches through the normal path.
            val page = lookup.observe(
                lyricsQueryFor("12345", "Song", "Artist", 200_000L),
                LyricsPreferences(),
            ) ?: error("session-owned lookup must hand back a flow")
            awaitCondition("an enabled lookup still walks") { provider.calls == 1 }
            runBlocking { withTimeout(10_000) { page.first { it != null } } }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a track with no title is never prefetched`() {
        val (provider, scope, lookup) = harness()
        try {
            prefetchLyrics(
                lookup = lookup,
                trackId = "12345",
                title = "",
                artist = "Artist",
                durationMs = 200_000L,
                preferences = LyricsPreferences(),
            )
            prefetchLyrics(
                lookup = null,
                trackId = "12345",
                title = "Song",
                artist = "Artist",
                durationMs = 200_000L,
                preferences = LyricsPreferences(),
            )
            Thread.sleep(300)
            assertEquals("nothing to search for, nowhere to walk", 0, provider.calls)
        } finally {
            scope.cancel()
        }
    }
}
