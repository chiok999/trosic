package app.trosic

import android.util.Log

/**
 * The one localhost stream server for this process.
 *
 * ReFreezer played through `http://127.0.0.1:36958/` and ExoPlayer treated it like any other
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
            Log.e("TrosicStreamServer", "localhost stream server did not start on port ${StreamServer.PORT}")
        }
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
    }
}
