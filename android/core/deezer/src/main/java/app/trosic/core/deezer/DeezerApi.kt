package app.trosic.core.deezer

import com.google.gson.JsonObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** What the gateway localises results with. Sent as `Content-Language`/`Accept-Language`. */
data class DeezerLocale(val language: String = "en", val country: String = "US")

/**
 * Deezer's private API, ported from `lib/api/deezer.dart`.
 *
 * Three endpoints, because Deezer has three:
 *  * **gw-light** (`www.deezer.com/ajax/gw-light.php`) - almost everything. Needs an ARL in a
 *    cookie and a CSRF token that is only obtained by asking for the user data first.
 *  * **public** (`api.deezer.com`) - no auth, and missing most of what this app needs.
 *  * **pipe** (`pipe.deezer.com`) - GraphQL, JWT instead of the CSRF token, and the only source
 *    of synchronised lyrics.
 *
 * State that has to survive between calls - `arl`, `token`, `sid`, `userId` - lives on this
 * object, exactly as it did in Dart. It is not thread-safe by construction: one client per
 * signed-in account, which is the only shape the app has.
 */
class DeezerApi(
    private var http: Http = UrlConnectionHttp(),
    var locale: DeezerLocale = DeezerLocale(),
    private val nonce: () -> Int = { Random.nextInt(1_000_000_000) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** Authorization failures are reported here and return false, as they did in Dart. */
    private val onError: ((Throwable) -> Unit)? = null,
    /** Blocking handshake work belongs on IO; tests use Unconfined to keep their fake clock. */
    private val authorizationDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Dynamic app policy; authentication is allowed separately so a user can switch online. */
    @Volatile
    var musicNetworkAllowed: () -> Boolean = { true }

    /** Lyrics have their own network preference, independent of the selected music mode. */
    @Volatile
    var lyricsNetworkAllowed: () -> Boolean = { true }

    private fun requireMusicNetwork() {
        if (!musicNetworkAllowed()) throw DeezerApiException("Deezer music network access is disabled in Local Music mode")
    }

    private fun requireLyricsNetwork() {
        if (!lyricsNetworkAllowed()) throw DeezerApiException("Online lyrics lookup is disabled")
    }

    /** The account cookie. Everything else is derived from it by [authorize]. */
    @Volatile
    var arl: String? = null

    /**
     * Replace the transport. The one seam that lets a build draw this app without an account.
     *
     * Exists for the debug fixture (`app/src/debug`), which answers the gateway from canned bodies
     * so the smoke job can photograph Home - the screen every visual release is argued about and
     * which nothing in CI has ever photographed, because it needs an ARL the job does not have.
     *
     * Two deliberate properties:
     *
     *  - It is `public` because Kotlin's `internal` is per Gradle module and the caller lives in
     *    `:app`, not here. The narrower protection is at the other end: the only caller is the
     *    debug source set's `installIfRequested`, whose release counterpart does nothing.
     *  - It resets the session. Swapping transports under a handshake would leave a `sid` and a CSRF
     *    token minted by one server attached to requests going to another, which is exactly the
     *    mismatch that makes Deezer answer with no `results` and reads as an expired ARL.
     *
     * Null restores the real network client.
     */
    fun installTransport(replacement: Http?) {
        synchronized(sessionLock) {
            http = replacement ?: UrlConnectionHttp()
            token = null
            sid = null
            userId = null
            userName = null
            favoritesPlaylistId = null
            licenseToken = null
            activeProfileId = null
            // A LinkedHashMap, not a CookieJar: it has `clear()` and no `reset()`.
            jar.clear()
        }
    }

    @Volatile
    var token: String? = null
        private set

    /** Session cookie, picked up from the first `deezer.getUserData` answer. */
    @Volatile
    var sid: String? = null
        private set

    @Volatile
    var userId: String? = null
        private set

    @Volatile
    var userName: String? = null
        private set

    @Volatile
    var favoritesPlaylistId: String? = null
        private set

    @Volatile
    var licenseToken: String? = null
        private set

    /** Format ceiling from the account's OPTIONS: 0 = lossless, 2 = HQ, 3 = 128 kbps. */
    @Volatile
    var planIndex: Int = 3
        private set

    /** Whether the signed-in account is on a family plan with loggable child profiles. */
    @Volatile
    var familyEnabled: Boolean = false
        private set

    /** The child profile this session is currently acting as, or null for the owner. */
    @Volatile
    var activeProfileId: String? = null
        private set

    /**
     * Guards the session as one unit. The UI and the playback service call this client from
     * different coroutines: building the Cookie header iterated [jar] while `adoptCookies`
     * wrote to it, which is a ConcurrentModificationException waiting for the first rotated
     * cookie. Reads and writes of the whole session now happen under this lock.
     */
    private val sessionLock = Any()

    /**
     * Why the last [rawAuthorize] failed, in the gateway's own words, or null when it has not
     * been tried or it succeeded.
     *
     * It exists because "the account provider did not accept that ARL" is a *guess* about the credential, and
     * the guess is wrong often enough to matter: a missing `results` block is what an expired
     * ARL looks like, but it is equally what a refused session looks like, and the second one
     * has nothing to do with the ARL. Cost a device round trip and a read of Sonora's client to
     * tell those apart; the gateway had been saying which one it was all along, into a log
     * nobody reads.
     */
    var lastAuthError: String? = null
        private set

    val isAuthorized: Boolean get() = !userId.isNullOrEmpty() && userId != "0"

/**
 * Called when Deezer rotates the ARL mid-session, with the new value.
 *
 * The app has to store it: the credential that opened this session is no longer the credential,
 * and the next cold start reads the stored one.
 */
    var onArlRotated: ((String) -> Unit)? = null

    /** Every cookie Deezer set that is not the arl or the sid. See [adoptCookies]. */
    private val jar = LinkedHashMap<String, String>()

    private data class PublicCacheEntry(val fetchedAtMs: Long, val value: JsonObject)
    private val publicJsonCache = ConcurrentHashMap<String, PublicCacheEntry>()
    private val publicPathLocks = ConcurrentHashMap<String, Mutex>()

    /**
     * One global pacing slot for the public REST API. Deezer allows roughly 50 calls in five
     * seconds per address; four parallel Explore sections used to burst at once and trip quota
     * errors that then appeared as blank rails. Every caller takes the next 110 ms slot.
     */
    private val publicPaceLock = Any()
    private var publicPaceSlot = 0L

    /** Drop everything derived from the ARL. The ARL itself is the caller's to clear. */
    fun clearSession() = synchronized(sessionLock) {
        token = null
        sid = null
        jar.clear()
        userId = null
        userName = null
        favoritesPlaylistId = null
        licenseToken = null
        planIndex = 3
        familyEnabled = false
        activeProfileId = null
    }

    /** Snapshot of the cookie/session state, built under the same lock that mutates it. */
    private fun headers(): Map<String, String> = synchronized(sessionLock) {
        linkedMapOf(
            "User-Agent" to USER_AGENT,
            "Content-Language" to "${locale.language}-${locale.country}",
            "Content-Type" to "text/plain;charset=UTF-8",
            "Accept" to "*/*",
            "Accept-Charset" to "utf-8,ISO-8859-1;q=0.7,*;q=0.3",
            "Accept-Language" to
                "${locale.language}-${locale.country},${locale.language};q=0.9,en-US;q=0.8,en;q=0.7",
            "Connection" to "keep-alive",
            // The ARL and the sid are fields because the client reasons about them; everything
            // else Deezer sets is kept in [jar] and sent back unexamined, the way a browser
            // would. Not doing that is not neutral: the gateway sets cookies during the
            // handshake that later calls are expected to carry.
            "Cookie" to buildString {
                append("arl=")
                append(arl.orEmpty())
                sid?.let { append("; sid=").append(it) }
                for ((name, value) in jar) append("; ").append(name).append('=').append(value)
            },
        )
    }

    // ------------------------------------------------------------------------- gateway

    /**
     * Calls gw-light, refreshing the CSRF token once if Deezer rejects it.
     *
     * The retry is the reason a caller cannot just read `results`: an expired `checkForm`
     * answers with `VALID_TOKEN_REQUIRED` rather than a 401, and every endpoint can return it.
     * Dart retried by recursing, so a token Deezer kept rejecting looped forever; this retries
     * once and hands the error back.
     */
    suspend fun callGwApi(
        method: String,
        params: JsonObject? = null,
        gatewayInput: String? = null,
    ): JsonObject {
        val body = postGateway(method, params, gatewayInput)
        // A rejected CSRF token is an authorization failure like any other. Going through
        // authorize() rather than rawAuthorize() makes this retry join the single-flight
        // instead of running a second handshake that invalidates a caller's fresh token.
        // The two bootstrap calls must never refresh: getUserData is what mints the token,
        // and ping is inside rawAuthorize, where joining would mean awaiting ourselves.
        val canRefresh = method != METHOD_USER_DATA && method != METHOD_PING
        if (canRefresh && body.hasError("VALID_TOKEN_REQUIRED") && authorize()) {
            return postGateway(method, params, gatewayInput)
        }
        return body
    }

    private suspend fun postGateway(
        method: String,
        params: JsonObject?,
        gatewayInput: String?,
    ): JsonObject {
        val query = mutableListOf(
            "api_version" to "1.0",
            // Empty while there is no CSRF token yet, which is exactly the two bootstrap calls.
            // The Dart sent the literal "null" here; the gateway does not want a token on the
            // call that is about to hand one out, and Sonora - which works - sends nothing.
            "api_token" to (if (method == METHOD_USER_DATA) "" else token.orEmpty()),
            "input" to "3",
            "method" to method,
            "cid" to nonce().toString(),
        )
        if (gatewayInput != null) query.add("gateway_input" to gatewayInput)

        when (method) {
            METHOD_USER_DATA, METHOD_PING -> Unit // An explicit Online/Hybrid sign-in attempt is allowed.
            "song.getLyrics" -> requireLyricsNetwork()
            else -> requireMusicNetwork()
        }
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$GW_LIGHT?" + buildQuery(query),
                headers = headers(),
                // A gw-light call always has a body; an endpoint with no parameters gets "null".
                body = params?.toString() ?: "null",
            ),
        )
        adoptCookies(response)
        return response.json() as? JsonObject ?: throw DeezerApiException(
            "$method returned ${response.status} with a body that is not a JSON object",
        )
    }

/**
 * Takes the cookies a gateway answer sets, the way a browser would.
 *
 * Three of them matter and none of them are optional:
 *
 *  * **`arl` can rotate.** Deezer sometimes answers with a fresh one, and the old value stops
 *    being the credential. Keeping the stale one means this session works and the *next* launch
 *    fails with an ARL that was good yesterday - which reads exactly like an expired login and
 *    sends the user to mint another ARL for no reason. [onArlRotated] lets the app store the
 *    new one.
 *  * **`sid`** is the session the CSRF token is bound to, so it has to be kept current - and
 *    dropped when Deezer expires it, because sending a dead sid is worse than sending none.
 *  * everything else goes into [jar] and rides along.
 *
 * Runs on every answer rather than only `getUserData`: rotation can happen on any call.
 */
    private fun adoptCookies(response: HttpResponse) {
        val rotated = mutableListOf<String>()
        synchronized(sessionLock) {
            for (setCookie in response.setCookies) {
                val segments = setCookie.split(';')
                val pair = segments.firstOrNull()?.trim().orEmpty()
                val index = pair.indexOf('=')
                if (index <= 0) continue
                val name = pair.substring(0, index).trim()
                val value = pair.substring(index + 1).trim()
                val expired = isExpired(segments)

                when {
                    name.equals("arl", ignoreCase = true) ->
                        if (!expired && looksLikeArl(value) && value != arl) {
                            arl = value
                            rotated += value
                        }
                    name.equals("sid", ignoreCase = true) ->
                        sid = if (expired || value.isEmpty()) null else value
                    !expired && value.isNotEmpty() -> jar[name] = value
                    else -> jar.remove(name)
                }
            }
        }
        // The callback writes to disk; never call application code while holding the lock.
        rotated.forEach { onArlRotated?.invoke(it) }
    }

    /** `deleted`, an empty value, or a non-positive `max-age` all mean the cookie is gone. */
    private fun isExpired(segments: List<String>): Boolean = segments.drop(1).any { attribute ->
        val trimmed = attribute.trim()
        when {
            trimmed.equals("deleted", ignoreCase = true) -> true
            trimmed.startsWith("max-age=", ignoreCase = true) ->
                (trimmed.substring("max-age=".length).trim().toLongOrNull() ?: 0L) <= 0L
            else -> false
        }
    }

    /** `https://api.deezer.com/…`. No auth, no cookies. */
    suspend fun callPublicApi(path: String): JsonObject {
        requireMusicNetwork()
        val response = http.execute(HttpRequest("GET", "$PUBLIC_API/$path"))
        return response.json() as? JsonObject ?: throw DeezerApiException(
            "api.deezer.com/$path returned ${response.status}",
        )
    }

    /**
     * Cached, single-flight read for the public Explore additions. Same-path callers share one
     * request; unrelated paths remain parallel. Cache values are copied so a screen cannot
     * mutate the cached JSON tree. A failed/cancelled call is never cached.
     */
    suspend fun callPublicApiCached(path: String, ttlMs: Long = PUBLIC_BROWSE_TTL_MS): JsonObject {
        requireMusicNetwork()
        require(path.isNotBlank() && !path.startsWith('/') && !path.contains("..")) {
            "Public Deezer paths must be relative API paths"
        }
        val pathLock = publicPathLocks.computeIfAbsent(path) { Mutex() }
        return pathLock.withLock {
            val now = clock()
            val cached = publicJsonCache[path]
            if (cached != null && now >= cached.fetchedAtMs && now - cached.fetchedAtMs < ttlMs) {
                return@withLock cached.value.deepCopy()
            }
            val value = fetchPublicApiWithRetry(path)
            publicJsonCache[path] = PublicCacheEntry(clock(), value.deepCopy())
            value.deepCopy()
        }
    }

    /** Public, sample-backed chart data used by Explore. */
    suspend fun publicExplore(): DeezerPublicExplore = coroutineScope {
        val tracks = async { callPublicApiCached("chart/0/tracks?limit=6") }
        val albums = async { callPublicApiCached("chart/0/albums?limit=5") }
        val podcasts = async { callPublicApiCached("chart/0/podcasts?limit=4") }
        val genres = async { callPublicApiCached("genre?limit=20") }
        DeezerPublicExplore.fromResponses(
            tracks = tracks.await(),
            albums = albums.await(),
            podcasts = podcasts.await(),
            genres = genres.await(),
        )
    }

    /**
     * The four searches the results page runs, each answering on its own.
     *
     * They are separate calls so the page can fill one section at a time: whichever answers first
     * is drawn first, and a failure in one does not hold back the other three. Each is emitted as
     * it lands, so the caller sees the fastest section without waiting for the slowest.
     *
     * A section that fails is emitted as a failure rather than thrown: the page shows what it has
     * and offers a retry on the one that broke, which is what a partial answer deserves.
     * Cancellation propagates, because a superseded search is not an error.
     */
    fun publicSearchEach(query: String): Flow<Pair<PublicSearchSection, Result<PublicSearchResults>>> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@channelFlow
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val requests = listOf(
            PublicSearchSection.TRACKS to "search?q=$encoded&limit=$TRACK_LIMIT",
            PublicSearchSection.ARTISTS to "search/artist?q=$encoded&limit=$MIX_LIMIT",
            PublicSearchSection.ALBUMS to "search/album?q=$encoded&limit=$MIX_LIMIT",
            PublicSearchSection.PLAYLISTS to "search/playlist?q=$encoded&limit=$MIX_LIMIT",
        )
        requests
            .map { (section, path) ->
                async {
                    val answer = try {
                        Result.success(fromPublicSearch(section, readPublicSearch(path)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    send(section to answer)
                }
            }
            .awaitAll()
    }

    /**
     * All four public searches at once, for callers that cannot consume the per-section stream
     * of [publicSearchEach] (for example, tests on a virtual-dispatched scheduler).
     */
    suspend fun publicSearchAll(query: String): List<Pair<PublicSearchSection, Result<PublicSearchResults>>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val requests = listOf(
            PublicSearchSection.TRACKS to "search?q=$encoded&limit=$TRACK_LIMIT",
            PublicSearchSection.ARTISTS to "search/artist?q=$encoded&limit=$MIX_LIMIT",
            PublicSearchSection.ALBUMS to "search/album?q=$encoded&limit=$MIX_LIMIT",
            PublicSearchSection.PLAYLISTS to "search/playlist?q=$encoded&limit=$MIX_LIMIT",
        )
        return coroutineScope {
            requests.map { (section, path) ->
                async {
                    val answer = try {
                        Result.success(fromPublicSearch(section, readPublicSearch(path)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    section to answer
                }
            }.awaitAll()
        }
    }

    /** The page's four sections, in the order the page shows them. */
    enum class PublicSearchSection { TRACKS, ARTISTS, ALBUMS, PLAYLISTS }

    internal fun fromPublicSearch(section: PublicSearchSection, json: JsonObject): PublicSearchResults {
        val rows = json.objects("data")
        return when (section) {
            PublicSearchSection.TRACKS -> PublicSearchResults(tracks = rows.mapNotNull(::trackFromPublicJson))
            PublicSearchSection.ARTISTS -> PublicSearchResults(artists = rows.mapNotNull(::artistFromPublicJson))
            PublicSearchSection.ALBUMS -> PublicSearchResults(albums = rows.mapNotNull(::albumFromPublicJson))
            PublicSearchSection.PLAYLISTS -> PublicSearchResults(playlists = rows.mapNotNull(::playlistFromPublicJson))
        }
    }

    /** Artists for a public genre. This response shape is captured at genre 132 (Pop). */
    suspend fun publicGenreArtists(genreId: String, limit: Int = 3, index: Int = 0): List<DeezerPublicArtist> {
        val id = genreId.toLongOrNull()?.toString()
            ?: throw DeezerApiException("Genre id is not numeric")
        val boundedLimit = limit.coerceIn(1, 50)
        // `index` is Deezer's own paging parameter on this endpoint, the same one its
        // `/album/{id}/tracks` uses. It is passed only when the caller is asking past the first
        // page, so the preview request stays exactly the URL it has always been.
        val path = if (index > 0) {
            "genre/$id/artists?limit=$boundedLimit&index=${index.coerceAtLeast(0)}"
        } else {
            "genre/$id/artists?limit=$boundedLimit"
        }
        return callPublicApiCached(path)
            .objects("data")
            .mapNotNull { DeezerPublicArtist.fromJson(it) }
            // An artist with no id cannot be opened and cannot be keyed: two of them would share
            // the empty-string key and the list would drop one. Hiding it beats drawing a row
            // that does nothing when tapped.
            .filter { !it.id.isNullOrBlank() }
    }

    /** Milliseconds until this caller's slot; the reservation is made atomically. */
    private fun reservePublicSlot(): Long = synchronized(publicPaceLock) {
        val now = clock()
        val mine = maxOf(publicPaceSlot, now)
        publicPaceSlot = mine + PUBLIC_PACE_MS
        (mine - now).coerceAtLeast(0)
    }

    /** A refusal spends the quota for everyone: hold all queued callers back too. */
    private fun holdPublicSlot(ms: Long) = synchronized(publicPaceLock) {
        publicPaceSlot = maxOf(publicPaceSlot, clock() + ms)
    }

    /**
     * One search section, fetched at the shared public pace.
     *
     * Search is typed, so the same query arrives over and over - and four requests go out per
     * search. Unpaced, that is 20 calls from five keystrokes, which is how an IP gets a 4. The
     * pacing and the retry both live in [fetchPublicApiWithRetry]; this reuses them and the
     * response cache, which also makes the four sections of a repeated search free.
     *
     * The cache is pruned here rather than in the cached reader because a search space is
     * unbounded: every prefix a listener types is a key, and the prototype lives for days. The
     * prune takes no lock - [publicJsonCache] is concurrent and dropping an entry can only cause
     * a refetch - so the four sections still run in parallel.
     */
    internal suspend fun readPublicSearch(path: String): JsonObject {
        if (publicJsonCache.size > SEARCH_CACHE_ENTRIES) {
            val cutoff = clock() - PUBLIC_BROWSE_TTL_MS
            publicJsonCache.entries.removeAll { (_, entry) -> entry.fetchedAtMs < cutoff }
        }
        return callPublicApiCached(path)
    }

    private suspend fun fetchPublicApiWithRetry(path: String): JsonObject {
        var attempt = 0
        while (attempt < PUBLIC_RETRY_ATTEMPTS) {
            delay(reservePublicSlot())
            val response = try {
                executePublicGetCancellable(path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt + 1 >= PUBLIC_RETRY_ATTEMPTS) throw e
                delay(PUBLIC_BACKOFF_MS[attempt])
                attempt++
                continue
            }

            if (response.status == 429 || response.status in 500..599) {
                if (attempt + 1 >= PUBLIC_RETRY_ATTEMPTS) {
                    throw DeezerApiException("api.deezer.com/$path returned HTTP ${response.status}")
                }
                val retryAfter = response.headersNamed("Retry-After").firstOrNull()?.trim()?.toLongOrNull()
                val waitMs = retryAfter?.let {
                    it.coerceIn(0L, PUBLIC_MAX_RETRY_AFTER_MS / 1_000L) * 1_000L
                } ?: PUBLIC_BACKOFF_MS[attempt]
                delay(waitMs)
                attempt++
                continue
            }
            if (response.status !in 200..299) {
                throw DeezerApiException("api.deezer.com/$path returned HTTP ${response.status}")
            }
            val json = response.json() as? JsonObject ?: throw DeezerApiException(
                "api.deezer.com/$path returned a body that is not a JSON object",
            )
            val errorObject = json.optObject("error")
            if (errorObject != null) {
                val code = errorObject.optInt("code")
                if ((code == 4 || code == 700) && attempt + 1 < PUBLIC_RETRY_ATTEMPTS) {
                    // Quota (4) and service-busy (700) are the two refusals worth waiting out.
                    // Backoff doubles, and the shared slot keeps the other sections from
                    // immediately using the quota that just got spent.
                    val wait = PUBLIC_BACKOFF_MS[attempt]
                    holdPublicSlot(wait)
                    delay(wait)
                    attempt++
                    continue
                }
                throw DeezerApiException(
                    errorObject.optString("message") ?: "api.deezer.com/$path returned an API error",
                )
            }
            return json
        }
        throw DeezerApiException("api.deezer.com/$path failed after retries")
    }

    private suspend fun executePublicGetCancellable(path: String): HttpResponse {
        requireMusicNetwork()
        return http.executeCancellable(HttpRequest("GET", "$PUBLIC_API/$path"))
    }

    /** The JWT the pipe endpoint wants. Short-lived; fetched per pipe call, as in Dart. */
    suspend fun getJsonWebToken(): String {
        requireLyricsNetwork()
        val response = http.execute(
            HttpRequest("POST", "https://auth.deezer.com/login/arl?jo=p&rto=c&i=c", headers = headers()),
        )
        return response.json()?.optString("jwt").orEmpty()
    }

    suspend fun callPipeApi(params: JsonObject?): JsonObject {
        requireLyricsNetwork()
        val jwt = getJsonWebToken()
        val pipeHeaders = LinkedHashMap(headers())
        pipeHeaders["Authorization"] = "Bearer $jwt"
        pipeHeaders["Content-Type"] = "application/json"
        val response = http.execute(
            HttpRequest("POST", "https://pipe.deezer.com/api/", headers = pipeHeaders, body = params?.toString() ?: "null"),
        )
        return response.json() as? JsonObject ?: throw DeezerApiException(
            "pipe.deezer.com returned ${response.status}",
        )
    }

    // ------------------------------------------------------------------------- authorization

    /** Guards only the single-flight field. Held for non-suspending work, so a Java lock is enough. */
    private val authorizingLock = Any()
    private var authorizing: Deferred<Boolean>? = null

    /**
     * The single-flight's owner. A `Deferred` started in a caller's `coroutineScope` is a child
     * of that caller: cancel the first caller (the activity is destroyed, a search is cancelled)
     * and every innocent joiner's `await()` throws CancellationException. The handshake belongs
     * to the session, not to whichever caller happened to start it.
     */
    private val authorizationScope = CoroutineScope(SupervisorJob() + authorizationDispatcher)

    /**
     * Authorizes, or returns the result of the authorization already in flight.
     *
     * A cold start asks from three places at once - the app, the queue restore and the home
     * screen - and without the single-flight they would each run `getUserData` and each grab a
     * different CSRF token, so the last one to finish would invalidate the others.
     */
    suspend fun authorize(): Boolean {
        val inflight = synchronized(authorizingLock) {
            authorizing ?: authorizationScope.async(start = CoroutineStart.LAZY) {
                rawAuthorize()
            }.also { deferred ->
                // Publish first, then start: an eager async on an immediate dispatcher can
                // finish the handshake before the field is set, letting a joiner start a
                // second one. LAZY + start() keeps the register-then-run order.
                authorizing = deferred
                // Clear on completion, not when the first waiter returns. Clearing in a
                // caller's finally let a joiner that had not been scheduled yet start a
                // second handshake while the first was still finishing.
                deferred.invokeOnCompletion {
                    synchronized(authorizingLock) {
                        if (authorizing === deferred) authorizing = null
                    }
                }
                deferred.start()
            }
        }
        val result = inflight.await()
        // The completion handler is not guaranteed to run before await() resumes this caller.
        // Clear here too, so a later sequential call cannot join an already-finished handshake
        // and inherit its stale answer. A still-running handshake is left alone for joiners.
        synchronized(authorizingLock) {
            if (authorizing === inflight && inflight.isCompleted) authorizing = null
        }
        return result
    }

    /**
     * The loggable profiles on a family plan, empty for an individual account.
     *
     * Deezer returns the children in a gateway envelope whose inner collection has had several
     * names over the years, so read the ones Sonora documents and accept a bare array too. A
     * profile that the gateway says cannot be logged into is deliberately left out: offering it
     * would produce a switch that always fails.
     */
    suspend fun familyProfiles(): List<FamilyProfile> {
        if (!isAuthorized) return emptyList()
        val answer = callGwApi("deezer.getChildAccounts", JsonObject())
        val children = answer.optArray("results")
            ?: answer.optObject("results")?.optArray("data")
            ?: answer.optObject("results")?.optArray("CHILDREN")
            ?: answer.optObject("results")?.optArray("ACCOUNTS")
            ?: return emptyList()
        return children.mapNotNull { element ->
            val child = element as? JsonObject ?: return@mapNotNull null
            val id = child.optString("USER_ID") ?: child.optString("ACCOUNT_ID")
                ?: child.optString("account_id") ?: child.optString("id")
            if (id.isNullOrBlank() || id == "0") return@mapNotNull null
            if (child.optObject("EXTRA_FAMILY")?.optBoolean("IS_LOGGABLE_AS") == false ||
                child.optBoolean("IS_LOGGABLE_AS") == false
            ) return@mapNotNull null
            val name = child.optString("BLOG_NAME") ?: child.optString("FIRSTNAME")
                ?: child.optString("NAME") ?: child.optString("email") ?: id
            FamilyProfile(id, name)
        }
    }

    /**
     * Makes the gateway answer as a child profile, then proves that it did.
     *
     * The `familyUserId` cookie has to be present *before* the next getUserData: without it an
     * ARL login falls back to the owner even after a successful loginMulti. Verification is not
     * defensive extra - it is the only thing that keeps a wrong account from silently playing
     * someone else's queue when Deezer ignores the switch.
     */
    suspend fun switchProfile(id: String) {
        require(id.isNotBlank()) { "A family profile id is required" }
        rememberProfile(id)
        if (userId == id && isAuthorized) return
        val params = JsonObject().apply {
            val numeric = id.toLongOrNull()
            if (numeric != null) addProperty("account_id", numeric) else addProperty("account_id", id)
        }
        val switched = postGateway("user.loginMulti", params, null)
        if (switched.hasError("VALID_TOKEN_REQUIRED")) {
            clearProfileMembership()
            throw DeezerApiException("Deezer refused the family profile switch: the session token expired")
        }
        // Best effort: a failure here is logged by the caller, not allowed to undo the switch.
        runCatching { postGateway("deezer.userAutolog", JsonObject(), null) }
        val ok = rawAuthorize()
        if (!ok || userId != id) {
            clearProfileMembership()
            throw DeezerApiException(
                "Deezer still answers as ${userId ?: "no account"} after switching to $id",
            )
        }
    }

    /**
     * Attaches a remembered profile at connect time, switching if the gateway opened the
     * session as a different member. Setting the cookie happens even when the ids already match,
     * because a freshly restarted process has an empty jar while the session cache may still
     * hold the user id from a previous authorize in this process.
     */
    suspend fun restoreProfile(id: String?) {
        if (id.isNullOrBlank()) return
        rememberProfile(id)
        if (isAuthorized && userId == id) return
        if (!isAuthorized) rawAuthorize()
        if (isAuthorized && userId == id) return
        switchProfile(id)
    }

    /** Remembers the chosen profile and attaches it to every future gateway call. */
    fun rememberProfile(id: String?) = synchronized(sessionLock) {
        if (id.isNullOrBlank()) {
            jar.remove("familyUserId")
            activeProfileId = null
        } else {
            jar["familyUserId"] = id
            activeProfileId = id
        }
    }

    private fun clearProfileMembership() = synchronized(sessionLock) {
        jar.remove("familyUserId")
        activeProfileId = null
    }

    /**
     * Exchanges the ARL for a session: CSRF token, user id, name, favourites playlist and the
     * licence token FLAC needs.
     *
     * False - never a throw - when the ARL is missing, expired or not an account, because a bad
     * ARL is the ordinary case: it is what sends the user to the login screen. The underlying
     * error still reaches [onError] so it can be logged.
     */
    suspend fun rawAuthorize(): Boolean {
        lastAuthError = null
        return try {
            ping()
            val answer = callGwApi(METHOD_USER_DATA)
            // The gateway's named reason wins over anything inferred from the shape of the
            // answer. A refusal still carries `results: {}`, so reading results first would
            // report "no USER block" - true, and completely useless - over the error code that
            // says what actually went wrong. Found by a test, not by a device: the expectation
            // and the code disagreed about which branch a refusal takes.
            val error = answer.optObject("error")
            if (error != null && error.size() > 0) {
                lastAuthError = describeRefusal(error)
                return false
            }
            val results = answer.optObject("results")
            if (results == null) {
                lastAuthError = "the gateway answered with no results and named no error"
                return false
            }
            val id = results.optLong("USER", "USER_ID")
            if (id == null) {
                lastAuthError = "the answer carried no USER block"
                return false
            }
            if (id == 0L) {
                lastAuthError = "the account service returned user id 0, which usually means the ARL expired or was revoked"
                return false
            }
            synchronized(sessionLock) {
                token = results.optString("checkForm")
                userId = id.toString()
                userName = results.optString("USER", "BLOG_NAME")
                favoritesPlaylistId = results.optString("USER", "LOVEDTRACKS_ID")
                licenseToken = results.optString("USER", "OPTIONS", "license_token")
                planIndex = planIndexFromOptions(results.optObject("USER", "OPTIONS"))
                familyEnabled = results.optBoolean("USER", "MULTI_ACCOUNT", "ENABLED") == true
            }
            true
        } catch (e: Exception) {
            lastAuthError = e.message ?: e.javaClass.simpleName
            onError?.invoke(e)
            false
        }
    }

    /**
     * The gateway's own reason, for the login screen.
     *
     * Deezer's block is `{"VALID_TOKEN_REQUIRED":{"MESSAGE":"Invalid CSRF token","CODE":100}}`,
     * or an empty object when it has nothing to add. Naming the code is the whole point: it is
     * what separates "the credential is bad" from "the session was refused", which are different
     * bugs with different fixes and look identical from the outside.
     */
    private fun describeRefusal(error: JsonObject): String {
        val named = error.entrySet().joinToString(", ") { (code, detail) ->
            val message = (detail as? JsonObject)?.optString("MESSAGE")
            if (message.isNullOrEmpty()) code else "$code: $message"
        }
        return "the gateway refused the call ($named)"
    }

    /**
     * Opens the session: `deezer.ping` answers a `SESSION` id that goes out as the `sid` cookie
     * on every call after it.
     *
     * This is not a courtesy call and it is not optional. The `checkForm` CSRF token that
     * `deezer.getUserData` hands back is bound to that session, so a `getUserData` made without
     * a `sid` comes back with no usable results - and because a missing `results` block is also
     * what an expired ARL looks like, the app blamed the account session on the ARL for an
     * ARL that had been minted seconds earlier. Verified against Sonora
     * (`crates/music/src/deezer/client.rs`), which pings first and says why in its own comment.
     *
     * A ping with no `SESSION` in it is not an error: the sid stays as it was and `getUserData`
     * gets to be the judge, the way Sonora's `unwrap_or_default()` does. A ping that cannot
     * reach the network propagates, and `rawAuthorize` turns that into false.
     */
    private suspend fun ping() {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$GW_LIGHT?" + buildQuery(
                    listOf(
                        "method" to METHOD_PING,
                        "input" to "3",
                        "api_version" to "1.0",
                        "api_token" to "",
                    ),
                ),
                headers = headers(),
            ),
        )
        val session = (response.json() as? JsonObject)?.optString("results", "SESSION")
        if (!session.isNullOrEmpty()) synchronized(sessionLock) { sid = session }
    }

    // ------------------------------------------------------------------------- endpoints

    suspend fun search(query: String): SearchResults =
        SearchResults.fromPrivateJson(
            callGwApi("deezer.pageSearch", json("nb" to 128, "query" to query, "start" to 0)).optObject("results"),
        )

    /** Resolve a batch of public search rows to authenticated, playable metadata. */
    suspend fun tracks(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        return callGwApi("song.getListData", json("sng_ids" to ids.distinct()))
            .objects("results", "data").map { Track.fromPrivateJson(it) }
    }

    /** Genres for the search overlay, including when Explore has not been opened yet. */
    suspend fun searchGenres(): List<DeezerPublicGenre> =
        callPublicApiCached("genre?limit=20").objects("data").mapNotNull { DeezerPublicGenre.fromJson(it) }

    suspend fun track(id: String): Track {
        val data = callGwApi("song.getListData", json("sng_ids" to listOf(id)))
            .optObject("results")?.firstObject("data")
            ?: throw DeezerApiException("song.getListData returned no track for $id")
        return Track.fromPrivateJson(data)
    }

    /**
     * One album, with its whole tracklist.
     *
     * The gateway page is asked for the header and the first slice of songs, and the public
     * `/album/{id}/tracks` listing is walked for the rest: `deezer.pageAlbum` caps what it
     * embeds, so a long release used to show only its first few dozen tracks. Sonora joins the
     * same two sources (`album`, `client.rs:1629`) under a `TRACKLIST_WAIT` of ten seconds.
     *
     * If the walk is slow or fails, the embedded list stands as it always did. An album that
     * is short one page is a worse bug than an album that shows what the gateway sent, and the
     * caller cannot tell the difference.
     */
    suspend fun album(id: String): Album {
        val results = callGwApi(
            "deezer.pageAlbum",
            json("alb_id" to id, "header" to true, "lang" to locale.language),
        ).optObject("results")
        val data = results?.optObject("DATA") ?: JsonObject()
        val songs = results?.optObject("SONGS")
        val album = Album.fromPrivateJson(data, songsJson = songs)

        // When the album holds songs back, say when they unlock rather than showing what looks
        // like a short release. Only asked for when the gateway says something is withheld.
        val unlocksAt = if (album.tracks.any { it.playbackDetails?.isComplete != true }) {
            AlbumRights.unlocksAt(
                songs?.optArray("data"),
                now = clock() / 1000,
            )
        } else null

        // Only walk when the gateway's own list is short of the album's declared total. A
        // complete list costs no request at all, which is the common case for a short release
        // and the reason most album opens make one call, not two.
        val declared = songs.optInt("total") ?: 0
        if (declared > 0 && album.tracks.size >= declared) {
            return album.copy(unlocksAt = unlocksAt)
        }

        val complete = withTimeoutOrNull(TRACKLIST_WAIT_MS) { pagedAlbumTracks(id) }
        if (complete.isNullOrEmpty()) return album.copy(unlocksAt = unlocksAt)

        // Shelve each track against the album it belongs to: the public listing leaves the
        // album out of every row, so without this the detail screen loses the cover and the
        // album column on every track past the first page.
        val tracks = complete.map { track ->
            track.copy(
                album = track.album?.takeIf { it.title != null } ?: album.copy(tracks = emptyList()),
                albumArt = track.albumArt ?: album.art,
            )
        }
        return album.copy(tracks = tracks, unlocksAt = unlocksAt)
    }

    /**
     * Every track of an album, walked from the public listing.
     *
     * Advances by the rows actually listed rather than by the requested limit, which is what
     * Sonora's loop does and what keeps a short final page from dropping songs. Null when the
     * first page could not be read at all, so the caller keeps the gateway's own list.
     */
    private suspend fun pagedAlbumTracks(albumId: String): List<Track>? {
        val id = albumId.toLongOrNull()?.toString() ?: return null
        val collected = mutableListOf<Track>()
        var offset = 0
        while (true) {
            val page = callPublicApi("album/$id/tracks?index=$offset&limit=$RELEASE_SONGS")
            val rows = page.objects("data").mapNotNull { trackFromPublicJson(it) }
            collected += rows
            offset = AlbumRights.nextOffset(offset, rows.size, page.optInt("total") ?: 0) ?: break
            if (collected.size > MAX_ALBUM_TRACKS) break
        }
        return collected.takeIf { it.isNotEmpty() }
    }

    suspend fun artist(id: String): Artist {
        val results = callGwApi(
            "deezer.pageArtist",
            json("art_id" to id, "lang" to locale.language),
        ).optObject("results")
        return Artist.fromPrivateJson(
            results?.optObject("DATA") ?: JsonObject(),
            albumsJson = results?.optObject("ALBUMS"),
            topJson = results?.optObject("TOP"),
            highlight = results?.optObject("HIGHLIGHT"),
        )
    }

    suspend fun playlist(id: String, nb: Int = 100): Playlist {
        val answer = callGwApi(
            "deezer.pagePlaylist",
            json("playlist_id" to id, "lang" to locale.language, "nb" to nb, "tags" to true, "start" to 0),
        )
        // An error envelope used to read as an empty playlist: a refused favourites load looked
        // exactly like an account with no loved tracks. Refuse loudly; callers keep what they had.
        if (answer.hasAnyError()) throw DeezerApiException("deezer.pagePlaylist refused")
        val results = answer.optObject("results")
        return Playlist.fromPrivateJson(
            results?.optObject("DATA") ?: JsonObject(),
            songsJson = results?.optObject("SONGS"),
        )
    }

    /**
     * The whole playlist, page by page.
     *
     * Asking for `nb = 100_000` in one call is what this used to do, and it relies on the gateway
     * honouring a page size it does not publish - a clamp would have shown up as a favourite list
     * that stops early, with nothing to say so. Sonora walks the same listing in pages
     * (`favorite_songs`, `client.rs:837`) and uses the rows actually returned to advance, so a
     * short page costs an extra request rather than lost tracks.
     *
     * The first answer carries the playlist's own metadata; the rest are appended to its tracks.
     */
    suspend fun fullPlaylist(id: String): Playlist {
        val first = playlist(id, nb = LIBRARY_PAGE)
        val tracks = first.tracks.toMutableList()
        var offset = first.tracks.size
        // A playlist whose total the first page already covered - or which the gateway left
        // unreported, with nothing more to give - is complete, and costs no second request.
        while (AlbumRights.nextOffset(0, first.tracks.size, first.trackCount ?: 0) != null) {
            val page = playlistTracksPage(id, start = offset, nb = LIBRARY_PAGE)
            tracks += page
            offset = AlbumRights.nextOffset(offset, page.size, first.trackCount ?: 0) ?: break
            if (tracks.size > MAX_PLAYLIST_TRACKS) break
        }
        return if (tracks.size == first.tracks.size) first else first.copy(tracks = tracks)
    }

    suspend fun playlistTracksPage(id: String, start: Int, nb: Int = 50): List<Track> =
        callGwApi(
            "deezer.pagePlaylist",
            json("playlist_id" to id, "lang" to locale.language, "nb" to nb, "tags" to true, "start" to start),
        ).objects("results", "SONGS", "data").map { Track.fromPrivateJson(it) }

    /**
     * The lyrics for a track, from whichever of Deezer's two endpoints has them.
     *
     * The pipe API is tried first because it is the only one that carries real synchronised
     * lines; the legacy gateway is the fallback, and its answer is unsynchronised more often
     * than not. A track with no lyrics is the common case and comes back as an unloaded sheet
     * rather than an exception, because the caller's answer to it is to show nothing.
     */
    suspend fun lyrics(trackId: String): LyricsSheet {
        val fromPipe = lyricsFull(trackId)
        if (fromPipe.errorMessage == null && fromPipe.isLoaded) return fromPipe

        val fromLegacy = lyricsLegacy(trackId)
        if (fromLegacy.errorMessage == null && fromLegacy.isLoaded) return fromLegacy

        // Neither answered: keep the pipe error, which is the more specific of the two.
        return fromPipe
    }

    /** `song.getLyrics` on the legacy gateway. */
    suspend fun lyricsLegacy(trackId: String): LyricsSheet {
        val response = callGwApi("song.getLyrics", json("sng_id" to trackId))
        val errors = response.optArray("error")
        if (errors != null && errors.size() > 0) {
            return LyricsSheet(errorMessage = errors.firstObject()?.optString("DATA_ERROR"))
        }
        return LyricsSheet.fromClassicJson(response.optObject("results"))
    }

    /** The GraphQL query on `pipe.deezer.com` that returns synchronised lines. */
    suspend fun lyricsFull(trackId: String): LyricsSheet {
        // The dollar signs are GraphQL's variable sigil, not a Kotlin template - the escapes
        // are what keeps this compiling as a raw string.
        val query = """
            query SynchronizedTrackLyrics(${'$'}trackId: String!) {
              track(trackId: ${'$'}trackId) {
                id
                isExplicit
                lyrics {
                  id
                  copyright
                  text
                  writers
                  synchronizedLines {
                    lrcTimestamp
                    line
                    milliseconds
                    duration
                  }
                }
              }
            }
        """.trimIndent()

        val params = JsonObject().apply {
            addProperty("operationName", "SynchronizedTrackLyrics")
            add("variables", JsonObject().apply { addProperty("trackId", trackId) })
            addProperty("query", query)
        }

        val data = callPipeApi(params)
        val errors = data.optArray("errors")
        if (errors != null && errors.size() > 0) {
            // The Dart indexed the error list with the key "message", which throws; the
            // message lives on the first element.
            return LyricsSheet(errorMessage = errors.firstObject()?.optString("message"))
        }
        return LyricsSheet.fromFullJson(data.optObject("data"))
    }

    suspend fun smartTrackList(id: String): SmartTrackList {
        val results = callGwApi("deezer.pageSmartTracklist", json("smarttracklist_id" to id)).optObject("results")
        return SmartTrackList.fromPrivateJson(results?.optObject("DATA"), results?.optObject("SONGS"))
    }

    /**
     * A stretch of the Flow with config [type].
     *
     * Deezer deals a Flow out a dozen tracks at a time and never the same way twice, so it is
     * asked [FlowDepth.ROUNDS] times at once and the repeats are kept once - Sonora's `flow`
     * (`crates/deezer/src/client.rs:1032`). One call is what this used to do, and it produced a
     * queue that ran out.
     *
     * A round that fails is not a failure of the Flow: the tracks the other rounds dealt are
     * still a Flow. Only when every round fails does the error surface, which is the reference's
     * rule and the reason a refusal degrades to today's behaviour rather than to an empty screen.
     *
     * @param type a flow config id from the home screen's filterable grid; null for the default.
     */
    suspend fun flow(type: String? = null): List<Track> {
        val body = json("user_id" to userId, "config_id" to type)
        val rounds = coroutineScope {
            (0 until FlowDepth.ROUNDS).map { index ->
                // Staggered, not simultaneous: the public API allows fifty calls per five
                // seconds, and four at once is fine but four simultaneously on every Flow open
                // is what spends the quota in one go.
                if (index > 0) delay(FLOW_STAGGER_MS * index)
                async { runCatching { callGwApi("radio.getUserRadio", body) } }
            }.awaitAll()
        }
        // A round counts as failed when it threw *or* when the gateway refused it with an error
        // block - gw-light reports refusals under HTTP 200, so the two are different events but
        // the same outcome, and only counting the first is what made a refused Flow look empty.
        var failures = 0
        val answers = mutableListOf<JsonObject>()
        for (round in rounds) {
            val answer = round.getOrNull()
            if (round.isFailure || answer == null || answer.hasAnyError()) {
                failures++
            } else {
                answers += answer
            }
        }
        val tracks = FlowDepth.merge(
            answers.map { answer -> answer.objects("results", "data").map { Track.fromPrivateJson(it) } },
        )
        // Every round refused: surface one instead of an empty queue, so the caller's existing
        // handling still sees a DeezerApiException - which is what a single call used to produce.
        if (!FlowDepth.usable(tracks, failures)) {
            throw rounds.firstNotNullOfOrNull { it.exceptionOrNull() }
                ?: DeezerApiException(gatewayError(rounds.firstNotNullOfOrNull { it.getOrNull() }))
        }
        return tracks
    }

    /**
     * The gateway's own words for why it refused, or a plain one when it gave none.
     *
     * Gw-light reports a refusal as `error: {"CODE": {...}}` and often with HTTP 200, so a
     * rejected call is not an exception and has to be turned into one deliberately.
     */
    private fun gatewayError(answer: JsonObject?): String {
        val error = answer?.optObject("error")
        val code = error?.keySet()?.firstOrNull()
        return if (code.isNullOrBlank()) {
            "radio.getUserRadio returned nothing"
        } else {
            "radio.getUserRadio was refused: $code"
        }
    }

    suspend fun homePage(): HomePage = page("home")

    suspend fun getChannel(target: String): HomePage = page(target)

    private suspend fun page(target: String): HomePage = HomePage.fromPrivateJson(
        callGwApi(
            "page.get",
            gatewayInput = json(
                "PAGE" to target,
                "VERSION" to "2.5",
                "SUPPORT" to json(
                    // Mirror the page layouts Sonora advertises to Deezer: omitting a layout here
                    // means the gateway omits that entire Home/category section from its answer.
                    // Grid-like layouts can contain any card type this client decodes; list layouts
                    // are track rows, matching Deezer's and Sonora's page.get contract.
                    "filterable-grid" to listOf("flow"),
                    "grid" to GRID_TYPES,
                    "grid-preview-one" to GRID_TYPES,
                    "grid-preview-two" to GRID_TYPES,
                    "horizontal-grid" to GRID_TYPES,
                    "item-highlight" to GRID_TYPES,
                    "large-card" to GRID_TYPES,
                    "long-card-horizontal-grid" to GRID_TYPES,
                    "slideshow" to GRID_TYPES,
                    "small-horizontal-grid" to GRID_TYPES,
                    "horizontal-list" to listOf("track"),
                    "list" to listOf("track"),
                    // Ads are requested as nothing: Deezer sends whatever is listed here.
                    "ads" to emptyList<String>(),
                ),
                "LANG" to locale.language,
                "OPTIONS" to emptyList<String>(),
            ).toString(),
        ).optObject("results"),
    )

    suspend fun playMix(trackId: String): List<Track> =
        callGwApi("song.getSearchTrackMix", json("sng_id" to trackId, "start_with_input_track" to "true"))
            .objects("results", "data").map { Track.fromPrivateJson(it) }

    suspend fun smartRadio(artistId: String): List<Track> =
        callGwApi("smart.getSmartRadio", json("art_id" to (artistId.toIntOrNull() ?: 0)))
            .objects("results", "data").map { Track.fromPrivateJson(it) }

    suspend fun libraryShuffle(start: Int = 0): List<Track> =
        callGwApi("tracklist.getShuffledCollection", json("nb" to 50, "start" to start))
            .objects("results", "data").map { Track.fromPrivateJson(it) }

    suspend fun discographyPage(artistId: String, start: Int = 0, nb: Int = 50): List<Album> {
        // Refuse rather than fall back to 0. `art_id: 0` is a real request, and Deezer answers it
        // with some artist's discography - which would then be drawn under this artist's name.
        // Deezer's ids are numeric, so a non-numeric id means the caller has the wrong value, and
        // an empty grid is a far smaller lie than another artist's releases.
        val id = artistId.toLongOrNull()
            ?: throw DeezerApiException("Artist id \"$artistId\" is not numeric")
        return callGwApi(
            "album.getDiscography",
            json(
                "art_id" to id,
                "discography_mode" to "all",
                "nb" to nb,
                "start" to start,
                "nb_songs" to 30,
            ),
        ).objects("results", "data").map { Album.fromPrivateJson(it) }
    }

    /**
     * The releases an artist is featured on, in Deezer's order, deduped.
     *
     * Sonora asks for these with `filter_role_id: [5]` (`artist_catalogue`, `client.rs:1293`),
     * which is what makes the answer "what they are on" rather than "what they released". Asking
     * without the filter returns the artist's own albums again, which the page already shows.
     *
     * A failure here is not a failure of the artist page: the section is secondary, so an error
     * degrades to no appearances rather than an empty screen.
     */
    suspend fun appearsOn(artistId: String): List<Album> {
        val id = artistId.toLongOrNull() ?: return emptyList()
        val answer = try {
            callGwApi(
                "album.getDiscography",
                json(
                    "art_id" to id,
                    "discography_mode" to "all",
                    "filter_role_id" to listOf(AppearsOn.FEATURED_ROLE),
                    "nb" to AppearsOn.APPEARANCES,
                    "nb_songs" to 0,
                    "start" to 0,
                ),
            )
        } catch (e: DeezerApiException) {
            return emptyList()
        }
        return AppearsOn.dedupe(answer.objects("results", "data").map { Album.fromPrivateJson(it) })
    }

    /**
     * The full gateway record of one track, with `FALLBACK` applied.
     *
     * `radio`-style listings carry only what the row needs; the contributors and the rights a
     * song's own page shows live on this record alone. A region-locked track comes with a
     * `FALLBACK` record of another release of the same song, and the reference plays that one -
     * see `track_data` (`crates/deezer/src/client.rs:1077`).
     */
    suspend fun trackData(trackId: String): JsonObject {
        val results = callGwApi("song.getData", json("SNG_ID" to trackId))
        val fallback = results.optObject("results", "FALLBACK")
        return if (fallback != null && fallback.keySet().isNotEmpty()) {
            fallback
        } else {
            results.optObject("results") ?: JsonObject()
        }
    }

    /**
     * Enrich a catalogue/list row with the exact gateway record used for playback.
     *
     * Smart-tracklist, Flow and other list responses can contain a track id and display metadata
     * without the stream credentials. Sonora resolves each opened track with `song.getData`,
     * applies `FALLBACK`, then uses that effective record's id and token for `get_url`. Do the
     * same here while retaining the tapped row's identity and display metadata.
     */
    suspend fun resolvePlaybackTrack(track: Track): Track {
        val id = track.id?.toLongOrNull()?.toString()
            ?: throw DeezerApiException("Track id is not numeric")
        val effective = Track.fromPrivateJson(trackData(id))
        val source = effective.playbackDetails
        if (effective.id.isNullOrBlank() || source?.isComplete != true) {
            throw DeezerApiException("song.getData did not return complete stream credentials for track $id")
        }
        val fallback = effective.takeIf { it.id != id }
        return track.copy(
            album = track.album?.let { album -> album.copy(genreId = album.genreId ?: effective.album?.genreId) }
                ?: effective.album,
            fallback = fallback,
            playbackDetails = if (fallback == null) source else track.playbackDetails,
            playbackDetailsFallback = fallback?.playbackDetails,
            gainLufs = effective.gainLufs ?: track.gainLufs,
        )
    }

    /**
     * Who made a track, grouped for display.
     *
     * Mirror of the reference's `credits` (`crates/deezer/src/client.rs:1516`): one
     * `song.getData`, the track's own artists read from it, then `creditsOf`. The artists are
     * passed in rather than supplied by the caller because the reference reads them from the
     * same answer - a caller's copy could be a different release's.
     *
     * An answer with nobody credited beyond the main artists is an empty list, which is the
     * common case and must render as nothing rather than as an empty section.
     */
    suspend fun credits(trackId: String): List<CreditRow> {
        val data = trackData(trackId)
        val artists = artistsOf(data)
        return creditRows(creditsOf(data, artists), artists)
    }

    suspend fun searchSuggestions(query: String): List<String> =
        callGwApi("search_getSuggestedQueries", json("QUERY" to query))
            .objects("results", "SUGGESTION").mapNotNull { it.optString("QUERY") }

    suspend fun allShowEpisodes(showId: String): List<ShowEpisode> =
        callGwApi(
            "deezer.pageShow",
            json(
                "country" to locale.country,
                "lang" to locale.language,
                "nb" to 1000,
                "show_id" to showId,
                "start" to 0,
                "user_id" to (userId?.toLongOrNull() ?: 0L),
            ),
        ).objects("results", "EPISODES", "data").map { ShowEpisode.fromPrivateJson(it) }

    // ------------------------------------------------------------------------- library

    suspend fun getPlaylists(): List<Playlist> =
        profileTab("playlists", { it.id }) { Playlist.fromPrivateJson(it, library = true) }

    suspend fun getAlbums(): List<Album> =
        profileTab("albums", { it.id }) { Album.fromPrivateJson(it, library = true) }

    /**
     * Favorite artists use the same large profile-tab page size as Sonora's `profile_tab`.
     * Match Sonora's current `profile_tab` request size so this client asks the gateway for the
     * same full practical page rather than imposing a smaller client-side cap. The UI can then
     * render every artist the profile tab provides in its response.
     */
    suspend fun getArtists(): List<Artist> =
        profileTab("artists", { it.id }) { Artist.fromPrivateJson(it, library = true) }

    /**
     * One whole `deezer.pageProfile` tab, page by page.
     *
     * This used to be a single request per tab - 50 albums, 100 playlists - so a larger library
     * was silently cut off at the cap, and an error envelope read as an empty tab because nobody
     * looked at the `error` field. The walk advances by the rows actually returned and stops on
     * an empty page, on a page whose first row repeats the previous page's (a gateway that
     * ignores `start` would otherwise loop forever), or when a row carries no id to page by.
     * An error envelope now throws: showing an empty library for a failed request is the
     * failure this replaces, and callers fall back to what they already had.
     */
    private suspend fun <T> profileTab(
        tab: String,
        idOf: (T) -> String?,
        parse: (JsonObject) -> T,
    ): List<T> {
        val out = mutableListOf<T>()
        var start = 0
        var previousFirstId: String? = null
        while (true) {
            val answer = callGwApi(
                "deezer.pageProfile",
                json("nb" to LIBRARY_PAGE, "start" to start, "tab" to tab, "user_id" to userId),
            )
            if (answer.hasAnyError()) throw DeezerApiException("deezer.pageProfile tab=$tab refused")
            val page = answer.objects("results", "TAB", tab, "data").map(parse)
            if (page.isEmpty()) break
            val firstId = idOf(page.first())
            if (!firstId.isNullOrEmpty() && firstId == previousFirstId) break
            previousFirstId = firstId
            out += page
            if (page.any { idOf(it).isNullOrEmpty() }) break
            start += page.size
            if (out.size > MAX_PROFILE_ITEMS) break
        }
        return out
    }

    /** The id of every favourited track, for the heart on a tile. Null when Deezer omits the block. */
    suspend fun getFavoriteTrackIds(): List<String>? {
        val results = callGwApi("user.getAllFeedbacks", json("checksums" to null)).optObject("results")
        val songs = results?.optArray("FAVORITES", "SONGS", "data") ?: return null
        return songs.mapNotNull { element -> (element as? JsonObject)?.optString("SNG_ID") }
    }

    suspend fun addFavoriteTrack(id: String) {
        callGwApi("favorite_song.add", json("SNG_ID" to id))
    }

    suspend fun removeFavorite(id: String) {
        callGwApi("favorite_song.remove", json("SNG_ID" to id))
    }

    suspend fun dislikeTrack(id: String) {
        callGwApi("favorite_dislike.add", json("ID" to id, "TYPE" to "song"))
    }

    suspend fun addFavoriteAlbum(id: String) {
        callGwApi("album.addFavorite", json("ALB_ID" to id))
    }

    suspend fun removeAlbum(id: String) {
        callGwApi("album.deleteFavorite", json("ALB_ID" to id))
    }

    suspend fun addFavoriteArtist(id: String) {
        callGwApi("artist.addFavorite", json("ART_ID" to id))
    }

    suspend fun removeArtist(id: String) {
        callGwApi("artist.deleteFavorite", json("ART_ID" to id))
    }

    suspend fun addToPlaylist(trackId: String, playlistId: String, offset: Int = -1) {
        callGwApi(
            "playlist.addSongs",
            json("offset" to offset, "playlist_id" to playlistId, "songs" to listOf(listOf(trackId, 0))),
        )
    }

    suspend fun removeFromPlaylist(trackId: String, playlistId: String) {
        callGwApi(
            "playlist.deleteSongs",
            json("playlist_id" to playlistId, "songs" to listOf(listOf(trackId, 0))),
        )
    }

    suspend fun addPlaylist(id: String) {
        callGwApi("playlist.addFavorite", json("parent_playlist_id" to (id.toLongOrNull() ?: 0L)))
    }

    suspend fun removePlaylist(id: String) {
        callGwApi("playlist.deleteFavorite", json("playlist_id" to (id.toLongOrNull() ?: 0L)))
    }

    /**
     * Puts a playlist in [wanted] order, or refuses to touch it.
     *
     * Ported from Sonora's `reorder_playlist` (`crates/deezer/src/client.rs:1976`), which is the
     * `PlaylistOrder` trait's Deezer half. The three steps are not decoration:
     *
     *  1. read the playlist's *full* order, because the listing the listener dragged can leave
     *     rows out, and Deezer's write is over the full order;
     *  2. confirm the provider still lists exactly what the listener saw - if the playlist moved
     *     under them, refuse rather than land the track somewhere nobody asked for;
     *  3. write the order in one call, as Deezer's own web player does after a drag.
     *
     * @param seen the ids the caller's listing was built from, in the order it showed them
     * @param wanted those same ids in the order the listener left them
     * @return false when the playlist changed underneath, which the caller should report as
     *     "the playlist changed" rather than as a failure to save
     */
    suspend fun reorderPlaylist(playlistId: String, seen: List<String>, wanted: List<String>): Boolean {
        val listed = mutableListOf<String?>()
        while (true) {
            val page = callGwApi(
                "playlist.getSongs",
                json("playlist_id" to playlistId, "start" to listed.size, "nb" to LIBRARY_PAGE),
            )
            val rows = page.objects("results", "data")
            listed += rows.map { it.optString("SNG_ID") }
            val total = page.optInt("results", "total") ?: 0
            if (rows.isEmpty() || listed.size >= total) break
            if (listed.size > MAX_PLAYLIST_TRACKS) break
        }
        if (!PlaylistOrder.confirm(listed, seen)) return false
        // moves() refuses an order that is not the same tracks rearraigned; the confirm above
        // already proves it is, but the refusal is cheap and keeps the invariant local.
        PlaylistOrder.moves(seen, wanted) ?: return false
        callGwApi(
            "playlist.updateOrder",
            json("playlist_id" to playlistId, "position" to "0", "order" to wanted),
        )
        return true
    }

    suspend fun deletePlaylist(id: String) {
        callGwApi("playlist.delete", json("playlist_id" to id))
    }

    /** @param status 1 = private, 2 = collaborative. @return the new playlist's id. */
    suspend fun createPlaylist(
        title: String,
        description: String = "",
        status: Int = 1,
        trackIds: List<String> = emptyList(),
    ): String {
        val songs = trackIds.mapIndexed { index, id -> listOf<Any>(id.toLongOrNull() ?: 0L, index) }
        val results = callGwApi(
            "playlist.create",
            json("title" to title, "description" to description, "songs" to songs, "status" to status),
        ).walk("results")
        // A refusal comes back as an empty object (or an error block), never a bare id.
        // Echoing it back through toString() made a failed create look like a playlist
        // whose id is literally "{}", which the presenter then reported as success.
        return if (results != null && results.isJsonPrimitive) results.asString else ""
    }

    suspend fun updatePlaylist(id: String, title: String, description: String, status: Int = 1) {
        callGwApi(
            "playlist.update",
            json(
                "description" to description,
                "title" to title,
                "playlist_id" to (id.toLongOrNull() ?: 0L),
                "status" to status,
                "songs" to emptyList<String>(),
            ),
        )
    }

    /**
     * Reports a listen, which is what feeds Flow and the listening history on the account.
     * Fire and forget: a failure here must never stop playback.
     */
    suspend fun logListen(trackId: String) {
        val now = clock()
        callGwApi(
            "log.listen",
            json(
                "params" to json(
                    "timestamp" to now,
                    "ts_listen" to now,
                    "type" to 1,
                    "stat" to json("seek" to 0, "pause" to 0, "sync" to 1),
                    "media" to json("id" to trackId, "type" to "song", "format" to "MP3_128"),
                ),
            ),
        )
    }

    /** True when Deezer is available in the current country. Null when the check itself failed. */
    suspend fun checkAvailability(): Boolean? = try {
        callPublicApi("infos").optBoolean("open")
    } catch (e: Exception) {
        null
    }

    /**
     * Resolves a pasted deezer.com or dzr.page.link URL to something the app can open.
     *
     * Spotify links are not resolved here: that needs `SpotifyScrapper`'s token exchange, which
     * is a separate port.
     */
    suspend fun parseLink(url: String, redirectsLeft: Int = 3): DeezerLinkResponse? {
        val uri = try {
            URI(url.trim())
        } catch (e: Exception) {
            return null
        }
        val host = uri.host?.lowercase()

        // The official app hands its own links over as deezer://track/123 (kind in the host
        // position) as well as deezer://www.deezer.com/track/123.
        if (uri.scheme?.lowercase() == "deezer" && !host.isNullOrEmpty()) {
            val segments = listOf(host) + uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
            return linkFromSegments(segments)
        }
        if (host == null) return null

        if (host == "www.deezer.com" || host == "deezer.com") {
            val segments = uri.path?.split('/')?.filter { it.isNotEmpty() } ?: return null
            return linkFromSegments(segments)
        }

        // A share link is a 302 to the real URL; the redirect target is the whole answer.
        // Deezer has used three short domains; the manifest declares all of them.
        if (host in SHORT_LINK_HOSTS) {
            if (redirectsLeft <= 0) return null
            requireMusicNetwork()
            val response = http.execute(HttpRequest("HEAD", url, headers = headers(), followRedirects = false))
            val location = response.headersNamed("Location").firstOrNull() ?: return null
            return parseLink(location, redirectsLeft - 1)
        }

        return null
    }

    /** The last two path segments are the kind and the numeric id, past any language segment. */
    private fun linkFromSegments(segments: List<String>): DeezerLinkResponse? {
        if (segments.size < 2) return null
        val type = DeezerLinkResponse.typeFromString(segments[segments.size - 2]) ?: return null
        val id = segments.last().takeIf { it.all(Char::isDigit) } ?: return null
        return DeezerLinkResponse(type = type, id = id)
    }

    companion object {
        const val USER_AGENT = DeezerUserAgent.VALUE

        const val GW_LIGHT = "https://www.deezer.com/ajax/gw-light.php"
        const val PUBLIC_API = "https://api.deezer.com"
        const val METHOD_USER_DATA = "deezer.getUserData"

        const val PUBLIC_BROWSE_TTL_MS = 5 * 60 * 1_000L

        /**
         * How long the album tracklist walk may take before the gateway's embedded list is
         * used instead. Sonora's `TRACKLIST_WAIT` (`client.rs:157`).
         */
        private const val TRACKLIST_WAIT_MS = 10_000L

        /** The listing's page size; Sonora's `RELEASE_SONGS` (`client.rs:100`). */
        private const val RELEASE_SONGS = 1000

        /** The page size for a library listing; Sonora's `LIBRARY_PAGE` (`client.rs:91`). */
        private const val LIBRARY_PAGE = 2000
        private const val MAX_PROFILE_ITEMS = 10_000

        /** A ceiling on a paged playlist, so a gateway that ignores the offset cannot loop. */
        private const val MAX_PLAYLIST_TRACKS = 100_000

        /**
         * A stop for a listing that answers inconsistently. No album is longer than this, and a
         * loop that never terminates is worse than a truncated list.
         */
        private const val MAX_ALBUM_TRACKS = 20_000
        /** `/search` answers a page of 50 per kind by default; ask for what Sonora asks for. */
        internal const val TRACK_LIMIT = 50

        /** Artists, albums and playlists answer 30. */
        internal const val MIX_LIMIT = 30

        /** Past this many cached public answers, stale ones are dropped. */
        private const val SEARCH_CACHE_ENTRIES = 200
        private const val PUBLIC_RETRY_ATTEMPTS = 3
        private const val PUBLIC_PACE_MS = 110L

        /**
         * How far apart the Flow rounds leave. Sonora's `PACE` is 110 ms between queued public
         * calls (`client.rs:148`); the same spacing here keeps four rounds inside the API's
         * fifty-calls-per-five-seconds allowance while still overlapping their latency.
         */
        private const val FLOW_STAGGER_MS = 110L
        private const val PUBLIC_MAX_RETRY_AFTER_MS = 5_000L
        private val PUBLIC_BACKOFF_MS = longArrayOf(250L, 500L)

        /** The bootstrap call that mints the session id. See [ping]. */
        const val METHOD_PING = "deezer.ping"

        /** Short-link hosts declared in the manifest; each resolves with a HEAD redirect. */
        val SHORT_LINK_HOSTS = setOf(
            "link.deezer.com",
            "deezer.page.link", "www.deezer.page.link",
            "dzr.page.link", "www.dzr.page.link",
        )

        /** The item types this app can draw in a grid; anything else Deezer keeps to itself. */
        private val GRID_TYPES =
            listOf("album", "artist", "channel", "flow", "playlist", "radio", "show", "smarttracklist", "track", "user")
    }
}

/** Deezer answered with something this client could not use. */
class DeezerApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** True when the gateway refused the call, whatever its code. */
internal fun JsonObject.hasAnyError(): Boolean {
    val error = optObject("error") ?: return false
    return error.keySet().isNotEmpty()
}

/** True when the gateway's `error` block carries [code], e.g. `VALID_TOKEN_REQUIRED`. */
internal fun JsonObject.hasError(code: String): Boolean {
    val error = optObject("error") ?: return false
    return error.keySet().isNotEmpty() && error.has(code)
}
