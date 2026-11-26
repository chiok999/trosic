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

    /**
     * What a queue entry should say, decided without touching Android.
     *
     * `MediaItem.Builder.setUri` calls `android.net.Uri.parse`, which is an unimplemented stub
     * in a JVM unit test - so building a `MediaItem` here would make every mapping test an
     * instrumented one. The mapping is pure data, so it is decided in [YtQueueEntry] and only
     * the final construction needs a device. That split is why these tests can run at all.
     */
    data class YtQueueEntry(
        val videoId: String,
        val title: String,
        val artist: String?,
        val artworkUrl: String?,
        val durationMs: Long?,
    ) {
        val uri: String
            get() = "$SCHEME://$videoId"
    }

    /** The decision, free of Android types. */
    fun entryFor(track: YtTrack): YtQueueEntry =
        YtQueueEntry(
            videoId = track.videoId,
            title = track.title,
            // artistLine is null when YouTube Music listed no artists, rather than an empty
            // string: search returns playlist and album rows that legitimately have none, and
            // an empty string renders as a gap where a name belongs.
            artist = track.artistLine,
            artworkUrl = track.thumbnailUrl,
            durationMs = track.durationSeconds?.let { it * 1000L },
        )

    /**
     * The video id a queue entry was built from, or null for anything else.
     *
     * Matches on the URI string rather than `Uri.scheme` so the check itself needs no parsing
     * beyond what media3 already did, and so a Deezer item is never mistaken for a YouTube
     * one - which would send `trosic-stream://` through the YouTube resolver and fail with a
     * message about tokens.
     */
    fun videoIdOf(item: MediaItem): String? =
        item.mediaId.takeIf { it.isNotBlank() && claims(item) }

    /**
     * Whether a queue entry belongs to this route, by scheme alone.
     *
     * Separate from [videoIdOf] because the two questions are asked at different times and must
     * not be conflated: the player asks "is this mine to handle" when routing an item, and the
     * resolver asks "which video" afterwards. An item with a `yt-media://` URI but a blank id is
     * still this route's item - it is a broken entry that owes the user an explanation, not a
     * Deezer item to hand to the wrong resolver.
     */
    fun claims(item: MediaItem): Boolean =
        item.localConfiguration?.uri.toString().startsWith("$SCHEME://")

    /**
     * Builds a queue entry.
     *
     * The URI is a placeholder that marks the item as this route's: the player never fetches
     * it. That is deliberate - an unresolvable scheme cannot be played by accident, so a
     * missing resolution step fails loudly instead of sending a bare request to YouTube with
     * no headers. The signed URL cannot live here anyway: it expires in about six hours.
     */
    fun forTrack(track: YtTrack): MediaItem = forEntry(entryFor(track))

    /** Builds a queue entry from an already-decided [YtQueueEntry]. Needs a device. */
    fun forEntry(entry: YtQueueEntry): MediaItem =
        MediaItem.Builder()
            .setMediaId(entry.videoId)
            .setUri(entry.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(entry.title)
                    .setArtist(entry.artist)
                    .setArtworkUri(entry.artworkUrl?.let { android.net.Uri.parse(it) })
                    .apply { entry.durationMs?.let { setDurationMs(it) } }
                    // Not everything in this route is a song: search returns podcast episodes
                    // and long uploads too, and telling the system the wrong one changes how
                    // the notification and the lock screen behave.
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()

    /**
     * Which tracks may be played, and where the requested one landed afterwards.
     *
     * Pure, so it carries the whole of the filtering decision and can be tested without a device.
     *
     * The index handling is the part worth reading. Filtering removes entries from the middle of
     * a list, so the tapped track is no longer at the index the caller passed. Returning the
     * original index would play a *different* track whenever an explicit song was filtered out
     * above the one that was tapped - which is the worst possible version of this bug, because
     * the app would play something and the user would have no way to tell it was the wrong
     * something. So the function returns the position of the requested track after filtering, and
     * falls back to the start when that track itself was filtered out.
     */
    fun playableOf(tracks: List<YtTrack>, startIndex: Int, allowExplicit: Boolean): PlayableQueue {
        val wanted = tracks.getOrNull(startIndex)
        val kept = tracks.filter { allowExplicit || !it.isExplicit }
        val newIndex = kept.indexOfFirst { it.videoId == wanted?.videoId }
        return PlayableQueue(tracks = kept, index = if (newIndex >= 0) newIndex else 0)
    }

    /**
     * A filtered queue and the index to start it at.
     *
     * [index] is only meaningful when [tracks] is not empty; callers must check, because an
     * empty queue has no position to start from and coercing to 0 would be a lie.
     */
    data class PlayableQueue(val tracks: List<YtTrack>, val index: Int)

    /**
     * The queue a browse screen should hand the player when a track is tapped.
     *
     * The single call a screen needs: filter, keep the tapped track, build items. It exists so
     * that the filtering decision is made once, in a tested function, rather than in each screen -
     * the Deezer screens each re-implement it, and the index-shift bug that [playableOf] guards
     * against is one that a second copy would eventually reintroduce.
     *
     * Returns null when nothing is playable, so a screen cannot accidentally start an empty queue
     * at position 0.
     */
    fun queueFor(
        tracks: List<YtTrack>,
        startIndex: Int,
        allowExplicit: Boolean,
    ): Pair<List<MediaItem>, Int>? {
        val playable = playableOf(tracks, startIndex, allowExplicit)
        if (playable.tracks.isEmpty()) return null
        return playable.tracks.map(::forTrack) to playable.index
    }

    /**
     * Builds a queue from a list of tracks, all of them.
     *
     * Kept for callers that have already filtered - the browse screens do their filtering through
     * [playableOf] because they have an explicit-content switch and a tapped index to preserve.
     */
    fun queue(tracks: List<YtTrack>, startIndex: Int): Pair<List<MediaItem>, Int> {
        val items = tracks.map(::forTrack)
        return items to startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    }
}
