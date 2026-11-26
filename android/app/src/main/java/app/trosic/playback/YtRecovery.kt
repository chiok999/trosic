package app.trosic.playback

import androidx.media3.common.MediaItem
import androidx.media3.datasource.HttpDataSource

/**
 * When a YouTube track's failure is worth re-resolving, and how the retry is made to work.
 *
 * ## The gap this fills
 *
 * `SonoraStream.trouble` classifies 403 as `StreamTrouble.EXPIRED`, and for Deezer that is right:
 * `DeezerDataSource` renews the signature itself and re-reads, so an expired URL never reaches the
 * player. The YouTube data source renews nothing - it holds one header set for one URL - so a
 * signed URL that stops being accepted arrives as `ERROR_CODE_IO_BAD_HTTP_STATUS` and, under
 * Sonora's rules, is retried against the same refused URL until the track's budget is gone. That
 * is the failure that reads as "this track is broken" when it is only "this URL is old".
 *
 * ## The part that is easy to get wrong
 *
 * Dropping the cache and calling `player.prepare()` again does **nothing**. `prepare()` re-prepares
 * the `MediaSource` the player already holds, and `createMediaSource` is not called again. The
 * stale source would be reused and the retry would fail identically - a recovery path that looks
 * correct, logs a retry, and changes nothing.
 *
 * `player.replaceMediaItem(index, item)` is not the fix either. ExoPlayer takes a fast path when
 * `MediaSource.canUpdateMediaItem(item)` is true, and for `ProgressiveMediaSource` that is true
 * whenever the **URI is unchanged**. A `yt-media://<videoId>` placeholder is unchanged by
 * definition, so replacing it updates the metadata on the existing source rather than building a
 * new one. Verified against the media3 source, not assumed.
 *
 * What actually forces a new source is a **different URI**. So the retry rewrites the queue entry
 * to `yt-media://<videoId>?r=<attempt>`: still this route's scheme, still the same `mediaId` (so
 * the queue, the notification and the resume position are untouched), but a URI the previous
 * source cannot claim to handle, which makes `canUpdateMediaItem` false and sends ExoPlayer down
 * the path that calls `createMediaSource` again.
 *
 * `YtMediaItem.videoIdOf` reads the id from `mediaId`, not from the URI, so the query parameter
 * cannot corrupt identity. That is why it is safe.
 *
 * ## Limits
 *
 * Two attempts, per the engineering guide. Each can cost a mint - a bound service, a WebView,
 * seconds of cold start - and a fresh mint does not fix a track that is genuinely gone. The
 * allowance is per track and is restored when a track actually plays, because a queue that hits a
 * stale URL on three different songs in an evening should recover three times.
 */
internal class YtRecovery(
    private val maxAttempts: Int = DEFAULT_ATTEMPTS,
) {

    /** How many re-resolves [trackId] has had. */
    private val used = mutableMapOf<String, Int>()

    /** What to do about one failure. */
    sealed interface Verdict {
        /**
         * Drop the cached URL, resolve again, and reopen at the same position.
         *
         * [attempt] is 1-based and is used for the retry URI and for logging; the caller does not
         * branch on it.
         */
        data class ReResolve(val attempt: Int) : Verdict

        /** Not a stale signature. Hand it to the arbiter, as every other route does. */
        data object GiveUp : Verdict
    }

    /**
     * Decides from a status code.
     *
     * Only the codes that mean "this URL is no longer accepted" qualify:
     *
     *  * **403** - the ordinary case: a signature that aged out, or a client the CDN stopped
     *    accepting for this video. A new resolve picks a different URL, possibly a different
     *    client, which is exactly why retrying the same URL is wrong.
     *  * **410** - the URL was withdrawn. Read as a stale signature for the same reason.
     *
     * Everything else is excluded on purpose. 404 and 416 are about the media; 5xx and 429 are the
     * CDN having a bad time. Re-resolving either costs a mint and returns the same answer, and the
     * arbiter already backs off for them.
     */
    fun verdictFor(trackId: String, status: Int?): Verdict {
        if (!isStaleSignature(status)) return Verdict.GiveUp
        val already = used[trackId] ?: 0
        if (already >= maxAttempts) return Verdict.GiveUp
        used[trackId] = already + 1
        return Verdict.ReResolve(attempt = already + 1)
    }

    /** A track played, so its allowance is whole again. */
    fun onPlaying(trackId: String) = used.remove(trackId)

    /** Forgets everything. Called where the arbiter's `reset` is called. */
    fun reset() = used.clear()

    /** How many re-resolves [trackId] has had. For logging, and for tests. */
    fun attemptsFor(trackId: String): Int = used[trackId] ?: 0

    companion object {
        const val DEFAULT_ATTEMPTS = 2

        /** Whether a status means the URL itself is no longer accepted. */
        fun isStaleSignature(status: Int?): Boolean = status == 403 || status == 410

        /**
         * The status underneath a playback error, if the chain still carries one.
         *
         * The walk `PlaybackService.statusOf` does, kept here so it can be tested with plain
         * exceptions rather than built media3 errors.
         */
        fun statusOf(error: Throwable): Int? {
            var current: Throwable? = error
            while (current != null) {
                if (current is HttpDataSource.InvalidResponseCodeException) return current.responseCode
                current = current.cause
            }
            return null
        }

        /**
         * The queue entry to play on retry [attempt].
         *
         * A distinct URI and nothing else. The media id is carried over verbatim, because that is
         * where the route reads identity from - changing it would make the retry a different track
         * and lose the resume position.
         *
         * `attempt` is included even for the first retry. A version without it would produce the
         * same URI as the failed attempt and reuse the same source, which is the whole bug this
         * exists to avoid.
         */
        fun retryItem(original: MediaItem, attempt: Int): MediaItem {
            val uri =
                original.localConfiguration?.uri?.buildUpon()?.appendQueryParameter("r", attempt.toString())?.build()
                    ?: original.localConfiguration?.uri
                    ?: return original
            return original.buildUpon().setUri(uri).build()
        }
    }
}
