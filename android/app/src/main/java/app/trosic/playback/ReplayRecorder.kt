package app.trosic.playback

import app.trosic.ui.ReplayListen
import java.util.UUID

internal data class ReplayTrackMetadata(
    val scope: String,
    val trackId: String,
    val title: String,
    val artists: List<String>,
    val albumId: String? = null,
    val albumTitle: String? = null,
    val genreId: Int? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
)

/**
 * Playback-session recorder. Time accrues only while Media3 reports `isPlaying`; pauses and
 * buffering close the active interval without ending the session. Repeated items get a new UUID.
 */
internal class ReplayRecorder(
    private val checkpointIntervalMs: Long = 15_000L,
) {
    private data class Session(
        var metadata: ReplayTrackMetadata,
        val id: String,
        var startedAtEpochMs: Long?,
        var accumulatedMs: Long = 0L,
        var activeSinceElapsedMs: Long? = null,
        var lastCheckpointAtElapsedMs: Long = 0L,
    )

    private var session: Session? = null

    fun hasActiveSession(): Boolean = session != null

    fun start(
        metadata: ReplayTrackMetadata,
        elapsedMs: Long,
        epochMs: Long,
        isPlaying: Boolean,
        enabled: Boolean = true,
    ) {
        session = Session(
            metadata = metadata,
            id = UUID.randomUUID().toString(),
            startedAtEpochMs = epochMs.takeIf { isPlaying && enabled },
            activeSinceElapsedMs = elapsedMs.takeIf { isPlaying && enabled },
            lastCheckpointAtElapsedMs = elapsedMs,
        )
    }

    fun updateMetadata(trackId: String, metadata: ReplayTrackMetadata) {
        val active = session ?: return
        if (active.metadata.trackId == trackId) active.metadata = metadata
    }

    /** Returns an upsert snapshot at most once per checkpoint interval after qualification. */
    fun tick(
        elapsedMs: Long,
        isPlaying: Boolean,
        enabled: Boolean,
        epochMs: Long = System.currentTimeMillis(),
    ): ReplayListen? {
        val active = session ?: return null
        if (!enabled) {
            // Do not accrue listening while history is disabled. Clear the open interval so
            // re-enabling history cannot count the disabled portion of the same playback session.
            active.activeSinceElapsedMs = null
            return null
        }
        accumulate(active, elapsedMs, epochMs, isPlaying)
        if (active.accumulatedMs < qualificationMs(active.metadata.durationMs)) return null
        if (elapsedMs - active.lastCheckpointAtElapsedMs < checkpointIntervalMs) return null
        active.lastCheckpointAtElapsedMs = elapsedMs
        return snapshot(active)
    }

    /** Finalizes a session on transition, stop, or service destruction. */
    fun finish(
        elapsedMs: Long,
        isPlaying: Boolean,
        enabled: Boolean,
        epochMs: Long = System.currentTimeMillis(),
    ): ReplayListen? {
        val active = session ?: return null
        if (enabled) accumulate(active, elapsedMs, epochMs, isPlaying) else active.activeSinceElapsedMs = null
        session = null
        if (!enabled || active.accumulatedMs < qualificationMs(active.metadata.durationMs)) return null
        return snapshot(active)
    }

    private fun accumulate(active: Session, elapsedMs: Long, epochMs: Long, isPlaying: Boolean) {
        val previous = active.activeSinceElapsedMs
        if (previous != null && elapsedMs > previous) active.accumulatedMs += elapsedMs - previous
        if (isPlaying && previous == null && active.startedAtEpochMs == null) {
            active.startedAtEpochMs = epochMs
        }
        active.activeSinceElapsedMs = elapsedMs.takeIf { isPlaying }
    }

    private fun qualificationMs(durationMs: Long): Long =
        if (durationMs > 0L) minOf(30_000L, durationMs / 2L) else 30_000L

    private fun snapshot(active: Session) = ReplayListen(
        trackId = active.metadata.trackId,
        title = active.metadata.title,
        artistNames = active.metadata.artists,
        albumId = active.metadata.albumId,
        albumTitle = active.metadata.albumTitle,
        genreId = active.metadata.genreId,
        artworkUrl = active.metadata.artworkUrl,
        durationSeconds = (active.accumulatedMs / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        playedAtEpochMs = checkNotNull(active.startedAtEpochMs) { "Qualified Replay session has no playback start time" },
        sessionId = active.id,
        schemaVersion = 2,
        replayScope = active.metadata.scope,
    )
}
