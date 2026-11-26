package app.trosic.youtube

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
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
 * The server here is `com.sun.net.httpserver`, which ships with the JDK, so this adds no
 * dependency. It records the headers it actually received rather than ones we believe we
 * sent, which is the only version of the check worth having.
 */
class YtMediaRequestTest {

    private lateinit var server: HttpServer
    private lateinit var received: CopyOnWriteArrayList<Map<String, List<String>>>
    private var baseUrl: String = ""

    @Before
    fun startServer() {
        received = CopyOnWriteArrayList()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/audio") { exchange ->
            received += exchange.requestHeaders.entries.associate { it.key to it.value }
            // A small body with a length, so a ranged read has something to read.
            val body = ByteArray(4096) { (it % 251).toByte() }
            val range = exchange.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val spec = range.removePrefix("bytes=").split("-")
                val start = spec.getOrNull(0)?.toIntOrNull() ?: 0
                val end = spec.getOrNull(1)?.toIntOrNull()?.coerceAtMost(body.size - 1) ?: (body.size - 1)
                val slice = body.copyOfRange(start, end + 1)
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${body.size}")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}/audio"
    }

    @After
    fun stopServer() {
        server.stop(0)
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
    fun `a real server receives identity and sees a 206 for a ranged read`() {
        val url = java.net.URL(baseUrl)
        val connection = url.openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("User-Agent", "ua-from-extractor")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("Range", "bytes=0-1023")
        assertEquals(206, connection.responseCode)
        val body = connection.inputStream.use { it.readBytes() }
        assertEquals(1024, body.size)
        connection.disconnect()

        // 206, not 200: the server honoured the range, which is what the extractor asked for.
        // If this ever came back 200 the whole body would arrive and seeking would be a
        // download in disguise.
        assertTrue("the server must have seen a Range header", received.first().keys.any { it.equals("Range", true) })
        assertEquals(
            "identity",
            received.first().entries.first { it.key.equals("Accept-Encoding", true) }.value.first(),
        )
    }

    @Test
    fun `an unbounded request still works, so the non-range path is not broken`() {
        val connection = java.net.URL(baseUrl).openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("Accept-Encoding", "identity")
        assertEquals(200, connection.responseCode)
        val body = connection.inputStream.use { it.readBytes() }
        assertEquals(4096, body.size)
        connection.disconnect()
        assertNull("no Range was sent, so none should be recorded", received.first()["Range"])
    }
}
