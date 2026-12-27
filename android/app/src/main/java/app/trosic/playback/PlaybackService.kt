package app.trosic.playback

import androidx.core.net.toUri
import android.app.SearchManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.trosic.ui.ACTION_SAVE_TRACK_OFFLINE
import app.trosic.ui.ReplayListen
import app.trosic.ui.TrosicPreviewStore
import app.trosic.ui.KEY_OFFLINE_ARTIST
import app.trosic.ui.KEY_OFFLINE_MESSAGE
import app.trosic.ui.KEY_OFFLINE_TITLE
import app.trosic.ui.KEY_OFFLINE_TRACK_ID
import app.trosic.ui.KEY_OFFLINE_URI
import app.trosic.ui.mediaItemFor
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.trosic.R
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.SealedStreamCache
import app.trosic.ModeQueueResolver
import app.trosic.TrosicSession
import app.trosic.QueueStore
import app.trosic.core.deezer.AutoLibrary
import app.trosic.core.deezer.AutoTarget
import app.trosic.core.deezer.BrowseRow
import app.trosic.core.deezer.BrowseRowKind
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.stream.DeezerStreamUri
import app.trosic.core.stream.SonoraStream
import app.trosic.core.stream.StreamTrouble
import java.io.File
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

/**
 * The media3 playback service. Since P3.5 it is the only thing in this app that makes sound,
 * and since P4.5 it is also a media *library*: a browser - Android Auto, a Wear watch, another
 * app - can ask it what this account has and play what it finds.
 *
 * It owns an ExoPlayer and a session. There are two ways in and they converge here: the phone
 * UI connects a MediaController, and a media browser - Android Auto, a Wear watch, another app
 * - browses the tree in [AutoLibrary], where every playable row already carries a
 * `trosic-stream://` URI, so tapping one needs no second round trip to resolve anything.
 *
 * It is bound when [app.trosic.MainActivity] connects a MediaController, or when a media browser
 * connects - whichever happens first.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private lateinit var streamDataSourceFactory: DeezerDataSource.Factory

    /**
     * The gateway client the library browses with: the same process-wide session the activity
     * uses. Two handshakes for one account meant the second CSRF token invalidated the first;
     * [DeezerApi.authorize] single-flights the handshake now that both callers share a client.
     */
    private val api: DeezerApi get() = TrosicSession.api

    private val settings get() = TrosicSession.settings

    /**
     * Where the library's network calls run.
     *
     * A browser callback has to return a `ListenableFuture` immediately and cannot suspend, so
     * the work is launched here and the answer is set on the future when it lands. `IO` because
     * these are blocking socket calls, and the main thread is the one the session runs on.
     */
    private val libraryScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            android.util.Log.e("TrosicPlayback", "uncaught in libraryScope", error)
        },
    )

    private val queueStore get() = TrosicSession.queueStore

    /** The write in flight, so ten track skips in a row cost one trip to flash storage. */
    private var saveJob: Job? = null
    private var voiceSearchJob: Job? = null
    private val replayStore by lazy(LazyThreadSafetyMode.NONE) { TrosicPreviewStore(applicationContext) }
    private val replayRecorder = ReplayRecorder()
    private val replayPersistenceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            android.util.Log.e("TrosicPlayback", "Could not persist Replay history", error)
        },
    )
    private val replayWriteQueue = Channel<ReplayListen>(Channel.UNLIMITED)
    private val replayWriter = replayPersistenceScope.launch {
        for (listen in replayWriteQueue) {
            val scope = listen.replayScope ?: continue
            runCatching { replayStore.recordReplayListen(scope, listen) }
                .onFailure { android.util.Log.e("TrosicPlayback", "Could not persist a Replay session", it) }
        }
    }
    private var replayTracking: PlaybackServiceReplay? = null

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
            shuffleModeEnabled = player.shuffleModeEnabled,
        )
        if (snapshot == null) {
            saveJob?.cancel()
            return
        }
        val targetStore = queueStore
        saveJob?.cancel()
        // The owner is recorded on the same snapshot as the queue, never at sign-in. A login says
        // who is signed in; only a write says whose music this is. Recording it here means a
        // stale queue keeps its original account across a sign-in or a failed sign-out, so the
        // restore can still tell that it is not ours.
        val owner = api.userId?.takeIf { it.isNotBlank() && it != "0" } ?: api.userName
        saveJob = libraryScope.launch {
            targetStore.write(snapshot)
            if (!owner.isNullOrBlank()) settings.saveQueueAccount(owner)
        }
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

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) saveQueue()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveQueue()
        }
    }

    private fun recordReplayCheckpoint(listen: ReplayListen) {
        if (listen.replayScope == null) return
        replayWriteQueue.trySend(listen)
    }

    private fun replayHistoryEnabled(): Boolean =
        runCatching { replayStore.readSettings().saveHistory }.getOrDefault(false)

    private fun replayScopeForPlayback(): String? {
        val id = api.userId?.takeIf { it.isNotBlank() && it != "0" } ?: return null
        val profile = api.activeProfileId?.takeIf(String::isNotBlank) ?: "owner"
        return "deezer:$id:$profile"
    }

    private suspend fun resolveReplayTrack(trackId: String): app.trosic.core.deezer.Track? {
        if (!signedIn()) return null
        val track = api.track(trackId)
        val album = track.album ?: return track
        if (album.genreId != null) return track
        val albumId = album.id?.takeIf(String::isNotBlank) ?: return track
        val genre = runCatching { api.album(albumId).genreId }.getOrNull()
        return if (genre != null) track.copy(album = album.copy(genreId = genre)) else track
    }

    /**
     * The playback failure policy (Sonora's, adapted to media3).
     *
     * [FailureArbiter] decides *whose fault* a failure was; this class only carries the verdict
     * out. Three rules matter, and all three were missing before:
     *
     *  * a failure that is the connection - offline, slow, provider busy, network blocked - never
     *    consumes a track's budget and never skips. The same track is re-opened at the same
     *    position on a 2 s -> 30 s throttle ladder and held paused rather than skipped past;
     *  * only a track's own failure, after 45 s or [MAX_PLAYBACK_RETRIES] attempts, earns one
     *    skip with the cause named;
     *  * [QUEUE_FAILURE_LIMIT] different tracks dead in a row stop the queue instead of marching
     *    silently to the end of it.
     */
    private val arbiter = FailureArbiter(clock = { SystemClock.elapsedRealtime() })
    private var retryJob: Job? = null

    /**
     * The re-authorisation attempt in flight.
     *
     * It needs its own field because [retryJob] is the one-failure-at-a-time guard, and a
     * reconnect is not a scheduled retry: sharing the field would make each one cancel the
     * other. It is cancelled wherever [retryJob] is, so a reconnect cannot outlive a track
     * change or a service teardown and restart the track the listener just skipped.
     */
    private var reconnectJob: Job? = null
    private var lastActivityMs = SystemClock.elapsedRealtime()

    /** Set when the queue was held because the connection is the problem. */
    private var held = false

    /** True while [networkWatcher] is registered, so it is registered at most once. */
    private var watchRegistered = false

    /** How many times this hold has resumed itself without a successful play in between. */
    private var resumeAttempts = 0

    /**
     * Watches for the network coming back while a queue is held paused.
     *
     * `held` used to be a dead end: [perform] paused on "No connection" and told the listener
     * "Will resume with the same track when the network is back", and nothing in the process ever
     * came back to check. The music stayed silent until something unrelated re-opened playback.
     * Registered only while a hold is in force - a permanent callback would wake the service for
     * every wifi blip for the whole session - and it never overrules the user: a listener who
     * paused on purpose sets `playWhenReady` false, and [resumeIfHeld] reads exactly that.
     */
    private val networkWatcher = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            libraryScope.launch(Dispatchers.Main) { resumeIfHeld() }
        }
    }

    private fun watchNetwork() {
        if (watchRegistered) return
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        watchRegistered = runCatching {
            manager.registerDefaultNetworkCallback(networkWatcher)
        }.isSuccess
    }

    private fun stopWatchingNetwork() {
        if (!watchRegistered) return
        watchRegistered = false
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try {
            manager.unregisterNetworkCallback(networkWatcher)
        } catch (error: Exception) {
            android.util.Log.d("PlaybackService", "Network callback was already unregistered", error)
        }
    }

    /**
     * The network came back while the queue was held: reopen the track that was held.
     *
     * Deliberately narrow. It only acts when [held] is still set, the same player is still
     * attached, and the user has not left the queue paused - and it goes through
     * [arbiter.retryAfterHold], so the track gets the connection allowance back rather than a
     * free pass into the queue's dead-track budget.
     */
    private fun resumeIfHeld() {
        if (!held) return
        stopWatchingNetwork()
        val player = session?.player ?: return
        // A user pause is not a hold to clear: they asked for silence, the network asking again
        // does not overrule them.
        if (!player.playWhenReady || player.mediaItemCount == 0) return
        // "A network exists" is not "the internet works": a wifi portal or a dead uplink reports
        // available and then fails the stream again. Resuming on that would loop pause -> resume
        // -> fail for ever, which is the same class of bug as the retry loop this work exists to
        // remove. Two automatic tries, then the listener decides - pressing play always works.
        if (resumeAttempts >= RESUME_ATTEMPTS) return
        resumeAttempts++
        held = false
        player.currentMediaItem?.mediaId?.let(arbiter::retryAfterHold)
        val position = player.currentPosition.coerceAtLeast(0)
        try {
            player.seekTo(position)
            player.prepare()
        } catch (error: Exception) {
            android.util.Log.w("PlaybackService", "Could not resume after the network returned", error)
        }
    }

    private fun clearRetries() {
        retryJob?.cancel()
        retryJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        arbiter.reset()
    }

    private val errorListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                lastActivityMs = SystemClock.elapsedRealtime()
                held = false
                // Sound is coming out, so any earlier hold is finished: the next one starts
                // with its full allowance of automatic resumes.
                resumeAttempts = 0
                // Only the *playing* track's budget is spent on success. Clearing everything
                // here would hand a fresh 45 s window to a track that failed, was skipped, and
                // is now queued again behind this one.
                session?.player?.currentMediaItem?.mediaId?.let(arbiter::onPlaying)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            lastActivityMs = SystemClock.elapsedRealtime()
            retryJob?.cancel()
            retryJob = null
            // The listener moved on; a reconnect still in flight would reopen the track
            // they just left.
            reconnectJob?.cancel()
            reconnectJob = null
        }

        override fun onPlayerError(error: PlaybackException) = handlePlayerError(error)

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Pressing play on a held queue is the user saying "try again". It restarts the
            // connection counters but not a dead track's budget.
            if (playWhenReady && held) {
                held = false
                // An explicit press is a fresh instruction and outranks the automatic cap.
                resumeAttempts = 0
                stopWatchingNetwork()
                session?.player?.currentMediaItem?.mediaId?.let(arbiter::retryAfterHold)
            }
        }
    }

    private fun failureText(error: PlaybackException): String =
        generateSequence<Throwable>(error) { it.cause }
            .mapNotNull { it.message?.takeIf(String::isNotBlank) }
            .firstOrNull { it != error.message }
            ?: error.message?.takeIf(String::isNotBlank)
            ?: "code ${error.errorCode}"

    /** The HTTP status underneath a playback error, when there was one. */
    private fun statusOf(error: PlaybackException): Int? =
        generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.responseCode

    /** Every message on the chain, flattened the way Sonora's classifier expects. */
    private fun chainText(error: PlaybackException): String =
        generateSequence<Throwable>(error) { it.cause }
            .joinToString(" ") { it.message.orEmpty() }

    private fun looksStale(error: PlaybackException): Boolean {
        val text = chainText(error).lowercase()
        return error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
            listOf("csrf", "token", "401", "403", "expired", "forbidden", "unauthorized")
                .any { text.contains(it) }
    }

    /** Rewind a track in place after a transient error, if the user has not changed tracks. */
    private fun restartTrack(player: Player, index: Int, position: Long, trackId: String): Boolean {
        if (session?.player !== player) return false
        if (player.currentMediaItemIndex != index || player.currentMediaItem?.mediaId != trackId) return false
        return runCatching {
            player.seekTo(position.coerceAtLeast(0))
            player.prepare()
            player.play()
        }.onFailure { error ->
            android.util.Log.e("TrosicPlayback", "could not retry $trackId", error)
        }.isSuccess
    }

    private fun scheduleRetry(player: Player, index: Int, position: Long, trackId: String, delayMs: Long) {
        retryJob?.cancel()
        retryJob = libraryScope.launch {
            delay(delayMs)
            withContext(Dispatchers.Main) { restartTrack(player, index, position, trackId) }
        }
    }

    private fun handlePlayerError(error: PlaybackException) {
        val player = session?.player ?: return
        // Several listeners can report the same player error. One decision per failure is enough.
        if (retryJob?.isActive == true) return
        // Same guard for the other kind of work in flight: a second error arriving while the
        // re-authorisation is still running is the same failure being reported twice, not a
        // second failure, and it must not spend the track's budget again.
        if (reconnectJob?.isActive == true) return

        val index = player.currentMediaItemIndex
        val position = player.currentPosition.coerceAtLeast(0)
        val trackId = player.currentMediaItem?.mediaId.orEmpty()
        val reason = SonoraStream.withoutUrl(failureText(error))
        val trouble = SonoraStream.trouble(chainText(error), statusOf(error))

        // An idle session (car launch after a long pause) is where the ARL/CSRF pair can have
        // expired. One reconnect is worth trying, but a failure here still follows the verdict
        // rather than stopping playback.
        if (SystemClock.elapsedRealtime() - lastActivityMs > 30_000L && looksStale(error)) {
            reconnectAndRetry(player, index, position, trackId, trouble, reason)
            return
        }

        // The decision is only taken once it is known to be needed. Asking the arbiter above
        // this branch spent the track's budget on failures that a reconnect then fixed, so three
        // recoverable re-authorisations could still push the queue towards StopQueue.
        perform(arbiter.onFailure(trackId, trouble), player, index, position, trackId, trouble, reason)
    }

    /**
     * Re-authorise, then reopen the same track - and if that is not enough, fall back to the
     * verdict this failure would have got anyway.
     *
     * The fallback runs when the authorisation fails, and also when it succeeds but the restart
     * does nothing because the listener has moved to another track. The old code returned
     * silently in that second case: one failure, no retry, no message, no skip, nothing.
     */
    private fun reconnectAndRetry(
        player: Player,
        index: Int,
        position: Long,
        trackId: String,
        trouble: StreamTrouble,
        reason: String,
    ) {
        reconnectJob?.cancel()
        reconnectJob = libraryScope.launch {
            if (!settings.musicMode.allowsDeezerMusicNetwork) return@launch
            val arl = settings.arl
            val reconnected = if (arl.isNullOrBlank()) {
                false
            } else {
                api.arl = arl
                api.locale = settings.locale
                runCatching { api.authorize() }.getOrDefault(false)
            }
            withContext(Dispatchers.Main) {
                val restarted = reconnected && restartTrack(player, index, position, trackId)
                if (!restarted) {
                    val action = arbiter.onFailure(trackId, trouble)
                    perform(action, player, index, position, trackId, trouble, reason)
                }
            }
        }
    }

    /**
     * One line per failure verdict, on disk.
     *
     * This app has never been run on a device from this repository, so a report of "it skips"
     * arrives without a cause. `logcat` needs a cable; this file needs only a file manager.
     * Bounded to [ERROR_LOG_LINES] and rewritten atomically, because it must never be able to
     * grow without limit or to fail a stream.
     */
    private fun recordFailure(trouble: StreamTrouble, action: FailureAction, reason: String) {
        try {
            val file = File(filesDir, ERROR_LOG_FILE)
            val existing = if (file.isFile) file.readLines() else emptyList()
            val line = "${System.currentTimeMillis()} ${trouble.name} $action ${reason.take(200)}"
            val kept = (existing + line).takeLast(ERROR_LOG_LINES)
            val temp = File(filesDir, "$ERROR_LOG_FILE.tmp")
            temp.writeText(kept.joinToString("\n", postfix = "\n"))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (error: Exception) {
            android.util.Log.w("PlaybackService", "Could not persist the stream failure record", error)
        }
    }

    private fun perform(
        action: FailureAction,
        player: Player,
        index: Int,
        position: Long,
        trackId: String,
        trouble: StreamTrouble,
        reason: String,
    ) {
        recordFailure(trouble, action, reason)
        when (action) {
            is FailureAction.RetrySameTrack -> {
                android.util.Log.w("TrosicPlayback", "retry $trackId: $reason")
                scheduleRetry(player, index, position, trackId, action.delayMs)
            }

            is FailureAction.HoldAndRetry -> {
                // A "still busy" message on every retry would be noise; Sonora toasts the first.
                if (action.first) postFailure("Still trying", "$reason - reconnecting to the same track")
                android.util.Log.w(
                    "TrosicPlayback",
                    "hold $trackId for ${action.delayMs} ms ($trouble): $reason",
                )
                scheduleRetry(player, index, position, trackId, action.delayMs)
            }

            FailureAction.HoldPaused -> {
                // Deliberately does *not* reset [resumeAttempts]: a resume that fails comes back
                // here, and starting the count over each time is exactly the endless
                // pause -> resume -> fail loop this cap exists to stop. Only sound coming out,
                // or the listener pressing play, clears it.
                held = true
                player.pause()
                // The promise below is only worth making because the watcher keeps it.
                watchNetwork()
                postFailure(
                    "No connection",
                    "Paused here. Playback resumes on this track when the network returns.",
                )
            }

            FailureAction.SkipTrack -> {
                if (player.mediaItemCount > 1) player.seekToNext() else player.stop()
                postFailure("Track unavailable", "$reason - skipping this one")
            }

            FailureAction.StopQueue -> {
                held = true
                player.pause()
                postFailure(
                    "Playback stopped",
                    "The last $QUEUE_FAILURE_LIMIT tracks could not be played. Press play to try again.",
                )
            }
        }
    }

    private fun postFailure(title: String, text: String) {
        val notifications = NotificationManagerCompat.from(this)
        if (!notifications.areNotificationsEnabled()) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                ERROR_CHANNEL,
                "Playback problems",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Why a track could not play" },
        )
        val notification = NotificationCompat.Builder(this, ERROR_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_playback)
            .setContentTitle(title)
            .setContentText(text.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        try {
            notifications.notify(ERROR_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission can be revoked while playback is running.
        }
    }

    private val authMutex = Mutex()
    private val offlineDownloadMutex = Mutex()

    @Volatile
    private var authorized = false

    override fun onCreate() {
        super.onCreate()
        TrosicSession.primeStreamSecret(libraryScope)

        // Legacy trosic-stream:// items from an old saved queue still need the resolver, though
        // normal playback now goes through the localhost proxy. attach is idempotent and uses the
        // same TrosicSession.api from both entry points.
        DeezerStreaming.attach(api)
        // handleAudioFocus: media3 pauses and ducks for calls and other apps, which is what
        // audio_service was doing for us until now.
        // Sonora's Option A: queue items carry their own trosic-stream:// URI and a scheme
        // dispatcher routes only those into the decrypting source. There is no localhost proxy
        // and no catch-all base factory, so http URLs can never reach the Deezer-only parser.
        streamDataSourceFactory = DeezerDataSource.Factory(
            this,
            resolverProvider = { DeezerStreaming.resolver },
            // The vault's budget comes from the cache size the listener picked, at the moment
            // playback first opens the vault. Read here rather than held, because the
            // setting can change between launches and this factory is built once per service.
            vaultMaxBytes = settings.readPreferences().cacheSizeMb * 1024L * 1024L,
            allowNetwork = { settings.musicMode.allowsDeezerMusicNetwork },
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(streamDataSourceFactory)
            .setLoadErrorHandlingPolicy(SonoraLoadPolicy())

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            // Without a network wake lock the CPU and Wi-Fi can sleep mid-stream in Doze and
            // the music stops. WAKE_LOCK is already declared in the manifest; media3 only takes
            // it when asked. This is the difference between "paused by the system" and "the app
            // closed itself" on battery-managed phones.
            .setWakeMode(C.WAKE_MODE_NETWORK)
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
        player.addListener(errorListener)

        // Guarded: a session that fails to build used to throw out of onCreate, which kills the
        // whole process during startup - and because the UI waits for this session before it
        // draws anything, the visible result is an app that closes instead of opening. Without a
        // session there is no playback, but there is still a screen that can say so.
        session = runCatching {
            MediaLibrarySession.Builder(this, player, LibraryCallback())
                .setId(SESSION_ID)
                .build()
        }.onFailure {
            android.util.Log.e("TrosicPlayback", "media session could not be built", it)
        }.getOrNull()
        session?.player?.let { player ->
            replayTracking = PlaybackServiceReplay(
                scope = libraryScope,
                recorder = replayRecorder,
                enabled = ::replayHistoryEnabled,
                resolveTrack = ::resolveReplayTrack,
                onRecord = ::recordReplayCheckpoint,
                accountScope = ::replayScopeForPlayback,
            ).also { it.attach(player) }
        }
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
        if (!settings.musicMode.allowsDeezerMusicNetwork) return@withLock false
        if (authorized && api.isAuthorized) return@withLock true
        val arl = settings.arl ?: return@withLock false
        api.arl = arl
        api.locale = settings.locale
        authorized = api.authorize()
        authorized
    }

    /** Resolve real playable tracks, not catalogue previews that lack Deezer stream tokens. */
    private suspend fun searchPlayableTracks(query: String): List<MediaItem> {
        val term = query.trim().take(256)
        if (!settings.musicMode.allowsDeezerMusicNetwork || term.isEmpty() || !signedIn()) return emptyList()
        val candidates = api.search(term).tracks.take(10)
        return candidates.mapNotNull { candidate ->
            val id = candidate.id ?: return@mapNotNull null
            val track = try {
                api.track(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                return@mapNotNull null
            }
            AutoLibrary.trackRows(listOf(track)).firstOrNull()?.let(::mediaItemFor)
        }
    }

    /** Fetches a complete track through the same decrypting source as playback, then pins its
     * sealed pre-decryption bytes in the app-private vault. No decrypted/exportable audio is written. */
    private fun saveTrackOffline(args: Bundle): ListenableFuture<SessionResult> {
        val future = SettableFuture.create<SessionResult>()
        val rawUri = args.getString(KEY_OFFLINE_URI)
        val streamUri = rawUri?.let { runCatching { DeezerStreamUri.parse(it) }.getOrNull() }
        if (!settings.musicMode.allowsDeezerMusicNetwork) {
            return Futures.immediateFuture(offlineResult(false, "Deezer downloads are unavailable in Local Music mode"))
        }
        if (rawUri == null || streamUri == null) {
            return Futures.immediateFuture(offlineResult(false, "This track cannot be saved offline"))
        }
        val trackId = streamUri.trackId
        val requestedId = args.getString(KEY_OFFLINE_TRACK_ID)
        if (!requestedId.isNullOrBlank() && requestedId != trackId) {
            return Futures.immediateFuture(offlineResult(false, "This track cannot be saved offline"))
        }
        val title = args.getString(KEY_OFFLINE_TITLE).orEmpty().ifBlank { "Track $trackId" }
        val artist = args.getString(KEY_OFFLINE_ARTIST).orEmpty()
        libraryScope.launch {
            val result = runCatching {
                offlineDownloadMutex.withLock {
                    if (!signedIn()) error("Sign in to save tracks offline")
                    val limit = settings.readPreferences().cacheSizeMb * 1024L * 1024L
                    val vault = SealedStreamCache.get(this@PlaybackService, limit)
                    val existing = vault.lookup(trackId)
                    if (existing?.first?.pinned == true) {
                        "Already saved for offline"
                    } else {
                        val source = streamDataSourceFactory.createDataSource()
                        var delivered = 0L
                        try {
                            source.open(DataSpec.Builder().setUri(rawUri.toUri()).build())
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = source.read(buffer, 0, buffer.size)
                                if (count == C.RESULT_END_OF_INPUT) break
                                if (count > 0) {
                                    delivered += count
                                    if (delivered > vault.limit()) error("Track exceeds the offline cache limit")
                                }
                            }
                        } finally {
                            source.close()
                        }
                        if (!vault.pin(trackId, title, artist)) {
                            vault.evict()
                            error("Track is unavailable for offline saving or exceeds the cache limit")
                        }
                        "Saved for offline playback"
                    }
                }
            }
            val sessionResult = result.fold(
                onSuccess = { offlineResult(true, it) },
                onFailure = { error ->
                    android.util.Log.w("TrosicPlayback", "offline save failed for $trackId", error)
                    val message = error.message?.takeIf {
                        it in setOf("Sign in to save tracks offline", "Track exceeds the offline cache limit")
                    } ?: "Couldn't save this track. Check your connection and try again."
                    offlineResult(false, message)
                },
            )
            future.set(sessionResult)
        }
        return future
    }

    private fun offlineResult(success: Boolean, message: String): SessionResult =
        SessionResult(
            if (success) SessionResult.RESULT_SUCCESS else SessionError.ERROR_UNKNOWN,
            Bundle().apply { putString(KEY_OFFLINE_MESSAGE, message) },
        )

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        // Legacy Auto/Assistant playFromSearch is delivered here by Media3 as requestMetadata.
        // Preserve already-playable items exactly; only resolve search requests and browser ids.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            if (mediaItems.all { it.localConfiguration != null }) {
                return Futures.immediateFuture(mediaItems)
            }
            val result = SettableFuture.create<List<MediaItem>>()
            libraryScope.launch {
                try {
                    val resolved = mediaItems.flatMap { item ->
                        when {
                            item.localConfiguration != null -> listOf(item)
                            item.requestMetadata.searchQuery != null ->
                                searchPlayableTracks(item.requestMetadata.searchQuery.orEmpty())
                            else -> {
                                val id = (AutoLibrary.parse(item.mediaId) as? AutoTarget.Track)?.id
                                if (id == null || !signedIn()) emptyList() else
                                    AutoLibrary.trackRows(listOf(api.track(id))).mapNotNull(::mediaItemFor)
                            }
                        }
                    }
                    if (resolved.isEmpty()) throw IllegalArgumentException("No playable search results")
                    result.set(resolved)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    result.cancel(false)
                    throw e
                } catch (e: Exception) {
                    result.setException(e)
                }
            }
            return result
        }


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
            // The service is exported (a media session has to be, or nothing outside this
            // process can find it), so the controller has to be checked rather than assumed.
            // See MediaControllerPolicy: our own UI, the platform, and media3's trusted system
            // controllers - Auto, Wear, Assistant, the notification, Bluetooth - get in; a
            // third-party app that bound to us does not.
            if (!allowsController(controller)) {
                return MediaSession.ConnectionResult.reject()
            }
            // Advertised, not just handled: a controller asks what is available before it sends
            // anything, so an unadvertised command is one the Dart side cannot call.
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(ACTION_AUDIO_SESSION_ID, Bundle.EMPTY))
                .add(SessionCommand(ACTION_SAVE_TRACK_OFFLINE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .build()
        }

        /**
         * Rebuilds the last queue when Android or a media button restarts the service after the
         * process was killed. Without this, a headset/notification play command arrives in a
         * service with an empty player: media3 never starts playback, never foregrounds the
         * service, and Android kills it on the 5-second FGS deadline. The saved queue is exactly
         * the data this callback was designed for.
         */
        override fun onPlaybackResumption(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            libraryScope.launch {
                val result = runCatching {
                    val mode = settings.musicMode
                    val saved = queueStore.read() ?: error("no saved queue")
                    var authorized = false
                    if (mode.allowsDeezerMusicNetwork) authorized = signedIn()
                    val pinned = if (mode.includesLocalMusic) {
                        runCatching {
                            SealedStreamCache.get(
                                this@PlaybackService,
                                settings.readPreferences().cacheSizeMb * 1024L * 1024L,
                            ).pinnedTracks().associateBy { it.id }
                        }.getOrDefault(emptyMap())
                    } else emptyMap()
                    val restored = ModeQueueResolver.restore(saved, mode, pinned) { id ->
                        if (!authorized) {
                            null
                        } else {
                            runCatching { api.track(id) }.getOrNull()?.let { track -> mediaItemFor(track) }
                        }
                    } ?: error("saved queue has no items available in ${mode.displayName}")
                    session.player.repeatMode = saved.repeatMode
                    session.player.shuffleModeEnabled = saved.shuffleModeEnabled
                    MediaSession.MediaItemsWithStartPosition(
                        restored.items,
                        restored.currentIndex.coerceIn(0, restored.items.size - 1),
                        restored.positionMs,
                    )
                }
                result.fold(
                    onSuccess = { future.set(it) },
                    onFailure = { future.setException(it) },
                )
            }
            return future
        }

        override fun onCustomCommand(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            return when (customCommand.customAction) {
                ACTION_AUDIO_SESSION_ID -> {
                    // 0 is AudioTrack.SESSION_ID_GENERATE: the id is allocated on first output, so a
                    // player that has not played yet legitimately answers 0, and the caller asks again.
                    val id = (session.player as? ExoPlayer)?.audioSessionId ?: 0
                    val extras = Bundle().apply { putInt(KEY_AUDIO_SESSION_ID, id) }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, extras))
                }
                ACTION_SAVE_TRACK_OFFLINE -> {
                    if (controllerInfo.packageName != packageName) {
                        Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                    } else {
                        saveTrackOffline(args)
                    }
                }
                else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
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
            if (!settings.musicMode.allowsDeezerMusicNetwork) {
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
            }
            val target = AutoLibrary.parse(parentId)
                ?: return Futures.immediateFuture(
                    LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
                )
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            libraryScope.launch {
                future.set(
                    try {
                        if (!signedIn()) {
                            LibraryResult.ofError(
                                SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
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
                        LibraryResult.ofError(SessionError.ERROR_IO)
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
            if (!settings.musicMode.allowsDeezerMusicNetwork) {
                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            }
            val trackId = (AutoLibrary.parse(mediaId) as? AutoTarget.Track)?.id
                ?: return Futures.immediateFuture(
                    LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
                )
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            libraryScope.launch {
                future.set(
                    try {
                        when {
                            !signedIn() -> LibraryResult.ofError(
                                SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
                            )

                            else -> {
                                val item = AutoLibrary.trackRows(listOf(api.track(trackId)))
                                    .firstOrNull()
                                    ?.let { row -> mediaItemFor(row) }
                                if (item == null) {
                                    LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                                } else {
                                    LibraryResult.ofItem(item, null)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        LibraryResult.ofError(SessionError.ERROR_IO)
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
                    .setArtworkUri(row.imageUrl?.let { it.toUri() })
                    .setIsBrowsable(row.browsable)
                    .setIsPlayable(row.playable)
                    .setMediaType(row.kind.mediaType())
                    .build(),
            )
        if (row.playable) {
            val source = row.source ?: return null
            if (!source.isComplete) return null
            val trackId = (AutoLibrary.parse(row.id) as? AutoTarget.Track)?.id ?: return null
            // FALLBACK rows carry the effective id beside the tokens. Using the queue id here
            // would derive the key from the wrong recording and play white noise in the car.
            builder.setUri(
                DeezerStreamUri(
                    quality = AutoLibrary.DEFAULT_QUALITY,
                    trackId = trackId,
                    streamTrackId = row.streamTrackId ?: trackId,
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
        private const val ERROR_CHANNEL = "trosic_playback_errors"
        private const val ERROR_NOTIFICATION_ID = 4_307
        private const val ERROR_LOG_FILE = "playback-errors.log"
        private const val ERROR_LOG_LINES = 40
        /** Automatic resumes per hold. Past this the listener has to press play. */
        private const val RESUME_ATTEMPTS = 2
    }

    /**
     * `null` is media3's "reject": the controller is told the session is gone and cannot read
     * metadata or send commands. Checked here as well as in `onConnect`, because this is the
     * call that answers "does this process get the session at all".
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session.takeIf { allowsController(controllerInfo) }

    private fun allowsController(controller: MediaSession.ControllerInfo): Boolean =
        MediaControllerPolicy.allows(
            ownUid = Process.myUid(),
            callerUid = controller.uid,
            trusted = controller.isTrusted,
        )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        if (intent?.action != MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return result
        val query = intent.getStringExtra(SearchManager.QUERY).orEmpty()
        voiceSearchJob?.cancel()
        voiceSearchJob = libraryScope.launch {
            try {
                val tracks = searchPlayableTracks(query)
                if (tracks.isNotEmpty()) withContext(Dispatchers.Main) {
                    session?.player?.apply {
                        setMediaItems(tracks)
                        prepare()
                        play()
                    }
                } else {
                    android.util.Log.w("TrosicPlayback", "Voice search returned no playable tracks")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("TrosicPlayback", "Voice search failed", e)
            }
        }
        return result
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the user swipes the app away only if something is actually
        // playing; otherwise drop the service so it does not linger in the notification shade.
        val player = session?.player
        // "Actually playing" includes a queue that is recovering rather than sounding: a held
        // queue waiting for the network, a retry counting down, or a re-authorisation in flight.
        // All three are playWhenReady but silent, so the old test killed the service mid-recovery
        // - and with it the retry, the hold and the network watcher that was about to resume.
        // Swiping the app away is not a request to cancel playback that is still being attempted.
        val recovering = held ||
            retryJob?.isActive == true ||
            reconnectJob?.isActive == true
        if (player == null) {
            stopSelf()
            return
        }
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            if (!recovering) stopSelf()
        }
    }

    override fun onDestroy() {
        // A final session checkpoint is durable even if the UI is gone or the service is removed.
        replayTracking?.destroy(session?.player)
        replayTracking = null
        replayWriteQueue.close()
        // Written here rather than left to the debounce: this is the last moment the queue
        // exists, and the file is the only copy of it that outlives the process.
        saveJob?.cancel()
        stopWatchingNetwork()
        clearRetries()
        try {
            session?.player?.let { player ->
                QueueStore.snapshotOf(
                    items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) },
                    index = player.currentMediaItemIndex,
                    positionMs = player.currentPosition,
                    repeatMode = player.repeatMode,
                    shuffleModeEnabled = player.shuffleModeEnabled,
                )?.let { snapshot ->
                    queueStore.write(snapshot)
                    // Same owner-on-write rule as saveQueue: this is the last write this account
                    // gets, so it must claim the file it leaves behind.
                    val owner = api.userId?.takeIf { it.isNotBlank() && it != "0" } ?: api.userName
                    if (!owner.isNullOrBlank()) settings.saveQueueAccount(owner)
                }
            }
        } catch (error: Exception) {
            android.util.Log.w("PlaybackService", "Could not persist the final queue snapshot", error)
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
