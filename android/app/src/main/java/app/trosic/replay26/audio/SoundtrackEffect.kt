package app.trosic.replay26.audio

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.trosic.replay26.player.PlayerClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicBoolean

/** Keeps the backing beat in step with the film. */
@Composable
internal fun SoundtrackEffect(clock: PlayerClock) {
    val context = LocalContext.current.applicationContext
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val attributes = remember {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
    val focus = remember {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(.24f, .24f)
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        player?.setVolume(1f, 1f)
                        clock.interrupted = false
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS -> clock.interrupted = true
                }
            }.build()
    }

    LaunchedEffect(Unit) {
        try {
            val file = withContext(Dispatchers.Default) { Soundtrack.file(context.cacheDir) }
            player = withContext(Dispatchers.IO) { preparedPlayer(file.path, attributes) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("Replay26", "Playing without sound", error)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            player?.release()
            audio.abandonAudioFocusRequest(focus)
        }
    }
    LaunchedEffect(player, clock.running, clock.seeks) {
        val media = player ?: return@LaunchedEffect
        if (clock.running) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                clock.interrupted = true
                return@LaunchedEffect
            }
            media.setVolume(1f, 1f)
            media.seekTo((clock.position * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
            media.start()
        } else {
            if (media.isPlaying) media.pause()
            audio.abandonAudioFocusRequest(focus)
        }
    }
}

private suspend fun preparedPlayer(path: String, attributes: AudioAttributes): MediaPlayer =
    suspendCancellableCoroutine { continuation ->
        val media = MediaPlayer()
        val prepared = AtomicBoolean(false)
        continuation.invokeOnCancellation {
            try {
                media.release()
            } catch (releaseError: Throwable) {
                Log.w("Replay26", "Could not release a cancelled soundtrack", releaseError)
            }
        }
        media.setAudioAttributes(attributes)
        media.setOnPreparedListener { ready ->
            prepared.set(true)
            if (continuation.isActive) continuation.resume(ready) else ready.release()
        }
        media.setOnErrorListener { failed, what, extra ->
            if (prepared.compareAndSet(false, true)) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IllegalStateException("MediaPlayer prepare failed: $what/$extra"))
                }
                failed.release()
            } else {
                Log.w("Replay26", "Soundtrack playback failed: $what/$extra")
            }
            true
        }
        try {
            media.setDataSource(path)
            media.prepareAsync()
        } catch (error: Exception) {
            media.release()
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }
