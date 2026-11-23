package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater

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

/**
 * Packs a KRC sheet the way KuGou serves it: 4-byte header, XOR with the client key, deflate,
 * base64.
 *
 * The key is written out again here on purpose - a test that reuses the implementation's own
 * constant would still pass if the constant were wrong.
 */
fun packKrc(text: String): String {
    val cipher = intArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69,
    )

    val deflater = Deflater()
    deflater.setInput(text.toByteArray(Charsets.UTF_8))
    deflater.finish()
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(4096)
    while (!deflater.finished()) {
        val written = deflater.deflate(chunk)
        out.write(chunk, 0, written)
    }
    deflater.end()
    val deflated = out.toByteArray()

    val packed = ByteArray(4 + deflated.size)
    packed[0] = 'k'.code.toByte()
    packed[1] = 'r'.code.toByte()
    packed[2] = 'c'.code.toByte()
    packed[3] = '1'.code.toByte()
    for (i in deflated.indices) {
        packed[4 + i] = (deflated[i].toInt() xor cipher[i % cipher.size]).toByte()
    }
    return Base64.getEncoder().encodeToString(packed)
}
