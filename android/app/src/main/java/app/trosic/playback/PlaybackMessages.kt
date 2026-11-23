package app.trosic.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player

/**
 * The wire format between Dart and Kotlin (docs/audio-migration.md §5).
 *
 * Tracks travel as plain maps in the same shape the app already uses for persistence, so
 * `lib/playback/native_messages.dart` is the only Dart file that has to know it and
 * `lib/utils/mediaitem_converter.dart` stays the single authority on field names.
 */
object PlaybackMessages {

    const val ID = "id"
    const val URI = "uri"
    const val TITLE = "title"
    const val ARTIST = "artist"
    const val ALBUM = "album"
    const val DURATION_MS = "durationMs"
    const val ART_URI = "artUri"
    const val EXTRAS = "extras"

    const val TYPE_STATE = "state"
    const val TYPE_NOW_PLAYING = "nowPlaying"
    const val TYPE_QUEUE = "queue"

    /** Dart -> Kotlin. A null URI is legal: the item exists in the queue but is not playable. */
    fun toMediaItem(map: Map<*, *>): MediaItem {
        val extras = Bundle()
        (map[EXTRAS] as? Map<*, *>)?.forEach { (key, value) ->
            if (key is String && value != null) extras.putString(key, value.toString())
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(map[TITLE] as? String)
            .setArtist(map[ARTIST] as? String)
            .setAlbumTitle(map[ALBUM] as? String)
            .setArtworkUri((map[ART_URI] as? String)?.let(Uri::parse))
            .apply { (map[DURATION_MS] as? Number)?.let { setDurationMs(it.toLong()) } }
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(map[ID] as? String ?: "")
            .setUri((map[URI] as? String)?.let(Uri::parse))
            .setMediaMetadata(metadata)
            .build()
    }

    fun toMediaItemList(items: List<*>?): List<MediaItem> =
        items.orEmpty().mapNotNull { (it as? Map<*, *>)?.let(::toMediaItem) }

    /** Kotlin -> Dart. */
    fun toMap(item: MediaItem): Map<String, Any?> = mapOf(
        ID to item.mediaId,
        URI to item.localConfiguration?.uri?.toString(),
        TITLE to item.mediaMetadata.title?.toString(),
        ARTIST to item.mediaMetadata.artist?.toString(),
        ALBUM to item.mediaMetadata.albumTitle?.toString(),
        DURATION_MS to item.mediaMetadata.durationMs,
        ART_URI to item.mediaMetadata.artworkUri?.toString(),
        EXTRAS to item.mediaMetadata.extras?.toMap(),
    )

    fun queueToMap(player: Player): Map<String, Any?> = mapOf(
        "items" to (0 until player.mediaItemCount).map { toMap(player.getMediaItemAt(it)) },
        "index" to (
            if (player.currentMediaItemIndex == C.INDEX_UNSET) null
            else player.currentMediaItemIndex
            ),
    )

    /**
     * The position is sent as "read at this instant"; the Dart side extrapolates between
     * events while playing instead of asking for a new poll on every frame.
     */
    fun stateToMap(player: Player): Map<String, Any?> = mapOf(
        "phase" to phaseOf(player),
        "playing" to player.isPlaying,
        "playWhenReady" to player.playWhenReady,
        "positionMs" to player.currentPosition.coerceAtLeast(0),
        "bufferedMs" to player.bufferedPosition.coerceAtLeast(0),
        "durationMs" to (player.duration.takeIf { it != C_TIME_UNSET }),
        "repeat" to repeatOf(player.repeatMode),
        "shuffle" to player.shuffleModeEnabled,
        "index" to (
            if (player.currentMediaItemIndex == C.INDEX_UNSET) null
            else player.currentMediaItemIndex
            ),
    )

    fun repeatToPlayerMode(mode: String?): Int = when (mode) {
        "all" -> Player.REPEAT_MODE_ALL
        "one" -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }

    private const val C_TIME_UNSET = -9223372036854775807L // C.TIME_UNSET

    private fun repeatOf(mode: Int): String = when (mode) {
        Player.REPEAT_MODE_ALL -> "all"
        Player.REPEAT_MODE_ONE -> "one"
        else -> "off"
    }

    private fun phaseOf(player: Player): String = when (player.playbackState) {
        Player.STATE_IDLE -> if (player.playerError != null) "error" else "idle"
        Player.STATE_BUFFERING -> "buffering"
        Player.STATE_READY -> "ready"
        Player.STATE_ENDED -> "completed"
        else -> "idle"
    }

    private fun Bundle.toMap(): Map<String, Any?> =
        keySet().associateWith { key -> get(key) }
}
