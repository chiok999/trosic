package app.trosic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayRecorderTest {
    private fun metadata(durationMs: Long = 180_000L) = ReplayTrackMetadata(
        scope = "deezer:account:owner", trackId = "42", title = "Song", artists = listOf("A", "B"),
        durationMs = durationMs,
    )

    @Test
    fun accumulatesOnlyPlayingIntervalsAcrossPauseAndResume() {
        val recorder = ReplayRecorder(checkpointIntervalMs = 1_000L)
        recorder.start(metadata(), elapsedMs = 0L, epochMs = 1_000L, isPlaying = true)
        assertNull(recorder.tick(elapsedMs = 20_000L, isPlaying = true, enabled = true))
        assertNull(recorder.tick(elapsedMs = 25_000L, isPlaying = false, enabled = true))
        assertNull(recorder.tick(elapsedMs = 50_000L, isPlaying = true, enabled = true))

        val checkpoint = recorder.tick(elapsedMs = 55_000L, isPlaying = true, enabled = true)
        assertEquals(30, checkpoint?.durationSeconds)
        val final = recorder.finish(elapsedMs = 60_000L, isPlaying = false, enabled = true)
        assertEquals(35, final?.durationSeconds)
        assertEquals(checkpoint?.sessionId, final?.sessionId)
        assertEquals(2, final?.schemaVersion)
    }

    @Test
    fun repeatedTrackTransitionsStartIndependentSessionsAndShortTracksQualifyAtHalfLength() {
        val recorder = ReplayRecorder(checkpointIntervalMs = 1L)
        recorder.start(metadata(durationMs = 10_000L), elapsedMs = 0L, epochMs = 1L, isPlaying = true)
        val first = recorder.finish(elapsedMs = 5_000L, isPlaying = false, enabled = true)
        assertEquals(5, first?.durationSeconds)

        recorder.start(metadata(durationMs = 10_000L), elapsedMs = 10_000L, epochMs = 2L, isPlaying = true)
        val second = recorder.finish(elapsedMs = 15_000L, isPlaying = false, enabled = true)
        assertNotEquals(first?.sessionId, second?.sessionId)
    }

    @Test
    fun disabledHistoryDoesNotEmitAnEvent() {
        val recorder = ReplayRecorder(checkpointIntervalMs = 1L)
        recorder.start(metadata(), elapsedMs = 0L, epochMs = 1L, isPlaying = true)
        assertNull(recorder.finish(elapsedMs = 60_000L, isPlaying = false, enabled = false))
        assertTrue(recorder.finish(elapsedMs = 60_000L, isPlaying = false, enabled = true) == null)
    }
}
