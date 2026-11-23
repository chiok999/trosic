package app.trosic.ui

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.trosic.playback.PlaybackService

/**
 * The first native screen: now playing, with transport.
 *
 * It deliberately talks to the media3 session directly instead of going through Flutter - a
 * Compose screen that only worked while Flutter was alive would not be a migration, it would be
 * a second UI on the same crutch. This is what the rest of the screens will be built on.
 *
 * Reachable from Settings in debug builds only, so the Flutter app remains the entry point
 * until a screen group has parity.
 */
class NativeUiActivity : ComponentActivity() {

    private var controller: MediaController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.getOrNull()?.let { player ->
                controller = player
                setContent { MaterialTheme { NowPlayingScreen(player) } }
            } ?: run {
                setContent { MaterialTheme { Text("Could not reach the playback session.") } }
            }
        }, ContextCompat.getMainExecutor(this))

        setContent { MaterialTheme { Text("Connecting to the playback session…") } }
    }

    override fun onDestroy() {
        controller?.release()
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun NowPlayingScreen(player: Player) {
    var item by remember { mutableStateOf(player.currentMediaItem) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }

    androidx.compose.runtime.DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                item = mediaItem
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        position = player.currentPosition
        duration = player.duration.coerceAtLeast(0)
        onDispose { player.removeListener(listener) }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Native UI — now playing", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.padding(8.dp))
        Text(
            item?.mediaMetadata?.title?.toString() ?: "Nothing playing",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            item?.mediaMetadata?.artist?.toString() ?: "",
            style = MaterialTheme.typography.bodyMedium,
        )

        Slider(
            value = if (duration > 0) (position.toFloat() / duration) else 0f,
            onValueChange = { fraction ->
                position = (fraction * duration).toLong()
            },
            onValueChangeFinished = { player.seekTo(position) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = { player.seekToPreviousMediaItem() }) { Text("Prev") }
            Button(onClick = { if (playing) player.pause() else player.play() }) {
                Text(if (playing) "Pause" else "Play")
            }
            Button(onClick = { player.seekToNextMediaItem() }) { Text("Next") }
        }

        Spacer(Modifier.padding(8.dp))
        Text("queue: ${player.mediaItemCount} item(s)", style = MaterialTheme.typography.bodySmall)
    }
}
