package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Lyrics-only OkHttp transport, following BitChord's LyricsHttp request path.
 *
 * BitChord builds lyric requests with OkHttp, a six-second call timeout, a three-second connect
 * timeout, a User-Agent, and `Accept: application/json`. Trosic's provider code still uses its
 * injectable [Http] boundary; this adapter replaces URLConnection only for lyrics requests and
 * leaves Deezer's own client unchanged.
 */
class OkHttpLyricsHttp internal constructor(
    private val baseClient: OkHttpClient,
) : Http {
    constructor() : this(OkHttpClient())
    override fun execute(request: HttpRequest): HttpResponse =
        newCall(request).execute().use(::responseOf)

    override suspend fun executeCancellable(request: HttpRequest): HttpResponse =
        suspendCancellableCoroutine { continuation ->
            val call = newCall(request)
            continuation.invokeOnCancellation {
                request.cancellation?.cancel()
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use(::responseOf)
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }

    private fun newCall(request: HttpRequest): Call {
        val client = baseClient.newBuilder()
            .callTimeout(request.readTimeoutMs.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
            .connectTimeout(request.connectTimeoutMs.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(request.readTimeoutMs.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(request.followRedirects)
            .followSslRedirects(request.followRedirects)
            .build()

        require(request.method.equals("GET", ignoreCase = true)) {
            "The lyrics OkHttp adapter only supports the GET requests used by the selected providers"
        }
        val builder = Request.Builder().url(request.url).get()
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        return client.newCall(builder.build())
    }

    private fun responseOf(response: Response): HttpResponse {
        val headers = linkedMapOf<String, List<String>>()
        for (name in response.headers.names()) {
            headers[name] = response.headers.values(name)
        }
        return HttpResponse(
            status = response.code,
            body = response.body?.string().orEmpty(),
            headers = headers,
        )
    }

}
