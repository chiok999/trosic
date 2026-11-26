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
import java.net.HttpURLConnection
import java.net.URL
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

    /** One video, one resolve. Shared across every caller of this factory. */
    private val gate = YtResolveGate()

    private companion object {
        /**
         * Short on purpose. The probe exists to catch a refusal quickly; if the media host is
         * slow, waiting on it here delays a track the player could already be buffering. A
         * timeout is reported as [YtStreamValidator.Result.Unreachable], which is a different
         * message from a refusal - and the player's own timeouts still apply afterwards.
         */
        const val PROBE_CONNECT_TIMEOUT_MS = 8_000
        const val PROBE_READ_TIMEOUT_MS = 8_000
    }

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

        // One video is resolved once. A queue that skips quickly asks for the same video more
        // than once in the ordinary course of things, and each resolve can cost a mint.
        val spec = gate.join(videoId) { { resolveValidated(videoId) } }.await()
        return Resolved(source = mediaSourceFor(spec), spec = spec, videoId = videoId)
    }

    /**
     * Resolves and then proves the URL works, before any player sees it.
     *
     * The validation is the part that matters for the user: without it, a URL the CDN will
     * refuse fails several layers down, as a skip with no explanation partway into a track.
     * With it, the failure is a status code on the resolve path, which has an error model.
     */
    private suspend fun resolveValidated(videoId: String): YtStreamSpec =
        withContext(Dispatchers.IO) {
            val spec =
                try {
                    route.resolve(videoId)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    throw YtResolveFailure(
                        message = failure.message ?: "YouTube did not offer a stream for this track.",
                        cause = failure,
                    )
                }

            when (val probe = probeStream(spec)) {
                is YtStreamValidator.Result.Playable -> spec
                is YtStreamValidator.Result.Refused -> {
                    val what =
                        when {
                            probe.status == 403 ->
                                "YouTube refused this stream (403). The client that produced it " +
                                    "is not accepted for this track."
                            probe.status == 410 || probe.status == 404 ->
                                "This track is no longer available on YouTube."
                            probe.status == 429 ->
                                "YouTube is rate limiting this connection. Try again shortly."
                            else -> "YouTube refused this stream (HTTP ${probe.status})."
                        }
                    throw YtResolveFailure(
                        message = what,
                        // Named on purpose: the second positional slot is `cause`, and passing
                        // a Boolean there compiles as a different, silent bug.
                        retryElsewhere = YtResolveFailure.retryable(probe.status),
                    )
                }
                is YtStreamValidator.Result.Unreachable -> {
                    // A network failure is not a refusal. Reporting it as one would send the
                    // queue looking for another client when the wire is down.
                    throw YtResolveFailure(
                        message = "Could not reach YouTube's media servers: ${probe.reason}",
                    )
                }
            }
        }

    /**
     * Asks the CDN for one byte.
     *
     * Uses `HttpURLConnection` rather than the media3 data source on purpose: this asks whether
     * the *contract* - URL plus headers - works, independently of the class that will later
     * read the bytes. If the probe passes and playback still fails, the bug is in the data
     * source, and knowing that is worth the duplication.
     */
    private fun probeStream(spec: YtStreamSpec): YtStreamValidator.Result =
        runCatching {
            val connection = URL(spec.url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = PROBE_CONNECT_TIMEOUT_MS
                connection.readTimeout = PROBE_READ_TIMEOUT_MS
                connection.instanceFollowRedirects = true
                YtStreamValidator.probeHeaders(spec).forEach { (name, value) ->
                    connection.setRequestProperty(name, value)
                }
                // Reading the response line is enough: the status is the finding, and pulling
                // the body would spend bandwidth to learn nothing further.
                YtStreamValidator.classify(connection.responseCode)
            } finally {
                connection.disconnect()
            }
        }.getOrElse { failure ->
            YtStreamValidator.Result.Unreachable(failure.message ?: failure::class.simpleName.orEmpty())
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

/**
 * A YouTube track could not be turned into something playable, with a reason worth showing.
 *
 * [retryElsewhere] is the one piece of routing knowledge this class carries, and it is carried
 * rather than acted on: whether another client might succeed is known here, but changing what
 * plays belongs to the queue. A 403 on a freshly minted URL usually means this client was
 * rejected for this video and another may work; a 410 means the media is gone and retrying only
 * repeats the failure for every profile in turn.
 */
class YtResolveFailure(
    override val message: String,
    override val cause: Throwable? = null,
    val retryElsewhere: Boolean = false,
) : Exception(message, cause) {

    companion object {
        /** Status codes where a different client has a real chance. */
        fun retryable(status: Int): Boolean = status in RETRYABLE

        private val RETRYABLE = setOf(403, 429, 500, 502, 503, 504)
    }
}
