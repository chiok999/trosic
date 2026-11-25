package app.trosic

import android.util.Log
import app.trosic.core.stream.DeezerStreamUri

/**
 * The one localhost stream server for this process.
 *
 * ReFreezer played through a loopback HTTP URL and ExoPlayer treated it like any other
 * stream; the rewrite replaced that with a custom DataSource, which is where playback started
 * taking the whole app down. Keeping the server here means the media session and the UI can both
 * ask for it without racing two NanoHTTPD instances on the same port.
 */
object TrosicStreamServer {

    private var server: StreamServer? = null

    /** Idempotent, cheap after the first call, and safe from both entry points. */
    @Synchronized
    fun ensureStarted() {
        val current = server
        if (current != null && current.isRunning) return
        val started = StreamServer().also { it.start() }
        server = started
        if (!started.isRunning) {
            Log.e("TrosicStreamServer", "localhost stream server did not start")
        }
    }

    /** The bound loopback port, or the legacy default when playback starts before the server. */
    fun port(): Int = server?.port()?.takeIf { it > 0 } ?: DeezerStreamUri.PROXY_PORT

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
    }
}
