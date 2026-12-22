package app.trosic

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.trosic.core.deezer.AtomicFile
import app.trosic.core.deezer.QueueEntry
import app.trosic.core.deezer.QueueFile
import app.trosic.core.deezer.SavedPlayback
import com.google.gson.JsonObject
import java.io.File

/**
 * The app's side of `playback.json`.
 *
 * The file belongs to `lib/service/audio_service.dart`, which has been writing it since before
 * the native UI existed: the Dart saves the queue on every change and restores it at launch. So
 * this is not a new store, it is a second writer of an existing one, and everything about the
 * format - the key names, the `loopMode` index, the fields that must never be null - is decided
 * by the reader that was here first. `QueueFile` and its tests carry that contract; this class is
 * only the file and the translation to and from [MediaItem].
 */
class QueueStore(
    private val dir: File,
    private val fileName: String = QueueFile.FILE_NAME,
) {

    private val file: File get() = File(dir, fileName)

    /** Both writers - the service and the activity's restore - share this lock. */
    private val fileLock = Any()

    /** The saved queue, or null when there is none (or the file is gone or unreadable). */
    fun read(): SavedPlayback? = runCatching {
        synchronized(fileLock) {
            if (!file.exists()) null else QueueFile.read(file.readText())
        }
    }.getOrNull()

    /**
     * Saves the queue, keeping whatever else is in the file.
     *
     * Reads first rather than writing a fresh document, because the Dart keeps `queueSource`
     * there - where the queue came from - and a native write that dropped it would take the
     * label away from the screen that shows it.
     */
    fun write(playback: SavedPlayback) {
        // A queue that fails to persist is a queue that does not survive the process. That is
        // worth less than a crash in a media service, which would take playback with it.
        val writeResult = runCatching {
            synchronized(fileLock) {
                val previous = if (file.exists()) file.readText() else null
                AtomicFile.write(file, QueueFile.withPlayback(previous, playback))
            }
        }
        if (writeResult.isFailure) return
    }

    companion object {
        const val EXTRA_OFFLINE_PIN = "trosicOfflinePin"

        fun isDeviceFileId(id: String): Boolean = id.startsWith("content://") || id.startsWith("file://")

        fun isPinnedOfflineEntry(entry: QueueEntry): Boolean =
            (entry.extras as? JsonObject)?.get(EXTRA_OFFLINE_PIN)?.asString == "true"

        /**
         * The queue as it is right now.
         *
         * Returns null when there is nothing worth saving: an empty queue would overwrite a
         * saved one, and restoring nothing is worse than restoring yesterday's list.
         */
        fun snapshotOf(
            items: List<MediaItem>,
            index: Int,
            positionMs: Long,
            repeatMode: Int,
            shuffleModeEnabled: Boolean = false,
        ): SavedPlayback? {
            if (items.isEmpty()) return null
            return SavedPlayback(
                index = index.coerceIn(0, items.size - 1),
                positionMs = positionMs.coerceAtLeast(0L),
                repeatMode = repeatMode,
                shuffleModeEnabled = shuffleModeEnabled,
                queue = items.map { entryOf(it) },
            )
        }

        /**
         * One item as a saved entry.
         *
         * The URI is deliberately **not** stored. A `trosic-stream://` URI carries a Deezer track
         * token, and those expire: a queue restored from yesterday's URIs would resolve to
         * nothing and play silence, one track at a time. The Dart does not store it either - it
         * re-resolves every track on restore - so the id is the contract and the tokens are
         * fetched fresh by whoever puts the queue back.
         */
        fun entryOf(item: MediaItem): QueueEntry {
            val metadata = item.mediaMetadata
            return QueueEntry(
                id = item.mediaId,
                title = metadata.title?.toString() ?: "",
                album = metadata.albumTitle?.toString(),
                artist = metadata.artist?.toString(),
                durationMs = metadata.durationMs?.takeIf { it > 0 },
                artUri = metadata.artworkUri?.toString(),
                playable = true,
                extras = metadata.extras?.let { bundle ->
                    JsonObject().apply {
                        for (key in bundle.keySet()) {
                            // Bundle.get(String) is deprecated (it takes an unchecked Any?); the
                            // typed form is what the platform wants and needs no cast.
                            addProperty(key, bundle.getString(key) ?: "")
                        }
                    }
                },
            )
        }

        /**
         * A saved entry as an item, without a URI.
         *
         * Enough to draw the queue and to know what is playing; the caller that wants to *play*
         * it re-resolves the track first, which is what gives it a token that has not expired.
         */
        fun itemOf(entry: QueueEntry): MediaItem {
            val builder = MediaItem.Builder()
                .setMediaId(entry.id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(entry.title)
                        .setAlbumTitle(entry.album)
                        .setArtist(entry.artist)
                        .setDurationMs(entry.durationMs)
                        .setArtworkUri(entry.artUri?.let { it.toUri() })
                        .build(),
                )
            if (isDeviceFileId(entry.id)) builder.setUri(entry.id.toUri())
            return builder.build()
        }
    }
}
