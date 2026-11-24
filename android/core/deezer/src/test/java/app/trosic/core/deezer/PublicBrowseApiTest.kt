package app.trosic.core.deezer

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicBrowseApiTest {

    private class QueueHttp(responses: List<HttpResponse>) : Http {
        val requests = CopyOnWriteArrayList<HttpRequest>()
        private val queue = ConcurrentLinkedQueue(responses)

        override fun execute(request: HttpRequest): HttpResponse {
            requests.add(request)
            return queue.poll() ?: error("No public response queued for ${request.url}")
        }
    }

    @Test
    fun `same-path concurrent reads share one request and callers receive JSON copies`() = runBlocking {
        val http = GateHttp("""{"data":[{"id":1}]}""")
        val api = DeezerApi(http)
        val path = "chart/0/tracks?limit=6"

        val first = async(start = CoroutineStart.UNDISPATCHED) { api.callPublicApiCached(path) }
        assertTrue(http.started.await(2, TimeUnit.SECONDS))
        val second = async(start = CoroutineStart.UNDISPATCHED) { api.callPublicApiCached(path) }
        http.release.countDown()

        val one = first.await()
        one.getAsJsonArray("data").get(0).asJsonObject.addProperty("id", 99)
        val two = second.await()

        assertEquals(1, http.requests.size)
        assertEquals("GET", http.requests.single().method)
        assertEquals("https://api.deezer.com/$path", http.requests.single().url)
        assertEquals("1", two.getAsJsonArray("data").get(0).asJsonObject.get("id").asString)
    }

    @Test
    fun `expired cache entries are fetched again`() = runBlocking {
        val time = AtomicLong(10L)
        val http = QueueHttp(
            listOf(
                HttpResponse(200, """{"data":[{"id":1}]}""", emptyMap()),
                HttpResponse(200, """{"data":[{"id":2}]}""", emptyMap()),
            ),
        )
        val api = DeezerApi(http, clock = { time.get() })
        val path = "chart/0/albums?limit=5"

        assertEquals("1", api.callPublicApiCached(path, ttlMs = 50L)
            .getAsJsonArray("data").get(0).asJsonObject.get("id").asString)
        time.addAndGet(50L)
        assertEquals("2", api.callPublicApiCached(path, ttlMs = 50L)
            .getAsJsonArray("data").get(0).asJsonObject.get("id").asString)
        assertEquals(2, http.requests.size)
    }

    @Test
    fun `429 honors a zero retry-after and a successful response is cached`() = runBlocking {
        val http = QueueHttp(
            listOf(
                HttpResponse(429, "", mapOf("Retry-After" to listOf("0"))),
                HttpResponse(200, """{"data":[]}""", emptyMap()),
            ),
        )
        val api = DeezerApi(http)

        api.callPublicApiCached("genre?limit=20")
        api.callPublicApiCached("genre?limit=20")

        assertEquals(2, http.requests.size)
    }

    @Test
    fun `client errors are not retried or cached`() = runBlocking {
        val http = QueueHttp(
            listOf(
                HttpResponse(403, "denied", emptyMap()),
                HttpResponse(200, """{"data":[]}""", emptyMap()),
            ),
        )
        val api = DeezerApi(http)

        assertThrows(DeezerApiException::class.java) {
            runBlocking { api.callPublicApiCached("chart/0/podcasts?limit=4") }
        }
        runBlocking { api.callPublicApiCached("chart/0/podcasts?limit=4") }
        assertEquals(2, http.requests.size)
    }

    @Test
    fun `relative public paths reject traversal before opening a socket`() {
        val http = QueueHttp(emptyList())
        val api = DeezerApi(http)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { api.callPublicApiCached("../private") }
        }
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `cancelling a public read cancels its HTTP request handle`() = runBlocking {
        val http = BlockingHttp()
        val api = DeezerApi(http)
        val job = launch { api.callPublicApiCached("chart/0/tracks?limit=6") }
        yield()

        assertTrue(http.started.await(2, TimeUnit.SECONDS))
        job.cancelAndJoin()

        assertTrue(http.cancellation?.isCancelled == true)
        assertTrue(http.cancelObserved.await(2, TimeUnit.SECONDS))
    }

    private class GateHttp(private val body: String) : Http {
        val requests = CopyOnWriteArrayList<HttpRequest>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun execute(request: HttpRequest): HttpResponse {
            requests.add(request)
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS)) { "gate was not released" }
            return HttpResponse(200, body, emptyMap())
        }
    }

    private class BlockingHttp : Http {
        val started = CountDownLatch(1)
        val cancelObserved = CountDownLatch(1)
        @Volatile var cancellation: HttpCancellation? = null
            private set

        override fun execute(request: HttpRequest): HttpResponse {
            val handle = checkNotNull(request.cancellation)
            cancellation = handle
            started.countDown()
            while (!handle.isCancelled) {
                try {
                    Thread.sleep(5L)
                } catch (_: InterruptedException) {
                    // The cancellation handle is the actual contract; the worker is daemonized.
                }
            }
            cancelObserved.countDown()
            return HttpResponse(200, "{}", emptyMap())
        }
    }
}
