package app.trosic.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.trosic.core.stream.SonoraStream
import app.trosic.core.stream.StreamFailure

/**
 * Media3's inner ladder, matching Sonora's `ranged.rs`.
 *
 * The localhost proxy now resumes a dropped range and renews an expired URL inside one response,
 * so most failures never reach this class. For the ones that do - a process restart between
 * requests, a proxy that was briefly stopped - retry here before `onPlayerError` can decide to
 * change tracks. A final refusal is still final; it should not spin through the queue.
 */
internal class SonoraLoadPolicy : DefaultLoadErrorHandlingPolicy(MIN_RETRIES) {

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val exception = info.exception
        val status = (exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when {
            status != null -> when (SonoraStream.classifyStatus(status)) {
                // An expired URL is renewed by the proxy; give it the next read immediately.
                StreamFailure.EXPIRED -> 0L
                StreamFailure.PASSING -> SonoraStream.retryDelayMs(info.errorCount - 1)
                StreamFailure.FINAL -> C.TIME_UNSET
            }
            SonoraStream.classifyMessage(exception.toString()) == StreamFailure.PASSING ->
                SonoraStream.retryDelayMs(info.errorCount - 1)
            else -> C.TIME_UNSET
        }
    }

    private companion object {
        const val MIN_RETRIES = 10
    }
}
