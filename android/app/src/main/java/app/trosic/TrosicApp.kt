package app.trosic

import android.app.Application
import android.util.Log
import java.io.File
import java.time.LocalDateTime

/**
 * A last-resort witness for crashes that happen when nobody has a USB cable attached.
 *
 * The hand-off is deliberate: write the stack trace to `filesDir/crash.log` first, bounded so a
 * crash loop cannot fill the phone, then call the platform handler so the app still dies and
 * Android still gets its own report. The log survives the process and can be shared from
 * Settings even on a release build, where `run-as` is unavailable.
 */
class TrosicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { append(thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun append(thread: Thread, error: Throwable) {
        val trace = error.stackTraceToString()
        val entry = buildString {
            append("\n==== ").append(LocalDateTime.now()).append("  thread=").append(thread.name)
            append("  ").append(error.javaClass.name).append('\n')
            // A repeating crash must not grow the file without bound.
            append(trace.take(MAX_ENTRY_CHARS))
        }
        val file = File(filesDir, CRASH_LOG)
        val existing = if (file.isFile) runCatching { file.readText() }.getOrDefault("") else ""
        file.writeText((existing + entry).takeLast(MAX_LOG_CHARS))
        Log.e("TrosicCrash", "crash recorded in $CRASH_LOG", error)
    }

    companion object {
        const val CRASH_LOG = "crash.log"
        private const val MAX_ENTRY_CHARS = 8_000
        private const val MAX_LOG_CHARS = 40_000
    }
}
