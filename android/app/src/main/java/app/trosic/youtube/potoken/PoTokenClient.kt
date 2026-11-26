package app.trosic.youtube.potoken

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.metrolist.innertubex.extraction.potoken.PoTokenException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Binds [PoTokenService] and mints tokens across the process boundary.
 *
 * ## Why this is a separate class from the provider
 *
 * The provider is the thing `innertubex` talks to and is concerned with caching, cooldowns and
 * cancellation. This is concerned with a `Messenger`, a binder, and the several ways a bound
 * service can die out from under a caller - `onServiceDisconnected`, `onBindingDied`,
 * `onNullBinding`, and a binder death. Folding those two concerns together makes both harder
 * to reason about; keeping them apart means the provider can stay almost identical to a
 * single-process implementation.
 *
 * All state is confined to the main thread by [TrosicTokenProvider], matching upstream's
 * arrangement and the reason the `Handler` and `CompletableDeferred` handoffs here are safe.
 */
internal class PoTokenClient(
    context: Context,
) {
    private val context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var connection: Connection? = null
    private var pending: CompletableDeferred<Bundle>? = null
    private var requestId = 0
    private val idleUnbind = Runnable { close() }

    private val replies =
        Messenger(
            Handler(Looper.getMainLooper()) { message ->
                if (message.what == PoTokenIpc.MINT && message.arg1 == requestId) {
                    pending?.complete(message.data)
                }
                true
            },
        )

    /**
     * Mints a token pair for [videoId].
     *
     * Times out rather than waiting forever: the service may be wedged in a WebView that has
     * not come back, and a playback request that hangs is worse than one that fails and lets
     * the extractor try another client.
     */
    suspend fun mint(
        videoId: String,
        visitorData: String,
        cookie: String?,
    ): MintedPoToken {
        handler.removeCallbacks(idleUnbind)
        var succeeded = false
        try {
            val minted =
                withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                    // Cold start is charged separately from the request.
                    //
                    // This used to be one 35-second window covering everything: binding the
                    // service, starting the :potoken process, creating a WebView, downloading
                    // the BotGuard script and running it. On an emulator that is genuinely close
                    // to 35 seconds, so the first mint failed and the second succeeded - the
                    // exact flake seen in CI (failed=2 on one run, failed=0 on the next, same
                    // commit, no code change between them).
                    //
                    // Connection and process start are one-time costs; the mint is what has a
                    // deadline. Separating them means a slow device pays for startup once
                    // instead of every time.
                    val active = connect()
                    val service = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { active.ready.await() }
                        ?: throw PoTokenException("PoToken service did not connect in time")
                    withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                        val response = CompletableDeferred<Bundle>()
                        pending = response
                        service.send(
                            Message.obtain(null, PoTokenIpc.MINT, ++requestId, 0).apply {
                                replyTo = replies
                                data =
                                    Bundle().apply {
                                        putString(PoTokenIpc.VIDEO_ID, videoId)
                                        putString(PoTokenIpc.VISITOR_DATA, visitorData)
                                        putString(PoTokenIpc.COOKIE, cookie)
                                    }
                            },
                        )
                        val data = response.await()
                        MintedPoToken(
                            playerRequestToken = requireToken(data, PoTokenIpc.PLAYER_TOKEN),
                            streamingDataToken = requireToken(data, PoTokenIpc.VIDEO_TOKEN),
                            visitorData = requireToken(data, PoTokenIpc.VISITOR_DATA),
                            expiresAtMs = data.getLong(PoTokenIpc.EXPIRES_AT),
                        )
                    } ?: throw PoTokenException("PoToken mint timed out")
                } ?: throw PoTokenException("PoToken service timed out")
            handler.postDelayed(
                idleUnbind,
                minOf(IDLE_TIMEOUT_MS, (minted.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0)),
            )
            succeeded = true
            return minted
        } finally {
            pending = null
            if (!succeeded) close()
        }
    }

    /** Starts the service early so the first real mint does not pay for process startup. */
    fun prewarm() {
        if (connection != null) return
        connect()
        handler.removeCallbacks(idleUnbind)
        handler.postDelayed(idleUnbind, IDLE_TIMEOUT_MS)
    }

    private fun connect(): Connection =
        connection ?: Connection().also {
            connection = it
            val intent = Intent(context, PoTokenService::class.java).setAction(UUID.randomUUID().toString())
            it.bound = true
            if (!context.bindService(intent, it, Context.BIND_AUTO_CREATE)) {
                close()
                throw PoTokenException("PoToken service binding failed")
            }
        }

    private fun requireToken(
        data: Bundle,
        key: String,
    ): String = data.getString(key)?.takeIf { it.isNotBlank() } ?: throw PoTokenException("PoToken mint failed")

    fun close() {
        handler.removeCallbacks(idleUnbind)
        val old = connection
        connection = null
        val error = PoTokenException("PoToken service disconnected")
        pending?.completeExceptionally(error)
        old?.ready?.completeExceptionally(error)
        old?.binder?.let { runCatching { it.unlinkToDeath(old, 0) } }
        if (old?.bound == true) {
            old.bound = false
            try {
                context.unbindService(old)
            } catch (_: IllegalArgumentException) {
                // bindService can fail before Android registers the connection; unbinding a
                // connection that was never registered throws, and there is nothing to do.
            }
        }
    }

    private inner class Connection :
        ServiceConnection,
        IBinder.DeathRecipient {
        val ready = CompletableDeferred<Messenger>()
        var bound = false
        var binder: IBinder? = null

        override fun onServiceConnected(
            name: ComponentName,
            service: IBinder,
        ) {
            if (connection !== this) return
            try {
                service.linkToDeath(this, 0)
                binder = service
                ready.complete(Messenger(service))
            } catch (_: Exception) {
                disconnected()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) = disconnected()

        override fun onBindingDied(name: ComponentName) = disconnected()

        override fun onNullBinding(name: ComponentName) = disconnected()

        override fun binderDied() {
            handler.post { disconnected() }
        }

        private fun disconnected() {
            if (connection === this) close()
        }
    }

    companion object {
        // Includes process startup, the 17s attestation timeout and two 5s token requests.
        const val CONNECT_TIMEOUT_MS = 60_000L
        const val REQUEST_TIMEOUT_MS = 90_000L
        const val IDLE_TIMEOUT_MS = 6L * 60_000L
    }
}

/** A minted token pair plus the moment the underlying integrity token expires. */
internal data class MintedPoToken(
    val playerRequestToken: String,
    val streamingDataToken: String,
    val visitorData: String,
    val expiresAtMs: Long,
)
