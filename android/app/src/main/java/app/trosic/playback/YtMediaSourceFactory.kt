package app.trosic.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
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

    /** One video, one resolve. Shared across every caller of this factory. */
    private val gate = YtResolveGate()

    /** Resolved URLs, until they are close enough to expiry to stop trusting. */
    private val cache = YtResolveCache()

    /**
     * The retry policy the player installed, so YouTube sources use the same one as every other
     * route.
     *
     * Defaults to Sonora's rather than media3's default, because a route with different retry
     * semantics is a route whose failures look different for no reason the user can see. When
     * the service installs a policy it replaces this.
     */
    var loadErrorHandlingPolicy: LoadErrorHandlingPolicy = SonoraLoadPolicy()
        private set

    /**
     * Adopts the player's policy, and rebuilds nothing.
     *
     * Sources are created per item from the current value, so a policy installed after this
     * factory was constructed still applies to every item played afterwards.
     */
    fun useLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) {
        loadErrorHandlingPolicy = policy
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
        return resolveFor(videoId)
    }

    /**
     * The same thing, from a video id.
     *
     * The player has the item, but a pre-resolve has only the id, and both must go through the
     * same cache and the same gate - otherwise a warm track is resolved twice and the second
     * resolve can pick a different client for the same song.
     */
    suspend fun resolveFor(videoId: String): Resolved {
        if (videoId.isBlank()) throw YtResolveFailure("This queue entry has no video id.")

        // A usable URL is handed straight to the player, because building a media source cannot
        // wait for a mint: `MediaSource.Factory.createMediaSource` runs on the player's thread
        // while the item is being prepared.
        cache.get(videoId)?.let { cached ->
            return Resolved(source = mediaSourceFor(cached), spec = cached, videoId = videoId)
        }

        // One video is resolved once. A queue that skips quickly asks for the same video more
        // than once in the ordinary course of things, and each resolve can cost a mint.
        val spec = gate.join(videoId) { resolveValidated(videoId) }.await()
        cache.put(videoId, spec)
        return Resolved(source = mediaSourceFor(spec), spec = spec, videoId = videoId)
    }

    /**
     * Drops a cached URL the CDN has refused.
     *
     * Called by the recovery path before re-resolving. Without it the next attempt would be
     * handed the same refused URL from the cache, and the retry would fail identically - which
     * makes a 403 look permanent when it is not.
     */
    fun forget(videoId: String) = cache.evict(videoId)

    /**
     * Resolves and then proves the URL works, before any player sees it.
     *
     * The validation is the part that matters for the user: without it, a URL the CDN will
     * refuse fails several layers down, as a skip with no explanation partway into a track.
     * With it, the failure is a status code on the resolve path, which has an error model.
     */
    private suspend fun resolveValidated(videoId: String): YtStreamSpec {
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

        // `probe` dispatches to IO itself, so this does not nest a dispatcher.
        return when (val probe = YtStreamValidator.probe(spec)) {
            is YtStreamValidator.Result.Playable ->
                // A 206 that delivered nothing is not evidence of a playable stream. This is
                // the one check that distinguishes "the CDN answered" from "the CDN served".
                if (probe.bytes > 0) {
                    spec
                } else {
                    throw YtResolveFailure(
                        message =
                            "YouTube answered ${probe.status} but sent no media for this track.",
                    )
                }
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
        return ProgressiveMediaSource.Factory(dataSource)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            .createMediaSource(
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
