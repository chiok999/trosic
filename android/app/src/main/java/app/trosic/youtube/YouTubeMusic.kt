package app.trosic.youtube

import app.trosic.youtube.potoken.TrosicTokenProvider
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
    private val tokenProvider: TrosicTokenProvider?,
) : AutoCloseable {

    private val bootstrapMutex = Mutex()

    /** For optional background work that must not outlive the client. */
    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Outlives [bootstrapScope] by exactly as long as the token unbind takes.
     *
     * `close()` cancels [bootstrapScope] immediately, so teardown work cannot live there - it
     * would be cancelled before it ran. This scope is not cancelled, which is safe because the
     * only thing it ever does is the unbind and then it is done.
     */
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var bootstrapped = false

    val catalog: YtCatalog = InnertubexCatalog(innerTube)

    private val resolver: InnertubexStreamResolver = InnertubexStreamResolver(extractor)

    val streamResolver: YtStreamResolver = resolver

    /**
     * Whether a minter is wired in.
     *
     * Exposed so callers can tell the two configurations apart without reaching into the
     * constructor. It answers a question that matters to a user: whether a resolve that fails
     * failed because YouTube refused the content, or because this build has no way to ask.
     */
    val hasTokenProvider: Boolean
        get() = tokenProvider != null

    /**
     * Warms client discovery and the player-script cache in the background.
     *
     * Optional by design - a cold first play still works, merely slower - so this returns
     * without waiting and swallows its own failure. Called once, when the YouTube route is
     * first opened, not at app start: a user who never touches this route should not pay for
     * a request to YouTube.
     */
    fun prewarm() {
        bootstrapScope.launch {
            // The token process first: it holds the WebView, its startup dominates, and the
            // extractor's own prewarm is useless until a token can be minted.
            tokenProvider?.let { provider -> runCatching { provider.prewarm() } }
            runCatching { resolver.prewarm() }
        }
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

    /**
     * The anonymous visitor id, when one has been bootstrapped.
     *
     * Exposed for the probes only. The attestation probe needs the same visitor header the
     * minter sends, and reconstructing one independently would test a different session than
     * the one playback uses - which is the kind of difference that makes a probe pass while
     * the app fails.
     */
    internal suspend fun visitorDataForProbe(): String? = runCatching { innerTube.sessionSnapshot().visitorData }.getOrNull()

    override fun close() {
        // The token provider owns a bound service in another process; leaving it bound keeps a
        // Chromium process alive after the music stops. Closing it is suspending, and close()
        // is not - but blocking the caller on a cross-process unbind would be worse than the
        // leak it prevents, so it runs on its own scope and the HTTP client is closed
        // regardless. If the unbind does not land, the service's own idle timeout finishes the
        // job: :potoken kills itself when nothing is bound to it.
        tokenProvider?.let { provider -> shutdownScope.launch { runCatching { provider.close() } } }
        bootstrapScope.cancel()
        httpClient.close()
    }

    companion object {
        /**
         * Builds an anonymous client with attestation. **This is the real path.**
         *
         * The timeouts are the ones playback actually needs: extraction makes several
         * sequential requests, so a 10 s read timeout would fire mid-extraction on a slow
         * mobile connection, and minting a token adds a watch page fetch and a WebView round
         * trip on top. Connect stays short so an unreachable network fails fast.
         *
         * [context] must be application context - the token provider binds a service that can
         * outlive any activity, so holding an activity here would leak it.
         */
        fun create(context: android.content.Context): YouTubeMusic = build(context)

        /**
         * Builds a client with **no token provider**, for environments that cannot host a
         * WebView: JVM unit tests, and any future non-Android caller.
         *
         * This is not a fallback for production - it is the configuration P4 measured, and it
         * is measured so that the probe keeps reporting the token-free baseline honestly
         * rather than pretending the gate is not there. In this mode eight profiles are
         * rejected with `PO-token provider unavailable` and the extractor falls through to
         * whatever remains, which today is nothing that serves audio.
         *
         * Keeping it is deliberate: if the probe only ever ran with a minter, a regression in
         * the minter would look like a content problem.
         */
        fun createWithoutAttestation(): YouTubeMusic = build(null)

        private fun build(context: android.content.Context?): YouTubeMusic {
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
            val cipherService = YouTubeCipherService(httpClient, logger = InnerTubeLogger.NONE)

            // The token provider is what P4 proved was missing. Supplying it is not a hint
            // that tokens are preferred - it is the eligibility condition: without a provider
            // declaring WEB_BOTGUARD, every profile that requires one is rejected before it
            // sends a request, which is exactly what the probe's trail showed happening to
            // eight of them. Null here is the deliberately token-free baseline.
            val tokenProvider = context?.let(::TrosicTokenProvider)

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
                    // The library treats a null provider as "no token available" and routes
                    // around it, which is exactly the createWithoutAttestation() contract.
                    tokenProvider = tokenProvider,
                    logger = InnerTubeLogger.NONE,
                )

            return YouTubeMusic(
                innerTube = innerTube,
                httpClient = httpClient,
                extractor = extractor,
                tokenProvider = tokenProvider,
            )
        }
    }
}
