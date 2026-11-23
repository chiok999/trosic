package app.trosic

import android.Manifest
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.trosic.core.deezer.AutoLibrary
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.UrlConnectionHttp
import app.trosic.core.lyrics.LyricsCache
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.playback.PlaybackService
import app.trosic.ui.BrowseApp
import app.trosic.ui.FileLyricsCacheStore
import app.trosic.ui.PlayerActions
import app.trosic.ui.StreamQuality
import app.trosic.ui.TrosicTheme
import app.trosic.ui.mediaItemFor
import app.trosic.ui.rememberPlayerSnapshot
import java.io.File
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app. One activity, one Compose tree, talking to [PlaybackService] through a media3
 * [MediaController].
 *
 * It keeps the name and the package the Flutter activity had because the manifest's deep-link
 * filters and the three launcher-icon aliases all point at `app.trosic.MainActivity`; renaming
 * it would silently drop every one of them, and a launcher alias that targets nothing is an app
 * that does not appear in the drawer.
 *
 * The screen itself is [BrowseApp]. This class owns only what a composable cannot: the
 * controller connection, the presenter's coroutine scope, and the one runtime permission the
 * media notification needs on Android 13+.
 */
class MainActivity : ComponentActivity() {

    /**
     * The presenter's scope.
     *
     * Tied to the activity rather than `lifecycleScope` because a browse in flight should not be
     * cancelled by a rotation: the work belongs to the session the user is looking at, and the
     * state it produces is worth keeping when the composition is rebuilt.
     *
     * `Dispatchers.Main` here is only this scope's own default - it drives the `StreamQuality`
     * refresh below. [BrowsePresenter] keeps the Job and replaces the dispatcher with its own
     * `Dispatchers.IO`, because `DeezerApi` blocks on `HttpURLConnection` and a socket read on
     * the main thread is a `NetworkOnMainThreadException`, not a slow call.
     */
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Null until the controller connects; the UI shows a spinner until then. */
    private var controller by mutableStateOf<MediaController?>(null)

    private lateinit var controllerFuture: ListenableFuture<MediaController>

    /**
     * One Deezer client, shared by the browse tree and the lyrics.
     *
     * Shared rather than one each because the client holds the session: the CSRF token and the
     * `sid` cookie it harvested at authorization. Two clients would authorize twice, and the
     * second token invalidates the first.
     */
    private val api: DeezerApi by lazy { DeezerApi() }

    /**
     * The lyrics pipeline.
     *
     * Its scope is the activity's, so a lookup started by the player screen survives a rotation
     * and dies with the activity rather than leaking. `Dispatchers.IO` because the cache's
     * debounced write touches a file.
     */
    private val lyrics: LyricsLookup by lazy {
        LyricsLookup(
            providers = LyricsLookup.defaultProviders(UrlConnectionHttp(), api),
            cache = LyricsCache(
                store = FileLyricsCacheStore(File(filesDir, "lyrics_cache.json")),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            ),
        )
    }

    /**
     * The POST_NOTIFICATIONS request.
     *
     * Registered unconditionally as a property, because `registerForActivityResult` only works
     * before the activity reaches STARTED, and Android 13 made the notification permission a
     * runtime one. Without a prompt the permission is simply never granted: the media
     * notification and the download progress both go quiet with no error anywhere, which is the
     * kind of bug that reads as "the app stopped showing notifications" and costs an evening.
     *
     * The old Flutter app asked for this in `main.dart`; the question now has to be asked here.
     *
     * The result is deliberately ignored. A "no" means no notifications, and the app has to
     * work either way - there is nothing to retry and nothing to disable.
     */
    private val notificationsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val settings by lazy { SettingsStore(filesDir, this) }

    private val queueStore by lazy { QueueStore(filesDir) }

    private val presenter: BrowsePresenter by lazy {
        BrowsePresenter(
            scope = uiScope,
            api = api,
            settings = settings,
            // No client id on the native side yet. The credentials used to live in `lib/.env`
            // behind envied's codegen; that file went with the Dart. The login screen says so
            // and asks for an ARL instead of failing opaquely. Putting them in BuildConfig
            // would be the fix, and would put a secret in a public repo's binary, so it waits
            // for a decision rather than happening by accident here.
            login = null,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Deezer can hand back a fresh ARL mid-session, at which point the one on disk is no
        // longer the credential. Storing the new one is the difference between this session
        // working and the *next* launch failing on an ARL that was good yesterday - which reads
        // exactly like an expired login and sends the user to mint another for no reason.
        api.onArlRotated = { rotated ->
            uiScope.launch { withContext(Dispatchers.IO) { settings.saveArl(rotated) } }
        }

        // Point playback at the same session. Until this existed the resolver was installed by
        // the Dart side, which is gone, so nothing ever installed it and every stream failed -
        // the player just spun forever with no error on screen. No network here: the shared
        // client authorizes when the browse tree first needs it.
        DeezerStreaming.attach(api)

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture.addListener(
            { controller = try { controllerFuture.get() } catch (t: Throwable) { null } },
            MoreExecutors.directExecutor(),
        )

        // API 33 is where POST_NOTIFICATIONS became runtime; below that it is granted by the
        // manifest declaration alone and asking would be a no-op dialog.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        presenter.start()

        setContent {
            TrosicTheme {
                val connected = controller
                if (connected == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val snapshot = rememberPlayerSnapshot(connected)
                    val actions = remember(connected) { PlayerActions(connected) }
                    // Once, when the controller arrives: it is null until then, and a restore
                    // started before that would find nothing to restore into.
                    LaunchedEffect(connected) { restoreQueue(connected) }
                    BrowseApp(
                        presenter = presenter,
                        snapshot = snapshot,
                        actions = actions,
                        lyrics = lyrics,
                    )
                }
            }
        }
    }

    /**
     * Puts yesterday's queue back, if the player has nothing in it.
     *
     * The empty check is not decoration: the service outlives the activity, so opening the app
     * on top of a session that is already playing must not overwrite the live queue with a
     * stale file. It is also why this lives here and not in the service - a service cannot tell
     * who is about to connect to it.
     *
     * Every track is fetched again rather than replayed from the file. A saved
     * `trosic-stream://` URI carries a Deezer token that expires, so a restored queue of old
     * URIs would resolve to nothing and play silence one track at a time.
     *
     * Playback is deliberately not started. A queue coming back is a queue the user can press
     * play on; one that starts itself is the app deciding something nobody asked for.
     */
    private suspend fun restoreQueue(connected: MediaController) {
        if (connected.mediaItemCount > 0) return
        val saved = withContext(Dispatchers.IO) { queueStore.read() } ?: return

        val (resolved, index) = withContext(Dispatchers.IO) {
            // One shared authorization: the client single-flights it, so this and the
            // presenter's sign-in cannot end up invalidating each other's token.
            settings.arl?.let { arl ->
                api.arl = arl
                api.locale = settings.locale
                api.authorize()
            }

            val items = mutableListOf<MediaItem>()
            var at = 0
            saved.queue.forEachIndexed { position, entry ->
                val track = runCatching { api.track(entry.id) }.getOrNull() ?: return@forEachIndexed
                val item = mediaItemFor(track) ?: return@forEachIndexed
                // The index follows the track, not the slot: a track that no longer resolves
                // must not shift what the user was listening to onto its neighbour.
                if (position == saved.index) at = items.size
                items.add(item)
            }
            items to at
        }

        if (resolved.isEmpty()) return
        connected.repeatMode = saved.repeatMode
        connected.setMediaItems(resolved, index.coerceIn(0, resolved.size - 1), saved.positionMs)
        connected.prepare()
    }

    /**
     * Re-reads the stream quality.
     *
     * On resume rather than once in `onCreate`, because the answer depends on things that
     * change while the app is open: which network the phone is on (the setting has separate
     * values for wifi and metered, and a user who walks out of the house changes networks
     * without restarting anything), and a settings file another screen may have rewritten.
     *
     * It used to be one line inside [restoreQueue], which meant it only ran when a saved queue
     * existed. A fresh install - or an upgrade from the Flutter app, which has `settings.json`
     * but no `playback.json` - fell through the restore's early return and streamed at
     * [AutoLibrary.DEFAULT_QUALITY] regardless of what the user had chosen. Reading FLAC and
     * getting MP3 is a mystery; reading MP3 128 for mobile data and getting 320 on cellular is
     * a phone bill.
     *
     * On the IO dispatcher: `streamQuality` opens and parses a file, and `onResume` is the main
     * thread.
     */
    override fun onResume() {
        super.onResume()
        uiScope.launch {
            StreamQuality.value = withContext(Dispatchers.IO) { settings.streamQuality }
        }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(controllerFuture)
        uiScope.cancel()
        super.onDestroy()
    }
}
