package app.trosic.playback

import app.trosic.youtube.YtMediaRequest
import app.trosic.youtube.YtStreamSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Classifying what the CDN said.
 *
 * The distinction this class exists to draw is refusal versus unreachability, and within refusal
 * which statuses are worth another client. Getting `206` wrong loses playback that works;
 * getting `403` wrong either gives up on a video another client could serve, or retries a video
 * that no client can serve.
 */
class YtStreamValidatorTest {

    private fun spec(url: String = "https://rr1.googlevideo.com/videoplayback?x=1"): YtStreamSpec =
        YtStreamSpec(
            url = url,
            headers = mapOf("User-Agent" to "Firefox/140", "Accept" to "*/*"),
            expiresAt = null,
            mimeType = "audio/webm",
            clientProfile = "TVHTML5_SIMPLY",
            media = YtMediaRequest(headers = mapOf("User-Agent" to "Firefox/140")),
        )

    @Test
    fun `206 is playable - it is the expected answer to a ranged read`() {
        val result = YtStreamValidator.classify(206)
        assertTrue(result is YtStreamValidator.Result.Playable)
        assertEquals(206, (result as YtStreamValidator.Result.Playable).status)
    }

    @Test
    fun `classification alone reports no bytes, so a caller cannot mistake it for evidence`() {
        // Classifying a status is not the same claim as having received media. The byte count
        // is filled in by `probe`; a status-only answer says "the server answered", nothing more.
        val result = YtStreamValidator.classify(206) as YtStreamValidator.Result.Playable
        assertEquals(0, result.bytes)
    }

    @Test
    fun `200 is playable - a server may ignore the range and send the body anyway`() {
        // Treating 200 as failure would reject a stream the player reads perfectly well.
        assertTrue(YtStreamValidator.classify(200) is YtStreamValidator.Result.Playable)
    }

    @Test
    fun `403 is refused and carries its code, because 403 is a routing decision`() {
        val result = YtStreamValidator.classify(403)
        assertEquals(403, (result as YtStreamValidator.Result.Refused).status)
    }

    @Test
    fun `410 is refused - the media is gone, not misrouted`() {
        assertEquals(
            410,
            (YtStreamValidator.classify(410) as YtStreamValidator.Result.Refused).status,
        )
    }

    @Test
    fun `429 is refused - rate limiting is not the client's fault`() {
        assertEquals(
            429,
            (YtStreamValidator.classify(429) as YtStreamValidator.Result.Refused).status,
        )
    }

    @Test
    fun `404 is refused`() {
        assertTrue(YtStreamValidator.classify(404) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `500 is refused - a server error means the probe learned nothing about routing`() {
        assertTrue(YtStreamValidator.classify(500) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `302 is not playable - an unfollowed redirect is not content`() {
        // If a redirect ever survives to here, something is wrong with the request; calling it
        // playable would hand the player a URL that answers with a header and no bytes.
        assertTrue(YtStreamValidator.classify(302) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `the probe sends exactly the headers playback sends, plus Range`() {
        val headers = YtStreamValidator.probeHeaders(spec())

        assertEquals("bytes=0-1", headers["Range"])
        assertEquals("Firefox/140", headers["User-Agent"])
        assertEquals("the request's own header set must survive", "*/*", headers["Accept"])
    }

    @Test
    fun `the probe never overrides a header the request already set`() {
        val withAcceptEncoding =
            YtStreamSpec(
                url = "https://rr1.googlevideo.com/videoplayback",
                headers = emptyMap(),
                expiresAt = null,
                mimeType = null,
                clientProfile = "WEB_REMIX",
                media = YtMediaRequest(headers = mapOf("Accept-Encoding" to "identity")),
            )
        // Media hosts answer gzip-compressed bodies badly for ranged reads; whatever the request
        // decided must be what goes on the wire.
        assertEquals("identity", YtStreamValidator.probeHeaders(withAcceptEncoding)["Accept-Encoding"])
    }

    @Test
    fun `the probe adds Range without disturbing the rest of the request`() {
        val base = YtMediaRequest(headers = mapOf("User-Agent" to "Firefox/140")).resolvedHeaders()
        val probed = YtStreamValidator.probeHeaders(spec())

        assertEquals(
            "every header playback sends must also be probed",
            base.keys - setOf("Range"),
            probed.keys - setOf("Range"),
        )
    }

    // ---------------------------------------------------------------------------------------
    // The probe itself, against a real HTTP server.
    //
    // `classify` is arithmetic; the interesting failures are in the request - a header dropped on
    // the way out, a redirect not followed, a response code read from the wrong place. Those only
    // appear over a socket, so this test runs one on the loopback interface. It is the same shape
    // as the earlier recorded-server tests: a plain ServerSocket, because `com.sun.net.httpserver`
    // is not on the Android unit test classpath.
    // ---------------------------------------------------------------------------------------

    /** What a recording server saw, and what it answered. */
    private class Recorded(val requestLine: String, val headers: Map<String, String>)

    private fun serveOnce(
        status: String,
        body: ByteArray = ByteArray(0),
        extraHeaders: String = "",
    ): Pair<Int, (() -> Recorded?)> {
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        // Written by the server thread and read by the test thread; an AtomicReference makes
        // the hand-off explicit rather than relying on socket I/O for a memory barrier.
        val recorded = java.util.concurrent.atomic.AtomicReference<Recorded?>(null)
        val worker =
            Thread {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    val requestLine = input.readLine() ?: ""
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isBlank()) break
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            headers[line.substring(0, colon).trim().lowercase()] =
                                line.substring(colon + 1).trim()
                        }
                    }
                    recorded.set(Recorded(requestLine, headers))
                    val out = socket.getOutputStream()
                    val head =
                        "HTTP/1.1 $status\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            extraHeaders +
                            "Connection: close\r\n\r\n"
                    out.write(head.toByteArray())
                    out.write(body)
                    out.flush()
                }
                server.close()
            }
        worker.isDaemon = true
        worker.start()
        return port to { recorded.get() }
    }

    @Test
    fun `a 206 with a byte is playable and reports the byte`() = kotlinx.coroutines.runBlocking {
        val (port, recorded) = serveOnce("206 Partial Content", body = byteArrayOf(42))
        val result = YtStreamValidator.probe(spec("http://127.0.0.1:$port/audio"), 2_000, 2_000)

        val playable = result as YtStreamValidator.Result.Playable
        assertEquals(206, playable.status)
        assertEquals("one byte actually arrived", 1, playable.bytes)
        // The request is a GET: the player will use GET, so the probe must too.
        val seen = requireNotNull(recorded()) { "the server thread recorded nothing" }
        assertTrue("the probe must use GET: ${seen.requestLine}", seen.requestLine.startsWith("GET "))
    }

    @Test
    fun `the probe puts Range and the extractor's headers on the wire`() =
        kotlinx.coroutines.runBlocking {
            val (port, recorded) = serveOnce("206 Partial Content", body = byteArrayOf(42))
            YtStreamValidator.probe(spec("http://127.0.0.1:$port/audio"), 2_000, 2_000)

            val seen = requireNotNull(recorded()) { "the server thread recorded nothing" }
            assertEquals("bytes=0-1", seen.headers["range"])
            assertEquals("Firefox/140", seen.headers["user-agent"])
        }

    @Test
    fun `a 403 over a socket is refused with its status`() = kotlinx.coroutines.runBlocking {
        val (port, _) = serveOnce("403 Forbidden")
        val result = YtStreamValidator.probe(spec("http://127.0.0.1:$port/audio"), 2_000, 2_000)
        assertEquals(403, (result as YtStreamValidator.Result.Refused).status)
    }

    @Test
    fun `a 206 with an empty body is playable but reports zero bytes`() =
        kotlinx.coroutines.runBlocking {
            // This is the case the factory treats as a failure: the server answered, but sent
            // nothing, and "answered" is not "served".
            val (port, _) = serveOnce("206 Partial Content", body = ByteArray(0))
            val result = YtStreamValidator.probe(spec("http://127.0.0.1:$port/audio"), 2_000, 2_000)
            val playable = result as YtStreamValidator.Result.Playable
            assertEquals(206, playable.status)
            assertEquals(0, playable.bytes)
        }

    @Test
    fun `a closed port is unreachable, not a refusal`() = kotlinx.coroutines.runBlocking {
        // Reserve and immediately release a port, so nothing is listening on it.
        val port = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use {
            it.localPort
        }
        val result = YtStreamValidator.probe(spec("http://127.0.0.1:$port/audio"), 1_000, 1_000)
        // The distinction matters: an unreachable host must not send the queue looking for
        // another client, because no client will reach it.
        assertTrue(
            "expected Unreachable, got $result",
            result is YtStreamValidator.Result.Unreachable,
        )
    }
}
