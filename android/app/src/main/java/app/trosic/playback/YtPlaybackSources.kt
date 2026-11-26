package app.trosic.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.trosic.youtube.YtMediaItem

/**
 * The seam where a queued YouTube item becomes a player source.
 *
 * ## Why this is a `MediaSource.Factory` and not a `DataSource.Factory`
 *
 * The rest of the app resolves *inside* the data source: a `trosic-stream://` URI carries a
 * Deezer token, and `DeezerDataSource` redeems it while opening. That works because redeeming a
 * token is one HTTP call that fits inside a read timeout.
 *
 * A YouTube stream cannot work that way. Resolving one may need a **mint**: a bound service, a
 * WebView, JavaScript in another process, tens of seconds cold. `DataSource.open` runs on a
 * loading thread behind a read timeout, so blocking there reports a generic source error instead
 * of "the minter is starting" - and the user sees a track that skips with no explanation.
 *
 * media3 offers exactly one hook that runs earlier and may suspend or resolve: a
 * `MediaSource.Factory`. So the split is:
 *
 * ```
 * createMediaSource(item)      // may take as long as it takes
 *     └── resolveFor(videoId)  // cache, then gate, then probe
 *     └── ProgressiveMediaSource with the extractor's headers
 * ```
 *
 * and by the time the player opens the stream, the failure has either already happened (with a
 * message) or cannot happen for the reason of a stale URL.
 *
 * ## Why it delegates everything else
 *
 * Every item that is not `yt-media://` is handed to the wrapped factory untouched. Deezer keeps
 * its existing path exactly as it is - no new branch, no shared state, no behaviour change - which
 * is the requirement that has held this work together: adding a route must not be able to break
 * the one that already plays.
 */
@UnstableApi
class YtPlaybackSources(
    /** What everything that is not a YouTube item is delegated to. */
    private val delegate: MediaSource.Factory,
    /** The route, or null when this build could not construct one. */
    private val youtubeSources: YtMediaSourceFactory?,
    /**
     * Reports a resolve failure that media3 has no way to surface.
     *
     * `createMediaSource` may throw, and media3 turns an exception from it into a generic
     * `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED` or an unexpected runtime error - the message is
     * lost. So the message is also handed here, where the service can put it on screen, before
     * the exception propagates.
     */
    private val onResolveFailure: (String) -> Unit = {},
) : MediaSource.Factory by delegate {

    /**
     * Kotlin interface delegation, and the reason for it.
     *
     * `MediaSource.Factory` has abstract members this class has no interest in - the DRM session
     * manager provider among them - and an earlier version tried to implement the interface by
     * hand and named the wrong set, which does not compile and reports only "does not implement
     * abstract member" with no name attached. Delegating forwards everything not overridden
     * here, so a member added to the interface in a future media3 release cannot silently break
     * this class.
     *
     * Only two members need the wrapper's behaviour: [createMediaSource], which is the whole
     * point of the class, and this one, which must return `this` rather than the delegate so the
     * fluent chain in `PlaybackService` keeps operating on the wrapper.
     */
    override fun setLoadErrorHandlingPolicy(
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
    ): MediaSource.Factory {
        // Applied to the delegate, and to the YouTube factory directly by `PlaybackService`.
        // Forwarding it from here through a callback would mean capturing the YouTube factory
        // inside the initialiser of the value that owns it, which is an ordering hazard for no
        // gain: the service already holds both objects at the point it installs the policy.
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        // The scheme check is the whole routing decision: everything that is not ours - a
        // `trosic-stream://` Deezer item, an https show link, a downloaded file - goes to the
        // wrapped factory and takes exactly the path it took before this class existed.
        if (!YtMediaItem.claims(mediaItem)) return delegate.createMediaSource(mediaItem)

        val videoId =
            YtMediaItem.videoIdOf(mediaItem)
                // A `yt-media://` URI with no id is a malformed queue entry, not a track. It is
                // reported the same way as any other resolve failure so the user gets a message
                // rather than a silent skip.
                ?: return fail("This queue entry has no YouTube video id.")

        val sources = youtubeSources ?: return fail(UNAVAILABLE_MESSAGE)

        return try {
            // Blocking, deliberately, and this is the one place in the app where that is right:
            // media3 calls this while preparing the item, off the main thread, and the whole
            // point of the seam is to pay the resolve cost here rather than in a read timeout.
            kotlinx.coroutines.runBlocking { sources.resolveFor(videoId) }.source
        } catch (failure: YtResolveFailure) {
            fail(failure.message)
        } catch (cancelled: InterruptedException) {
            Thread.currentThread().interrupt()
            fail("YouTube playback was interrupted.")
        } catch (unexpected: Exception) {
            fail(unexpected.message ?: "YouTube did not offer a stream for this track.")
        }
    }

    /**
     * Reports the reason, then throws.
     *
     * Throwing keeps media3's contract - `createMediaSource` returning null is not allowed - and
     * reporting first is what makes the reason visible instead of discarded.
     */
    private fun fail(reason: String): Nothing {
        onResolveFailure(reason)
        throw YtResolveFailure(reason)
    }

    companion object {
        const val UNAVAILABLE_MESSAGE =
            "YouTube is not available in this build. Deezer still works."
    }
}
