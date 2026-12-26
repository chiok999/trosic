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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
            .setOnAudioFocusChangeListener { if (it < 0) clock.interrupted = true }.build()
    }

    LaunchedEffect(Unit) {
        try {
            val file = withContext(Dispatchers.Default) { Soundtrack.file(context.cacheDir) }
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(file.path)
                prepare()
            }
        } catch (e: Exception) {
            Log.w("Replay26", "Playing without sound", e)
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
            audio.requestAudioFocus(focus)
            media.seekTo((clock.position * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
            media.start()
        } else if (media.isPlaying) {
            media.pause()
        }
    }
}
