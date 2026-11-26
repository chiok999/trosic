package app.trosic.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.trosic.youtube.YtMediaItem
import app.trosic.youtube.YtMediaRequest
import app.trosic.youtube.YtStreamSpec
import app.trosic.youtube.YouTubeMusicRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves a queued YouTube item into something the player can actually read.
 *
 * ## Why resolution cannot live in a DataSource
 *
 * The Deezer path resolves inside its `DataSource`, which works because resolving there needs
 * only tokens already present in the URI. A YouTube stream needs a **mint**, and minting binds
 * a service, creates a WebView and runs JavaScript in a second process - tens of seconds on a
 * cold phone. A media3 `DataSource.open` is called on a loading thread with a read timeout
 * behind it, and blocking there means the player reports a generic source error instead of
 * "the minter is still starting".
 *
 * So the split is: resolve off the player thread, with a real error path; then hand the player
 * a source whose only job is bytes.
 *
 * ## Expiry
 *
 * A signed URL lives about six hours. A queue that outlives one must be re-resolved rather
 * than retried, which is why [resolveFor] returns the expiry with the source and the caller
 * is expected to re-resolve on a load failure rather than retrying the same URL.
 */
@UnstableApi
class YtMediaSourceFactory(
    private val context: Context,
    private val route: YouTubeMusicRoute,
) {

    /** Everything the player needs to start a track. */
    data class Resolved(
        val source: MediaSource,
        val spec: YtStreamSpec,
        val videoId: String,
    )

    /**
     * Resolves [item] and returns a playable source.
     *
     * Throws [YtResolveFailure] rather than returning null: a caller that queued a YouTube item
     * has already decided the user wants to hear it, and silently returning nothing turns a
     * failure into a track that does not advance.
     */
    suspend fun resolveFor(item: MediaItem): Resolved {
        val videoId =
            YtMediaItem.videoIdOf(item)
                ?: throw YtResolveFailure("This queue entry is not a YouTube item.")
        val spec =
            try {
                withContext(Dispatchers.IO) { route.resolve(videoId) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                throw YtResolveFailure(
                    message = failure.message ?: "YouTube did not offer a stream for this track.",
                    cause = failure,
                )
            }
        return Resolved(source = mediaSourceFor(spec), spec = spec, videoId = videoId)
    }

    /**
     * Builds the source that reads the resolved URL.
     *
     * The data source is [YtMediaDataSource], not the app's shared one, because the shared
     * factory sets a Deezer user agent and no encoding header. Those are right for
     * `trosic-stream://` and wrong for `googlevideo.com`.
     */
    private fun mediaSourceFor(spec: YtStreamSpec): MediaSource {
        val media: YtMediaRequest = spec.media
        val httpFactory =
            YtMediaDataSource.Factory(
                media = media,
                userAgent = media.headers.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                    ?.value,
            )
        // DefaultDataSource so a `file:` or `content:` URI would still work if one ever
        // appears here; every http request is routed through the YouTube factory.
        val dataSource: DataSource.Factory =
            DefaultDataSource.Factory(context, httpFactory)
        return ProgressiveMediaSource.Factory(dataSource).createMediaSource(
            MediaItem.Builder()
                .setUri(spec.url)
                .setMimeType(spec.mimeType)
                .build(),
        )
    }
}

/** A YouTube track could not be turned into something playable, with a reason worth showing. */
class YtResolveFailure(
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause)
