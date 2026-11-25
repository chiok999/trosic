package app.trosic.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * The entry point for the no-login YouTube route.
 *
 * One instance per process. Constructs the ktor client and the [InnerTube] session, keeps
 * the anonymous visitor identity alive across calls, and hands out the two interfaces the
 * rest of the app talks to.
 *
 * ## Why a visitor id is bootstrapped rather than fetched per call
 *
 * InnerTube identifies a client, not a user, and an anonymous client needs a `visitorData`
 * blob before requests are well-formed. Fetching one per request would be a round trip on
 * every search and would also look, to Google, exactly like what it is. One session, reused,
 * is both cheaper and more faithful to how the real clients behave.
 *
 * The bootstrap is idempotent and serialised behind a mutex, so concurrent callers on a cold
 * start produce one fetch rather than a thundering herd.
 *
 * ## Why this class holds no credentials
 *
 * There are none to hold. No Google account is ever signed in on this path, which is what
 * makes it work at all: Google blocks third-party *sign-in*, not anonymous playback. A
 * consequence worth naming - there is no session to leak between users, so the cross-account
 * protections the Deezer path needs have nothing to protect here.
 */
class YouTubeMusic private constructor(
    private val innerTube: InnerTube,
    private val httpClient: HttpClient,
) : AutoCloseable {

    private val bootstrapMutex = Mutex()

    @Volatile
    private var bootstrapped = false

    val catalog: YtCatalog = InnertubexCatalog(innerTube)
    val streamResolver: YtStreamResolver = InnertubexStreamResolver(innerTube)

    /**
     * Ensures an anonymous visitor identity exists.
     *
     * Safe to call before every operation; only the first call does work. Failure is not
     * fatal and is deliberately not cached as fatal: a request made without a visitor id can
     * still succeed, so a failed bootstrap should degrade the session rather than break it.
     */
    suspend fun ensureSession() {
        if (bootstrapped) return
        bootstrapMutex.withLock {
            if (bootstrapped) return
            runCatching { innerTube.fetchFreshVisitorData() }
            bootstrapped = true
        }
    }

    override fun close() {
        httpClient.close()
    }

    companion object {
        /**
         * Builds an anonymous client.
         *
         * The timeouts are the ones playback actually needs: extraction makes several
         * sequential requests, so a 10 s read timeout would fire mid-extraction on a slow
         * mobile connection. Connect stays short so an unreachable network fails fast rather
         * than stalling the queue.
         */
        fun create(): YouTubeMusic {
            val json = Json {
                ignoreUnknownKeys = true
                isLenient = true
                explicitNulls = false
            }
            val httpClient = HttpClient(OkHttp) {
                expectSuccess = false
                install(ContentNegotiation) { json(json) }
                install(HttpTimeout) {
                    connectTimeoutMillis = 15_000
                    requestTimeoutMillis = 60_000
                    socketTimeoutMillis = 60_000
                }
            }
            return YouTubeMusic(
                innerTube = InnerTube(httpClient, logger = InnerTubeLogger.NONE),
                httpClient = httpClient,
            )
        }
    }
}
