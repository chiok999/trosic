package app.trosic.downloads

import app.trosic.core.deezer.Track
import app.trosic.core.deezer.deezerStreamUri

/**
 * Everything the download worker needs about one track, captured while the catalogue record
 * is still in hand. The worker runs later - possibly after the page that asked for it has
 * been navigated away from - so it cannot go back to the [Track] for these.
 */
internal data class DownloadSpec(
    val trackId: String,
    /** The `trosic-stream://` URI the resolver understands, built at the requested quality. */
    val streamUriString: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    /** Four-digit release year, when the album record carried one. */
    val year: String?,
    val coverUrl: String?,
    val durationMs: Long?,
    /** The Deezer quality number the listener asked for (1, 3 or 9); the served format may differ. */
    val quality: Int,
)

/** Builds a [DownloadSpec] for [track] at [quality], or null when the track cannot be streamed. */
internal fun downloadSpecFor(track: Track, quality: Int): DownloadSpec? {
    val trackId = track.id ?: return null
    val uri = track.deezerStreamUri(quality) ?: return null
    return DownloadSpec(
        trackId = trackId,
        streamUriString = uri.toUriString(),
        title = track.title,
        artist = track.artistString,
        album = track.album?.title,
        albumArtist = track.album?.artists?.firstOrNull()?.name
            ?: track.artists.firstOrNull()?.name
            ?: track.artistString,
        trackNumber = track.trackNumber,
        discNumber = track.diskNumber,
        year = track.album?.releaseDate?.takeIf { it.length >= 4 }?.take(4),
        coverUrl = track.albumArt?.full,
        durationMs = track.durationSeconds?.let { it * 1000L },
        quality = quality,
    )
}

internal enum class DownloadState { QUEUED, DOWNLOADING, FAILED }

/** One row of the live download queue, as the downloads screen and the notification render it. */
internal data class ActiveDownload(
    val trackId: String,
    val title: String?,
    val artist: String?,
    val state: DownloadState,
    val downloadedBytes: Long = 0,
    /** `-1` when the CDN did not say how large the stream is. */
    val totalBytes: Long = -1,
    val error: String? = null,
) {
    /** Fraction complete, or null when the total is unknown and only the byte count is honest. */
    val progress: Float?
        get() = if (totalBytes > 0) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

/**
 * The registry's record of one finished download: where the plain audio file lives in shared
 * storage and how to recognise the track again. Persisted as JSON by [DownloadRegistry];
 * every field is a plain value so the record survives a JVM round-trip in tests.
 */
internal data class DownloadedTrack(
    /** The id the UI asked for. */
    val trackId: String,
    /** The id Deezer actually served; differs from [trackId] for FALLBACK records. */
    val effectiveTrackId: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val artworkUrl: String?,
    /** `content://` (or legacy `file://`) URI of the published audio file. */
    val uriString: String,
    /** URI of the `.lrc` sidecar, when synced lyrics were found. */
    val lrcUriString: String?,
    val fileName: String,
    /** MediaStore relative path, e.g. `Music/Trosic/<Artist>/<Album>`. */
    val relativePath: String,
    val sizeBytes: Long,
    /** Quality that was requested when the download started (1, 3 or 9). */
    val quality: Int,
    /** Format the broker licensed, e.g. `MP3_320` or `FLAC`; null when it did not say. */
    val format: String?,
    val downloadedAt: Long,
)
