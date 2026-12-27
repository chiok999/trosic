package app.trosic.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.trosic.core.deezer.Track
import app.trosic.ui.ReplayListen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Service-owned bridge from Media3 events to durable Replay session records. */
internal class PlaybackServiceReplay(
    private val scope: CoroutineScope,
    private val recorder: ReplayRecorder,
    private val enabled: () -> Boolean,
    private val resolveTrack: suspend (String) -> Track?,
    private val onRecord: (ReplayListen) -> Unit,
    private val accountScope: () -> String?,
) {
    private var tickJob: Job? = null
    private var currentMetadata: ReplayTrackMetadata? = null
    private var lastRecord: ReplayListen? = null

    fun attach(player: Player) {
        player.addListener(listener)
        onTransition(player, player.currentMediaItem)
        tickJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive) {
                delay(5_000L)
                persistIfAny(recorder.tick(SystemClock.elapsedRealtime(), player.isPlaying, enabled(), System.currentTimeMillis()))
            }
        }
    }

    fun destroy(player: Player?) {
        tickJob?.cancel()
        tickJob = null
        persistIfAny(
            recorder.finish(SystemClock.elapsedRealtime(), player?.isPlaying == true, enabled(), System.currentTimeMillis()),
        )
        player?.removeListener(listener)
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = (this@PlaybackServiceReplay.player) ?: return
            onTransition(player, mediaItem)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            persistIfAny(recorder.tick(SystemClock.elapsedRealtime(), isPlaying, enabled(), System.currentTimeMillis()))
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                val player = this@PlaybackServiceReplay.player
                val metadata = currentMetadata
                val duration = player?.duration?.takeUnless { it == C.TIME_UNSET || it <= 0L }
                if (metadata != null) {
                    val updated = metadata.copy(durationMs = duration ?: metadata.durationMs)
                    currentMetadata = updated
                    if (recorder.hasActiveSession()) recorder.updateMetadata(metadata.trackId, updated)
                    else recorder.start(
                        updated,
                        SystemClock.elapsedRealtime(),
                        System.currentTimeMillis(),
                        player?.isPlaying == true,
                        enabled(),
                    )
                }
            }
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                val player = this@PlaybackServiceReplay.player
                persistIfAny(
                    recorder.finish(SystemClock.elapsedRealtime(), player?.isPlaying == true, enabled(), System.currentTimeMillis()),
                )
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val player = this@PlaybackServiceReplay.player
            persistIfAny(
                recorder.finish(SystemClock.elapsedRealtime(), player?.isPlaying == true, enabled(), System.currentTimeMillis()),
            )
        }
    }

    private var player: Player? = null

    private fun onTransition(player: Player, mediaItem: MediaItem?) {
        this.player = player
        persistIfAny(
            recorder.finish(SystemClock.elapsedRealtime(), player.isPlaying, enabled(), System.currentTimeMillis()),
        )
        currentMetadata = null
        if (mediaItem == null) return
        val metadata = mediaItem.mediaMetadata
        val uri = mediaItem.localConfiguration?.uri
        val trackId = mediaItem.mediaId.ifBlank { uri?.toString().orEmpty() }.takeIf(String::isNotBlank) ?: return
        val isLocal = trackId.startsWith("content://") || trackId.startsWith("file://") ||
            uri?.scheme == "content" || uri?.scheme == "file"
        val scopeKey = if (isLocal) "local-device" else accountScope() ?: return
        val duration = player.duration.takeUnless { it == C.TIME_UNSET || it < 0L } ?: 0L
        val seed = ReplayTrackMetadata(
            scope = scopeKey,
            trackId = trackId,
            title = metadata.title?.toString()?.takeIf(String::isNotBlank) ?: trackId,
            artists = metadata.artist?.toString().orEmpty().split(Regex("\\s*,\\s*")).filter(String::isNotBlank),
            albumTitle = metadata.albumTitle?.toString(),
            artworkUrl = metadata.artworkUri?.toString() ?: uri?.toString(),
            durationMs = duration,
        )
        currentMetadata = seed
        recorder.start(seed, SystemClock.elapsedRealtime(), System.currentTimeMillis(), player.isPlaying, enabled())
        if (!isLocal && trackId.toLongOrNull() != null) {
            scope.launch {
                val track = try { resolveTrack(trackId) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
                if (track != null) withContext(Dispatchers.Main.immediate) {
                    if (currentMetadata?.trackId == trackId) {
                        val enriched = seed.with(track)
                        currentMetadata = enriched
                        recorder.updateMetadata(trackId, enriched)
                        val completed = lastRecord?.takeIf { it.trackId == trackId }
                        if (completed != null) persistIfAny(
                            completed.copy(
                                title = enriched.title,
                                artistNames = enriched.artists,
                                albumId = enriched.albumId,
                                albumTitle = enriched.albumTitle,
                                genreId = enriched.genreId,
                                artworkUrl = enriched.artworkUrl,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun ReplayTrackMetadata.with(track: Track) = copy(
        trackId = track.id ?: trackId,
        title = track.title?.takeIf(String::isNotBlank) ?: title,
        artists = track.artists.mapNotNull { it.name?.trim()?.takeIf(String::isNotBlank) }.ifEmpty { artists },
        albumId = track.album?.id,
        albumTitle = track.album?.title ?: albumTitle,
        genreId = track.album?.genreId,
        artworkUrl = track.albumArt?.full ?: artworkUrl,
        durationMs = (track.durationSeconds?.toLong()?.times(1_000L))?.takeIf { it > 0L } ?: durationMs,
    )

    private fun persistIfAny(event: ReplayListen?) {
        if (event != null) {
            lastRecord = event
            onRecord(event)
        }
    }
}
