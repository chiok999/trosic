package app.trosic

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.trosic.core.crypto.DeezerCrypto
import app.trosic.core.stream.ByteSource
import app.trosic.core.stream.ChunkAlignment
import app.trosic.core.stream.ChunkedDecryptingStream
import app.trosic.core.stream.DeezerStreamUri
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors

/**
 * What the CDN answered with, before any decryption.
 *
 * [quality] is the quality that was *served*, which is not necessarily the one asked for: the
 * resolver walks the ladder, so a FLAC request on a non-premium account comes back as MP3 128.
 * The quality chip on the player screen has to show the truth, not the setting.
 */
data class ResolvedStream(val url: String, val encrypted: Boolean, val quality: Int = 0)

/** Turns a `trosic-stream://` URI into a CDN URL. Exists so tests and P4 can replace [Deezer]. */
fun interface StreamUrlResolver {
    /** @throws IOException when the track has no playable quality left. */
    fun resolve(uri: DeezerStreamUri): ResolvedStream
}

/**
 * The [StreamUrlResolver] backed by the existing Java [Deezer] client.
 *
 * This is the same call `StreamServer` made per request: `QualityInfo` walks the quality ladder
 * (9 -> 3 -> 1), then falls back to Deezer's own suggested track id, and records whether the
 * answer is encrypted. Keeping it here means the fallback logic is not duplicated while the
 * API client is still Java; P4 moves it to `:core:api` with the rest of the network layer.
 */
class DeezerUrlResolver(private val deezer: Deezer, private val logger: DownloadLog) : StreamUrlResolver {

    override fun resolve(uri: DeezerStreamUri): ResolvedStream {
        val info = Deezer.QualityInfo(
            uri.quality,
            uri.streamTrackId,
            uri.trackToken,
            uri.md5Origin,
            uri.mediaVersion,
            logger,
        )
        val url = info.fallback(deezer)
            ?: throw IOException("no playable quality for track ${uri.trackId}")
        return ResolvedStream(url, info.encrypted, info.quality)
    }

    companion object {
        /** Builds an authorized client. Network, so call it off the main thread. */
        fun authorized(arl: String): DeezerUrlResolver {
            val logger = DownloadLog()
            val deezer = Deezer()
            deezer.init(logger, arl)
            deezer.authorize()
            return DeezerUrlResolver(deezer, logger)
        }
    }
}

/**
 * Where the resolver for native playback lives, primed once the Dart side hands over the ARL.
 *
 * `authorize()` is a network call, so it runs on its own thread; a request that arrives before
 * it finishes simply sees a null resolver. The state is exposed to Dart because a failed
 * authorization is indistinguishable from "the track does not play" otherwise, and that costs
 * a device round trip to discover.
 */
object DeezerStreaming {

    enum class State { idle, priming, ready, failed }

    @Volatile
    var resolver: StreamUrlResolver? = null
        private set

    @Volatile
    var state: State = State.idle
        private set

    @Volatile
    var error: String? = null
        private set

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "trosic-streaming").apply { isDaemon = true }
    }

    /** The ARL last primed, so repeated `startServer` calls do not re-authorize. */
    @Volatile
    private var primedFor: String? = null

    fun prime(arl: String?) {
        if (arl.isNullOrEmpty()) {
            state = State.failed
            error = "no arl"
            return
        }
        if (primedFor == arl && (state == State.ready || state == State.priming)) return
        primedFor = arl
        state = State.priming
        error = null
        worker.execute {
            try {
                resolver = DeezerUrlResolver.authorized(arl)
                state = State.ready
            } catch (t: Throwable) {
                resolver = null
                state = State.failed
                error = t.message ?: t.javaClass.simpleName
            }
        }
    }
}

/**
 * Plays a Deezer track straight from the CDN, decrypting as Media3 reads.
 *
 * It replaces the 2048-byte HTTP proxy (`StreamServer` + nanohttpd): instead of an ExoPlayer
 * that fetches `http://localhost:36958/…` from a socket served by us, the player opens
 * `trosic-stream://track?…` and this source resolves the signed URL, asks the CDN for a
 * chunk-aligned range, and hands out plaintext. Seeking is the delicate part and it is not
 * implemented here: [ChunkAlignment] and [ChunkedDecryptingStream] own the arithmetic so it can
 * be unit tested, which is the only way this project verifies anything before a device test.
 *
 * Everything that is not ours - `file://` for downloaded tracks, `https://` for podcast and
 * show URLs - is handled by the [DefaultDataSource] in front of this one.
 */
class DeezerDataSource(
    private val httpFactory: HttpDataSource.Factory,
    private val resolver: StreamUrlResolver,
) : DataSource {

    // BaseDataSource exists for this, but keeps its listener list private and addTransferListener
    // final, so a DataSource that also owns the upstream HTTP source has to keep its own.
    private val listeners = ArrayList<TransferListener>(2)

    private var http: HttpDataSource? = null
    private var stream: InputStream? = null
    private var uri: Uri? = null
    private var currentSpec: DataSpec? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        if (opened) throw IllegalStateException("already open")

        val parsed = DeezerStreamUri.parse(dataSpec.uri.toString())
            ?: throw DataSourceException(
                IllegalArgumentException("${dataSpec.uri} is not a ${DeezerStreamUri.SCHEME} URI"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            )

        listeners.forEach { it.onTransferInitializing(this, dataSpec, /* isNetwork = */ true) }

        val resolved = try {
            resolver.resolve(parsed)
        } catch (e: IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }

        val alignment = ChunkAlignment.of(dataSpec.position)
        val skip = if (resolved.encrypted) alignment.skipBytes else 0
        val upstreamPosition = if (resolved.encrypted) alignment.alignedPosition else dataSpec.position
        val upstreamLength = when {
            !resolved.encrypted -> dataSpec.length
            dataSpec.length == C.LENGTH_UNSET.toLong() -> C.LENGTH_UNSET.toLong()
            else -> dataSpec.length + skip
        }

        val source = httpFactory.createDataSource()
        listeners.forEach(source::addTransferListener)
        http = source

        val sourceLength = try {
            source.open(
                DataSpec.Builder()
                    .setUri(Uri.parse(resolved.url))
                    .setPosition(upstreamPosition)
                    .setLength(upstreamLength)
                    .build(),
            )
        } catch (e: HttpDataSource.HttpDataSourceException) {
            source.close()
            http = null
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }

        // What the caller may read: the extent it asked for, else whatever the CDN says is
        // left from the aligned position, minus the bytes that belonged to before it.
        val available = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            sourceLength == C.LENGTH_UNSET.toLong() -> ChunkedDecryptingStream.UNKNOWN_LENGTH
            else -> (sourceLength - skip).coerceAtLeast(0L)
        }

        // The quality chip on the player screen. `sourceLength` is what is left from the
        // position we asked for, so adding that position back gives the whole file - the same
        // arithmetic the localhost proxy did, and true for a seek as well as for track start.
        if (sourceLength != C.LENGTH_UNSET.toLong()) {
            StreamInfoLog.recordStream(parsed.trackId, resolved.quality, upstreamPosition + sourceLength)
        }

        stream = if (resolved.encrypted) {
            ChunkedDecryptingStream(
                ByteSourceAdapter(source),
                DeezerCrypto.trackKey(parsed.streamTrackId),
                alignment,
                available,
            )
        } else {
            InputStreamPassthrough(source)
        }

        uri = dataSpec.uri
        currentSpec = dataSpec
        opened = true
        listeners.forEach { it.onTransferStart(this, dataSpec, /* isNetwork = */ true) }
        return available
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val body = stream ?: throw IllegalStateException("not open")
        val read = body.read(buffer, offset, length)
        if (read == -1) return C.RESULT_END_OF_INPUT
        currentSpec?.let { spec -> listeners.forEach { it.onBytesTransferred(this, spec, /* isNetwork = */ true, read) } }
        return read
    }

    override fun addTransferListener(transferListener: TransferListener) {
        if (!listeners.contains(transferListener)) listeners.add(transferListener)
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = http?.responseHeaders ?: emptyMap()

    override fun close() {
        val body = stream
        stream = null
        body?.close()

        http?.let { source ->
            try {
                source.close()
            } finally {
                http = null
            }
        }
        val spec = currentSpec
        uri = null
        currentSpec = null
        if (opened) {
            opened = false
            if (spec != null) {
                listeners.forEach { it.onTransferEnd(this, spec, /* isNetwork = */ true) }
            }
        }
    }

    /**
     * Everything Media3 can already open: `file://` for downloaded tracks, `https://` for the
     * show links in podcast episodes, `content://` later. Only `trosic-stream://` reaches
     * [DeezerDataSource], because [DefaultDataSource] delegates unknown schemes to its base.
     */
    class Factory(
        context: Context,
        private val resolverProvider: () -> StreamUrlResolver?,
    ) : DataSource.Factory {

        private val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept-Language" to "*",
                    "Accept" to "*/*",
                ),
            )

        private val delegate = DefaultDataSource.Factory(context, StreamingFactory())

        override fun createDataSource(): DataSource = delegate.createDataSource()

        /** The one place a decoder is installed into a player. */
        fun mediaSourceFactory(): DefaultMediaSourceFactory = DefaultMediaSourceFactory(delegate)

        private inner class StreamingFactory : DataSource.Factory {
            override fun createDataSource(): DataSource =
                resolverProvider()?.let { DeezerDataSource(httpFactory, it) } ?: UnresolvedDataSource()
        }
    }

    /** Only reachable if a `trosic-stream://` URI appears before P3 wires the resolver. */
    private class UnresolvedDataSource : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long = throw DataSourceException(
            IllegalStateException("no Deezer resolver installed"),
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        )
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    private class ByteSourceAdapter(private val source: HttpDataSource) : ByteSource {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            var idle = 0
            while (true) {
                val read = source.read(buffer, offset, length)
                // 0 means "nothing yet" in the media3 contract. A chunk must never be cut short
                // because of it: a short chunk is indistinguishable from the end of the file,
                // and passing ciphertext through as plaintext is an audible glitch.
                if (read != 0) return read
                if (++idle > 1000) throw IOException("upstream stalled for >1s")
                Thread.sleep(1)
            }
        }

        override fun close() = source.close()
    }

    private class InputStreamPassthrough(private val source: HttpDataSource) : InputStream() {
        private val one = ByteArray(1)

        override fun read(): Int = read(one, 0, 1).let { if (it == -1) -1 else one[0].toInt() and 0xFF }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            if (length == 0) 0 else source.read(buffer, offset, length)
        override fun close() = source.close()
    }

    companion object {
        /** Same UA `StreamServer` sent; the CDN is happier with a browser string. */
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/79.0.3945.130 Safari/537.36"
    }
}
