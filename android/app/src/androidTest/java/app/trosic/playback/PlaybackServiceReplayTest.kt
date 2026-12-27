package app.trosic.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackServiceReplayTest {
    @Test
    fun recordsPlaybackFromTheServicePlayerWithoutAComposeScreen() = runBlocking {
        val mediaItem = MediaItem.Builder()
            .setMediaId("42")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Background song")
                    .setArtist("Test artist")
                    .build(),
            )
            .build()
        val listeners = CopyOnWriteArrayList<Player.Listener>()
        var playing = false
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args!![0] as Player.Listener; null }
                "removeListener" -> { listeners -= args!![0] as Player.Listener; null }
                "getCurrentMediaItem" -> mediaItem
                "getDuration" -> 2_000L
                "isPlaying" -> playing
                "toString" -> "Replay instrumentation player"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> error("Unexpected Player method: ${method.name}")
            }
        } as Player

        val records = CopyOnWriteArrayList<app.trosic.ui.ReplayListen>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val tracking = PlaybackServiceReplay(
            scope = scope,
            recorder = ReplayRecorder(),
            enabled = { true },
            resolveTrack = { null },
            onRecord = { records.add(it) },
            accountScope = { "deezer:test:owner" },
        )

        try {
            tracking.attach(player)
            playing = true
            listeners.forEach { it.onIsPlayingChanged(true) }
            delay(1_200L)
            playing = false
            listeners.forEach { it.onIsPlayingChanged(false) }
            listeners.forEach { it.onPlaybackStateChanged(Player.STATE_IDLE) }

            assertEquals(1, records.size)
            assertEquals("42", records.single().trackId)
            assertTrue("at least one second of active playback should be recorded", records.single().durationSeconds >= 1)
            assertEquals(2, records.single().schemaVersion)
        } finally {
            tracking.destroy(player)
            scope.cancel()
        }
    }
}
