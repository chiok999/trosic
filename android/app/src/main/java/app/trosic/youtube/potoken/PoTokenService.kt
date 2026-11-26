package app.trosic.youtube.potoken

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.webkit.WebView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Hosts the BotGuard [WebView] in its own process and answers mint requests over IPC.
 *
 * ## The lifecycle is the design
 *
 * This is a bound-only service in a `:potoken` process. When the last binding goes away the
 * process kills itself, because Chromium cannot unload - destroying the WebView does not
 * reclaim its renderer, and an idle 130 MB process is not something a music player should
 * carry between songs.
 *
 * One [Session] per binding, keyed by the binding's action string. A session keeps its minter
 * alive across requests and only rebuilds it when the visitor identity changes or the token
 * expires, because initialising BotGuard costs a watch page fetch, an interpreter download and
 * a WebView round trip - far too much to pay per track.
 *
 * ## Why the token is minted twice
 *
 * `playerRequestToken` is bound to the visitor and `streamingDataToken` is bound to the video.
 * The extractor needs both and they are not interchangeable; handing the same one to both is
 * how a request comes back rejected with a token that is technically valid.
 */
class PoTokenService : Service() {
    private val sessions = mutableMapOf<String, Session>()

    override fun onCreate() {
        super.onCreate()
        liveInstances++
    }

    override fun onBind(intent: Intent): IBinder {
        val session = Session()
        sessions[requireNotNull(intent.action)] = session
        return session.messenger.binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        sessions.remove(intent.action)?.close()
        return false
    }

    override fun onDestroy() {
        sessions.values.forEach(Session::close)
        sessions.clear()
        super.onDestroy()
        liveInstances--
        Handler(Looper.getMainLooper()).post { if (liveInstances == 0) Process.killProcess(Process.myPid()) }
    }

    private companion object {
        var liveInstances = 0
    }

    private inner class Session {
        private val scope = MainScope()

        /**
         * A WebView created at bind time, so the expensive part - spinning up the renderer - is
         * already done when the first mint arrives. Failure here is survivable: the minter
         * creates its own if this is null.
         */
        private var prewarmedWebView =
            try {
                WebView(applicationContext)
            } catch (error: Exception) {
                null
            }

        private var minter: BotGuardPoTokenMinter? = null
        private var visitorData: String? = null
        private var cookie: String? = null
        private var playerRequestToken: String? = null
        private var busy = false
        val messenger = Messenger(Handler(Looper.getMainLooper(), ::handleMessage))

        private fun handleMessage(message: Message): Boolean {
            if (message.what != PoTokenIpc.MINT) return false
            val replyTo = message.replyTo ?: return true
            val requestId = message.arg1
            val data = message.data
            val requestedVisitor = data.getString(PoTokenIpc.VISITOR_DATA) ?: return true
            val videoId = data.getString(PoTokenIpc.VIDEO_ID) ?: return true
            // Serialised deliberately: two concurrent mints would both drive the same WebView,
            // and BotGuard's minter is not reentrant.
            if (busy) return true
            busy = true
            scope.launch {
                val response = Bundle()
                try {
                    val requestedCookie = data.getString(PoTokenIpc.COOKIE)
                    if (
                        minter?.let { it.isDead || it.isExpired } != false ||
                        visitorData != requestedVisitor || cookie != requestedCookie
                    ) {
                        minter?.close()
                        minter = null
                        playerRequestToken = null
                        visitorData = requestedVisitor
                        cookie = requestedCookie
                        val webView = prewarmedWebView
                        prewarmedWebView = null
                        minter =
                            BotGuardPoTokenMinter.create(
                                this@PoTokenService,
                                requestedVisitor,
                                requestedCookie,
                                videoId,
                                webView,
                            )
                    }
                    val activeMinter = requireNotNull(minter)
                    val sessionToken =
                        playerRequestToken ?: activeMinter.generate(requestedVisitor).also { playerRequestToken = it }
                    val videoToken = activeMinter.generate(videoId)
                    response.putString(PoTokenIpc.PLAYER_TOKEN, sessionToken)
                    response.putString(PoTokenIpc.VIDEO_TOKEN, videoToken)
                    response.putString(PoTokenIpc.VISITOR_DATA, requestedVisitor)
                    response.putLong(PoTokenIpc.EXPIRES_AT, activeMinter.expiresAtMs)
                } catch (error: CancellationException) {
                    if (!scope.isActive) throw error
                    resetMinter()
                } catch (_: Exception) {
                    // The reply is sent with whatever fields did not get filled in, and the
                    // caller treats a missing token as "no token" rather than as an error -
                    // which is exactly what the extractor's fallback expects.
                    resetMinter()
                } finally {
                    busy = false
                }
                runCatching {
                    replyTo.send(Message.obtain(null, PoTokenIpc.MINT, requestId, 0).apply { this.data = response })
                }
            }
            return true
        }

        private fun resetMinter() {
            minter?.close()
            minter = null
            playerRequestToken = null
            visitorData = null
            cookie = null
        }

        fun close() {
            prewarmedWebView?.destroy()
            prewarmedWebView = null
            scope.cancel()
            resetMinter()
        }
    }
}
