package app.trosic

import android.annotation.SuppressLint
import app.trosic.core.crypto.DeezerCrypto
import app.trosic.core.crypto.StreamSecret
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.QueueFile
import app.trosic.ui.TrosicPreviewStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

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

    /**
     * The one `settings.json` owner in this process.
     *
     * There used to be two `SettingsStore` instances - one in the activity, one in the playback
     * service - each with its own `writeLock`. Both wrote the same file, so the lock guarded
     * nothing: an ARL rotation from the activity could interleave with a queue-owner write from
     * the service and one of them would be lost. Same store, same lock, one writer at a time.
     *
     * The context is kept because the store needs it to tell a metered network from wifi.
     */
    // Lint's StaticFieldLeak is about holding an Activity. This holds the application context,
    // which lives exactly as long as the process does, so there is nothing to leak - and the
    // store is application-scoped on purpose: the activity and the service must share it or
    // their locks guard different objects again.
    @SuppressLint("StaticFieldLeak")
    lateinit var settings: SettingsStore
        private set

    /** Mode-specific playback snapshots, shared by the activity and service. */
    private val queueStores = mutableMapOf<MusicMode, QueueStore>()
    private val queueLock = Any()
    private lateinit var queueDirectory: java.io.File

    /** The active mode's queue. Capture the old queue before persisting a mode change. */
    val queueStore: QueueStore
        get() = queueStoreFor(settings.musicMode)

    fun queueStoreFor(mode: MusicMode): QueueStore = synchronized(queueLock) {
        queueStores.getOrPut(mode) {
            val name = when (mode) {
                MusicMode.HYBRID -> QueueFile.FILE_NAME
                MusicMode.ONLINE -> "playback-online.json"
                MusicMode.LOCAL_MUSIC -> "playback-local-music.json"
            }
            QueueStore(queueDirectory, name)
        }
    }

    /** Called from [TrosicApp.onCreate], before any activity or service touches either store. */
    fun installStorage(filesDir: java.io.File, context: android.content.Context) {
        // applicationContext, not the caller's. TrosicApp passes itself today, but a future
        // caller passing an Activity must not be able to pin that Activity for the process.
        val appContext = context.applicationContext
        settings = SettingsStore(filesDir, appContext)
        api.musicNetworkAllowed = { settings.musicMode.allowsDeezerMusicNetwork }
        val lyricsSettings = TrosicPreviewStore(appContext)
        api.lyricsNetworkAllowed = { lyricsSettings.readSettings().lyricsOnlineLookupEnabled }
        queueDirectory = filesDir
        synchronized(queueLock) { queueStores.clear() }
    }

    /**
     * Application-scoped coroutine for persistence that must outlive any single activity:
     * credential rotation can fire while the activity is destroyed or being recreated, and the
     * save must not be cancelled with the activity's `uiScope`.
     */
    val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val secretPrimed = AtomicBoolean(false)

    /**
     * Learn a rotated web-player secret once, without blocking a cold start.
     *
     * Both entry points call this: a notification or Android Auto can start playback before the
     * activity exists. Until the fetch lands, the pinned fallback key keeps streams working.
     */
    fun primeStreamSecret(scope: CoroutineScope) {
        if (!settings.musicMode.allowsDeezerMusicNetwork) return
        if (!secretPrimed.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            if (settings.musicMode.allowsDeezerMusicNetwork) {
                DeezerCrypto.installSecret(StreamSecret.fetch())
            } else {
                secretPrimed.set(false)
            }
        }
    }
}
