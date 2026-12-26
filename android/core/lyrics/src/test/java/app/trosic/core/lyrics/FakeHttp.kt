package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse

/**
 * A network that answers by URL.
 *
 * Routed rather than queued because the providers ask several hosts *at once*: a queue would make
 * every test depend on the order coroutines happen to finish in. Recording the requests is the
 * other half - the URLs are the part of a provider that is easy to get subtly wrong and
 * impossible to notice until a host starts answering 400.
 */
class FakeHttp : Http {

    val requests = java.util.Collections.synchronizedList(mutableListOf<HttpRequest>())

    private val routes = mutableListOf<Route>()

    private class Route(val contains: String, val response: HttpResponse)

    /** Answers any request whose URL contains [contains]; the first registration wins. */
    fun answer(contains: String, body: String, status: Int = 200) {
        routes.add(Route(contains, HttpResponse(status, body, emptyMap())))
    }

    /** Answers with a status and no body, for the "the host said no" cases. */
    fun fail(contains: String, status: Int) {
        routes.add(Route(contains, HttpResponse(status, "", emptyMap())))
    }

    override fun execute(request: HttpRequest): HttpResponse {
        requests.add(request)
        return routes.firstOrNull { it.contains in request.url }?.response
            ?: HttpResponse(404, "no route for ${request.url}", emptyMap())
    }

    fun urls(): List<String> = synchronized(requests) { requests.map { it.url } }

    fun urlsTo(contains: String): List<String> = urls().filter { contains in it }

    fun requestTo(contains: String): HttpRequest =
        synchronized(requests) { requests.firstOrNull { contains in it.url } }
            ?: error("nothing was asked for $contains; saw ${urls()}")
}
