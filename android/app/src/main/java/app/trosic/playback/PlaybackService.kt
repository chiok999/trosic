package app.trosic.playback

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.QueueStore
import app.trosic.SettingsStore
import app.trosic.core.deezer.AutoLibrary
import app.trosic.core.deezer.AutoTarget
import app.trosic.core.deezer.BrowseRow
import app.trosic.core.deezer.BrowseRowKind
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.stream.DeezerStreamUri
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The media3 playback service. Since P3.5 it is the only thing in this app that makes sound,
 * and since P4.5 it is also a media *library*: a browser - Android Auto, a Wear watch, another
 * app - can ask it what this account has and play what it finds.
 *
 * It owns an ExoPlayer and a session; the queue still arrives from Dart over [PlaybackBridge]
 * when the Flutter UI is driving, because the app logic around it - history, scrobbling, lyrics
 * hooks - has not been ported yet. What Auto adds is a second way in that does not go through
 * Flutter at all: browse the tree in [AutoLibrary], tap a track, and the item it gets back
 * already carries a `trosic-stream://` URI, so playback needs no second round trip to resolve
 * anything.
 *
 * It is bound when [PlaybackBridge] connects a MediaController, or when a media browser
 * connects - whichever happens first.
 */
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null

    /**
     * The gateway client the library browses with.
     *
     * Its own instance rather than a shared one: the Flutter UI's client lives in the Flutter
     * isolate's process memory and this one is native, and sharing state across that line is
     * what P4's storage port is for. Both read the same ARL from `settings.json`, so they are
     * the same account.
     */
    private val api = DeezerApi()

    private val settings by lazy { SettingsStore(filesDir, this) }

    /**
     * Where the library's network calls run.
     *
     * A browser callback has to return a `ListenableFuture` immediately and cannot suspend, so
     * the work is launched here and the answer is set on the future when it lands. `IO` because
     * these are blocking socket calls, and the main thread is the one the session runs on.
     */
    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val queueStore by lazy { QueueStore(filesDir) }

    /** The write in flight, so ten track skips in a row cost one trip to flash storage. */
    private var saveJob: Job? = null

    /**
     * Saves the queue the way the Dart does, into the file the Dart reads.
     *
     * The snapshot is taken here, on the player's thread, and only the write moves to
     * [libraryScope]: ExoPlayer checks the thread it was built on, and reading `mediaItemCount`
     * from a background one is not a race you get to keep.
     */
    private fun saveQueue() {
        val player = session?.player ?: return
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val snapshot = QueueStore.snapshotOf(
            items = items,
            index = player.currentMediaItemIndex,
            positionMs = player.currentPosition,
            repeatMode = player.repeatMode,
        ) ?: return
        saveJob?.cancel()
        saveJob = libraryScope.launch { queueStore.write(snapshot) }
    }

    /**
     * What changed enough to be worth saving.
     *
     * Pausing is in the list because it is when a user leaves, and a process that is killed later
     * gets no `onDestroy` to save from. The position is therefore as fresh as the last pause or
     * the last track change - close enough to resume from, and the alternative is a write a
     * second.
     */
    private val queueListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = saveQueue()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = saveQueue()

        override fun onRepeatModeChanged(repeatMode: Int) = saveQueue()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveQueue()
        }
    }

    private val authMutex = Mutex()

    @Volatile
    private var authorized = false

    override fun onCreate() {
        super.onCreate()

        // handleAudioFocus: media3 pauses and ducks for calls and other apps, which is what
        // audio_service was doing for us until now.
        // trosic-stream:// URIs are decrypted by our own DataSource; file:// and https:// (the
        // offline files and the podcast show links) still go through media3's default sources.
        val mediaSourceFactory = DeezerDataSource.Factory(this) { DeezerStreaming.resolver }
            .mediaSourceFactory()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(queueListener)

        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setId(SESSION_ID)
            .build()
    }

    /**
     * Authorizes against the shared settings file, once.
     *
     * Guarded by a mutex because a browser asks for the root and the first folder at almost the
     * same moment, and two concurrent `authorize()` calls would each fetch a CSRF token and
     * invalidate the other - the same single-flight problem the client already solves for
     * callers inside one process.
     */
    private suspend fun signedIn(): Boolean = authMutex.withLock {
        if (authorized && api.isAuthorized) return@withLock true
        val arl = settings.arl ?: return@withLock false
        api.arl = arl
        api.locale = settings.locale
        authorized = api.authorize()
        authorized
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        /**
         * Answers the one question a `MediaController` cannot ask its own player: which Android
         * audio session the sound is going out on.
         *
         * The equalizer plugin needs that id to attach to the output, and `MediaController` does
         * not expose it - so before this, switching to media3 silently made the equalizer
         * setting do nothing. A custom command is the platform's own answer for "the session
         * knows something the controller API does not carry".
         */
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // Advertised, not just handled: a controller asks what is available before it sends
            // anything, so an unadvertised command is one the Dart side cannot call.
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(ACTION_AUDIO_SESSION_ID, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != ACTION_AUDIO_SESSION_ID) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            // 0 is AudioTrack.SESSION_ID_GENERATE: the id is allocated on first output, so a
            // player that has not played yet legitimately answers 0, and the caller asks again.
            // The cast is needed because `audioSessionId` is on ExoPlayer, not on Player, and
            // the session only exposes the interface.
            val id = (session.player as? ExoPlayer)?.audioSessionId ?: 0
            val extras = Bundle().apply { putInt(KEY_AUDIO_SESSION_ID, id) }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, extras))
        }

        // `LibraryParams`, like `MediaLibrarySession`, is nested in `MediaLibraryService` and
        // resolves unqualified here because this class extends it - it is not a top-level type.
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(
                MediaItem.Builder()
                    .setMediaId(AutoLibrary.ROOT)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Trosic")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build(),
                    )
                    .build(),
                params,
            ),
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val target = AutoLibrary.parse(parentId)
                ?: return Futures.immediateFuture(
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
                )
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            libraryScope.launch {
                future.set(
                    try {
                        if (!signedIn()) {
                            LibraryResult.ofError(
                                LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED,
                            )
                        } else {
                            LibraryResult.ofItemList(
                                ImmutableList.copyOf(
                                    AutoLibrary.page(rowsFor(target), page, pageSize)
                                        .mapNotNull { row -> mediaItemFor(row) },
                                ),
                                params,
                            )
                        }
                    } catch (e: Exception) {
                        // A browser shows "cannot play right now" for this. The alternative -
                        // letting it escape - would kill the service that is also playing audio.
                        LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
                    },
                )
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val trackId = (AutoLibrary.parse(mediaId) as? AutoTarget.Track)?.id
                ?: return Futures.immediateFuture(
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
                )
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            libraryScope.launch {
                future.set(
                    try {
                        when {
                            !signedIn() -> LibraryResult.ofError(
                                LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED,
                            )

                            else -> {
                                val item = AutoLibrary.trackRows(listOf(api.track(trackId)))
                                    .firstOrNull()
                                    ?.let { row -> mediaItemFor(row) }
                                if (item == null) {
                                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                                } else {
                                    LibraryResult.ofItem(item, null)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
                    },
                )
            }
            return future
        }
    }

    /** What a folder contains. Folders return rows; a track has no children. */
    private suspend fun rowsFor(target: AutoTarget): List<BrowseRow> = when (target) {
        AutoTarget.Root -> AutoLibrary.rootRows()

        AutoTarget.Favourites -> {
            val id = api.favoritesPlaylistId
            if (id.isNullOrEmpty()) emptyList() else AutoLibrary.trackRows(api.playlist(id).tracks)
        }

        AutoTarget.Playlists -> AutoLibrary.playlistRows(api.getPlaylists())
        AutoTarget.Albums -> AutoLibrary.albumRows(api.getAlbums())
        AutoTarget.Artists -> AutoLibrary.artistRows(api.getArtists())
        is AutoTarget.Playlist -> AutoLibrary.trackRows(api.fullPlaylist(target.id).tracks)
        is AutoTarget.Album -> AutoLibrary.trackRows(api.album(target.id).tracks)
        is AutoTarget.Artist -> AutoLibrary.trackRows(api.artist(target.id).topTracks)
        is AutoTarget.Track -> emptyList()
    }

    /**
     * A row as a browser sees it.
     *
     * A playable row gets its `trosic-stream://` URI here, which is why tapping a track in a
     * car plays it: the item is complete, so ExoPlayer needs nothing else. Folders get no URI
     * and are marked browsable instead, which is how a browser knows to ask for children rather
     * than to play.
     */
    private fun mediaItemFor(row: BrowseRow): MediaItem? {
        val builder = MediaItem.Builder()
            .setMediaId(row.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(row.title)
                    .setSubtitle(row.subtitle)
                    .setArtworkUri(row.imageUrl?.let { Uri.parse(it) })
                    .setIsBrowsable(row.browsable)
                    .setIsPlayable(row.playable)
                    .setMediaType(row.kind.mediaType())
                    .build(),
            )
        if (row.playable) {
            val source = row.source ?: return null
            if (!source.isComplete) return null
            val trackId = (AutoLibrary.parse(row.id) as? AutoTarget.Track)?.id ?: return null
            builder.setUri(
                DeezerStreamUri(
                    quality = AutoLibrary.DEFAULT_QUALITY,
                    trackId = trackId,
                    streamTrackId = trackId,
                    trackToken = source.trackToken ?: "",
                    mediaVersion = source.mediaVersion ?: "",
                    md5Origin = source.md5Origin ?: "",
                ).toUriString(),
            )
        }
        return builder.build()
    }

    private fun BrowseRowKind.mediaType(): Int = when (this) {
        BrowseRowKind.FOLDER -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        BrowseRowKind.PLAYLIST -> MediaMetadata.MEDIA_TYPE_PLAYLIST
        BrowseRowKind.ALBUM -> MediaMetadata.MEDIA_TYPE_ALBUM
        BrowseRowKind.ARTIST -> MediaMetadata.MEDIA_TYPE_ARTIST
        BrowseRowKind.TRACK -> MediaMetadata.MEDIA_TYPE_MUSIC
    }

    companion object {
        const val ACTION_AUDIO_SESSION_ID = "app.trosic.audioSessionId"
        const val KEY_AUDIO_SESSION_ID = "audioSessionId"
        const val SESSION_ID = "app.trosic.playback"
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the user swipes the app away only if something is actually
        // playing; otherwise drop the service so it does not linger in the notification shade.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        // Written here rather than left to the debounce: this is the last moment the queue
        // exists, and the file is the only copy of it that outlives the process.
        saveJob?.cancel()
        runCatching {
            session?.player?.let { player ->
                QueueStore.snapshotOf(
                    items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) },
                    index = player.currentMediaItemIndex,
                    positionMs = player.currentPosition,
                    repeatMode = player.repeatMode,
                )?.let { queueStore.write(it) }
            }
        }
        libraryScope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
