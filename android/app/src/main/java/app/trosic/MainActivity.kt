package app.trosic

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.trosic.SettingsPreferences
import app.trosic.SleepTimer
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.BrowseState
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.DeezerLinkType
import app.trosic.core.deezer.LOW_STORAGE_THRESHOLD_BYTES
import app.trosic.core.deezer.METADATA_CACHE_FILE_NAME
import app.trosic.core.deezer.MetadataCache
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.UrlConnectionHttp
import app.trosic.core.lyrics.LyricsCache
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.playback.PlaybackService
import app.trosic.ui.AppIcon
import app.trosic.ui.FileLyricsCacheStore
import app.trosic.ui.PlayerActions
import app.trosic.ui.PlayerSnapshot
import app.trosic.ui.StreamQuality
import app.trosic.ui.Spacing
import app.trosic.ui.TrosicType
import app.trosic.ui.T
import app.trosic.ui.TrosicDesignApp
import app.trosic.ui.TrosicTheme
import app.trosic.ui.mediaItemFor
import app.trosic.ui.rememberPlayerSnapshot
import app.trosic.updates.AppUpdateNotifier
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
 * controller connection, the presenter's coroutine scope, and the runtime notification permission
 * used by media controls and app-update notices on Android 13+.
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
    private val crashReporter = CoroutineExceptionHandler { _, error ->
        android.util.Log.e("TrosicMain", "uncaught in uiScope", error)
    }

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + crashReporter)

    /** Null until the controller connects; the UI shows a spinner until then. */
    private var controller by mutableStateOf<MediaController?>(null)

    /** A failed connection is an error with a retry, never an endless spinner. */
    private var controllerError by mutableStateOf<String?>(null)

    /** Set once the "last launch died" notice has been read, so it is shown once only. */
    private var crashNoticeDismissed by mutableStateOf(false)

    private lateinit var controllerFuture: ListenableFuture<MediaController>

    /**
     * One Deezer client, shared by the browse tree and the lyrics.
     *
     * Shared rather than one each because the client holds the session: the CSRF token and the
     * `sid` cookie it harvested at authorization. Two clients would authorize twice, and the
     * second token invalidates the first.
     */
    private val api: DeezerApi get() = TrosicSession.api

    /**
     * The lyrics pipeline.
     *
     * Its scope is the activity's, so a lookup started by the player screen survives a rotation
     * and dies with the activity rather than leaking. `Dispatchers.IO` because the cache's
     * debounced write touches a file.
     */
    private val lyricsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val lyrics: LyricsLookup by lazy {
        LyricsLookup(
            providers = LyricsLookup.defaultProviders(UrlConnectionHttp(), api),
            cache = LyricsCache(
                store = FileLyricsCacheStore(File(filesDir, "lyrics_cache.json")),
                scope = lyricsScope,
            ),
        )
    }

    /**
     * The POST_NOTIFICATIONS request.
     *
     * Registered unconditionally as a property, because `registerForActivityResult` only works
     * before the activity reaches STARTED, and Android 13 made the notification permission a
     * runtime one. Without a prompt the permission is simply never granted: playback controls,
     * download progress and app-update notices go quiet, which reads as "the app stopped showing
     * notifications" with no obvious cause.
     *
     * The old Flutter app asked for this in `main.dart`; the question now has to be asked here.
     *
     * The result is deliberately ignored. A "no" means no notifications, and the app has to
     * work either way; update checks and playback continue without a notification prompt.
     */
    private val notificationsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val settings get() = TrosicSession.settings

    /**
     * Loaded off Main from the shared settings file and passed to the Settings composables.
     *
     * Must start from defaults, not `settings.readPreferences()`: property initializers run in
     * the Activity constructor, before Android calls `attach()`, so `filesDir` there throws and
     * the app dies before `onCreate`. `refreshUserSettings()` runs from `setContent` and
     * `onResume` and replaces this with the real values immediately afterwards.
     */
    private var userSettings by mutableStateOf(SettingsPreferences())

    private val queueStore get() = TrosicSession.queueStore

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
            // Metadata cache for instant-on-launch: home, library and favourites render from
            // disk while the network refreshes in the background.
            metadataCache = MetadataCache(File(cacheDir, METADATA_CACHE_FILE_NAME)),
            musicNetworkAllowed = { settings.musicMode.allowsDeezerMusicNetwork },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Written before anything that can fail, and deleted by the first frame below. If the
        // next launch finds it still here, the previous one died before it ever drew - which is
        // exactly the failure that reads as "it just closes" and leaves nothing to report.
        val interruptedLaunch = TrosicApp.bootMarker(this).let { marker ->
            val interrupted = marker.isFile
            try {
                marker.writeText(java.time.LocalDateTime.now().toString())
            } catch (error: Exception) {
                android.util.Log.w("TrosicMain", "Could not write launch marker", error)
            }
            interrupted
        }
        // The screenshot fixture, if this build asked for one. A no-op in every release build and
        // in a normal debug build: the debug source set decides, and the release half of the same
        // function does nothing. Called here, before `connectController` and before `presenter.start`,
        // because both of those can reach the network and the point is to answer *instead* of it.
        //
        // Both halves are passed in rather than reached for, because the credential has to be
        // written where `BrowsePresenter.start` reads it - `settings.arl`, a file - and not only
        // onto the client. Without this the presenter would find no ARL, show the login screen, and
        // the screenshot would be of the screen the smoke test already covers.
        app.trosic.debug.installFixtureGatewayIfRequested(
            api = api,
            arm = { fixtureArl ->
                try {
                    settings.saveArl(fixtureArl)
                    api.arl = fixtureArl
                } catch (error: Exception) {
                    android.util.Log.w("TrosicMain", "Could not arm screenshot fixture", error)
                }
            },
            onSignOut = {
                try {
                    settings.saveArl(null)
                } catch (error: Exception) {
                    android.util.Log.w("TrosicMain", "Could not clear saved ARL", error)
                }
            },
        )
        TrosicSession.primeStreamSecret(uiScope)
        enableEdgeToEdge()

        // Deezer can hand back a fresh ARL mid-session, at which point the one on disk is no
        // longer the credential. Storing the new one is the difference between this session
        // working and the *next* launch failing on an ARL that was good yesterday - which reads
        // exactly like an expired login and sends the user to mint another for no reason.
        api.onArlRotated = { rotated ->
            // Signed out between the response leaving and this landing: the credential that just
            // rotated belongs to an account nobody is signed into any more. Writing it would
            // resurrect the session on the next launch. `signOut` detaches this callback for the
            // same reason; this check catches the interleaving it cannot cover.
            if (api.arl != null) {
                // Use the application-scoped persistence scope so an ARL rotation that lands
                // while the activity is destroyed or recreated still gets saved - uiScope is
                // cancelled in onDestroy() and would drop the credential.
                TrosicSession.persistenceScope.launch { settings.saveArl(rotated) }
            }
        }

        // Point playback at the same session. Until this existed the resolver was installed by
        // the Dart side, which is gone, so nothing ever installed it and every stream failed -
        // the player just spun forever with no error on screen. No network here: the shared
        // client authorizes when the browse tree first needs it.
        DeezerStreaming.attach(api)
        connectController()

        // API 33 is where POST_NOTIFICATIONS became runtime; below that it is granted by the
        // manifest declaration alone and asking would be a no-op dialog.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        presenter.start()
        // The manifest advertises six VIEW filters; a share link used to open Home with the
        // URI discarded. singleTop in the manifest means a second link arrives via onNewIntent.
        openDeepLink(intent)
        scheduleUpdateCheck()

        val lastCrash = if (interruptedLaunch) TrosicApp.lastCrash(this) else null
        setContent {
            // The first frame is up, so the next launch must not report this one.
            LaunchedEffect(Unit) { TrosicApp.markBootComplete(this@MainActivity) }
            LaunchedEffect(Unit) { refreshUserSettings() }
            // A previous launch died before drawing. Say so, with whatever the crash handler
            // wrote, rather than landing straight back on the screen that killed it.
            if (lastCrash != null && !crashNoticeDismissed) {
                InterruptedLaunchNotice(lastCrash) { crashNoticeDismissed = true }
                return@setContent
            }
            TrosicTheme(theme = userSettings.theme) {
                val connected = controller
                if (connected == null && controllerError == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val snapshot = if (connected == null) PlayerSnapshot() else rememberPlayerSnapshot(connected)
                    val actions = remember(connected) {
                        connected?.let { PlayerActions(it) { TrosicSession.settings.musicMode } }
                    }
                    // Once, when the controller arrives: it is null until then, and a restore
                    // started before that would find nothing to restore into.
                    LaunchedEffect(connected) {
                        if (connected != null) {
                            // A corrupt or unreadable saved queue must cost yesterday's queue, not
                            // a crash loop that makes the app impossible to open at all.
                            runCatching { restoreQueue(connected) }
                                .onFailure { android.util.Log.w("TrosicRestore", "queue restore failed", it) }
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                        TrosicDesignApp(
                            presenter = presenter,
                            snapshot = snapshot,
                            actions = actions,
                            lyrics = lyrics,
                            settings = userSettings,
                            onWifiQuality = ::saveWifiQuality,
                            onMobileQuality = ::saveMobileQuality,
                            onMusicMode = ::changeMusicMode,
                            onTheme = ::saveTheme,
                            onCacheSizeMb = ::saveCacheSizeMb,
                        )
                        if (connected == null && controllerError != null) {
                            Column(Modifier.align(Alignment.TopCenter).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(controllerError.orEmpty(), style = TrosicType.settingSub, color = T.c.t1)
                                Button(onClick = { connectController() }, modifier = Modifier.padding(top = 8.dp)) {
                                    Text("Retry player", style = TrosicType.solidButton)
                                }
                            }
                        }
                    }
                }
            }
        }
        // Reconcile the migration/recovery launcher alias after the new Activity has had time to
        // draw. Disabling the alias that Android just used to launch us too early can cancel startup.
        window.decorView.postDelayed({
            if (!isFinishing) {
                runCatching { AppIcon.current(this) }
                    .onFailure { error ->
                        android.util.Log.w("TrosicIcons", "Could not migrate the launcher icon selection", error)
                    }
            }
        }, 1_500L)
    }

    /** Binds (or rebinds) the media session, reporting failures instead of spinning forever. */
    private fun connectController() {
        if (::controllerFuture.isInitialized) MediaController.releaseFuture(controllerFuture)
        controller = null
        controllerError = null
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture.addListener(
            {
                try {
                    controller = controllerFuture.get()
                    controllerError = null
                } catch (t: Throwable) {
                    controller = null
                    controllerError = "Could not connect to the player: ${t.message ?: t::class.simpleName}"
                }
            },
            MoreExecutors.directExecutor(),
        )
    }

    /**
     * Opens a deezer.com / short-link URI once the initial browse has settled.
     *
     * Waiting matters: `presenter.start()` sets Home after authorization, and that answer would
     * otherwise replace the detail screen the link just opened.
     */
    private fun openDeepLink(intent: Intent?) {
        if (!settings.musicMode.allowsDeezerMusicNetwork) return
        val data = intent?.data ?: return
        val url = data.toString()
        // Search links carry a query, not a numeric media id. Handle only Deezer's own HTTPS
        // host (including an optional language prefix), never an arbitrary external URL.
        val segments = data.pathSegments
        if (data.scheme.equals("https", ignoreCase = true) &&
            data.host?.lowercase() in setOf("deezer.com", "www.deezer.com") &&
            segments.size >= 2 && segments[segments.size - 2] == "search"
        ) {
            val query = segments.last().trim()
            if (query.isNotEmpty()) uiScope.launch {
                withTimeoutOrNull(5_000L) { presenter.state.first { it !is BrowseState.Loading } }
                    ?: return@launch
                presenter.showSearch()
                presenter.search(query)
            }
            return
        }
        uiScope.launch {
            val link = withContext(Dispatchers.IO) {
                runCatching { api.parseLink(url) }.getOrNull()
            } ?: return@launch
            val id = link.id?.takeIf { it.isNotBlank() } ?: return@launch
            withTimeoutOrNull(5_000L) {
                presenter.state.first { it !is BrowseState.Loading }
            } ?: return@launch
            when (link.type) {
                DeezerLinkType.TRACK -> presenter.openTrack(id)
                DeezerLinkType.ALBUM -> presenter.openAlbum(id)
                DeezerLinkType.ARTIST -> presenter.openArtist(id)
                DeezerLinkType.PLAYLIST -> presenter.openPlaylist(id)
                null -> Unit
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openDeepLink(intent)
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
        // Whose queue is it? Until now nobody asked, and the answer on a phone with two accounts
        // was "whoever was signed in last" - so signing out of A with a track playing and into B
        // left A's track selected. `mayRestoreQueue` compares the account recorded beside the
        // queue with the one signed in now; a different account, or none recorded while an
        // account is known, means this queue is not ours to open.
        val mode = settings.musicMode
        val saved = withContext(Dispatchers.IO) { queueStore.read() } ?: return

        // Bounded, like the deep-link path. Without a timeout a hung socket (15 s connect + 30 s
        // read, per hop) left the player empty with nothing on screen to explain it.
        val restored = withContext(Dispatchers.IO) {
            withTimeoutOrNull(QUEUE_RESTORE_TIMEOUT_MS) {
                val pinned = if (mode.includesLocalMusic) {
                    runCatching {
                        SealedStreamCache.get(this@MainActivity).pinnedTracks().associateBy { it.id }
                    }.getOrDefault(emptyMap())
                } else emptyMap()
                var authorized = false
                if (mode.allowsDeezerMusicNetwork) {
                    settings.arl?.let { arl ->
                        api.arl = arl
                        api.locale = settings.locale
                        authorized = api.authorize()
                    }
                }
                val accountMatches = mode == MusicMode.LOCAL_MUSIC ||
                    (authorized && presenter.mayRestoreQueue())
                if (!accountMatches) {
                    android.util.Log.i(
                        "TrosicRestore",
                        "not restoring the saved queue: it belongs to a different or unsigned account",
                    )
                    null
                } else {
                    ModeQueueResolver.restore(saved, mode, pinned) { id ->
                        if (!authorized) {
                            null
                        } else {
                            runCatching { api.track(id) }.getOrNull()?.let { track -> mediaItemFor(track) }
                        }
                    }
                }
            }
        } ?: return

        if (restored.items.isEmpty()) return
        connected.repeatMode = saved.repeatMode
        connected.shuffleModeEnabled = saved.shuffleModeEnabled
        connected.setMediaItems(
            restored.items,
            restored.currentIndex.coerceIn(0, restored.items.size - 1),
            restored.positionMs,
        )
        connected.prepare()
    }

    /** Delay the daily network check so it never competes with sign-in or the first browse. */
    private fun scheduleUpdateCheck() {
        uiScope.launch {
            delay(5_000L)
            withContext(Dispatchers.IO) {
                val check = runCatching { AppUpdateNotifier(this@MainActivity).checkIfDue() }
                check.exceptionOrNull()?.let {
                    android.util.Log.w("TrosicUpdates", "Scheduled update check failed", it)
                }
            }
        }
    }

    /**
     * Loads the shared settings file away from Main and updates both the screen and player.
     * The active stream quality depends on the current network, so it is refreshed on resume;
     * appearance and quality choices also refresh immediately after a successful settings write.
     */
    private suspend fun refreshUserSettings() {
        val (preferences, streamQuality) = withContext(Dispatchers.IO) {
            settings.readPreferences() to settings.streamQuality
        }
        // When free storage is under 1 GB, force Low cache tier regardless of the user's
        // saved choice - a near-full device can't afford a 200 MB metadata cache.
        val cacheMb = if (cacheDir.freeSpace < LOW_STORAGE_THRESHOLD_BYTES) {
            SettingsFile.CACHE_SIZE_LOW_MB
        } else {
            preferences.cacheSizeMb
        }
        userSettings = preferences.copy(cacheSizeMb = cacheMb)
        StreamQuality.value = streamQuality
    }

    private fun saveWifiQuality(quality: Int) {
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) { settings.saveWifiQuality(quality) }
            if (saved) refreshUserSettings()
        }
    }

    private fun saveMobileQuality(quality: Int) {
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) { settings.saveMobileQuality(quality) }
            if (saved) refreshUserSettings()
        }
    }

    private fun changeMusicMode(mode: MusicMode) {
        if (settings.musicMode == mode) return
        uiScope.launch {
            val oldMode = settings.musicMode
            val connected = controller
            if (connected != null) {
                connected.pause()
                val outgoing = QueueStore.snapshotOf(
                    items = (0 until connected.mediaItemCount).map { connected.getMediaItemAt(it) },
                    index = connected.currentMediaItemIndex,
                    positionMs = connected.currentPosition,
                    repeatMode = connected.repeatMode,
                    shuffleModeEnabled = connected.shuffleModeEnabled,
                )
                if (outgoing != null) {
                    withContext(Dispatchers.IO) { TrosicSession.queueStoreFor(oldMode).write(outgoing) }
                }
                connected.clearMediaItems()
            }
            withContext(Dispatchers.IO) { settings.saveMusicMode(mode) }
            if (mode.allowsDeezerMusicNetwork) TrosicSession.primeStreamSecret(uiScope)
            refreshUserSettings()
            presenter.onMusicModeChanged()
            if (connected != null) restoreQueue(connected)
        }
    }

    private fun saveTheme(theme: SettingsTheme) {
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) { settings.saveTheme(theme) }
            if (saved) refreshUserSettings()
        }
    }

    private fun saveCacheSizeMb(mb: Long) {
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) { settings.saveCacheSizeMb(mb) }
            if (saved) refreshUserSettings()
        }
    }

    override fun onResume() {
        super.onResume()
        uiScope.launch { refreshUserSettings() }
    }

    override fun onDestroy() {
        // Unregister the ARL rotation callback so it no longer fires against a gone activity.
        // Persistence itself uses TrosicSession.persistenceScope (application-scoped), so an
        // in-flight save survives this activity's destruction.
        api.onArlRotated = null
        // The sleep timer outlives the screen that started it. Cancelling it here stops its
        // callback from calling a released controller or a disposed composition after the
        // activity is gone.
        SleepTimer.cancel()
        MediaController.releaseFuture(controllerFuture)
        // A fixture run writes a placeholder credential to the settings file so the presenter will
        // show Home; leaving it behind would make the next ordinary launch fail to authorize with
        // a value no server ever issued, which reads as a broken account. No-op in a release build
        // and in a debug build that did not ask for the fixture.
        app.trosic.debug.clearFixtureIfRequested()
        lyricsScope.cancel()
        uiScope.cancel()
        super.onDestroy()
    }
    /**
     * What the previous launch left behind, shown instead of the screen that killed it.
     *
     * Deliberately plain and dismissible: it is a diagnostic, not a feature. The alternative -
     * what actually happened - is an app that closes itself and says nothing, so the only
     * available report is "it does not open".
     */
    @Composable
    private fun InterruptedLaunchNotice(detail: String, onDismiss: () -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF111114))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(Spacing.xxl),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "Trosic closed before it could start",
                color = Color.White,
                style = TrosicType.detailTitle,
            )
            Text(
                "This is what the last launch reported. Settings > Diagnostics can share the " +
                    "full log once the app is open.",
                color = Color(0xFFB9B9C4),
                style = TrosicType.settingSub,
                modifier = Modifier.padding(top = Spacing.sm),
            )
            Text(
                detail,
                color = Color(0xFFFFAFAF),
                style = TrosicType.settingSub,
                modifier = Modifier
                    .padding(top = Spacing.lg)
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            )
            Button(onClick = onDismiss, modifier = Modifier.padding(top = Spacing.xl)) {
                Text("Continue", style = TrosicType.solidButton)
            }
        }
    }


    /**
     * How long restoring the saved queue may take before it is abandoned.
     *
     * The restore resolves every saved track against the gateway, and a dead socket is 15 s to
     * connect plus 30 s to read per hop. Unbounded, that is minutes of a player that shows a
     * saved track and never plays it, with nothing on screen saying why.
     */
    private companion object {
        const val QUEUE_RESTORE_TIMEOUT_MS = 20_000L
    }
}
