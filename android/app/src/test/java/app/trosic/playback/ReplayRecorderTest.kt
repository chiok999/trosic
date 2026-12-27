package app.trosic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
    fun playTimestampStartsWhenPlaybackActuallyBeginsNotWhenTheItemIsQueued() {
        val recorder = ReplayRecorder(checkpointIntervalMs = 1L)
        recorder.start(metadata(), elapsedMs = 0L, epochMs = 1_000L, isPlaying = false)
        assertNull(recorder.tick(elapsedMs = 30_000L, isPlaying = true, enabled = true, epochMs = 5_000L))

        val completed = recorder.finish(
            elapsedMs = 60_000L,
            isPlaying = false,
            enabled = true,
            epochMs = 35_000L,
        )

        assertEquals(30, completed?.durationSeconds)
        assertEquals(5_000L, completed?.playedAtEpochMs ?: -1L)
    }

    @Test
    fun fullFourMinuteListenIsRecordedWithoutTheOldThirtySecondCap() {
        val recorder = ReplayRecorder()
        recorder.start(metadata(durationMs = 240_000L), elapsedMs = 0L, epochMs = 1L, isPlaying = true)

        val completed = recorder.finish(elapsedMs = 240_000L, isPlaying = false, enabled = true)

        assertEquals(240, completed?.durationSeconds)
        assertEquals(2, completed?.schemaVersion)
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
    fun disabledHistoryDoesNotEmitAnEventOrAccrueDisabledTime() {
        val recorder = ReplayRecorder(checkpointIntervalMs = 1_000L)
        recorder.start(metadata(), elapsedMs = 0L, epochMs = 1L, isPlaying = true, enabled = false)
        assertNull(recorder.tick(elapsedMs = 30_000L, isPlaying = true, enabled = true))
        assertEquals(30, recorder.finish(elapsedMs = 60_000L, isPlaying = false, enabled = true)?.durationSeconds)

        recorder.start(metadata(), elapsedMs = 100_000L, epochMs = 2L, isPlaying = true)
        assertNull(recorder.tick(elapsedMs = 120_000L, isPlaying = true, enabled = true))
        assertNull(recorder.tick(elapsedMs = 145_000L, isPlaying = true, enabled = false))
        assertNull(recorder.tick(elapsedMs = 175_000L, isPlaying = true, enabled = true))
        val resumed = recorder.finish(elapsedMs = 205_000L, isPlaying = false, enabled = true)
        assertEquals(50, resumed?.durationSeconds)

        recorder.start(metadata(), elapsedMs = 300_000L, epochMs = 3L, isPlaying = true)
        assertNull(recorder.finish(elapsedMs = 360_000L, isPlaying = false, enabled = false))
        assertNull(recorder.finish(elapsedMs = 360_000L, isPlaying = false, enabled = true))
    }
}
