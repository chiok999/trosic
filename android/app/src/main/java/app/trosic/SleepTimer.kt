package app.trosic

import android.os.SystemClock
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runCatching
import kotlinx.coroutines.withContext

/**
 * A playback sleep timer that outlives the screen that started it.
 *
 * The prototype's timer was a `LaunchedEffect` inside the player: leaving the screen cancelled
 * it, and it always paused after 30 minutes even if the user had stopped playback. It belongs
 * to the session, so it lives here, in an application-scoped coroutine, with an explicit Off.
 *
 * The expiry callback is captured from a Compose screen and can hold a released MediaController
 * or a disposed composition. [runCatching] around [onExpire] keeps a bad callback from taking
 * down the whole process, and [CoroutineExceptionHandler] catches anything that escapes.
 */
object SleepTimer {
    private val handler = CoroutineExceptionHandler { _, exception ->
        // The timer fired but its callback failed. Log and swallow: a sleep timer must never
        // crash the app, even if the screen that started it is long gone.
        android.util.Log.e("TrosicSleepTimer", "sleep timer callback failed", exception)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
    private var job: Job? = null

    /** Uptime at which the timer fires, or 0 when it is off. */
    @Volatile
    var endsAtMs: Long = 0L
        private set

    val active: Boolean get() = endsAtMs != 0L

    fun schedule(minutes: Int, onExpire: () -> Unit) {
        job?.cancel()
        endsAtMs = 0L
        if (minutes <= 0) return
        val durationMs = minutes * 60_000L
        endsAtMs = SystemClock.elapsedRealtime() + durationMs
        job = scope.launch {
            delay(durationMs)
            endsAtMs = 0L
            withContext(Dispatchers.Main) {
                runCatching { onExpire() }.onFailure {
                    android.util.Log.w("TrosicSleepTimer", "sleep timer expiry threw", it)
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        endsAtMs = 0L
    }
}
