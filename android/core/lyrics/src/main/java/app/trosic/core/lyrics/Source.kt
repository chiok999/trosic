package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse
import app.trosic.core.deezer.encodeQueryComponent
import java.util.concurrent.CancellationException

/**
 * One source of lyrics.
 *
 * A provider answers with [LyricsHit]s that carry *its own* idea of the title, artist, album
 * and duration - not the query's. That is the whole point: the ranking in `Rank.kt` cannot tell
 * a sheet that belongs to another recording of the same song from one that does not unless the
 * provider reports what the sheet says about itself.
 *
 * Every provider is a `suspend` function over the shared [Http] seam, so a test hands it a fake
 * that answers from a queue and never touches a socket.
 *
 * That seam blocks, so **whoever calls a provider owns the dispatcher**: [LyricsLookup] asks
 * them all on `Dispatchers.IO`, and so must any other caller.
 */
interface LyricsProvider {
    /** Also the key in the per-provider priority list. */
    val name: String

    /** Ranking bonus: sources that serve the app's own catalogue are trusted more. */
    val trust: Int

    /**
     * True for a provider that can answer from a track id alone.
     *
     * A query with no title cannot be searched for, so only these are asked - the others would
     * each send an empty keyword somewhere and report whatever came back as a candidate.
     */
    val answersByIdOnly: Boolean get() = false

    suspend fun search(query: LyricsQuery): List<LyricsHit>
}

/**
 * How every provider introduces itself.
 *
 * LRCLIB asks for it in its docs; the others sit behind CDNs that hand a request with no
 * `User-Agent` to a bot check. One string, so the app can be recognised (and unblocked) in one
 * place.
 */
const val LYRICS_USER_AGENT = "trosic (https://github.com/chiok999/trosic)"

/**
 * How long one provider may take.
 *
 * Shorter than a network timeout and deliberately so: a lookup fans out to several providers
 * and the screen wants *something* rather than the best possible answer, so a slow source is
 * dropped and the ranking runs with what arrived. The Dart used 9 s.
 */
const val PROVIDER_TIMEOUT_MS = 9_000

/** `https://host/path?a=1&b=2`, with every component encoded. */
fun queryUrl(host: String, path: String, params: List<Pair<String, String>>): String {
    val query = params.joinToString("&") { (key, value) ->
        "${encodeQueryComponent(key)}=${encodeQueryComponent(value)}"
    }
    return "https://$host$path" + if (query.isEmpty()) "" else "?$query"
}

/**
 * A GET, as the providers want one: a short budget, the shared user agent, and `null` instead
 * of an exception when the answer is not usable.
 *
 * "Not usable" is the common case here - a 404 from a search that matched nothing, a 429 from a
 * throttled host, an HTML error page - and every caller's answer to it is the same empty list,
 * so it is handled once rather than four times.
 */
suspend fun Http.getOrNull(
    url: String,
    extraHeaders: Map<String, String> = emptyMap(),
): HttpResponse? {
    val response = try {
        executeCancellable(
            HttpRequest(
                method = "GET",
                url = url,
                headers = mapOf("User-Agent" to LYRICS_USER_AGENT) + extraHeaders,
                connectTimeoutMs = PROVIDER_TIMEOUT_MS,
                readTimeoutMs = PROVIDER_TIMEOUT_MS,
            ),
        )
    } catch (cancelled: CancellationException) {
        // A timed-out or abandoned lookup must reach HttpCancellation so the socket can disconnect.
        throw cancelled
    } catch (error: Exception) {
        // A provider that cannot reach its host is an empty answer, not a failed lookup.
        return null
    }
    return if (response.status == 200) response else null
}
