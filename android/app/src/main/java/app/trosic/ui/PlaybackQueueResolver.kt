package app.trosic.ui

import app.trosic.core.deezer.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A small bounded batch avoids an unbounded burst of `song.getData` calls for long mixes. */
private const val PLAYBACK_QUEUE_RESOLUTION_BATCH_SIZE = 3

/**
 * Fill a selected track's queue with every track that can be given valid stream credentials.
 *
 * Feed, Flow, and artist listings often contain display-only track records. Favorites already
 * include playable records, which is why the same tap appeared to work there. Resolve only the
 * missing records, retain their original order, skip unplayable neighbors, and fail the request
 * if the selected track itself cannot be resolved.
 */
internal suspend fun resolvePlaybackQueueTracks(
    tracks: List<Track>,
    selectedTrackId: String,
    isPlayable: (Track) -> Boolean,
    resolve: suspend (Track) -> Track,
): List<Track> = coroutineScope {
    require(tracks.any { it.id == selectedTrackId }) { "Selected track is not in the queue" }

    tracks.chunked(PLAYBACK_QUEUE_RESOLUTION_BATCH_SIZE).flatMap { batch ->
        batch.map { candidate ->
            async {
                if (isPlayable(candidate)) return@async candidate

                val resolved = try {
                    resolve(candidate)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (candidate.id == selectedTrackId) throw error
                    return@async null
                }

                if (isPlayable(resolved)) {
                    resolved
                } else if (candidate.id == selectedTrackId) {
                    error("The selected track has no playable stream credentials")
                } else {
                    null
                }
            }
        }.awaitAll().filterNotNull()
    }
}
