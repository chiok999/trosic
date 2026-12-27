package app.trosic.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import app.trosic.ui.ReplayListen
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackServiceReplayTest {
    private class PlayerHarness {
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
        var playingState = false
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args!![0] as Player.Listener; null }
                "removeListener" -> { listeners -= args!![0] as Player.Listener; null }
                "getCurrentMediaItem" -> mediaItem
                "getDuration" -> 2_000L
                "isPlaying" -> playingState
                "toString" -> "Replay instrumentation player"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> error("Unexpected Player method: ${method.name}")
            }
        } as Player

        fun setPlaying(value: Boolean) {
            playingState = value
            listeners.forEach { it.onIsPlayingChanged(value) }
        }

        fun repeatCurrentItem() {
            listeners.forEach { it.onMediaItemTransition(mediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) }
        }

        fun idle() {
            listeners.forEach { it.onPlaybackStateChanged(Player.STATE_IDLE) }
        }
    }

    private fun tracking(
        scope: CoroutineScope,
        records: CopyOnWriteArrayList<ReplayListen>,
    ) = PlaybackServiceReplay(
        scope = scope,
        recorder = ReplayRecorder(),
        enabled = { true },
        resolveTrack = { null },
        onRecord = { records.add(it) },
        accountScope = { "deezer:test:owner" },
    )

    @Test
    fun recordsPlaybackFromTheServicePlayerWithoutAComposeScreen() = runBlocking {
        val harness = PlayerHarness()
        val records = CopyOnWriteArrayList<ReplayListen>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val tracking = tracking(scope, records)

        try {
            tracking.attach(harness.player)
            harness.setPlaying(true)
            delay(1_200L)
            harness.setPlaying(false)
            harness.idle()

            assertEquals(1, records.size)
            assertEquals("42", records.single().trackId)
            assertTrue("at least one second of active playback should be recorded", records.single().durationSeconds >= 1)
            assertEquals(2, records.single().schemaVersion)
        } finally {
            tracking.destroy(harness.player)
            scope.cancel()
        }
    }

    @Test
    fun pauseAndResumeStayOneSessionAndWriteOneRecord() = runBlocking {
        val harness = PlayerHarness()
        val records = CopyOnWriteArrayList<ReplayListen>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val tracking = tracking(scope, records)

        try {
            tracking.attach(harness.player)
            harness.setPlaying(true)
            delay(650L)
            harness.setPlaying(false)
            delay(250L)
            harness.setPlaying(true)
            delay(650L)
            harness.setPlaying(false)
            harness.idle()

            assertEquals("pause/resume must not create duplicate play records", 1, records.size)
            assertTrue(records.single().durationSeconds >= 1)
            assertTrue(records.single().sessionId.orEmpty().isNotBlank())
        } finally {
            tracking.destroy(harness.player)
            scope.cancel()
        }
    }

    @Test
    fun repeatOneOfTheSameItemCreatesANewSessionRecord() = runBlocking {
        val harness = PlayerHarness()
        val records = CopyOnWriteArrayList<ReplayListen>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val tracking = tracking(scope, records)

        try {
            tracking.attach(harness.player)
            harness.setPlaying(true)
            delay(1_100L)
            harness.repeatCurrentItem()
            delay(1_100L)
            harness.setPlaying(false)
            harness.idle()

            assertEquals("repeat-one must preserve both listens", 2, records.size)
            assertEquals("42", records[0].trackId)
            assertEquals("42", records[1].trackId)
            assertNotEquals(records[0].sessionId, records[1].sessionId)
            assertTrue(records.all { it.durationSeconds >= 1 })
        } finally {
            tracking.destroy(harness.player)
            scope.cancel()
        }
    }
}
