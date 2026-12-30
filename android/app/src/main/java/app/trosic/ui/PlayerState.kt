package app.trosic.ui

import android.os.Bundle
import androidx.core.net.toUri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.trosic.core.deezer.AutoLibrary
import app.trosic.core.deezer.MusicMode
import app.trosic.QueueStore
import app.trosic.SealedStreamCache
import app.trosic.core.deezer.Track
import app.trosic.core.deezer.deezerStreamUri
import app.trosic.core.stream.DeezerStreamUri
import app.trosic.downloads.DownloadRegistry
import app.trosic.downloads.DownloadedTrack

/**
 * The seam between the Compose screens and the media3 session.
 *
 * The screens never touch [MediaController] directly: they read a snapshot ([PlayerSnapshot])
 * that is kept current by a single listener, and they ask for actions through the small set of
 * verbs here. Keeping the translation in one place is what makes it possible to render the
 * screens against a fake in tests later, the same way the browse presenter already is.
 */

const val ACTION_SAVE_TRACK_OFFLINE = "app.trosic.saveTrackOffline"

/** Device URIs are playback/cache identities, never catalogue ids for Deezer APIs. */
internal fun isLocalMediaId(id: String): Boolean = id.startsWith("content://") || id.startsWith("file://")
const val KEY_OFFLINE_URI = "offline_uri"
const val KEY_OFFLINE_TRACK_ID = "offline_track_id"
const val KEY_OFFLINE_TITLE = "offline_title"
const val KEY_OFFLINE_ARTIST = "offline_artist"
const val KEY_OFFLINE_MESSAGE = "offline_message"

/**
 * The quality new `trosic-stream://` URIs are built with.
 *
 * Set from `settings.json` when the UI starts, because that is where the user's choice lives.
 * A constant here would stream MP3 320 to someone who asked for FLAC, and 128 kbps to nobody at
 * all.
 *
 * A `var` rather than a parameter threaded through every call site because the value is decided
 * by something a composable has no business knowing about - and because the Dart it replaces is
 * a global too. Read at the moment a URI is built, so a change applies to the next queue rather
 * than to the one already resolved.
 *
 * Refreshed by `MainActivity.onResume`, not written once: it depends on which network the phone
 * is on, and that changes without the app restarting. The default below is only what applies
 * before the first read completes.
 */
object StreamQuality {
    @Volatile
    var value: Int = AutoLibrary.DEFAULT_QUALITY
}

/** A read-only view of the session, rebuilt whenever the player emits an event. */
data class PlayerSnapshot(
    val nowPlaying: NowPlaying = NowPlaying(),
    val playing: Boolean = false,
    /**
     * True while the player is waiting for data (buffering/stalled) - used to show a spinner
     * on the play/pause button instead of a pause icon when offline or on a slow connection.
     */
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val currentIndex: Int = 0,
    /** The observed queue, so a pure reorder/removal recomposes instead of waiting for another event. */
    val queue: List<MediaItem> = emptyList(),
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val hasItem: Boolean = false,
    /**
     * Why playback stopped, when it stopped for a reason.
     *
     * Without this a failed stream and a paused one look identical: the transport sits still and
     * nothing on screen says anything happened. That is how "the resolver was never installed"
     * reached a device as an infinite spinner and cost a round trip to diagnose - the exception
     * was thrown, media3 caught it, and the UI dropped it.
     */
    val error: String? = null,
)

/**
 * One queue entry.
 *
 * The URI is a `trosic-stream://` one, so the bytes are fetched and decrypted inside the app by
 * `DeezerDataSource`. A track with no
 * playback details cannot be resolved into a URI; callers filter those out rather than queueing
 * something that would fail at playback time.
 */
fun mediaItemFor(track: Track, quality: Int = StreamQuality.value): MediaItem? {
    val id = track.id ?: return null
    // A finished plain-file download plays from disk: cheaper than the network, and it is
    // the file the listener chose to keep. The registry stays empty until the app has
    // loaded it, so early calls simply fall through to the stream.
    DownloadRegistry.localUriFor(id)?.let { local ->
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(local)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artistString)
                    .setAlbumTitle(track.album?.title)
                    .setArtworkUri(track.albumArt?.full?.let { it.toUri() })
                    .build(),
            )
            .build()
    }
    // One rule for the whole app: when Deezer serves a FALLBACK record, its id derives the
    // Blowfish key and its tokens resolve the stream. Building the URI inline here used to pair
    // the original id with the fallback's tokens, which decrypted every fallback track into
    // white noise. The helper in :core:deezer is tested - use it instead of a second copy.
    val uri = track.deezerStreamUri(quality) ?: return null
    // Sonora's Option A: the URI keeps the tokens, and the scheme-dispatched DataSource
    // resolves, decrypts and retries the bytes below the player. No localhost socket.
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri.toUriString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artistString)
                .setAlbumTitle(track.album?.title)
                .setArtworkUri(track.albumArt?.full?.let { it.toUri() })
                .build(),
        )
        .build()
}

/** Plain local metadata that can be tested on the JVM without Android framework Uri stubs. */
internal data class LocalMediaItemData(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUri: String,
)

internal fun localMediaItemDataFor(track: LocalTrack) = LocalMediaItemData(
    uri = track.uri,
    title = track.title,
    artist = track.artist,
    album = track.album,
    artworkUri = track.artworkUri,
)

/** A finished plain-file download, played by content URI like any other local file. */
internal fun downloadedMediaItemFor(entry: DownloadedTrack): MediaItem? {
    val uriString = entry.uriString.takeIf { it.isNotBlank() } ?: return null
    return MediaItem.Builder()
        .setMediaId(entry.trackId)
        .setUri(uriString.toUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(entry.title)
                .setArtist(entry.artist)
                .setAlbumTitle(entry.album)
                .setArtworkUri(entry.artworkUrl?.let { it.toUri() })
                .build(),
        )
        .build()
}

/** A local file stays a content:// item; it never passes through Deezer's stream resolver. */
internal fun localMediaItemFor(track: LocalTrack): MediaItem {
    val data = localMediaItemDataFor(track)
    return MediaItem.Builder()
        .setMediaId(data.uri)
        .setUri(data.uri.toUri())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(data.title)
                .setArtist(data.artist)
                .setAlbumTitle(data.album)
                .setArtworkUri(data.artworkUri.toUri())
                .build(),
        )
        .build()
}

/** A sealed pinned Deezer item; its marker lets each mode's queue restore it without a catalog call. */
fun offlineMediaItemFor(track: SealedStreamCache.PinnedTrack): MediaItem {
    val uri = DeezerStreamUri(
        quality = track.quality.takeIf { it in 1..9 } ?: 8,
        trackId = track.id,
        streamTrackId = track.id,
        trackToken = "offline",
        mediaVersion = "offline",
        md5Origin = "offline",
    )
    return MediaItem.Builder()
        .setMediaId(track.id)
        .setUri(uri.toUriString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setExtras(Bundle().apply { putString(QueueStore.EXTRA_OFFLINE_PIN, "true") })
                .build(),
        )
        .build()
}

/** Everything a screen can ask of the session. */
class PlayerActions(
    val controller: MediaController,
    private val musicMode: () -> MusicMode = { MusicMode.HYBRID },
) {

    /** Play a vault entry without needing catalogue metadata or a network-backed lookup. */
    fun playOffline(track: SealedStreamCache.PinnedTrack) {
        if (musicMode().includesLocalMusic) playQueue(listOf(offlineMediaItemFor(track)), 0)
    }

    fun saveForOffline(track: Track): com.google.common.util.concurrent.ListenableFuture<SessionResult>? {
        val item = mediaItemFor(track) ?: return null
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        // A content:// here means the track already lives in Music/Trosic as a plain file;
        // pinning it would re-encrypt the local file into the vault for no benefit.
        if (uri.startsWith("content://") || uri.startsWith("file://")) return null
        val args = Bundle().apply {
            putString(KEY_OFFLINE_URI, uri)
            putString(KEY_OFFLINE_TRACK_ID, track.id)
            putString(KEY_OFFLINE_TITLE, track.title.orEmpty())
            putString(KEY_OFFLINE_ARTIST, track.artistString.orEmpty())
        }
        return controller.sendCustomCommand(
            SessionCommand(ACTION_SAVE_TRACK_OFFLINE, Bundle.EMPTY),
            args,
        )
    }

    /** Play device files through Media3's ordinary content:// data source, never Deezer's resolver. */
    fun playLocalQueue(tracks: List<LocalTrack>, startIndex: Int) {
        val items = tracks.map(::localMediaItemFor)
        playQueue(items, startIndex)
    }
    private fun allowedByMode(item: MediaItem): Boolean {
        val mode = musicMode()
        val uri = item.localConfiguration?.uri
        val pinned = item.mediaMetadata.extras?.getString(QueueStore.EXTRA_OFFLINE_PIN) == "true"
        return when {
            uri?.scheme == DeezerStreamUri.SCHEME ->
                if (pinned) mode.includesLocalMusic else mode.allowsDeezerMusicNetwork
            uri?.scheme == "content" || uri?.scheme == "file" -> mode.includesLocalMusic
            else -> mode.allowsDeezerMusicNetwork
        }
    }

    fun playQueue(items: List<MediaItem>, startIndex: Int) {
        if (items.isEmpty() || items.any { !allowedByMode(it) }) return
        val index = startIndex.coerceIn(0, items.size - 1)
        controller.setMediaItems(items, index, 0)
        controller.prepare()
        controller.play()
    }

    fun togglePlay() {
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun next() = controller.seekToNext()

    /** Jump to a queue entry. `play` because tapping something in "up next" means hear it. */
    fun jumpTo(index: Int) {
        if (index < 0 || index >= controller.mediaItemCount) return
        controller.seekToDefaultPosition(index)
        controller.play()
    }

    /**
     * Screens hold a queue *item*, never a positional index: between the draw and the tap a
     * different event can reorder or remove entries, and the old index then acts on a different
     * track. Resolve it against the controller at the moment of the click instead.
     */
    private fun indexOf(item: MediaItem): Int {
        val uri = item.requestMetadata.mediaUri?.toString()
        return (0 until controller.mediaItemCount).firstOrNull { index ->
            val candidate = controller.getMediaItemAt(index)
            candidate.mediaId == item.mediaId && candidate.requestMetadata.mediaUri?.toString() == uri
        } ?: -1
    }

    fun jumpTo(item: MediaItem) {
        val index = indexOf(item)
        if (index >= 0) jumpTo(index)
    }

    /** Take an entry out of the queue by identity, not by a captured index. */
    fun remove(item: MediaItem) {
        val index = indexOf(item)
        if (index >= 0) removeAt(index)
    }

    /** Move an entry one place earlier or later in the queue. */
    fun move(item: MediaItem, offset: Int) = moveAt(indexOf(item), offset)

    /** Move the queue entry represented by its current visible position. */
    fun moveAt(from: Int, offset: Int) {
        val to = from + offset
        if (from < 0 || from >= controller.mediaItemCount || to < 0 || to >= controller.mediaItemCount) return
        controller.moveMediaItem(from, to)
    }

    /** Add a real media item to the current queue, either immediately after the current item or last. */
    fun enqueue(item: MediaItem, playNext: Boolean = false) {
        if (!allowedByMode(item)) return
        val count = controller.mediaItemCount
        if (count == 0) {
            // Queue is empty: add the item without starting playback. The user asked to add to
            // queue, not to play immediately. Starting playback here would surprise them.
            controller.addMediaItem(0, item)
            return
        }
        val insertAt = if (playNext) (controller.currentMediaItemIndex + 1).coerceIn(0, count) else count
        controller.addMediaItem(insertAt, item)
    }

    /** Take an entry out of the queue. Removing the playing one moves on to the next. */
    fun removeAt(index: Int) {
        if (index < 0 || index >= controller.mediaItemCount) return
        controller.removeMediaItem(index)
    }

    /** Clear queued entries while retaining the current item and its real playback position. */
    fun clearQueueKeepCurrent() {
        val count = controller.mediaItemCount
        val current = controller.currentMediaItemIndex
        if (count == 0) return
        if (current !in 0 until count) {
            controller.clearMediaItems()
            return
        }
        for (index in count - 1 downTo current + 1) controller.removeMediaItem(index)
        for (index in current - 1 downTo 0) controller.removeMediaItem(index)
    }

    /**
     * Stop the sound and empty the queue, because it was somebody else's.
     *
     * Signing out left the player untouched: the previous account's track stayed selected,
     * audible and resumable, and the service then resolved it against the new account's
     * credential. There is no partial version of this - a queue belongs to the account that
     * built it, so it goes when that account does.
     *
     * Paused first, then cleared: clearing a playing queue lets media3 prepare the *next* item
     * for a moment, which is the one way a stream survives this.
     */
    fun clearQueue() {
        controller.pause()
        controller.clearMediaItems()
        controller.stop()
    }

    fun previous() = controller.seekToPrevious()

    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)

    fun cycleRepeat() {
        controller.repeatMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ONE
        }
    }

    fun toggleShuffle() {
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    /**
     * Keeps the current queue playing past its last item, or stops it there.
     *
     * Backs the Settings "Autoplay" switch, which used to write a preference nothing read. It is
     * `setRepeatMode(ALL)` rather than an endless feed: the queue repeats, and the next Flow fetch
     * is a separate feature. Honest in the subtitle ("after the queue ends"), and reversible.
     */
    fun setAutoplay(enabled: Boolean) {
        controller.repeatMode = if (enabled) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
    }
}

/**
 * Keeps a snapshot of the session in composition.
 *
 * `onEvents` rather than the dozen individual callbacks: media3 batches related changes into one
 * call, so a single `setMediaItems` + `prepare` produces one recomposition instead of several,
 * and no callback can be forgotten when the screens grow.
 */
@Composable
fun rememberPlayerSnapshot(controller: MediaController?): PlayerSnapshot {
    var snapshot by remember { mutableStateOf(PlayerSnapshot()) }

    DisposableEffect(controller) {
        val target = controller ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                snapshot = snapshotOf(player)
            }
        }
        // Read once on attach: an already-playing session (opened from the notification, say)
        // must not render as empty until the next event arrives.
        snapshot = snapshotOf(target)
        target.addListener(listener)
        onDispose { target.removeListener(listener) }
    }

    return snapshot
}

/**
 * The media id the last reported playback error belongs to, or null.
 *
 * `Player.playerError` is not cleared when a different item plays successfully - it describes the
 * most recent failure, not the current item. Reading it straight into the snapshot meant a track
 * that failed to resolve left its error text on screen for every track played afterwards, which
 * turns "this one stream is broken" into "playback is broken". Recorded here, at the moment the
 * error is observed, and cleared only when a *different* item starts playing cleanly.
 */
private var errorItemId: String? = null

/** The text that belongs to [errorItemId], kept so it survives the error being cleared. */
private var errorText: String? = null

private fun snapshotOf(player: Player): PlayerSnapshot {
    val item = player.currentMediaItem
    val metadata = item?.mediaMetadata
    return PlayerSnapshot(
        nowPlaying = NowPlaying(
            trackId = item?.mediaId ?: "",
            title = metadata?.title?.toString() ?: "",
            subtitle = metadata?.artist?.toString(),
            coverUrl = metadata?.artworkUri?.toString(),
        ),
        playing = player.isPlaying,
        buffering = player.playbackState == Player.STATE_BUFFERING,
        // `duration` is TIME_UNSET while the item is still being resolved; clamping it to 0
        // keeps the slider and the label from rendering nonsense in that window.
        positionMs = player.currentPosition.coerceAtLeast(0),
        durationMs = if (player.duration == C.TIME_UNSET) 0 else player.duration.coerceAtLeast(0),
        currentIndex = player.currentMediaItemIndex,
        queue = (0 until player.mediaItemCount).map(player::getMediaItemAt),
        repeatMode = player.repeatMode,
        shuffle = player.shuffleModeEnabled,
        hasItem = item != null,
        error = currentError(player),
    )
}

private fun currentError(player: Player): String? {
    val playing = player.currentMediaItem?.mediaId
    player.playerError?.let { failure ->
        errorItemId = playing
        errorText = describePlaybackError(failure)
        return errorText
    }
    // `playerError` is null again, but the failure is still the explanation for why *this* item is
    // not playing. It stops being the explanation the moment a different item is loaded.
    return errorText?.takeIf { errorItemId != null && errorItemId == playing }
}

/**
 * Turns a media3 failure into something worth reading.
 *
 * The interesting text is usually on the cause, not the wrapper: `DeezerDataSource` throws a
 * `DataSourceException` around the real reason, and `PlaybackException.message` on its own tends
 * to be a generic "Playback error" plus a code. Both are shown when they differ, because
 * "SOURCE: CODE 2000" and "Trosic could not resolve this stream" answer different questions.
 */
internal fun describePlaybackError(error: PlaybackException?): String? =
    error?.let { describeFailure(it.message, it.errorCode, it.cause) }

/**
 * The wording, kept apart from the media3 type on purpose.
 *
 * [PlaybackException] lives in an Android library, so a test that touched it would need the
 * framework on the classpath and would not run as a plain JVM test. This takes only a string, an
 * int and a [Throwable], which means the branching below is actually covered in CI instead of
 * being checked by installing an APK and breaking something on purpose.
 */
internal fun describeFailure(summary: String?, code: Int, cause: Throwable?): String {
    val headline = summary?.takeIf { it.isNotBlank() } ?: "Playback failed"
    // Skip anything that only repeats the headline. media3's ExoPlaybackException routinely
    // carries the same text as its own cause, so taking the first non-blank message reports the
    // generic one and throws away the specific text underneath it - which is the only part worth
    // reading. Walking past duplicates is what surfaces the actual stream resolver failure.
    val causes = generateSequence(cause) { it.cause }.toList()
    val messages = causes.mapNotNull { it.message?.takeIf(String::isNotBlank) }
    val reason = messages.firstOrNull { message -> message != headline }
    val diagnosticText = (messages + headline).joinToString(" ").lowercase()
    val networkFailure = causes.any { it.javaClass.simpleName == "UnknownHostException" } ||
        listOf("unable to resolve host", "no address associated", "dns", "network is unreachable", "connection timed out")
            .any(diagnosticText::contains)
    val sessionFailure = listOf("no session", "session expired", "csrf", "unauthorized", "not authorized", "invalid arl")
        .any(diagnosticText::contains)
    return when {
        networkFailure -> "You're offline or the connection failed. Check your internet and try again."
        sessionFailure -> "Your Deezer session needs attention. Sign in to Deezer again."
        reason == null -> "$headline (code $code)"
        else -> "$reason - $headline (code $code)"
    }
}

/**
 * A ticking position, so the progress bar moves without an event per frame.
 *
 * media3 only emits on state changes, and a playing track emits nothing for as long as it plays.
 * Polling at 500 ms is what the notification itself does and costs one recomposition a second.
 */
@Composable
fun rememberTickingPosition(
    controller: MediaController?,
    active: Boolean,
    /**
     * The item the position belongs to.
     *
     * Without this the remembered position survives a track change: `DisposableEffect` restarts on
     * `controller` and `active`, both of which stay the same when the queue auto-advances, so the
     * new track displayed the previous one's position until the next 500 ms tick. Keying the state
     * on the id drops it to zero the moment the track changes, which is the truth - nothing of the
     * new track has played yet.
     */
    trackId: String? = null,
): Long {
    var position by remember(trackId) { mutableLongStateOf(0L) }

    DisposableEffect(controller, active, trackId) {
        val target = controller
        if (target == null || !active) {
            position = target?.currentPosition?.coerceAtLeast(0) ?: 0L
            return@DisposableEffect onDispose { }
        }
        position = target.currentPosition.coerceAtLeast(0)
        val ticker = android.os.Handler(android.os.Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                position = target.currentPosition.coerceAtLeast(0)
                ticker.postDelayed(this, 500)
            }
        }
        ticker.postDelayed(tick, 500)
        onDispose { ticker.removeCallbacks(tick) }
    }

    return position
}
