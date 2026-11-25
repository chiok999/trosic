package app.trosic.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    private val extractor: InnerTubeExtractor,
) : AutoCloseable {

    private val bootstrapMutex = Mutex()

    /** For optional background work that must not outlive the client. */
    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var bootstrapped = false

    val catalog: YtCatalog = InnertubexCatalog(innerTube)

    private val resolver: InnertubexStreamResolver = InnertubexStreamResolver(extractor)

    val streamResolver: YtStreamResolver = resolver

    /**
     * Warms client discovery and the player-script cache in the background.
     *
     * Optional by design - a cold first play still works, merely slower - so this returns
     * without waiting and swallows its own failure. Called once, when the YouTube route is
     * first opened, not at app start: a user who never touches this route should not pay for
     * a request to YouTube.
     */
    fun prewarm() {
        bootstrapScope.launch { runCatching { resolver.prewarm() } }
    }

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
        bootstrapScope.cancel()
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
            val innerTube = InnerTube(httpClient, logger = InnerTubeLogger.NONE)

            // The extraction chain, wired the way Metrolist itself wires it: a cipher
            // service for signature and `n` transforms, a config parser that can reuse that
            // cipher service's player download, and an extractor that owns client choice.
            //
            // Everything the constructor can default, it defaults. Notably `tokenProvider`:
            // the no-login route has no attestation minter, and the extractor treats a
            // provider that returns nothing as "no token available" rather than as an error,
            // then routes to whichever client profile does not require one.
            val cipherService = YouTubeCipherService(httpClient, logger = InnerTubeLogger.NONE)
            val extractor =
                InnerTubeExtractor(
                    configParser =
                        YtConfigParserImpl(
                            httpClient,
                            innerTube,
                            logger = InnerTubeLogger.NONE,
                            cipherService = cipherService,
                        ),
                    cipherService = cipherService,
                    innerTube = innerTube,
                    logger = InnerTubeLogger.NONE,
                )

            return YouTubeMusic(
                innerTube = innerTube,
                httpClient = httpClient,
                extractor = extractor,
            )
        }
    }
}
