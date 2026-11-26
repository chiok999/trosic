package app.trosic.youtube.potoken

import android.content.Context
import android.os.SystemClock
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Mints PO tokens for `innertubex`, which is what turns the token gate from a wall into a cost.
 *
 * ## What this changes about the P4 result
 *
 * The probe counted eight profiles refused with `GVS PO-token provider unavailable`. That
 * string is produced by `ContentAwareFallbackStrategy` when a client *requires* a token and
 * `capabilities.providers` does not contain one that can supply it. So the profiles were not
 * refusing Trosic's content - they were refusing to be asked without a provider.
 *
 * Declaring [PoTokenProviderKind.WEB_BOTGUARD] is therefore not a hint. It is the eligibility
 * condition those eight profiles were checking, and satisfying it is what lets the director
 * select them.
 *
 * ## The three behaviours that matter, and why
 *
 * **Single-flight.** Two playback attempts for the same video must not start two WebViews. A
 * [Deferred] per key means the second caller awaits the first.
 *
 * **Caching.** A token costs a watch page fetch and a WebView round trip; it is valid for
 * around an hour. Caching in memory for ten minutes turns a queue of tracks into one mint.
 *
 * **Failure cooldown.** When minting fails, the same identity is given up on for thirty
 * seconds. Without this, every track in a queue pays a thirty-five second timeout to learn the
 * same thing, and the UI looks hung rather than broken.
 *
 * Returning null is a legitimate outcome, not an error: the extractor treats it as "no token
 * available" and falls back to whatever client can serve without one. That is why nothing here
 * throws past its own boundary.
 */
internal class TrosicTokenProvider(
    context: Context,
) : TokenProvider {

    override val capabilities =
        TokenProviderCapabilities(
            providers = setOf(PoTokenProviderKind.WEB_BOTGUARD, PoTokenProviderKind.WEBPAGE_ATTESTATION),
            usesWebView = true,
        )

    private val mutex = Mutex()
    private val mintScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pendingMints = mutableMapOf<MintKey, Deferred<PoTokenResult?>>()
    private val resultCache = mutableMapOf<String, CachedResult>()
    private val remote by lazy { PoTokenClient(context) }
    private var minterVisitorData: String? = null
    private var minterCookie: String? = null
    private var unavailableVisitorData: String? = null
    private var unavailableCookie: String? = null
    private var unavailableUntilMs = 0L

    /**
     * Starts the `:potoken` process ahead of the first mint.
     *
     * Called when the YouTube route is first opened rather than at app start: a user who never
     * touches this route should not have a Chromium process created on their behalf.
     */
    suspend fun prewarm() {
        withContext(Dispatchers.Main.immediate) {
            try {
                remote.prewarm()
            } catch (_: Exception) {
                remote.close()
            }
        }
    }

    override suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? =
        withContext(Dispatchers.Main.immediate) {
            awaitPoToken(videoId, visitorData, cookie)
        }

    /**
     * Awaits an in-flight mint for the same key instead of starting a second one.
     *
     * The loop exists because a cancelled `await` can leave the deferred removed; if the
     * coroutine is still active it tries again rather than returning null, which would look to
     * the extractor like a mint failure.
     */
    private suspend fun awaitPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? {
        val key = MintKey(videoId, visitorData, cookie)
        while (true) {
            cachedResult(videoId, visitorData, cookie)?.let { return it }
            val request =
                pendingMints[key] ?: mintScope
                    .async(start = CoroutineStart.LAZY) {
                        mintPoToken(videoId, visitorData, cookie)
                    }.also { started ->
                        pendingMints[key] = started
                        started.invokeOnCompletion {
                            if (pendingMints[key] === started) pendingMints.remove(key)
                        }
                    }
            try {
                return request.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private suspend fun mintPoToken(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? =
        mutex.withLock {
            val nowMs = System.currentTimeMillis()
            resultCache.entries.removeAll { nowMs >= it.value.expiresAtMs }
            val elapsedNowMs = SystemClock.elapsedRealtime()
            cachedResult(videoId, visitorData, cookie)?.let { return@withLock it }
            if (
                visitorData == unavailableVisitorData &&
                cookie == unavailableCookie &&
                elapsedNowMs < unavailableUntilMs
            ) {
                return@withLock null
            }

            try {
                if (minterVisitorData != null && (minterVisitorData != visitorData || minterCookie != cookie)) {
                    resetMinter()
                }
                val minted = remote.mint(videoId, visitorData, cookie)
                minterVisitorData = visitorData
                minterCookie = cookie
                val result =
                    PoTokenResult(
                        playerRequestToken = minted.playerRequestToken,
                        streamingDataToken = minted.streamingDataToken,
                        visitorData = minted.visitorData,
                    )
                clearFailureCooldown()
                resultCache[videoId] =
                    CachedResult(
                        visitorData = visitorData,
                        cookie = cookie,
                        result = result,
                        expiresAtMs = minOf(nowMs + TOKEN_CACHE_TTL_MS, minted.expiresAtMs),
                    )
                result
            } catch (error: CancellationException) {
                resetMinter()
                throw error
            } catch (_: Exception) {
                resetMinter()
                unavailableVisitorData = visitorData
                unavailableCookie = cookie
                unavailableUntilMs = SystemClock.elapsedRealtime() + FAILURE_COOLDOWN_MS
                null
            }
        }

    override suspend fun close() {
        withContext(NonCancellable + Dispatchers.Main.immediate) {
            pendingMints.values.toList().forEach { it.cancel() }
            pendingMints.clear()
            mutex.withLock {
                resetMinter()
                clearFailureCooldown()
            }
        }
    }

    override suspend fun invalidateAttestation() = close()

    private fun cachedResult(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): PoTokenResult? =
        resultCache[videoId]
            ?.takeIf { it.visitorData == visitorData && it.cookie == cookie && System.currentTimeMillis() < it.expiresAtMs }
            ?.result

    private fun resetMinter() {
        remote.close()
        minterVisitorData = null
        minterCookie = null
        resultCache.clear()
    }

    private fun clearFailureCooldown() {
        unavailableVisitorData = null
        unavailableCookie = null
        unavailableUntilMs = 0L
    }

    private data class MintKey(
        val videoId: String,
        val visitorData: String,
        val cookie: String?,
    )

    private data class CachedResult(
        val visitorData: String,
        val cookie: String?,
        val result: PoTokenResult,
        val expiresAtMs: Long,
    )

    private companion object {
        private const val TOKEN_CACHE_TTL_MS = 10L * 60L * 1000L
        private const val FAILURE_COOLDOWN_MS = 30_000L
    }
}
