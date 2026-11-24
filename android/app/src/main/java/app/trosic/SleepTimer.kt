package app.trosic

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A playback sleep timer that outlives the screen that started it.
 *
 * The prototype's timer was a `LaunchedEffect` inside the player: leaving the screen cancelled
 * it, and it always paused after 30 minutes even if the user had stopped playback. It belongs
 * to the session, so it lives here, in an application-scoped coroutine, with an explicit Off.
 */
object SleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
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
            withContext(Dispatchers.Main) { onExpire() }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        endsAtMs = 0L
    }
}
