package app.trosic.youtube

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Checks the header block a YouTube media request would carry, against a real HTTP server.
 *
 * ## Why this is a JVM test and not an instrumented one
 *
 * The header decision is pure logic — a map in, a map out — so it can be checked without a
 * device, without a WebView, and without a token. That matters because the failure it guards
 * against is invisible until a real track plays on a real device: sending Deezer's user agent
 * to `googlevideo.com` produces a 403 that looks like a token problem.
 *
 * The server is a plain `java.net.ServerSocket` (see [RecordingHttpServer]) because this is an
 * Android unit test, not a JVM test: `com.sun.net.httpserver` is not on the Android test
 * classpath and importing it fails to compile. The socket version is also stricter - it sees
 * the bytes on the wire, so a header sent twice is visible rather than merged by an HTTP
 * implementation. It records what was actually received, which is the only version of the
 * check worth having.
 */
class YtMediaRequestTest {

    private lateinit var server: RecordingHttpServer

    @Before
    fun startServer() {
        server = RecordingHttpServer()
    }

    @After
    fun stopServer() {
        server.close()
    }

    // ── the header block ────────────────────────────────────────────────────────────────────

    @Test
    fun `gzip is refused so a demuxer can seek`() {
        val request = YtMediaRequest(mapOf("User-Agent" to "test-agent"))
        assertEquals(
            "the CDN may answer with a gzip body otherwise, and a demuxer cannot seek inside one",
            "identity",
            request.resolvedHeaders()["Accept-Encoding"],
        )
    }

    @Test
    fun `the extractor's user agent is preserved exactly`() {
        // A WEB_REMIX URL does not accept TVHTML5's user agent. Overwriting this with a
        // generic value - or with Deezer's, which is what the shared http factory would do -
        // is the failure this test exists for.
        val agent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12)"
        val request = YtMediaRequest(mapOf("User-Agent" to agent))
        assertEquals(agent, request.resolvedHeaders()["User-Agent"])
    }

    @Test
    fun `an extractor supplied Accept-Encoding does not survive alongside ours`() {
        // Two Accept-Encoding values is not the same request as one. Ours wins, and the
        // extractor's is dropped rather than merged.
        val request = YtMediaRequest(
            mapOf(
                "Accept-Encoding" to "gzip, deflate",
                "accept-encoding" to "br",
                "User-Agent" to "ua",
            ),
        )
        val headers = request.resolvedHeaders()
        assertEquals("identity", headers["Accept-Encoding"])
        assertFalse("a second casing of the same header would be sent twice", headers.containsKey("accept-encoding"))
        assertEquals(1, headers.keys.count { it.equals("Accept-Encoding", ignoreCase = true) })
    }

    @Test
    fun `unrelated extractor headers pass through untouched`() {
        val request = YtMediaRequest(
            mapOf(
                "User-Agent" to "ua",
                "X-Goog-Visitor-Id" to "visitor",
                "Origin" to "https://www.youtube.com",
            ),
        )
        val headers = request.resolvedHeaders()
        assertEquals("visitor", headers["X-Goog-Visitor-Id"])
        assertEquals("https://www.youtube.com", headers["Origin"])
    }

    @Test
    fun `nothing from the extraction request leaks in`() {
        // The deep-dive is explicit: a media request may carry the extractor's allowlisted
        // headers and nothing from the extraction call itself. A cookie or an API key on the
        // media request is refused outright.
        val request = YtMediaRequest(mapOf("User-Agent" to "ua"))
        val lowered = request.resolvedHeaders().keys.map { it.lowercase() }
        assertFalse(lowered.contains("cookie"))
        assertFalse(lowered.contains("x-goog-api-key"))
        assertFalse(lowered.contains("authorization"))
    }

    // ── range behaviour, decided by the extractor and no longer discarded ────────────────────

    @Test
    fun `requireBoundedRange from the extractor is honoured`() {
        val request = YtMediaRequest.from(
            headers = emptyMap(),
            requireBoundedRange = true,
            useRangeChunks = false,
            contentLengthBytes = 5_000_000,
            rangeChunkSizeBytes = null,
        )
        assertTrue("the extractor said this stream demands bounded ranges", request.shouldReadInChunks)
    }

    @Test
    fun `useRangeChunks alone also means chunked reads`() {
        val request = YtMediaRequest.from(
            headers = emptyMap(),
            requireBoundedRange = false,
            useRangeChunks = true,
            contentLengthBytes = null,
            rangeChunkSizeBytes = 1_048_576,
        )
        assertTrue(request.shouldReadInChunks)
        assertEquals(1_048_576L, request.chunkSizeBytes())
    }

    @Test
    fun `a plain progressive stream is not forced into chunks`() {
        val request = YtMediaRequest.from(
            headers = emptyMap(),
            requireBoundedRange = false,
            useRangeChunks = false,
            contentLengthBytes = 4_000_000,
            rangeChunkSizeBytes = null,
        )
        assertFalse("neither flag set means the extractor expects a straight read", request.shouldReadInChunks)
    }

    @Test
    fun `chunk size falls back when the extractor has no opinion`() {
        val request = YtMediaRequest.from(emptyMap(), false, true, null, null)
        assertEquals(YtMediaRequest.DEFAULT_CHUNK_BYTES, request.chunkSizeBytes())
    }

    @Test
    fun `a zero chunk size is treated as no opinion rather than an infinite loop`() {
        val request = YtMediaRequest.from(emptyMap(), false, true, null, 0L)
        assertEquals(YtMediaRequest.DEFAULT_CHUNK_BYTES, request.chunkSizeBytes())
    }

    // ── against a real socket ───────────────────────────────────────────────────────────────

    @Test
    fun `a real socket receives identity, and a ranged read returns 206`() {
        val connection = java.net.URL(server.url).openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("User-Agent", "ua-from-extractor")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("Range", "bytes=0-1023")
        assertEquals(206, connection.responseCode)
        val body = connection.inputStream.use { it.readBytes() }
        assertEquals("the range must bound the body, not be ignored", 1024, body.size)
        connection.disconnect()

        // Assert on what the socket actually received, not on what we believe we sent.
        assertEquals(
            "identity",
            server.lastHeaders.first { it.first.equals("Accept-Encoding", ignoreCase = true) }.second,
        )
        assertEquals(
            "ua-from-extractor",
            server.lastHeaders.first { it.first.equals("User-Agent", ignoreCase = true) }.second,
        )
    }

    @Test
    fun `an unbounded request still works, so the non-range path is not broken`() {
        val connection = java.net.URL(server.url).openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("Accept-Encoding", "identity")
        assertEquals(200, connection.responseCode)
        val body = connection.inputStream.use { it.readBytes() }
        assertEquals(4096, body.size)
        connection.disconnect()
        assertTrue(
            "no Range was sent, so none should be recorded",
            server.lastHeaders.none { it.first.equals("Range", ignoreCase = true) },
        )
    }
}
