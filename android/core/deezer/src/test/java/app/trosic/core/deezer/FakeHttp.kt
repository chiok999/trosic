package app.trosic.core.deezer

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A network that answers from a queue.
 *
 * Everything in this module is tested through it, so no test here can pass because the
 * machine it runs on happens to have a route to Deezer - and none of them can fail because it
 * does not. Requests are recorded so a test can assert on the URL, the headers and the body
 * that went out, which is the half of this client that is easy to get subtly wrong.
 */
class FakeHttp : Http {

    val requests = CopyOnWriteArrayList<HttpRequest>()

    private val queue = ArrayDeque<HttpResponse>()

    /** Answered when the queue runs dry, so a test does not have to predict every call. */
    var fallback: HttpResponse = HttpResponse(200, """{"results":{},"error":[]}""", emptyMap())

    /** Home's separate saved-artist request gets a harmless empty default without shifting fixtures. */
    var autoEmptySavedArtists: Boolean = true

    /**
     * The session id `deezer.ping` answers with.
     *
     * Served *without* consuming [queue], because the ping is a fixed part of the handshake
     * rather than a response a test is arranging: every authorization makes one, and making
     * each test queue it would shift every request index in the file by one and say nothing
     * new. Set to null to model a gateway that will not open a session.
     */
    var pingSession: String? = "session-id"

    /** How many pings have been served, for the tests that assert the handshake itself. */
    var pingCount: Int = 0
        private set

    /**
     * Answers for public API paths, keyed by the path after [DeezerApi.PUBLIC_API].
     *
     * Public calls do not consume [queue]: presenter tests arrange gateway fixtures and a
     * concurrent Explore read must not eat one. That is right for tests that are about something
     * else, but a test about a public endpoint has to answer it, so it registers the path here.
     * An unregistered path keeps answering the old empty `data`, so every existing test is
     * unaffected.
     */
    val publicBodies = mutableMapOf<String, String>()

    /**
     * Makes every public call fail, for the tests about a search that could fetch nothing.
     *
     * A 200 with no rows is "the catalog has nothing"; a 503 is "the catalog did not answer",
     * and the page treats those two differently - one is an empty result, the other is an error
     * with a retry. Only the second can be arranged with a registered body, so it is a flag.
     */
    var failingPublic: Boolean = false
    val failingPublicPaths = mutableSetOf<String>()

    /**
     * Requests that are not the session bootstrap.
     *
     * What most tests actually want to know is "did anything else go out", and counting raw
     * requests ties that to how many steps the handshake happens to have. This does not: adding
     * a call to the handshake leaves every one of these assertions alone.
     */
    val callCount: Int
        get() {
            var total = 0
            for (index in requests.indices) if (methodOf(index) != DeezerApi.METHOD_PING) total++
            return total
        }

    /** Queues a gateway answer: `{"results":…,"error":[]}`, the shape gw-light always uses. */
    fun enqueueResults(results: String, error: String = "[]", status: Int = 200, headers: Map<String, List<String>> = emptyMap()) {
        queue.addLast(HttpResponse(status, """{"results":$results,"error":$error}""", headers))
    }

    /** Queues a raw body, for the endpoints that do not use the results envelope. */
    fun enqueueBody(body: String, status: Int = 200, headers: Map<String, List<String>> = emptyMap()) {
        queue.addLast(HttpResponse(status, body, headers))
    }

    /** Queues a body that is not JSON at all - a captive portal, a 502 page, an empty 200. */
    fun enqueueGarbage(body: String = "<html>nope</html>", status: Int = 200) {
        queue.addLast(HttpResponse(status, body, emptyMap()))
    }

    val pending: Int get() = queue.size

    override suspend fun executeCancellable(request: HttpRequest): HttpResponse = execute(request)

    override fun execute(request: HttpRequest): HttpResponse {
        requests.add(request)
        // Matched on the method, not on whether a session is configured: a ping is answered by
        // the gateway either way, and letting one fall through to the queue would eat the
        // response the test arranged for the call after it.
        if (request.url.substringAfter("method=", "").substringBefore('&') == DeezerApi.METHOD_PING) {
            pingCount++
            val session = pingSession
            val results = if (session == null) "{}" else """{"SESSION":"$session"}"""
            return HttpResponse(200, """{"results":$results,"error":[]}""", emptyMap())
        }
        // Public Explore calls are concurrent and have their own fixtures in API tests. They
        // should not consume the queued gateway responses a presenter test arranged.
        if (request.url.startsWith(DeezerApi.PUBLIC_API)) {
            val path = request.url.removePrefix(DeezerApi.PUBLIC_API).removePrefix("/")
            if (failingPublic || path in failingPublicPaths) return HttpResponse(503, """{"error":{"type":"ServiceUnavailable"}}""", emptyMap())
            val body = publicBodies[path] ?: """{"data":[],"total":0}"""
            return HttpResponse(200, body, emptyMap())
        }
        // Home now makes a real profile-tab request for saved artists. Existing presenter tests
        // queue only the endpoint under test; answer this incidental request without consuming
        // the next fixture. Tests specifically covering getArtists() can turn this off.
        val decodedUrl = URLDecoder.decode(request.url, StandardCharsets.UTF_8.name())
        if (autoEmptySavedArtists && decodedUrl.contains("\"tab\":\"artists\"")) {
            return HttpResponse(200, """{"results":{"TAB":{"artists":{"data":[]}}},"error":[]}""", emptyMap())
        }
        return queue.removeFirstOrNull() ?: fallback
    }

    /** The [index]th request, or a failure that names how many there were. */
    fun request(index: Int): HttpRequest {
        check(index < requests.size) { "expected at least ${index + 1} requests, saw ${requests.size}" }
        return requests[index]
    }

    /** The gateway method of the [index]th request, read back out of its query string. */
    fun methodOf(index: Int): String? = request(index).url.substringAfter("method=", "").substringBefore('&')

    fun tokenOf(index: Int): String? = apiTokenOf(request(index))

    /** The `api_token` query value of [request], which is empty for the bootstrap calls. */
    fun apiTokenOf(request: HttpRequest): String? =
        request.url.substringAfter("api_token=", "").substringBefore('&')

    /**
     * Every request whose gateway method is [method], in order.
     *
     * Prefer this to counting indices: the handshake makes more than one call before the call a
     * test actually cares about, and a hardcoded index goes quietly wrong when that changes.
     */
    fun callsTo(method: String): List<HttpRequest> {
        val out = mutableListOf<HttpRequest>()
        for (index in requests.indices) if (methodOf(index) == method) out.add(requests[index])
        return out
    }
}
