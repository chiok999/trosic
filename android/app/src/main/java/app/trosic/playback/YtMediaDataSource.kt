package app.trosic.playback

import android.net.Uri
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import app.trosic.youtube.YtMediaRequest

/**
 * The player-side half of a YouTube stream.
 *
 * ## The problem it solves
 *
 * `PlaybackService` installs one `DefaultHttpDataSource.Factory` whose default request
 * properties include **Deezer's** user agent, with `Accept-Encoding` unset. That is right for
 * `trosic-stream://` and wrong for a signed `googlevideo.com` URL:
 *
 * - YouTube's CDN refuses media requests whose user agent disagrees with the client profile
 *   that produced the URL. Sending Deezer's is one of the classes it refuses.
 * - Without `Accept-Encoding: identity` the CDN may answer with a gzip body, and a demuxer
 *   seeking in a compressed stream reads noise.
 * - The extractor sets `requireBoundedRange` when a stream demands bounded ranged reads; a
 *   straight sequential read of such a stream is truncated or refused.
 *
 * Metrolist — which has been observed playing anonymously on a device for a day — builds that
 * request by hand. This class is the same idea expressed as a media3 [DataSource], so it plugs
 * into the existing `SchemeDispatchDataSource` without a second player.
 *
 * ## Why a `BaseDataSource` and not just a configured `DefaultHttpDataSource`
 *
 * `DefaultHttpDataSource` accepts default request properties, which covers the headers. It
 * does not cover enforcing a bounded read: it will happily stream a range-capable stream
 * sequentially. Wrapping it means [shouldReadInChunks] can be honoured as a property of the
 * data source rather than a thing every caller has to remember, and it gives the chunk size a
 * home. The wrapper still delegates every byte of transfer, timeout and redirect handling to
 * media3's implementation, which is far more battle-tested than anything hand-rolled here.
 */
class YtMediaDataSource(
    private val upstream: DataSource,
    private val media: YtMediaRequest,
) : BaseDataSource(/* isNetwork= */ true) {

    private var uri: Uri? = null
    private var bytesRead = 0L

    override fun open(dataSpec: DataSpec): Long {
        val resolved = dataSpec.withRequestHeaders(media)
        uri = resolved.uri
        bytesRead = 0L
        transferInitializing(resolved)
        val length = upstream.open(resolved)
        transferStarted(resolved)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = upstream.read(buffer, offset, length)
        if (read > 0) {
            bytesRead += read
            bytesTransferred(read)
        }
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun close() {
        try {
            upstream.close()
        } finally {
            uri = null
            transferEnded()
        }
    }

    /**
     * Applies the header block, and adds the first chunk's `Range` when the extractor asked
     * for bounded reads.
     *
     * The range is `position .. position + chunk - 1` rather than `position .. end of file`:
     * the CDN throttles long reads, which is the reason the extractor asks for chunks in the
     * first place. `DefaultHttpDataSource` still walks the whole stream by re-opening at the
     * next position, so playback is continuous.
     */
    private fun DataSpec.withRequestHeaders(media: YtMediaRequest): DataSpec {
        val withHeaders = withRequestHeaders(media.resolvedHeaders())
        // DataSpec has no withLength builder; `subrange` changes the position, so set the
        // length on a copy and leave the position alone.
        val length = YtRange.wantedLength(media, position) ?: return withHeaders
        return withHeaders.buildUpon().setLength(length).build()
    }

    /** Builds the data source for one resolved stream. */
    class Factory(
        private val media: YtMediaRequest,
        private val userAgent: String? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            // The upstream carries no default request properties of its own: every header that
            // reaches the CDN comes from `media`, which is the extractor's set. Letting the
            // upstream add a Deezer user agent here would defeat the entire point.
            val http =
                DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
                    .setReadTimeoutMs(READ_TIMEOUT_MS)
                    .setAllowCrossProtocolRedirects(true)
                    .apply { userAgent?.let { setUserAgent(it) } }
                    .createDataSource()
            return YtMediaDataSource(http, media)
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000

        /** True when a URI is a YouTube media URL rather than something the app already handles. */
        fun handles(uri: Uri): Boolean {
            val host = uri.host?.lowercase() ?: return false
            return MEDIA_HOSTS.any { host == it || host.endsWith(".$it") }
        }

        private val MEDIA_HOSTS =
            listOf(
                "googlevideo.com",
                "youtube.com",
                "youtu.be",
                "googleusercontent.com",
            )
    }
}
