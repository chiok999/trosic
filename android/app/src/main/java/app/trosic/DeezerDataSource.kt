package app.trosic

import androidx.core.net.toUri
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
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.stream.ByteSource
import app.trosic.core.stream.ChunkAlignment
import app.trosic.core.stream.ChunkedDecryptingStream
import app.trosic.core.stream.DeezerStreamUri
import app.trosic.core.stream.SonoraStream
import app.trosic.core.stream.StreamFailure
import java.io.IOException
import java.io.InputStream

/**
 * What the CDN answered with, before any decryption.
 *
 * [quality] is the quality that was *served*, which is not necessarily the one asked for: the
 * resolver walks the ladder, so a FLAC request on a non-premium account comes back as MP3 128.
 * The quality chip on the player screen has to show the truth, not the setting.
 */
data class ResolvedStream(
    val url: String,
    val encrypted: Boolean,
    val quality: Int = 0,
    /** The id the CDN actually serves. Deezer's FALLBACK can differ from the requested id. */
    val effectiveTrackId: String,
    /**
     * The format the broker licensed, e.g. `MP3_320`, or null when the resolver did not say.
     *
     * This, not the requested setting, is what the stream vault keys on: a listener who
     * lowers their quality mid-library must not be served a cached copy at the old one.
     */
    val format: String? = null,
)

/** Turns a `trosic-stream://` URI into a CDN URL. Exists so tests and P4 can replace [Deezer]. */
interface StreamUrlResolver {
    /** @throws IOException when the track has no playable quality left. */
    fun resolve(uri: DeezerStreamUri): ResolvedStream

    /**
     * The signed URL expired mid-stream. Implementations that cache resolutions must discard
     * the stale entry; the default covers a resolver that always fetches.
     */
    fun renew(uri: DeezerStreamUri): ResolvedStream = resolve(uri)

    /**
     * Renews the exact representation already being read. Implementations should pin format and
     * effective track id; the default keeps older resolvers source-compatible, while the data
     * source still rejects any changed representation before splicing bytes.
     */
    fun renew(uri: DeezerStreamUri, current: ResolvedStream): ResolvedStream = renew(uri)
}

/** True only when two signed URLs name the same byte representation. */
internal fun sameStreamRepresentation(current: ResolvedStream, fresh: ResolvedStream): Boolean =
    current.effectiveTrackId == fresh.effectiveTrackId &&
        current.encrypted == fresh.encrypted &&
        current.quality == fresh.quality &&
        current.format != null && current.format == fresh.format

/** Unknown length ends normally; a known length ends normally only after all expected bytes. */
internal fun isCleanStreamEof(expectedLength: Long, delivered: Long): Boolean =
    expectedLength == C.LENGTH_UNSET.toLong() || delivered >= expectedLength

/** Cipher reads are bounded after decryption, never at an arbitrary HTTP range boundary. */
internal fun upstreamLengthFor(encrypted: Boolean, requestedLength: Long): Long =
    if (encrypted) C.LENGTH_UNSET.toLong() else requestedLength

/**
 * The [StreamUrlResolver] backed by the existing Java [Deezer] client.
 *
 * `QualityInfo` walks the format ladder (FLAC_24, FLAC, MP3_320, MP3_128, capped by the
 * account's plan), then falls back to Deezer's own suggested track id, and records both which
 * format won and whether the answer is encrypted. Keeping it here means the fallback logic is
 * not duplicated while the API client is still Java; a later move takes it to `:core:api`
 * with the rest of the network layer.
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

    @Synchronized
    override fun renew(uri: DeezerStreamUri, current: ResolvedStream): ResolvedStream {
        val format = current.format
            ?: throw IOException("cannot safely renew a stream without its served format")
        val key = uri.toUriString()
        resolvedCache.remove(key)
        val fresh = resolveFresh(uri, requiredFormat = format)
        resolvedCache[key] = fresh
        return fresh
    }

    private fun resolveFresh(uri: DeezerStreamUri, requiredFormat: String? = null): ResolvedStream {
        // media3 can resolve several tracks in parallel; the Java client underneath holds five
        // mutable session fields. adoptSession writes them non-atomically, so resolves have to
        // be serialized or two loaders can read a half-updated session.
        // Borrow the app's one authorized session rather than opening a second one. Read fresh
        // on every resolve: the ARL can rotate mid-session and the CSRF token is refreshed by
        // the browse client, and a stale copy here surfaces as a CSRF error rather than
        // anything that names the real cause.
        deezer.adoptSession(api.arl, api.sid, api.token, api.licenseToken)
        // The account decides the ceiling, the listener only decides where on the ladder to
        // start. The plan index is passed straight through as the FORMATS index rather than
        // being folded into a 9/3/1 number first: that translation is what made FLAC_24
        // unreachable, so a lossless account never asked for it.
        val requested = if (uri.quality > 0) uri.quality else SettingsFile.QUALITY_ASK
        val info = Deezer.QualityInfo(
            requested,
            uri.streamTrackId,
            uri.trackToken,
            uri.md5Origin,
            uri.mediaVersion,
            api.planIndex,
            logger,
            requiredFormat,
        )
        val url = info.fallback(deezer)
            ?: throw IOException("no playable quality for track ${uri.trackId}")
        return ResolvedStream(url, info.encrypted, info.quality, info.trackId, info.format)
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
 * Sonora's Option A: the player opens `trosic-stream://track?…`, this source resolves the
 * signed URL, asks the CDN for a chunk-aligned range, decrypts each stripe inline and retries
 * a dropped range from the first missing byte. [ChunkAlignment] and [ChunkedDecryptingStream]
 * own the byte arithmetic so it is covered by JVM tests.
 *
 * Everything that is not ours - `file://` for downloaded tracks, `https://` for podcast and
 * show URLs - is routed to media3's stock data source by [SchemeDispatchDataSource].
 */
private data class OpenedSource(
    val source: HttpDataSource,
    val length: Long,
    val resolved: ResolvedStream,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DeezerDataSource(
    private val httpFactory: HttpDataSource.Factory,
    private val resolver: StreamUrlResolver,
    /** Dynamic music-mode policy; Local Music may never resolve/fetch a Deezer stream. */
    private val allowNetwork: () -> Boolean = { true },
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

        // Local Music mode never resolves or fetches a Deezer stream. Tracks kept as plain
        // files never reach this source at all: they play through the ordinary content://
        // data source, so a trosic-stream:// URI here in that mode has no legal source.
        if (!allowNetwork()) {
            throw DataSourceException(
                IOException("Deezer playback is unavailable in this music mode"),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            )
        }
        val served = try {
            resolver.resolve(parsed)
        } catch (e: IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        val alignment = ChunkAlignment.of(dataSpec.position)
        val skip = if (served.encrypted) alignment.skipBytes else 0
        val upstreamPosition = if (served.encrypted) alignment.alignedPosition else dataSpec.position
        // The caller's bound is a plaintext bound, not an upstream cipher-range boundary. Keep
        // encrypted reads open through the end of the response so the decryptor can obtain a whole
        // 2048-byte block (or the real file tail) before deciding what bytes to expose.
        val upstreamLength = upstreamLengthFor(served.encrypted, dataSpec.length)

        // This is Sonora's ranged reader: one signed URL until the CDN refuses it, then a
        // bounded renewal, and every dropped read resumes at the first missing byte. It lives
        // below the player, so a hiccup never becomes a track change.
        val network = ResumingByteSource(parsed, served, upstreamPosition, upstreamLength, allowNetwork)
        val sourceLength = network.open()

        val available = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            sourceLength == C.LENGTH_UNSET.toLong() -> ChunkedDecryptingStream.UNKNOWN_LENGTH
            else -> (sourceLength - skip).coerceAtLeast(0L)
        }

        if (sourceLength != C.LENGTH_UNSET.toLong()) {
            StreamInfoLog.recordStream(parsed.trackId, served.format, served.quality, upstreamPosition + sourceLength)
        }

        stream = if (served.encrypted) {
            // The key belongs to the id Deezer actually served, not the one the UI asked for.
            ChunkedDecryptingStream(
                network,
                DeezerCrypto.trackKey(served.effectiveTrackId),
                alignment,
                available,
            )
        } else {
            ByteSourceInputStream(network)
        }

        uri = dataSpec.uri
        currentSpec = dataSpec
        opened = true
        listeners.forEach { it.onTransferStart(this, dataSpec, /* isNetwork = */ true) }
        return available
    }

    /**
     * Sonora's `ranged.rs`, as a media3 [ByteSource].
     *
     * The CDN is asked for one range at a time. A dropped read reopens at `position + delivered`
     * with 500 ms → 8 s doubling inside a 45 s window; a 403/410 renews the signed URL at most
     * three times. A renewal that changes the effective id is refused rather than spliced -
     * the decryption key would belong to a different recording.
     */
    private inner class ResumingByteSource(
        private val parsed: DeezerStreamUri,
        initial: ResolvedStream,
        private val position: Long,
        private val wantedLength: Long,
        private val networkAllowed: () -> Boolean,
    ) : ByteSource {
        private var current = initial
        private val initialEffectiveId = initial.effectiveTrackId
        private var source: HttpDataSource? = null
        private var delivered = 0L
        private var expected = wantedLength
        private var responseRemaining = C.LENGTH_UNSET.toLong()
        private var firstFailureNanos = Long.MIN_VALUE
        private var failureIndex = 0
        private var renewals = 0

        /** Opens the first range and returns how many cipher bytes this download will deliver. */
        fun open(): Long {
            connect()
            return expected
        }

        private fun connect() {
            if (!networkAllowed()) throw IOException("Deezer streaming is disabled in Local Music mode")
            while (true) {
                closeSource()
                val next = httpFactory.createDataSource()
                listeners.forEach(next::addTransferListener)
                try {
                    val at = position + delivered
                    val ask = if (expected == C.LENGTH_UNSET.toLong()) {
                        C.LENGTH_UNSET.toLong()
                    } else {
                        expected - delivered
                    }
                    responseRemaining = next.open(
                        DataSpec.Builder()
                            .setUri(current.url.toUri())
                            .setPosition(at)
                            .setLength(ask)
                            .build(),
                    )
                    if (expected == C.LENGTH_UNSET.toLong() && responseRemaining >= 0) {
                        // `expected` counts from `position`, but this response starts at
                        // position + delivered. Adding the bytes already handed over keeps the
                        // two on the same scale; without it a reconnect after a partial read
                        // shrinks the track by 2 x delivered and the song ends early.
                        expected = responseRemaining + delivered
                    }
                    source = next
                    http = next
                    return
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    next.close()
                    when (SonoraStream.classifyStatus(e.responseCode)) {
                        StreamFailure.EXPIRED -> {
                            renewOrThrow()
                            continue
                        }
                        StreamFailure.PASSING -> {
                            retryOrThrow(e)
                            continue
                        }
                        StreamFailure.FINAL -> throw IOException(
                            "cdn refused the stream with ${e.responseCode}",
                            e,
                        )
                    }
                } catch (e: IOException) {
                    next.close()
                    retryOrThrow(e)
                }
            }
        }

        private fun renewOrThrow() {
            if (!networkAllowed()) throw IOException("Deezer streaming is disabled in Local Music mode")
            if (renewals >= SonoraStream.RENEWALS) {
                throw IOException("cdn keeps refusing the signed url")
            }
            val fresh = resolver.renew(parsed, current)
            if (fresh.effectiveTrackId != initialEffectiveId) {
                throw IOException("stream source changed during renewal; refusing to splice")
            }
            if (!sameStreamRepresentation(current, fresh)) {
                throw IOException("stream representation changed during renewal; refusing to splice")
            }
            current = fresh
            renewals++
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!networkAllowed()) throw IOException("Deezer streaming is disabled in Local Music mode")
            if (length == 0) return 0
            while (true) {
                val left = if (expected == C.LENGTH_UNSET.toLong()) {
                    Long.MAX_VALUE
                } else {
                    expected - delivered
                }
                if (left <= 0) return -1
                if (source == null) connect()
                val active = source ?: return -1
                val inResponse = if (responseRemaining >= 0) responseRemaining else Long.MAX_VALUE
                val want = minOf(length.toLong(), left, inResponse)
                if (want <= 0) {
                    closeSource()
                    firstFailureNanos = Long.MIN_VALUE
                    failureIndex = 0
                    continue
                }

                var idle = 0
                while (true) {
                    var failure: IOException? = null
                    var read = 0
                    try {
                        read = active.read(buffer, offset, want.toInt())
                    } catch (e: HttpDataSource.InvalidResponseCodeException) {
                        if (SonoraStream.classifyStatus(e.responseCode) == StreamFailure.EXPIRED) {
                            renewOrThrow()
                            failure = e
                        } else {
                            failure = IOException("cdn answered ${e.responseCode}", e)
                        }
                    } catch (e: IOException) {
                        failure = e
                    }
                    if (read > 0) {
                        delivered += read
                        if (responseRemaining >= 0) responseRemaining -= read
                        if (responseRemaining == 0L) closeSource()
                        return read
                    }
                    if (read == 0) {
                        if (++idle > 1000) failure = IOException("cdn stream stalled")
                        else {
                            Thread.sleep(1)
                            continue
                        }
                    }
                    closeSource()
                    if (read == C.RESULT_END_OF_INPUT && isCleanStreamEof(expected, delivered)) return -1
                    if (failure == null && read == C.RESULT_END_OF_INPUT) {
                        failure = IOException(
                            "cdn stream ended ${left} bytes early",
                        )
                    }
                    retryOrThrow(failure ?: IOException("cdn stream stalled"))
                    break
                }
            }
        }

        private fun retryOrThrow(error: IOException) {
            if (firstFailureNanos == Long.MIN_VALUE) firstFailureNanos = System.nanoTime()
            if (SonoraStream.windowExpired(firstFailureNanos, System.nanoTime())) throw error
            Thread.sleep(SonoraStream.retryDelayMs(failureIndex++))
        }

        private fun closeSource() {
            source?.close()
            source = null
        }

        override fun close() {
            closeSource()
        }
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
        private val allowNetwork: () -> Boolean = { true },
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

        private val ordinary = DefaultDataSource.Factory(context)

        private val deezer = DataSource.Factory {
            resolverProvider()?.let { DeezerDataSource(httpFactory, it, allowNetwork) }
                ?: UnresolvedDataSource()
        }

        /**
         * Scheme dispatch, not a catch-all base: `trosic-stream://` goes to the decrypting
         * source and every other URI goes to media3's stock source. Installing the Deezer
         * source as the *base* of DefaultDataSource.Factory routed http URLs into it and
         * caused `IllegalArgumentException: http://… is not a trosic-stream:// URI`.
         */
        override fun createDataSource(): DataSource = SchemeDispatchDataSource(ordinary, deezer)

        /** The one place a decoder is installed into a player. */
        fun mediaSourceFactory(): DefaultMediaSourceFactory = DefaultMediaSourceFactory(this)
    }

    /**
 * Routes by URI scheme. The Deezer source understands exactly one scheme and must never be
 * installed as the base of media3's DefaultDataSource, because that base sees every unknown URI -
 * including ordinary http URLs - and used to reject them with "is not a trosic-stream:// URI".
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SchemeDispatchDataSource(
    ordinaryFactory: DataSource.Factory,
    deezerFactory: DataSource.Factory,
) : DataSource {
    private val ordinary = ordinaryFactory.createDataSource()
    private val deezer = deezerFactory.createDataSource()
    private var active: DataSource = ordinary

    override fun addTransferListener(transferListener: TransferListener) {
        ordinary.addTransferListener(transferListener)
        deezer.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        active = if (DeezerStreamUri.isDeezerStream(dataSpec.uri.toString())) deezer else ordinary
        return active.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active.read(buffer, offset, length)

    override fun getUri(): Uri? = active.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

    override fun close() {
        try {
            ordinary.close()
        } finally {
            deezer.close()
        }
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

    /** Turns the retrying byte source into an InputStream for tracks that are not encrypted. */
    private class ByteSourceInputStream(private val source: ByteSource) : InputStream() {
        private val one = ByteArray(1)

        override fun read(): Int = read(one, 0, 1).let { if (it == -1) -1 else one[0].toInt() and 0xFF }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            if (length == 0) 0 else source.read(buffer, offset, length)
        override fun close() = source.close()
    }

    companion object {
        /** One browser identity for every Deezer host. */
        private const val USER_AGENT =
            app.trosic.core.deezer.DeezerUserAgent.VALUE
        private const val MAX_URL_RENEWALS = 3
    }
}
