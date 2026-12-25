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
        assertEquals(9_000, request.connectTimeoutMs)
        assertEquals(9_000, request.readTimeoutMs)
    }
}
