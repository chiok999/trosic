package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTest {
    @Test
    fun `lyrics GETs carry the reference Accept header and Trosic identity`() = runTest {
        var captured: HttpRequest? = null
        val http = object : Http {
            override fun execute(request: HttpRequest): HttpResponse {
                captured = request
                return HttpResponse(200, "ok", emptyMap())
            }
        }

        assertTrue(http.getOrNull("https://example.test/lyrics") != null)
        assertEquals("application/json", captured?.headers?.get("Accept"))
        assertEquals(LYRICS_USER_AGENT, captured?.headers?.get("User-Agent"))
    }

    @Test
    fun `provider transport accepts the full 2xx success range and rejects non success status`() = runTest {
        val partialContent = object : Http {
            override fun execute(request: HttpRequest) = HttpResponse(206, "partial", emptyMap())
        }
        val forbidden = object : Http {
            override fun execute(request: HttpRequest) = HttpResponse(403, "forbidden", emptyMap())
        }

        assertTrue(partialContent.getOrNull("https://example.test/lyrics") != null)
        assertTrue(forbidden.getOrNull("https://example.test/lyrics") == null)
    }

    @Test
    fun `cancelling a provider request reaches the HTTP cancellation handle`() = runTest {
        val requestStarted = CompletableDeferred<HttpRequest>()
        val block = CountDownLatch(1)
        val http = object : Http {
            override fun execute(request: HttpRequest): HttpResponse {
                requestStarted.complete(request)
                block.await()
                return HttpResponse(200, "ok", emptyMap())
            }
        }
        val job = launch { http.getOrNull("https://example.test/lyrics") }

        val request = requestStarted.await()
        job.cancelAndJoin()
        block.countDown()

        assertTrue(request.cancellation?.isCancelled == true)
        assertEquals(3_000, request.connectTimeoutMs)
        assertEquals(6_000, request.readTimeoutMs)
    }
}
