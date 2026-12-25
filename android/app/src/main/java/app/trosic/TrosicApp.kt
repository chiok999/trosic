package app.trosic

import android.app.Application
import android.content.Context
import android.util.Log
import app.trosic.ui.AppIcon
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
        // Before anything reads or writes them. The activity and the playback service used to
        // each build their own SettingsStore and QueueStore, so their locks were private to
        // objects guarding a file both of them wrote.
        TrosicSession.installStorage(filesDir, this)
        runCatching { AppIcon.current(this) }
            .onFailure { error ->
                Log.w("TrosicIcons", "Could not migrate the launcher icon selection", error)
            }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                append(thread, error)
            } catch (loggingError: Exception) {
                Log.e("TrosicCrash", "Could not persist the uncaught exception", loggingError)
            }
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

        /**
         * Marks "the UI came up", so an interrupted launch can be reported next time.
         *
         * The uncaught-exception handler above writes a trace for a crash in a background
         * coroutine, but it cannot help when the app dies during composition on a device with no
         * cable: there is nowhere to show it. So the marker is deleted only after the first
         * frame is actually drawn, and its absence is tripped on the *next* launch - one restart
         * later, which beats "it just closes" with no information at all.
         */
        const val BOOT_MARKER = "boot-in-progress"

        fun bootMarker(context: Context): File = File(context.filesDir, BOOT_MARKER)

        /** Called once the first frame is on screen. */
        fun markBootComplete(context: Context) {
            val marker = bootMarker(context)
            try {
                if (marker.exists() && !marker.delete()) {
                    Log.w("TrosicBoot", "Could not clear the completed-launch marker")
                }
            } catch (error: Exception) {
                Log.w("TrosicBoot", "Could not clear the completed-launch marker", error)
            }
        }

        /** The last crash written by the handler, if any, as the text to show. */
        fun lastCrash(context: Context): String? = runCatching {
            val file = File(context.filesDir, CRASH_LOG)
            if (!file.isFile) null else file.readText().takeLast(MAX_ENTRY_CHARS).takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
