package app.trosic.ui

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.trosic.SettingsStore
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.UrlConnectionHttp
import app.trosic.core.lyrics.LyricsCache
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.playback.PlaybackService
import java.io.File
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The native UI, talking to [PlaybackService] through a media3 [MediaController].
 *
 * It is deliberately not the launcher activity yet: the Flutter app is still the app, and this
 * is reached from its settings screen while the two UIs are being compared. Both drive the same
 * session, so whatever is playing keeps playing across the switch.
 *
 * The screen itself is [BrowseApp]; this class only owns the two things a composable cannot —
 * the controller connection and the presenter's coroutine scope — and hands them down.
 */
class NativeUiActivity : ComponentActivity() {

    /**
     * The presenter's scope.
     *
     * Tied to the activity rather than `lifecycleScope` because a browse in flight should not be
     * cancelled by a rotation: the work belongs to the session the user is looking at, and the
     * state it produces is worth keeping when the composition is rebuilt.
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

    private val presenter: BrowsePresenter by lazy {
        BrowsePresenter(
            scope = uiScope,
            api = api,
            settings = SettingsStore(filesDir),
            // No client id on the native side yet: the credentials still live in `lib/.env`
            // behind envied's codegen, which has no native equivalent. The login screen says so
            // and asks for an ARL instead of failing opaquely.
            login = null,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture.addListener(
            { controller = try { controllerFuture.get() } catch (t: Throwable) { null } },
            MoreExecutors.directExecutor(),
        )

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

    override fun onDestroy() {
        MediaController.releaseFuture(controllerFuture)
        uiScope.cancel()
        super.onDestroy()
    }
}
