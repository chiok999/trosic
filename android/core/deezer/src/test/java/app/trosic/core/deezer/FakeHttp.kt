package app.trosic.core.deezer

/**
 * A network that answers from a queue.
 *
 * Everything in this module is tested through it, so no test here can pass because the
 * machine it runs on happens to have a route to Deezer - and none of them can fail because it
 * does not. Requests are recorded so a test can assert on the URL, the headers and the body
 * that went out, which is the half of this client that is easy to get subtly wrong.
 */
class FakeHttp : Http {

    val requests = mutableListOf<HttpRequest>()

    private val queue = ArrayDeque<HttpResponse>()

    /** Answered when the queue runs dry, so a test does not have to predict every call. */
    var fallback: HttpResponse = HttpResponse(200, """{"results":{},"error":[]}""", emptyMap())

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

    override fun execute(request: HttpRequest): HttpResponse {
        requests.add(request)
        return queue.removeFirstOrNull() ?: fallback
    }

    /** The [index]th request, or a failure that names how many there were. */
    fun request(index: Int): HttpRequest {
        check(index < requests.size) { "expected at least ${index + 1} requests, saw ${requests.size}" }
        return requests[index]
    }

    /** The gateway method of the [index]th request, read back out of its query string. */
    fun methodOf(index: Int): String? = request(index).url.substringAfter("method=", "").substringBefore('&')

    fun tokenOf(index: Int): String? = request(index).url.substringAfter("api_token=", "").substringBefore('&')
}
