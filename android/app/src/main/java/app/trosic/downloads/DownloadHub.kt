package app.trosic.downloads

import android.content.Context
import app.trosic.DeezerStreaming
import app.trosic.ResolvedStream
import app.trosic.TrosicSession
import app.trosic.core.crypto.DeezerCrypto
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsQuery
import app.trosic.core.lyrics.OkHttpLyricsHttp
import app.trosic.core.stream.DeezerStreamUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * The download queue and its single worker.
 *
 * The UI hands over a [DownloadSpec]; the hub resolves the signed CDN stream, downloads it to
 * a staging file while decrypting chunk by chunk (the same Blowfish-every-third-chunk scheme
 * playback uses), tags it, publishes it into `Music/Trosic` through [MediaStoreWriter], adds
 * a synced-lyrics sidecar when one exists, and records the result in [DownloadRegistry].
 * Downloads run one at a time so progress reporting and the network stay honest.
 *
 * State lives in memory: the queue itself is not persisted, so a process death loses pending
 * downloads (finished ones are safe in the registry and on disk). The foreground
 * [DownloadService] follows [active] to stay alive while work remains.
 */
internal object DownloadHub {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val queue = Channel<DownloadSpec>(Channel.UNLIMITED)
    private val specs = ConcurrentHashMap<String, DownloadSpec>()
    private val running = ConcurrentHashMap<String, Job>()
    private val progressStamps = ConcurrentHashMap<String, Long>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var consumerStarted = false

    private val _active = MutableStateFlow<List<ActiveDownload>>(emptyList())

    /** Live and failed downloads, in queue order. Successful ones leave for the registry. */
    val active: StateFlow<List<ActiveDownload>> = _active.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        DownloadRegistry.init(context)
    }

    /**
     * Queues [spec] for download. Returns false - and queues nothing - when the context was
     * never initialised, the track is already downloaded, or it is already queued/running.
     */
    fun enqueue(spec: DownloadSpec): Boolean {
        val context = appContext ?: return false
        DownloadRegistry.init(context)
        if (DownloadRegistry.entryFor(spec.trackId) != null) return false
        synchronized(lock) {
            if (_active.value.any { it.trackId == spec.trackId }) return false
            specs[spec.trackId] = spec
            _active.value = _active.value + ActiveDownload(
                trackId = spec.trackId,
                title = spec.title,
                artist = spec.artist,
                state = DownloadState.QUEUED,
            )
        }
        DownloadService.start(context)
        queue.trySend(spec)
        ensureConsumer()
        return true
    }

    /** Cancels a queued or running download and removes its staging file. */
    fun cancel(trackId: String) {
        running[trackId]?.cancel()
        synchronized(lock) {
            _active.value = _active.value.filter { it.trackId != trackId }
        }
        specs.remove(trackId)
        progressStamps.remove(trackId)
    }

    /** Re-queues a failed download from the spec kept when it first ran. */
    fun retry(trackId: String) {
        val context = appContext ?: return
        val spec = specs[trackId] ?: return
        synchronized(lock) {
            if (_active.value.any { it.trackId == trackId && it.state != DownloadState.FAILED }) return
            _active.value = _active.value.map {
                if (it.trackId == trackId) {
                    ActiveDownload(spec.trackId, spec.title, spec.artist, DownloadState.QUEUED)
                } else {
                    it
                }
            }
        }
        DownloadService.start(context)
        queue.trySend(spec)
        ensureConsumer()
    }

    /** Deletes a finished download's files and its registry entry. */
    fun deleteDownloaded(trackId: String) {
        val context = appContext ?: return
        val entry = DownloadRegistry.entryFor(trackId) ?: return
        scope.launch {
            MediaStoreWriter.delete(context, entry.uriString)
            MediaStoreWriter.delete(context, entry.lrcUriString)
            DownloadRegistry.remove(entry.trackId)
            specs.remove(entry.trackId)
        }
    }

    private fun ensureConsumer() {
        if (consumerStarted) return
        consumerStarted = true
        scope.launch {
            for (spec in queue) {
                val stillQueued = synchronized(lock) {
                    _active.value.any { it.trackId == spec.trackId }
                }
                if (!stillQueued) continue
                val job = scope.launch { download(spec) }
                running[spec.trackId] = job
                try {
                    job.join()
                } finally {
                    running.remove(spec.trackId)
                }
            }
        }
    }

    private suspend fun download(spec: DownloadSpec) {
        val context = appContext ?: return
        val resolver = DeezerStreaming.resolver
        if (resolver == null) {
            fail(spec, "Playback is not ready yet")
            return
        }
        var staging: File? = null
        try {
            update(spec.trackId) { it.copy(state = DownloadState.DOWNLOADING, error = null) }
            val uri = DeezerStreamUri.parse(spec.streamUriString)
                ?: throw IOException("Bad stream reference")
            val resolved = resolver.resolve(uri)
            val extension = DownloadPaths.audioExtension(
                resolved.format,
                resolved.quality.takeIf { it > 0 } ?: spec.quality,
            )
            val stageFile = File(context.cacheDir, "trosic-dl-${spec.trackId}.$extension")
            staging = stageFile
            runCatching { stageFile.delete() }
            downloadAudio(spec, resolved, stageFile)
            currentCoroutineContext().ensureActive()

            DownloadTags.apply(stageFile, spec, fetchCover(spec))
            currentCoroutineContext().ensureActive()

            val relativePath = DownloadPaths.musicRelativePath(spec.artist, spec.album)
            val displayName = DownloadPaths.audioFileName(spec.title, extension)
            val published = MediaStoreWriter.publishAudio(context, stageFile, relativePath, displayName)

            currentCoroutineContext().ensureActive()
            val lrcUri = fetchLrc(spec)?.let { lrcText ->
                MediaStoreWriter.publishText(
                    context,
                    lrcText,
                    relativePath,
                    DownloadPaths.lrcFileName(spec.title),
                )
            }
            DownloadRegistry.put(
                DownloadedTrack(
                    trackId = spec.trackId,
                    effectiveTrackId = resolved.effectiveTrackId,
                    title = spec.title,
                    artist = spec.artist,
                    album = spec.album,
                    artworkUrl = spec.coverUrl,
                    uriString = published.toString(),
                    lrcUriString = lrcUri?.toString(),
                    fileName = displayName,
                    relativePath = relativePath,
                    sizeBytes = stageFile.length(),
                    quality = spec.quality,
                    format = resolved.format,
                    downloadedAt = System.currentTimeMillis(),
                ),
            )
            removeActive(spec.trackId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            fail(spec, error.message ?: error.javaClass.simpleName)
        } finally {
            progressStamps.remove(spec.trackId)
            runCatching { staging?.delete() }
        }
    }

    private suspend fun downloadAudio(spec: DownloadSpec, resolved: ResolvedStream, dest: File) {
        val connection = (URL(resolved.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        val code = connection.responseCode
        if (code !in 200..299) throw IOException("Download failed (HTTP $code)")
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            dest.outputStream().use { output ->
                if (resolved.encrypted) {
                    copyDecrypting(
                        input,
                        output,
                        DeezerCrypto.trackKey(resolved.effectiveTrackId),
                        spec.trackId,
                        total,
                    )
                } else {
                    copyPlain(input, output, spec.trackId, total)
                }
            }
        }
    }

    private suspend fun copyPlain(
        input: InputStream,
        output: OutputStream,
        trackId: String,
        total: Long,
    ) {
        val buffer = ByteArray(64 * 1024)
        var downloaded = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            currentCoroutineContext().ensureActive()
            output.write(buffer, 0, read)
            downloaded += read
            reportProgress(trackId, downloaded, total)
        }
    }

    /**
     * Mirrors [DeezerCrypto.decryptStream] chunk for chunk - every third full 2048-byte chunk
     * is Blowfish-decrypted, everything else passes through - spelled out so progress and
     * cancellation stay responsive during a long FLAC download. The tested primitives
     * ([DeezerCrypto.decryptChunk], [DeezerCrypto.isEncryptedChunk]) do the actual crypto.
     */
    private suspend fun copyDecrypting(
        input: InputStream,
        output: OutputStream,
        key: ByteArray,
        trackId: String,
        total: Long,
    ) {
        val buffer = ByteArray(DeezerCrypto.CHUNK_SIZE)
        var downloaded = 0L
        var index = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            var read = 0
            while (read < buffer.size) {
                val chunk = input.read(buffer, read, buffer.size - read)
                if (chunk < 0) break
                read += chunk
            }
            if (read <= 0) break
            if (read == DeezerCrypto.CHUNK_SIZE && DeezerCrypto.isEncryptedChunk(index)) {
                output.write(DeezerCrypto.decryptChunk(key, buffer))
            } else {
                output.write(buffer, 0, read)
            }
            downloaded += read
            index++
            reportProgress(trackId, downloaded, total)
        }
    }

    /** Best-effort cover bytes for embedding; null when the artwork cannot be fetched. */
    private fun fetchCover(spec: DownloadSpec): ByteArray? {
        val url = spec.coverUrl?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = COVER_TIMEOUT_MS
                readTimeout = COVER_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            if (connection.responseCode !in 200..299) return@runCatching null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_COVER_BYTES) return@runCatching null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    /** Synced-lyrics sidecar text, or null when no provider has timed lines for this track. */
    private suspend fun fetchLrc(spec: DownloadSpec): String? {
        val hit = runCatching {
            val api = TrosicSession.api
            val lookup = LyricsLookup(
                providers = LyricsLookup.defaultProviders(OkHttpLyricsHttp(), api),
            )
            lookup.best(
                LyricsQuery(
                    title = spec.title.orEmpty(),
                    artist = spec.artist.orEmpty(),
                    album = spec.album,
                    durationMs = spec.durationMs,
                    trackId = spec.trackId,
                ),
            )
        }.getOrElse {
            if (it is CancellationException) throw it
            null
        } ?: return null
        val lines = hit.lines
        if (lines.isEmpty()) return null
        return DownloadPaths.renderLrc(lines, spec.title, spec.artist, spec.album)
    }

    private fun update(trackId: String, transform: (ActiveDownload) -> ActiveDownload) {
        synchronized(lock) {
            _active.value = _active.value.map {
                if (it.trackId == trackId) transform(it) else it
            }
        }
    }

    private fun removeActive(trackId: String) {
        synchronized(lock) {
            _active.value = _active.value.filter { it.trackId != trackId }
        }
    }

    private fun fail(spec: DownloadSpec, message: String) {
        update(spec.trackId) {
            it.copy(state = DownloadState.FAILED, error = message.take(MAX_ERROR_LENGTH))
        }
    }

    /** Progress emits are throttled: the notification and screens sample at a human rate. */
    private fun reportProgress(trackId: String, downloaded: Long, total: Long) {
        val now = System.currentTimeMillis()
        val last = progressStamps[trackId] ?: 0L
        if (now - last < PROGRESS_INTERVAL_MS) return
        progressStamps[trackId] = now
        update(trackId) { it.copy(downloadedBytes = downloaded, totalBytes = total) }
    }

    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val COVER_TIMEOUT_MS = 20_000
    private const val MAX_COVER_BYTES = 5 * 1024 * 1024
    private const val PROGRESS_INTERVAL_MS = 200L
    private const val MAX_ERROR_LENGTH = 180
}
