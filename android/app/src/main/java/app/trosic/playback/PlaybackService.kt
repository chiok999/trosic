package app.trosic.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.trosic.ui.mediaItemFor
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.trosic.R
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.QueueStore
import app.trosic.SettingsStore
import app.trosic.TrosicSession
import app.trosic.core.deezer.AutoLibrary
import app.trosic.core.deezer.AutoTarget
import app.trosic.core.deezer.BrowseRow
import app.trosic.core.deezer.BrowseRowKind
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.stream.DeezerStreamUri
import app.trosic.core.stream.SonoraStream
import app.trosic.youtube.YtMediaItem
import app.trosic.youtube.YouTubeMusicRoute
import app.trosic.core.stream.StreamTrouble
import java.io.File
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineExceptionHandler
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
@androidx.media3.common.util.UnstableApi
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null

    /**
     * The gateway client the library browses with: the same process-wide session the activity
     * uses. Two handshakes for one account meant the second CSRF token invalidated the first;
     * [DeezerApi.authorize] single-flights the handshake now that both callers share a client.
     */
    private val api: DeezerApi get() = TrosicSession.api

    private val settings by lazy { SettingsStore(filesDir, this) }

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
            shuffleModeEnabled = player.shuffleModeEnabled,
        ) ?: return
        saveJob?.cancel()
        // The owner is recorded on the same snapshot as the queue, never at sign-in. A login says
        // who is signed in; only a write says whose music this is. Recording it here means a
        // stale queue keeps its original account across a sign-in or a failed sign-out, so the
        // restore can still tell that it is not ours.
        val owner = api.userId?.takeIf { it.isNotBlank() && it != "0" } ?: api.userName
        saveJob = libraryScope.launch {
            queueStore.write(snapshot)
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
        runCatching { manager.unregisterNetworkCallback(networkWatcher) }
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
        runCatching {
            player.seekTo(position)
            player.prepare()
        }
    }

    private fun clearRetries() {
        retryJob?.cancel()
        retryJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        reResolveJob?.cancel()
        reResolveJob = null
        arbiter.reset()
        // Same lifetime as the arbiter's: both count strikes against a track, and leaving one of
        // them holding counts the other has forgotten is how a queue ends up skipping a song that
        // has never failed.
        ytRecovery.reset()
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
                val playingId = session?.player?.currentMediaItem?.mediaId
                playingId?.let(arbiter::onPlaying)
                // A track that actually played is not on its second strike from this morning.
                playingId?.let(ytRecovery::onPlaying)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            lastActivityMs = SystemClock.elapsedRealtime()
            retryJob?.cancel()
            retryJob = null
            // The listener moved on; a reconnect still in flight would reopen the track
            // they just left, and a re-resolve would fight the new one for the queue slot.
            reconnectJob?.cancel()
            reconnectJob = null
            reResolveJob?.cancel()
            reResolveJob = null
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

        // A re-resolve already in flight will decide what happens to this track; a second one
        // would resolve twice and the loser would replace the item under the winner.
        if (reResolveJob?.isActive == true) return

        // A YouTube track whose URL stopped being accepted gets a new URL before anyone decides
        // this is the track's fault.
        //
        // This has to come before the arbiter for two reasons. Sonora's classifier reads 403 as
        // EXPIRED - correct for Deezer, whose data source renews its own signature, and wrong
        // here, where nothing renews anything. And the arbiter's answer for EXPIRED is "retry the
        // same track", which would retry the same refused URL: a retry that cannot succeed.
        if (youtubeRoute != null && YtMediaItem.claims(player.currentMediaItem ?: return)) {
            when (val verdict = ytRecovery.verdictFor(trackId, statusOf(error))) {
                is YtRecovery.Verdict.ReResolve -> {
                    reResolveYouTube(player, index, position, trackId, verdict.attempt, reason)
                    return
                }
                YtRecovery.Verdict.GiveUp -> Unit
            }
        }

        // The decision is only taken once it is known to be needed. Asking the arbiter above
        // this branch spent the track's budget on failures that a reconnect then fixed, so three
        // recoverable re-authorisations could still push the queue towards StopQueue.
        perform(arbiter.onFailure(trackId, trouble), player, index, position, trackId, trouble, reason)
    }

    /**
     * Drop the stale URL, resolve another, and reopen the same track where it stopped.
     *
     * Runs off the main thread because a resolve can cost a mint. Three things have to happen, and
     * the third is the one that is easy to miss:
     *
     * 1. `forget` evicts the cached URL, so the next resolve cannot hand back the refused one.
     * 2. The item is replaced with one whose URI differs, which is what makes ExoPlayer build a
     *    **new** media source. Without it the retry re-prepares the source it already has and
     *    fails identically - verified against `ProgressiveMediaSource.canUpdateMediaItem`, which
     *    returns true whenever the URI is unchanged.
     * 3. The position is restored explicitly, because a replaced item may report a different
     *    window offset and the user asked to hear the rest of the song, not the start of it.
     *
     * If the resolve itself fails, the track gets the ordinary verdict: this is a recovery
     * attempt, not a route that can report success it did not have.
     */
    private fun reResolveYouTube(
        player: Player,
        index: Int,
        position: Long,
        trackId: String,
        attempt: Int,
        reason: String,
    ) {
        val original = player.currentMediaItem ?: return
        android.util.Log.i(
            "TrosicPlayback",
            "YouTube URL refused for $trackId, re-resolving (attempt $attempt of " +
                "${YtRecovery.DEFAULT_ATTEMPTS}): $reason",
        )
        // Its own job, not `retryJob`. `handlePlayerError` returns early while `retryJob` is
        // active, so reusing it would make the re-resolve block the very error handling it needs
        // to fall back into - the failure that arrives while the resolve is running would be
        // dropped, and the track would stall with no decision made about it.
        reResolveJob?.cancel()
        reResolveJob =
            libraryScope.launch {
                val resolved =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val sources = youTubeSources
                            sources?.forget(trackId)
                            sources?.resolveFor(trackId)
                        }
                    }
                withContext(Dispatchers.Main) {
                    val failure = resolved.exceptionOrNull()
                    if (failure != null || resolved.getOrNull() == null) {
                        // The new resolve failed too, so this is no longer a stale-URL problem.
                        // Hand the original failure to the arbiter rather than looping.
                        android.util.Log.w(
                            "TrosicPlayback",
                            "re-resolve for $trackId failed; treating as a track failure",
                            failure,
                        )
                        announceResolveFailure(
                            failure?.message ?: "YouTube did not offer a stream for this track.",
                        )
                        // Actually hand it over, rather than only logging that we did. Without
                        // this the track would sit in an error state indefinitely: the recovery
                        // has been used up and no other layer has been told.
                        perform(
                            arbiter.onFailure(trackId, StreamTrouble.TRACK),
                            player,
                            index,
                            position,
                            trackId,
                            StreamTrouble.TRACK,
                            failure?.message ?: reason,
                        )
                        return@withContext
                    }
                    if (session?.player !== player) return@withContext
                    if (player.currentMediaItemIndex != index) return@withContext
                    if (player.currentMediaItem?.mediaId != trackId) return@withContext

                    runCatching {
                        player.replaceMediaItem(index, YtRecovery.retryItem(original, attempt))
                        player.seekTo(index, position.coerceAtLeast(0))
                        player.prepare()
                        player.play()
                    }.onFailure { error ->
                        android.util.Log.e("TrosicPlayback", "re-resolve retry failed for $trackId", error)
                    }
                }
            }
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
        runCatching {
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
        runCatching { notifications.notify(ERROR_NOTIFICATION_ID, notification) }
    }

    private val authMutex = Mutex()

    @Volatile
    private var authorized = false

    /**
     * Re-resolve policy for YouTube tracks.
     *
     * Separate from [arbiter] because it answers a different question. The arbiter asks "whose
     * fault was that, and does the track still have budget"; this asks "is this URL simply no
     * longer accepted, so that a new one would work".
     */
    private val ytRecovery = YtRecovery()

    /**
     * The YouTube source factory, kept so the recovery path can evict a refused URL and resolve
     * another. Null exactly when this build has no YouTube route.
     */
    private var youTubeSources: YtMediaSourceFactory? = null

    /** The re-resolve in flight. Separate from [retryJob] so the two guards cannot fight. */
    private var reResolveJob: kotlinx.coroutines.Job? = null

    /**
     * The anonymous YouTube Music route, when this build could construct one.
     *
     * Null is a legitimate state, not an error: the route owns a bound service and a second
     * process, and a phone that cannot host a WebView keeps playing Deezer. Every use below is
     * nullable for that reason.
     */
    private var youtubeRoute: YouTubeMusicRoute? = null

    /**
     * Records why a YouTube track would not resolve, so it can be shown rather than lost.
     *
     * media3 replaces an exception from `createMediaSource` with an error code, so the message is
     * captured here first. Both channels are used: the app log, which is where a device run
     * looks, and the player error path, which is what a connected UI would already be reading.
     */
    private fun announceResolveFailure(reason: String) {
        android.util.Log.w("TrosicPlayback", "YouTube resolve failed: $reason")
        lastResolveFailure = reason
    }

    /** The most recent reason a YouTube item refused to load, for the UI to read. */
    @Volatile
    var lastResolveFailure: String? = null
        private set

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
        val deezerSources = DefaultMediaSourceFactory(
            DeezerDataSource.Factory(this, resolverProvider = { DeezerStreaming.resolver }),
        )
        // The YouTube route is additive and optional, in exactly that order.
        //
        // Additive: `YtPlaybackSources` hands every item that is not `yt-media://` straight to
        // the factory above, so the Deezer path is byte-for-byte what it was. A new route that
        // can change how the old one plays is not acceptable, and this is how that is enforced
        // rather than promised.
        //
        // Optional: `create()` returns null when the InnerTube client cannot be built, and this
        // build then has one route instead of none. A phone that cannot host a WebView loses
        // YouTube and keeps its music.
        // From the process-wide holder, not constructed here. Building a second one would give
        // the process two minters - two bound services, two WebView renderers - and the first
        // release would unbind the service the other was still using.
        youtubeRoute = TrosicSession.youTubeRoute(this)
        val youtubeSourceFactory =
            youtubeRoute?.let { route ->
                YtMediaSourceFactory(this, route)
            }
        youTubeSources = youtubeSourceFactory
        // One retry policy for every route.
        //
        // Set explicitly rather than forwarded through a callback: the callback would have to
        // capture `youtubeSourceFactory` inside the initialiser of a value derived from it, which
        // is the kind of ordering that compiles by luck. Assigning it here states the intent in
        // the one place that knows both objects.
        val loadPolicy = SonoraLoadPolicy()
        youtubeSourceFactory?.useLoadErrorHandlingPolicy(loadPolicy)
        val mediaSourceFactory =
            YtPlaybackSources(
                delegate = deezerSources,
                youtubeSources = youtubeSourceFactory,
                // The reason a track would not resolve has nowhere else to go: media3 turns an
                // exception from `createMediaSource` into a code, so the message is put on screen
                // here before it is thrown away.
                onResolveFailure = { reason -> announceResolveFailure(reason) },
            ).setLoadErrorHandlingPolicy(loadPolicy)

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
                    if (!signedIn()) error("Deezer sign-in expired")
                    val saved = queueStore.read() ?: error("no saved queue")
                    val items = mutableListOf<MediaItem>()
                    for (entry in saved.queue) {
                        val track = runCatching { api.track(entry.id) }.getOrNull() ?: continue
                        mediaItemFor(track)?.let(items::add)
                    }
                    if (items.isEmpty()) error("saved queue could not be resolved")
                    session.player.repeatMode = saved.repeatMode
                    session.player.shuffleModeEnabled = saved.shuffleModeEnabled
                    MediaSession.MediaItemsWithStartPosition(
                        items,
                        saved.index.coerceIn(0, items.size - 1),
                        saved.positionMs,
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session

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
        // The route owns a WebView renderer in another process, and it kills that process when
        // unbound. Releasing it here is what stops a music player carrying a browser between
        // songs - the reason the minter was put in its own service in the first place.
        // Release through the holder, which also resets its creation state so a restarted
        // service can build a fresh route. Closing the reference this class happens to hold
        // would leave the holder believing a dead route was still live.
        runCatching { TrosicSession.closeYouTube() }
        youtubeRoute = null
        youTubeSources = null
        // Written here rather than left to the debounce: this is the last moment the queue
        // exists, and the file is the only copy of it that outlives the process.
        saveJob?.cancel()
        stopWatchingNetwork()
        clearRetries()
        runCatching {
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
