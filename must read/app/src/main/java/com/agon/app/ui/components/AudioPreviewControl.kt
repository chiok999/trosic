package com.agon.app.ui.components

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.agon.app.data.AudioPreview
import com.agon.app.data.Track
import com.agon.app.data.loadAudioPreview
import kotlinx.coroutines.*

/** A separately labelled audio excerpt, not an alternative full-track resolver. */
@Suppress("DEPRECATION")
@Composable
fun AudioPreviewControl(track: Track, pauseSignal: Int, beforePlay: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val manager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var media by remember { mutableStateOf<MediaPlayer?>(null) }
    var clip by remember { mutableStateOf<AudioPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    val pause: () -> Unit = {
        runCatching { if (media?.isPlaying == true) media?.pause() }
        playing = false
    }
    val focus = remember { AudioManager.OnAudioFocusChangeListener { change -> if (change < 0) { runCatching { media?.pause() }; playing = false } } }
    fun release() {
        val old = media
        media = null
        old?.setOnPreparedListener(null)
        old?.setOnCompletionListener(null)
        old?.setOnErrorListener(null)
        runCatching { old?.release() }
        playing = false
        manager.abandonAudioFocus(focus)
    }
    fun start(player: MediaPlayer) {
        if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) { busy = false; return }
        if (manager.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            busy = false; error = "Audio is in use by another app. Please try again."; return
        }
        beforePlay()
        runCatching {
            if (player.currentPosition >= player.duration - 200) player.seekTo(0)
            player.start()
            duration = player.duration
            playing = true
            busy = false
            error = null
        }.onFailure { release(); busy = false; error = "The audio preview couldn't start. Please try again." }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                job?.cancel(); busy = false
                pause()
                release()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); job?.cancel(); release() }
    }
    LaunchedEffect(pauseSignal) {
        if (pauseSignal > 0) {
            job?.cancel(); busy = false; pause(); release()
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            position = runCatching { media?.currentPosition ?: 0 }.getOrDefault(0)
            delay(200)
        }
    }
    fun toggle() {
        if (playing) { pause(); manager.abandonAudioFocus(focus); return }
        media?.let { start(it); return }
        job?.cancel()
        job = scope.launch {
            busy = true; error = null
            try {
                val preview = clip ?: loadAudioPreview(track).also { clip = it }
                ensureActive()
                val player = MediaPlayer()
                media = player
                player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                player.setOnPreparedListener { prepared -> if (media === prepared) start(prepared) }
                player.setOnCompletionListener { completed ->
                    if (media === completed) { playing = false; position = duration; manager.abandonAudioFocus(focus) }
                }
                player.setOnErrorListener { failed, _, _ ->
                    if (media === failed) { release(); busy = false; error = "The preview couldn't be played. Check your connection and retry." }
                    true
                }
                player.setDataSource(preview.url)
                player.prepareAsync()
                // Prepared is not the same as playing; stop an indefinitely stalled connection.
                delay(20_000)
                if (busy && media === player) { release(); busy = false; error = "The preview timed out. Check your connection and retry." }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { release(); busy = false; error = failure.message ?: "Couldn't load an audio preview." }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Audio preview · not the full track", fontSize = 13.sp)
            Text("A short iTunes Store excerpt, independent of the YouTube player. Availability varies by recording.", fontSize = 10.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = ::toggle, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(9.dp)) }
                else { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(19.dp)); Spacer(Modifier.width(7.dp)) }
                Text(if (busy) "Loading audio preview…" else if (playing) "Pause audio preview" else "Play audio preview", fontSize = 12.sp)
            }
            if (duration > 0) {
                LinearProgressIndicator(progress = { (position.toFloat() / duration).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("${position / 1000}s / ${duration / 1000}s preview", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp, lineHeight = 17.sp) }
            clip?.takeIf { it.storeUrl.isNotBlank() }?.let { preview ->
                TextButton(onClick = {
                    pause()
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preview.storeUrl))) }
                        .onFailure { error = "No app is available to open the store." }
                }, contentPadding = PaddingValues(0.dp)) { Text("${preview.artist} · View in iTunes", fontSize = 10.sp) }
            }
        }
    }
}
