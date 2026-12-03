package app.trosic.core.deezer

import com.google.gson.JsonElement
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The whole of this module's view of the network.
 *
 * One interface, deliberately: it is what lets the client be unit tested on the JVM with a
 * fake that returns canned Deezer responses, and it is the seam where the app can later put
 * OkHttp (with its connection pool and its proxy handling) without touching a line of the
 * client or the models. Nothing in `:core:deezer` opens a socket except [UrlConnectionHttp].
 */
interface Http {
    fun execute(request: HttpRequest): HttpResponse

    /** Run blocking requests off the caller and disconnect if the caller is cancelled. */
    suspend fun executeCancellable(request: HttpRequest): HttpResponse = suspendCancellableCoroutine { continuation ->
        val cancellation = HttpCancellation()
        val worker = Thread({
            try {
                val response = execute(request.copy(cancellation = cancellation))
                if (continuation.isActive) continuation.resume(response)
            } catch (e: Throwable) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
        }, "Trosic-Deezer-public")
        worker.isDaemon = true
        continuation.invokeOnCancellation { cancellation.cancel(); worker.interrupt() }
        worker.start()
    }
}

/** A cancellation handle for public requests whose caller has become stale. */
class HttpCancellation {
    private val cancelled = AtomicBoolean(false)
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)

    val isCancelled: Boolean get() = cancelled.get()

    fun cancel() {
        cancelled.set(true)
        activeConnection.getAndSet(null)?.disconnect()
    }

    internal fun attach(connection: HttpURLConnection) {
        if (cancelled.get()) {
            connection.disconnect()
            throw CancellationException("HTTP request was cancelled")
        }
        activeConnection.set(connection)
        if (cancelled.get()) {
            activeConnection.getAndSet(null)?.disconnect()
            throw CancellationException("HTTP request was cancelled")
        }
    }

    internal fun detach(connection: HttpURLConnection) {
        activeConnection.compareAndSet(connection, null)
    }
}

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** Sent as-is. A Deezer gw-light call always has a body - `null` is encoded as `"null"`. */
    val body: String? = null,
    /** Off for the share-link probe, which wants the `Location` header instead of the target. */
    val followRedirects: Boolean = true,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 30_000,
    /** Optional cancellation for transient public browse calls; gateway behavior stays unchanged. */
    val cancellation: HttpCancellation? = null,
)

data class HttpResponse(
    val status: Int,
    val body: String,
    /** Header name as the server spelled it to the values it sent, in order. */
    val headers: Map<String, List<String>>,
) {
    /**
     * Every value of [name], matched case-insensitively.
     *
     * HTTP header names are case-insensitive but the maps they land in are not, and
     * `Set-Cookie` is exactly the header whose spelling varies between servers. Dart's
     * client reads `res.headers['set-cookie']`, which only works because package:http
     * lowercases keys on the way in.
     */
    fun headersNamed(name: String): List<String> {
        for ((key, values) in headers) {
            if (key.equals(name, ignoreCase = true)) return values
        }
        return emptyList()
    }

    val setCookies: List<String> get() = headersNamed("Set-Cookie")
}

/** The body as JSON, or null when it is blank or malformed. */
fun HttpResponse.json(): JsonElement? = body.parseJson()

/**
 * Keeps the cookies one flow collects, so the next request can send them back.
 *
 * Ported from `lib/utils/cookie_manager.dart`, which the ARL login depends on: Deezer answers
 * the first anonymous `deezer.getUserData` with a `sid`, and only then will
 * `connect.deezer.com` hand out an access token, and only then will `user.getArl` answer.
 * Lose one hop of that and the login fails with no useful error.
 *
 * Attribute names are matched case-insensitively here, where the Dart checked `path`,
 * `expires`, `domain` and `sameSite` exactly - so `Max-Age` and `SameSite` were being sent
 * back as if they were cookies.
 */
class CookieJar {
    private val cookies = LinkedHashMap<String, String>()

    val isEmpty: Boolean get() = cookies.isEmpty()

    fun reset() {
        cookies.clear()
    }

    fun absorb(response: HttpResponse) {
        for (setCookie in response.setCookies) {
            for (segment in setCookie.split(';')) {
                val index = segment.indexOf('=')
                if (index <= 0) continue
                val name = segment.substring(0, index).trim()
                val value = segment.substring(index + 1).trim()
                if (name.isEmpty() || name.lowercase() in ATTRIBUTES) continue
                cookies[name] = value
            }
        }
    }

    fun get(name: String): String? = cookies[name]

    /** `a=1;b=2`, or null when nothing has been collected. */
    fun headerValue(): String? =
        if (cookies.isEmpty()) null else cookies.entries.joinToString(";") { "${it.key}=${it.value}" }

    private companion object {
        val ATTRIBUTES = setOf(
            "path", "expires", "domain", "samesite", "max-age", "secure", "httponly", "version", "comment",
        )
    }
}

/**
 * `HttpURLConnection` behind [Http].
 *
 * Chosen because it is in the platform on both the JVM and Android: this module then has no
 * HTTP dependency at all, which keeps it unit-testable and keeps one less library in the APK.
 * If the app ever needs a connection pool, connection coalescing or HTTP/2 for these hosts,
 * swap in an OkHttp implementation of [Http] - that is the only change required.
 */
class UrlConnectionHttp : Http {

    override fun execute(request: HttpRequest): HttpResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            request.cancellation?.attach(connection)
            connection.requestMethod = request.method
            connection.instanceFollowRedirects = request.followRedirects
            connection.connectTimeout = request.connectTimeoutMs
            connection.readTimeout = request.readTimeoutMs
            for ((name, value) in request.headers) connection.setRequestProperty(name, value)

            if (request.body != null) {
                connection.doOutput = true
                val bytes = request.body.toByteArray(Charsets.UTF_8)
                connection.outputStream.use { it.write(bytes) }
            }

            val status = connection.responseCode
            // Errors arrive on a different stream, and reading the wrong one throws instead of
            // returning the body - which is where Deezer's actual error message lives.
            val stream = if (status in 200..399) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readFully() }?.toString(Charsets.UTF_8) ?: ""

            // HttpURLConnection exposes headers by index because one name can repeat - which is
            // exactly the Set-Cookie case, so the values have to stay a list.
            val collected = LinkedHashMap<String, MutableList<String>>()
            // ARL rotation lands in a late Set-Cookie. HttpURLConnection numbers every header,
            // so walking until the name disappears is the only way to see them all. Index 0 is
            // the status line and has no key.
            var index = 1
            while (true) {
                val name = connection.getHeaderFieldKey(index) ?: break
                val value = connection.getHeaderField(index) ?: break
                collected.getOrPut(name) { mutableListOf() }.add(value)
                index++
            }
            return HttpResponse(status, body, collected)
        } finally {
            request.cancellation?.detach(connection)
            connection.disconnect()
        }
    }
}

/**
 * Drains a stream.
 *
 * Not named `readAllBytes`: that is a JDK 9 member of `InputStream`, so an extension with that
 * name would be shadowed by the member wherever this is compiled against a modern JDK, and the
 * call would then be a virtual call to a method Android only added in API 33 - a
 * `NoSuchMethodError` on every device this app still supports (minSdk 26).
 */
private fun java.io.InputStream.readFully(): ByteArray {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val read = read(chunk)
        if (read < 0) break
        buffer.write(chunk, 0, read)
    }
    return buffer.toByteArray()
}

/**
 * Percent-encodes one query value with Dart's `Uri.encodeQueryComponent` rules.
 *
 * Not `URLEncoder`: that one encodes for `application/x-www-form-urlencoded`, so a space
 * becomes `+` and `*` survives. A search query or an email address has to reach Deezer as
 * `%20`/`%2B`, or the gateway sees a different string than the user typed. Public because
 * `:core:lyrics` builds search URLs for four other hosts under the same rule.
 */
fun encodeQueryComponent(value: String): String {
    val out = StringBuilder(value.length)
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        if (code < 0x80 && char in UNRESERVED) {
            out.append(char)
        } else {
            out.append('%').append(HEX[(code shr 4) and 0x0F]).append(HEX[code and 0x0F])
        }
    }
    return out.toString()
}

/** `a=1&b=2`, with both sides encoded. */
internal fun buildQuery(pairs: List<Pair<String, String>>): String =
    pairs.joinToString("&") { (key, value) -> "${encodeQueryComponent(key)}=${encodeQueryComponent(value)}" }

private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()"
private const val HEX = "0123456789ABCDEF"
