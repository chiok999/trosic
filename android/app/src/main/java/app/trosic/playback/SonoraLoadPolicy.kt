package app.trosic.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.trosic.core.stream.SonoraStream
import app.trosic.core.stream.StreamTrouble

/**
 * Media3's inner ladder, matching Sonora's `ranged.rs`.
 *
 * The [app.trosic.DeezerDataSource] already resumes a dropped range and renews an expired URL
 * inside one response, so most failures never reach this class. For the ones that do - a process
 * restart between requests, a track that needs a second open - retry here before `onPlayerError`
 * can decide to change tracks.
 *
 * Two things this class deliberately does *not* inherit:
 *
 *  * **No blacklisting.** [DefaultLoadErrorHandlingPolicy] answers 403/404/410/416/500/503 by
 *    excluding the failing *uri* (or the track) and reloading something else. For a music player
 *    that is a silent skip: the player changes what is playing without a single error reaching the
 *    queue, so [PlaybackService] never gets to decide. A Deezer CDN 403 is an expired signature,
 *    which is renewable, and a 416 on our own URI is a seek artefact - neither is a reason to
 *    abandon the song. Every fallback is refused here; only [PlaybackService] advances the queue.
 *  * **A final refusal is final.** A 404 or an undecodable stream is the track's own problem, and
 *    re-asking with growing delays only delays the honest answer.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SonoraLoadPolicy : DefaultLoadErrorHandlingPolicy(MIN_RETRIES) {

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val exception = info.exception
        val status = (exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when (SonoraStream.trouble(exception.toString(), status)) {
            // An expired signature is renewed by the data source; give it the next read now.
            StreamTrouble.EXPIRED -> 0L
            // The wire, the provider or the quota. All worth re-asking on Sonora's own ladder.
            StreamTrouble.OFFLINE, StreamTrouble.SLOW, StreamTrouble.BUSY ->
                SonoraStream.retryDelayMs(info.errorCount - 1)
            // A blocked network does not become unblocked mid-retry, and a dead track stays dead.
            // Hand both to the queue, which is the only layer that may change what plays.
            StreamTrouble.BLOCKED, StreamTrouble.TRACK -> C.TIME_UNSET
        }
    }

    /**
     * Never blacklist and never substitute. Returning `null` is media3's "no fallback": the error
     * goes to [PlaybackService], which holds the queue or advances it deliberately.
     *
     * This is the fix for a skip that carries no error at all. `LoadErrorRecoveryAction` is not
     * consulted unless a selection is returned here, so refusing here is what makes every failure
     * visible to the app layer.
     */
    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? = null

    /** Plenty of rope inside the retry window, and one budget for every data type. */
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = MIN_RETRIES

    private companion object {
        const val MIN_RETRIES = 10
    }
}
