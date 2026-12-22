package app.trosic

import androidx.media3.common.MediaItem
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.SavedPlayback
import app.trosic.ui.offlineMediaItemFor

/** Rebuilds the queue for one mode without leaking another mode's entries into it. */
object ModeQueueResolver {
    data class RestoredQueue(
        val items: List<MediaItem>,
        val currentIndex: Int,
        val positionMs: Long,
    )

    suspend fun restore(
        saved: SavedPlayback,
        mode: MusicMode,
        pinnedTracks: Map<String, SealedStreamCache.PinnedTrack>,
        resolveDeezerTrack: suspend (String) -> MediaItem?,
    ): RestoredQueue? {
        val indexedItems = saved.queue.mapIndexedNotNull { index, entry ->
            val item = when {
                QueueStore.isDeviceFileId(entry.id) ->
                    if (mode.includesLocalMusic) QueueStore.itemOf(entry) else null
                QueueStore.isPinnedOfflineEntry(entry) ->
                    if (mode.includesLocalMusic) pinnedTracks[entry.id]?.let(::offlineMediaItemFor) else null
                mode.allowsDeezerMusicNetwork -> resolveDeezerTrack(entry.id)
                else -> null
            } ?: return@mapIndexedNotNull null
            index to item
        }
        if (indexedItems.isEmpty()) return null
        val savedCurrentIndex = indexedItems.indexOfFirst { it.first == saved.index }
        val currentIndex = savedCurrentIndex.takeIf { it >= 0 } ?: 0
        return RestoredQueue(
            items = indexedItems.map { it.second },
            currentIndex = currentIndex,
            positionMs = if (savedCurrentIndex >= 0) saved.positionMs else 0L,
        )
    }
}
