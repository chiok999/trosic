package app.trosic

import app.trosic.core.crypto.DeezerCrypto
import app.trosic.core.crypto.StreamSecret
import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The one Deezer session in this process.
 *
 * The activity and the playback service used to own separate [DeezerApi] clients. That is two
 * ARL-to-CSRF handshakes for one account, and the second one invalidates the first - the exact
 * failure the client's single-flight exists to prevent. It also meant a cold start straight into
 * Android Auto or a restored notification could bind the service before the activity had
 * installed the stream resolver, leaving every stream unresolved.
 *
 * One instance shared by both callers gives the single-flight something to single-flight, and
 * lets either entry point attach the resolver without depending on the other having run.
 */
object TrosicSession {
    val api: DeezerApi = DeezerApi()

    private val secretPrimed = AtomicBoolean(false)

    /**
     * Learn a rotated web-player secret once, without blocking a cold start.
     *
     * Both entry points call this: a notification or Android Auto can start playback before the
     * activity exists. Until the fetch lands, the pinned fallback key keeps streams working.
     */
    fun primeStreamSecret(scope: CoroutineScope) {
        if (!secretPrimed.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            DeezerCrypto.installSecret(StreamSecret.fetch())
        }
    }

    /**
     * The anonymous YouTube Music route, created once for the whole process.
     *
     * ## Why it lives here and not in the service
     *
     * Two things need it and they are not the same object: `PlaybackService` needs it to turn a
     * queue entry into a stream, and the browse/search UI needs its catalogue. Constructing it
     * twice would give the process **two minters** - two bound services, two WebView renderers,
     * two Chromium processes - and each would mint tokens that the other never sees. Worse, the
     * first one to be released would unbind the service the second was still relying on.
     *
     * ## Why the creation is deferred and the result is allowed to be null
     *
     * Building the route allocates an HTTP client and an extractor; it does no network or disk
     * work, so it is safe on whichever thread first asks. But it also does not always succeed: on
     * a phone that cannot host a WebView, `create` returns null and this returns null forever.
     * That is a supported state, not an error - the app has one route instead of two, and the
     * Deezer path is untouched.
     *
     * ## Ownership
     *
     * The process owns it. [closeYouTube] is called by
     * [app.trosic.playback.PlaybackService.onDestroy] because the service is the component whose
     * lifetime is closest to it, and because the minter's whole design is to kill its renderer
     * when nothing needs it any more.
     */
    val youTube: app.trosic.youtube.YouTubeMusicRoute?
        get() = youTubeRoute

    @Volatile
    private var youTubeRoute: app.trosic.youtube.YouTubeMusicRoute? = null

    /**
     * Guards creation, and the second state that matters: **attempted and failed**.
     *
     * A single `AtomicBoolean` was the first attempt and it was wrong. It flipped before creation
     * finished, so a second thread arriving mid-create saw the flag set, read a null route, and
     * concluded this build has no YouTube - while the first thread went on to create one. The
     * player would then refuse a route that exists. Three states are needed, not two.
     */
    private val youTubeState = AtomicReference(YouTubeState.UNKNOWN)

    private enum class YouTubeState { UNKNOWN, CREATED, UNAVAILABLE }

    /**
     * The route, created on first use. Blocking on the first call and cheap afterwards.
     *
     * [java.util.concurrent.locks.ReentrantLock] rather than `synchronized` so that a caller
     * holding an Android main-thread context cannot be made to wait behind a long creation while
     * also holding a monitor this class does not control. Creation does no I/O, so the wait is
     * short in practice - but "short in practice" is how main-thread stalls start.
     */
    fun youTubeRoute(context: android.content.Context): app.trosic.youtube.YouTubeMusicRoute? {
        youTubeRoute?.let { return it }
        createLock.lock()
        try {
            youTubeRoute?.let { return it }
            if (youTubeState.get() == YouTubeState.UNAVAILABLE) return null

            val route = app.trosic.youtube.YouTubeMusicRoute.create(context.applicationContext)
            youTubeRoute = route
            youTubeState.set(if (route == null) YouTubeState.UNAVAILABLE else YouTubeState.CREATED)
            return route
        } finally {
            createLock.unlock()
        }
    }

    private val createLock = java.util.concurrent.locks.ReentrantLock()

    /** Releases the route and its minter. Safe to call more than once. */
    fun closeYouTube() {
        createLock.lock()
        try {
            val route = youTubeRoute
            youTubeRoute = null
            // Back to UNKNOWN, not to UNAVAILABLE: a release is not a verdict about this build.
            // A later ask must be allowed to try again, which is what a service restart does.
            youTubeState.set(YouTubeState.UNKNOWN)
            if (route != null) runCatching { route.close() }
        } finally {
            createLock.unlock()
        }
    }
}
