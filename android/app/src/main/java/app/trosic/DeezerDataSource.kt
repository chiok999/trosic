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
import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.planQualityCap
import app.trosic.core.stream.ByteSource
import app.trosic.core.stream.ChunkAlignment
import app.trosic.core.stream.ChunkedDecryptingStream
import app.trosic.core.stream.DeezerStreamUri
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * What the CDN answered with, before any decryption.
 *
 * [quality] is the quality that was *served*, which is not necessarily the one asked for: the
 * resolver walks the ladder, so a FLAC request on a non-premium account comes back as MP3 128.
 * The quality chip on the player screen has to show the truth, not the setting.
 */
data class ResolvedStream(val url: String, val encrypted: Boolean, val quality: Int = 0)

/** Turns a `trosic-stream://` URI into a CDN URL. Exists so tests and P4 can replace [Deezer]. */
interface StreamUrlResolver {
    /** @throws IOException when the track has no playable quality left. */
    fun resolve(uri: DeezerStreamUri): ResolvedStream

    /**
     * The signed URL expired mid-stream. Implementations that cache resolutions must discard
     * the stale entry; the default covers a resolver that always fetches.
     */
    fun renew(uri: DeezerStreamUri): ResolvedStream = resolve(uri)
}

/**
 * The [StreamUrlResolver] backed by the existing Java [Deezer] client.
 *
 * This is the same call `StreamServer` made per request: `QualityInfo` walks the quality ladder
 * (9 -> 3 -> 1), then falls back to Deezer's own suggested track id, and records whether the
 * answer is encrypted. Keeping it here means the fallback logic is not duplicated while the
 * API client is still Java; P4 moves it to `:core:api` with the rest of the network layer.
 */
class DeezerUrlResolver(private val api: DeezerApi) : StreamUrlResolver {

    private val logger = DownloadLog()
    private val deezer = Deezer().also { it.init(logger, api.arl.orEmpty()) }

    /**
     * A signed CDN URL answers every seek in a track, so resolving it again on each one costs a
     * full get_url ladder. Cache by the whole URI (it carries id, tokens and quality) and renew
     * only when the CDN says the URL has expired.
     */
    private val resolvedCache = LinkedHashMap<String, ResolvedStream>()

    @Synchronized
    override fun resolve(uri: DeezerStreamUri): ResolvedStream {
        val key = uri.toUriString()
        resolvedCache[key]?.let { return it }
        val fresh = resolveFresh(uri)
        resolvedCache[key] = fresh
        return fresh
    }

    @Synchronized
    override fun renew(uri: DeezerStreamUri): ResolvedStream {
        val key = uri.toUriString()
        resolvedCache.remove(key)
        val fresh = resolveFresh(uri)
        resolvedCache[key] = fresh
        return fresh
    }

    private fun resolveFresh(uri: DeezerStreamUri): ResolvedStream {
        // media3 can resolve several tracks in parallel; the Java client underneath holds five
        // mutable session fields. adoptSession writes them non-atomically, so resolves have to
        // be serialized or two loaders can read a half-updated session.
        // Borrow the app's one authorized session rather than opening a second one. Read fresh
        // on every resolve: the ARL can rotate mid-session and the CSRF token is refreshed by
        // the browse client, and a stale copy here surfaces as a CSRF error rather than
        // anything that names the real cause.
        deezer.adoptSession(api.arl, api.sid, api.token, api.licenseToken)
        // The account decides the ceiling, the user only decides where on the ladder to start.
        // Asking above the plan just wastes a get_url round trip on a format Deezer will refuse.
        val requested = if (uri.quality > 0) uri.quality else 1
        val capped = minOf(requested, planQualityCap(api.planIndex)).coerceAtLeast(1)
        val info = Deezer.QualityInfo(
            capped,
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
}

/**
 * Where the resolver for native playback lives.
 *
 * [attach] is synchronous and does no network: it hands the resolver the shared [DeezerApi],
 * which authorizes when the browse tree first needs it. There is no priming window to lose a
 * request in, and no second handshake to retire the first client's CSRF token.
 *
 * It used to authorize its own client on a worker thread and be primed from the Dart side. That
 * caller went away with the Flutter app, and nothing replaced it - so the resolver was never
 * installed and every stream failed with "Trosic could not resolve this stream", which the player shows
 * as a spinner that never stops. This is what makes it reachable from native code.
 */
object DeezerStreaming {

    enum class State { idle, ready }

    @Volatile
    var resolver: StreamUrlResolver? = null
        private set

    @Volatile
    var state: State = State.idle
        private set

    /**
     * Points playback at the app's shared, authorized Deezer session.
     *
     * Idempotent: the activity and the service both call it, in whichever order the platform
     * happens to start them. Neither owns the session, so neither may replace the resolver the
     * other installed with a different client.
     */
    fun attach(api: DeezerApi) {
        if (resolver != null) return
        resolver = DeezerUrlResolver(api)
        state = State.ready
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
private data class OpenedSource(
    val source: HttpDataSource,
    val length: Long,
    val resolved: ResolvedStream,
)

class DeezerDataSource(
    private val httpFactory: HttpDataSource.Factory,
    private val resolver: StreamUrlResolver,
    /** Sealed, pre-decryption cache. Null disables instant replay of recent tracks. */
    private val vault: SealedStreamCache? = null,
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

        // A signed URL can expire between a seek and the next range request. Renewing is bounded:
        // 403/410 asks the resolver for a fresh URL at most three times, other failures go
        // straight to media3 so its own backoff policy can own them.
        var openedSource: OpenedSource? = null
        var cacheEntry: File? = null
        var resolved: ResolvedStream? = null
        var cached: ByteArray? = null
        var renewals = 0
        while (openedSource == null && cached == null) {
            if (resolved == null) {
                resolved = try {
                    if (renewals == 0) resolver.resolve(parsed) else resolver.renew(parsed)
                } catch (e: IOException) {
                    throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
                }
            }
            val current = resolved!!
            // Check the sealed cache before opening the CDN connection. Resolving the signed
            // URL still costs one get_url call, but a replay never downloads the same bytes.
            if (renewals == 0 && current.encrypted && vault != null) {
                val entry = vault.fileFor(parsed.trackId, StreamInfoLog.formatFor(current.quality))
                cached = vault.read(entry)
                cacheEntry = entry
                if (cached != null) break
            }
            openedSource = try {
                openSource(dataSpec, parsed, current)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if ((e.responseCode == 403 || e.responseCode == 410) && renewals < MAX_URL_RENEWALS) {
                    renewals++
                    resolved = null
                    null
                } else {
                    throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
                }
            } catch (e: HttpDataSource.HttpDataSourceException) {
                throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
            }
        }
        val result = openedSource
        val served = resolved!!
        val source = result?.source
        val alignment = ChunkAlignment.of(dataSpec.position)
        val skip = if (served.encrypted) alignment.skipBytes else 0
        val upstreamPosition = if (served.encrypted) alignment.alignedPosition else dataSpec.position

        // A sealed hit is already the bytes the CDN sent, so it is served from memory and
        // decrypted exactly as if it had just come off the network. Nothing plaintext is stored.
        val sourceLength = when {
            cached != null -> (cached.size - upstreamPosition).coerceAtLeast(0L)
            else -> result?.length ?: C.LENGTH_UNSET.toLong()
        }
        // Only a whole-file, from-the-start request can populate the cache. A range is a
        // fragment and must never become a "complete" entry that later plays short.
        val partial = cacheEntry?.let { File(it.parentFile, "${it.name}.${System.nanoTime()}.part") }
        val cacheWriter = if (cached == null && vault != null && cacheEntry != null &&
            upstreamPosition == 0L && dataSpec.length == C.LENGTH_UNSET.toLong()
        ) {
            partial
        } else null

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
            StreamInfoLog.recordStream(parsed.trackId, served.quality, upstreamPosition + sourceLength)
        }

        stream = if (served.encrypted) {
            val bytes = if (cached != null) {
                ByteArrayByteSource(cached, upstreamPosition)
            } else {
                val upstream = ByteSourceAdapter(source!!)
                if (cacheWriter != null) TeeByteSource(upstream, cacheWriter, vault!!, cacheEntry!!, parsed.trackId) else upstream
            }
            ChunkedDecryptingStream(
                bytes,
                DeezerCrypto.trackKey(parsed.streamTrackId),
                alignment,
                available,
            )
        } else {
            cacheWriter?.delete()
            InputStreamPassthrough(source!!)
        }

        uri = dataSpec.uri
        currentSpec = dataSpec
        opened = true
        listeners.forEach { it.onTransferStart(this, dataSpec, /* isNetwork = */ true) }
        return available
    }

    private fun openSource(
        dataSpec: DataSpec,
        parsed: DeezerStreamUri,
        resolved: ResolvedStream,
    ): OpenedSource {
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
        val length = try {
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
            throw e
        }
        return OpenedSource(source, length, resolved)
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
        private val vault: SealedStreamCache? = null,
    ) : DataSource.Factory {
        // Resolved lazily so the Android KeyStore is not touched on the main thread at
        // construction time (and never in a JVM unit test that supplies its own cache).
        private val streamVault: SealedStreamCache by lazy { vault ?: SealedStreamCache.get(context) }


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
                resolverProvider()?.let { DeezerDataSource(httpFactory, it, streamVault) } ?: UnresolvedDataSource()
        }
    }

    /** Only reachable if a `trosic-stream://` URI appears before P3 wires the resolver. */
    private class UnresolvedDataSource : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long = throw DataSourceException(
            IllegalStateException("Trosic could not resolve this stream"),
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        )
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    /** Serves cached ciphertext from memory, starting at the aligned upstream position. */
    private class ByteArrayByteSource(bytes: ByteArray, position: Long) : ByteSource {
        private val data = bytes
        private var cursor = position.coerceAtLeast(0L).coerceAtMost(data.size.toLong())

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (cursor >= data.size) return -1
            val count = minOf(length.toLong(), data.size - cursor).toInt()
            System.arraycopy(data, cursor.toInt(), buffer, offset, count)
            cursor += count
            return count
        }

        override fun close() = Unit
    }

    /**
     * Tees the raw (still encrypted) bytes into a temporary file and seals it on a clean EOF.
     * A paused or abandoned stream never becomes a cache entry: the temp file is deleted on
     * close unless the upstream really reached the end.
     */
    private class TeeByteSource(
        private val delegate: ByteSource,
        private val partial: File,
        private val vault: SealedStreamCache,
        private val entry: File,
        private val trackId: String,
    ) : ByteSource {
        private val output = partial.outputStream()
        private var complete = false

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = delegate.read(buffer, offset, length)
            if (read > 0) output.write(buffer, offset, read)
            if (read < 0 && !complete) {
                complete = true
                runCatching {
                    output.close()
                    vault.write(entry, partial, SealedStreamCache.Facts(effectiveId = trackId))
                }
                partial.delete()
            }
            return read
        }

        override fun close() {
            delegate.close()
            runCatching { output.close() }
            if (!complete) partial.delete()
        }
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
            app.trosic.core.deezer.DeezerUserAgent.VALUE
        private const val MAX_URL_RENEWALS = 3
    }
}
