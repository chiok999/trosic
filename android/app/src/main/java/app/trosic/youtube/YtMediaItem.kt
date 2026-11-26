package app.trosic.youtube

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * Builds the queue entry for a YouTube track.
 *
 * ## The `yt-media://` scheme, and why a URI cannot carry the stream
 *
 * A signed `googlevideo.com` URL expires in about six hours and must be fetched with the
 * headers of the client profile that produced it. Putting either into a `MediaItem` URI would
 * mean persisting a signature that dies, or persisting headers next to it that can silently
 * drift out of sync with the URL they belong to.
 *
 * So the queue entry carries **identity** - the video id - and resolution happens when the
 * item is played. That mirrors what the Deezer path already does: `trosic-stream://` carries
 * tokens, and the source resolves them below the player. Here the source cannot resolve by
 * itself (it has no minter), so the player resolves first and then plays the URL with the
 * headers that came with it.
 *
 * ## Metadata
 *
 * Filled in from [YtTrack] rather than left to the player, because on a phone the media
 * notification, the lock screen and the queue list all read it from here. A track that plays
 * but shows no artwork or no artist name is a track the user cannot recognise, which is why
 * these are set even though they have no bearing on decoding.
 */
object YtMediaItem {

    const val SCHEME = "yt-media"

    /** The video id a queue entry was built from. */
    fun videoIdOf(item: MediaItem): String? =
        item.mediaId.takeIf { it.isNotBlank() && item.localConfiguration?.uri?.scheme == SCHEME }

    /**
     * Builds a queue entry.
     *
     * The URI is a placeholder that marks the item as this route's: the player never fetches
     * it. That is deliberate - an unresolvable scheme cannot be played by accident, so a
     * missing resolution step fails loudly instead of sending a bare request to YouTube with
     * no headers.
     */
    fun forTrack(track: YtTrack): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri("$SCHEME://${track.videoId}")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    // artistLine is null when YouTube Music listed no artists, rather than an
                    // empty string - so the notification falls back to the track title instead
                    // of showing a blank line.
                    .setArtist(track.artistLine)
                    .setArtworkUri(track.thumbnailUrl?.let { android.net.Uri.parse(it) })
                    .apply { if (track.durationSeconds != null) setDurationMs(track.durationSeconds * 1000L) }
                    // Not everything in this route is a song: search returns podcast episodes
                    // and long uploads too, and telling the system the wrong one changes how
                    // the notification and the lock screen behave.
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()

    /** Builds a queue from a list of tracks, and reports where [start] landed after filtering. */
    fun queue(tracks: List<YtTrack>, startIndex: Int): Pair<List<MediaItem>, Int> {
        val items = tracks.map(::forTrack)
        return items to startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    }
}
