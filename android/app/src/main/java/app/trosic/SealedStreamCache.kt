package app.trosic

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import app.trosic.core.deezer.optBoolean
import app.trosic.core.deezer.optInt
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.walk
import android.security.keystore.KeyProperties
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A cache of what the CDN sent, *before* Deezer's Blowfish decryption.
 *
 * The bytes on disk stay in Deezer's own striped format, sealed in AES-GCM chunks. A torn or
 * reordered chunk fails authentication instead of quietly feeding garbage to the decoder, and a
 * broken entry is deleted and re-fetched: one download, never a repeat of the same corruption.
 * Plaintext audio only ever exists in memory on the way to the player.
 *
 * Entry filenames are keyed hashes rather than user-facing song names. The app-private index
 * retains the labels needed by the Downloads screen; the audio bytes themselves stay sealed, and
 * the AEAD key never leaves the Android KeyStore. The name key is install-local and separate from
 * the key that protects the audio.
 */
class SealedStreamCache(
    private val directory: File,
    private val key: SecretKey,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    init {
        // The vault directory is also where a *partial* download is written before it is sealed,
        // and that file is opened by DeezerDataSource before any write() runs. Creating it only
        // in write() meant a fresh install had no directory, so the very first open() threw
        // FileNotFoundException and not one track could play. mkdirs() is idempotent.
        val directoryReady = runCatching { directory.mkdirs() }.getOrDefault(false) || directory.isDirectory
        if (!directoryReady) {
            android.util.Log.w("SealedStreamCache", "Cache directory is not available yet")
        }
        // Once per vault open, so a crash's leftovers are dropped on the next launch rather
        // than sitting there until the budget is next exceeded. Cheap: one listing.
        val sweepResult = runCatching { sweep() }
        if (sweepResult.isFailure) {
            android.util.Log.w("SealedStreamCache", "Cache sweep failed; it will retry next launch", sweepResult.exceptionOrNull())
        }
    }

    data class Facts(
        val effectiveId: String = "",
        val durationMs: Long? = null,
        val lufs: Float? = null,
    ) {
        internal fun json(): String = JsonObject().apply {
            addProperty("effective_id", effectiveId)
            durationMs?.let { addProperty("duration_s", it / 1000.0) }
            lufs?.let { addProperty("lufs", it.toDouble()) }
        }.toString()

        internal companion object {
            fun read(json: String): Facts = try {
                val root = JsonParser.parseString(json).asJsonObject
                Facts(
                    effectiveId = root.optString("effective_id") ?: "",
                    durationMs = root.walk("duration_s")?.takeIf { it.isJsonPrimitive }
                        ?.asJsonPrimitive?.asDouble?.let { (it * 1000).toLong() },
                    lufs = root.walk("lufs")?.takeIf { it.isJsonPrimitive }
                        ?.asJsonPrimitive?.asDouble?.toFloat(),
                )
            } catch (_: Exception) {
                Facts()
            }
        }
    }

    /** The opaque file name for a track and the format Deezer actually served. */
    fun fileFor(trackId: String, format: String): File {
        val mac = Mac.getInstance("HMACSHA256").apply { init(NAME_KEY) }
        val digest = mac.doFinal("$trackId\u0000$format".toByteArray(Charsets.UTF_8))
        return File(directory, digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) })
    }

    /**
     * Seals [source] into one cache entry. Writes a temporary file and renames it, so a process
     * killed mid-write leaves no half entry for the next launch to misread as a hit.
     */
    fun write(entry: File, source: File, facts: Facts = Facts()) {
        directory.mkdirs()
        val temp = File(directory, "${entry.name}.${System.nanoTime()}.tmp")
        try {
            source.inputStream().use { input ->
                temp.outputStream().use { output -> seal(input, output, facts) }
            }
            if (!temp.renameTo(entry)) {
                entry.delete()
                if (!temp.renameTo(entry)) throw IOException("could not install sealed cache entry")
            }
            entry.setLastModified(clock())
        } finally {
            temp.delete()
        }
        // The entry just sealed is never its own eviction victim.
        sweep(keep = entry)
    }

    /**
     * Whether [file] is a partial - a download still arriving, or one a crash left behind.
     *
     * A partial is never a cache entry: it is not counted toward the budget and it is never
     * evicted as if it were music. The reference makes the same distinction by naming
     * (`vault.rs:1431`, a name starting with `.`), because a partial that is counted is a budget
     * spent on bytes that will never play, and a partial that is evicted can be deleted while a
     * track is still being written into it.
     */
    private fun isPartial(file: File): Boolean =
        file.name.endsWith(".part") || file.name.endsWith(".tmp")

    /**
     * Whether [file] is the vault's own bookkeeping rather than music.
     *
     * A leading `.` is metadata, the same convention the reference uses to keep its own files
     * apart from entries (`vault.rs:1431`). Metadata is never counted toward the budget, never
     * evicted and never swept: deleting the index would lose only what makes a kept track
     * playable offline, which is precisely the thing worth keeping.
     */
    private fun isMetadata(file: File): Boolean = file.name.startsWith(".")

    /** The whole entries: the only files that count toward the budget or can be evicted. */
    private fun wholeEntries(): List<File> =
        directory.listFiles()?.filter { it.isFile && !isPartial(it) && !isMetadata(it) } ?: emptyList()

    /**
     * Drops what a crash left half-written, then evicts whole entries down to the budget.
     *
     * Called after every write and once when the vault opens, so a crash's leftovers go on the
     * next launch rather than never. Sonora's `sweep` (`vault.rs:312`) does the same two things
     * in the same order, and for the same reason: a partial is judged by age, not by the size
     * budget, because it is on its way in rather than at rest.
     *
     * @param keep the entry just written, which is never evicted. Without this, a budget smaller
     *     than one track would delete the track that was just fetched and had just played.
     */
    fun sweep(keep: File? = null) {
        val now = clock()
        directory.listFiles()?.forEach { file ->
            if (file.isFile && !isMetadata(file) && isPartial(file) &&
                now - file.lastModified() > ABANDONED_MS
            ) {
                file.delete()
            }
        }
        evict(keep)
    }

    /**
     * Opens an entry, returning the *encrypted* bytes. Null means miss or damage; damage is
     * removed here, which is what makes it cost exactly one re-download.
     */
    fun read(entry: File): ByteArray? {
        if (!entry.isFile) return null
        try {
            val bytes = entry.inputStream().use { input -> unseal(input) }
            entry.setLastModified(clock())
            return bytes
        } catch (_: Exception) {
            entry.delete()
            return null
        }
    }

    fun facts(entry: File): Facts {
        if (!entry.isFile) return Facts()
        return try {
            entry.inputStream().use { input ->
                val magic = ByteArray(MAGIC.size)
                if (input.read(magic) != MAGIC.size || !magic.contentEquals(MAGIC)) return Facts()
                input.readExactly(4) // block tag; not part of the facts document
                val length = ByteBuffer.wrap(input.readExactly(4)).order(ByteOrder.BIG_ENDIAN).int
                Facts.read(input.readExactly(length).toString(Charsets.UTF_8))
            }
        } catch (_: Exception) {
            Facts()
        }
    }

    fun clear() {
        directory.listFiles()?.forEach { it.delete() }
    }

    /**
     * Last-played LRU, using mtime: reading an entry refreshes it.
     *
     * Only whole entries are candidates. [keep] is skipped even when it is the oldest, so the
     * entry that just finished writing survives its own write - otherwise a budget smaller than
     * one track means the cache is emptied every time it is filled.
     */
    @Synchronized
    fun evict(keep: File? = null) {
        val pinnedNames = readIndex().values.filter { it.pinned }.mapTo(mutableSetOf()) { it.name }
        val candidates = wholeEntries().toMutableList()
        var total = candidates.sumOf { it.length() }
        while (total > maxBytes && candidates.isNotEmpty()) {
            val oldest = candidates
                .filter { it.name !in pinnedNames && (keep == null || it.name != keep.name) }
                .minByOrNull { it.lastModified() }
                ?: break
            total -= oldest.length()
            oldest.delete()
            candidates.removeAll { it.name == oldest.name }
        }
    }

    /** What the whole entries take on disk, in bytes - the number the settings screen shows. */
    fun used(): Long = wholeEntries().sumOf { it.length() }

    /** The budget this vault was opened with, for the same readout. */
    fun limit(): Long = maxBytes

    /**
     * What the vault knows about one kept track, enough to open it with no network.
     *
     * [encrypted] is stored as a field so a future plain entry cannot be read as a sealed one by
     * an older build, and so the data source does not have to guess from the format alone.
     */
    data class IndexEntry(
        val name: String,
        val effectiveId: String,
        val encrypted: Boolean = true,
        /** The format Deezer actually served. */
        val format: String? = null,
        /** The URI's requested quality, used to avoid serving a different quality offline. */
        val quality: Int = 0,
        val pinned: Boolean = false,
        val title: String? = null,
        val artist: String? = null,
    )

    data class PinnedTrack(
        val id: String,
        val title: String,
        val artist: String,
        val fileSize: Long,
        val quality: Int,
    )

    private val indexFile: File get() = File(directory, INDEX_NAME)

    @Synchronized
    private fun readIndex(): MutableMap<String, IndexEntry> {
        val text = runCatching { indexFile.readText(Charsets.UTF_8) }.getOrNull() ?: return mutableMapOf()
        val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            ?: return mutableMapOf()
        val index = mutableMapOf<String, IndexEntry>()
        for ((trackId, value) in root.entrySet()) {
            // `object` is a Kotlin keyword and cannot name a local; CI caught that.
            val line = value as? JsonObject ?: continue
            val name = line.optString("name")?.takeIf { it.isNotBlank() } ?: continue
            index[trackId] = IndexEntry(
                name = name,
                effectiveId = line.optString("effectiveId")?.takeIf { it.isNotBlank() } ?: trackId,
                encrypted = line.optBoolean("encrypted") ?: true,
                format = line.optString("format")?.takeIf { it.isNotBlank() },
                quality = line.optInt("quality") ?: 0,
                pinned = line.optBoolean("pinned") ?: false,
                title = line.optString("title")?.takeIf { it.isNotBlank() },
                artist = line.optString("artist")?.takeIf { it.isNotBlank() },
            )
        }
        return index
    }

    /**
     * Writes the index atomically, the way entries are written: a crash leaves the previous
     * index rather than half of one, which would lose every kept track's offline entry at once.
     */
    @Synchronized
    private fun writeIndex(index: Map<String, IndexEntry>) {
        val root = JsonObject()
        for ((trackId, entry) in index) {
            root.add(trackId, JsonObject().apply {
                addProperty("name", entry.name)
                addProperty("effectiveId", entry.effectiveId)
                addProperty("encrypted", entry.encrypted)
                entry.format?.let { addProperty("format", it) }
                addProperty("quality", entry.quality)
                addProperty("pinned", entry.pinned)
                entry.title?.let { addProperty("title", it) }
                entry.artist?.let { addProperty("artist", it) }
            })
        }
        val temp = File(directory, "$INDEX_NAME.${System.nanoTime()}.tmp")
        runCatching {
            temp.writeText(root.toString(), Charsets.UTF_8)
            if (!temp.renameTo(indexFile)) {
                indexFile.delete()
                temp.renameTo(indexFile)
            }
        }.onFailure { temp.delete() }
    }

    /** Records a kept track in the index, so it can be found without a resolve next time. */
    @Synchronized
    fun remember(
        trackId: String,
        entry: File,
        effectiveId: String,
        encrypted: Boolean = true,
        format: String? = null,
        quality: Int = 0,
    ) {
        if (trackId.isBlank()) return
        val index = readIndex()
        val previous = index[trackId]
        index[trackId] = IndexEntry(
            name = entry.name,
            effectiveId = effectiveId,
            encrypted = encrypted,
            format = format,
            quality = quality,
            pinned = previous?.pinned ?: false,
            title = previous?.title,
            artist = previous?.artist,
        )
        writeIndex(index)
    }

    /** Pin a completed cache entry so automatic LRU cleanup never removes a requested download. */
    @Synchronized
    fun pin(trackId: String, title: String, artist: String): Boolean {
        val index = readIndex()
        val entry = index[trackId] ?: return false
        val file = File(directory, entry.name)
        if (!file.isFile || file.length() > maxBytes) return false
        val pinnedBytes = index.values.asSequence()
            .filter { it.pinned && it.name != entry.name }
            .sumOf { File(directory, it.name).takeIf(File::isFile)?.length() ?: 0L }
        if (pinnedBytes + file.length() > maxBytes) return false
        index[trackId] = entry.copy(
            pinned = true,
            title = title.takeIf(String::isNotBlank),
            artist = artist.takeIf(String::isNotBlank),
        )
        writeIndex(index)
        return true
    }

    /** Remove the offline pin and its sealed bytes. */
    @Synchronized
    fun removePinned(trackId: String): Boolean {
        val index = readIndex()
        val entry = index[trackId]?.takeIf { it.pinned } ?: return false
        index.remove(trackId)
        writeIndex(index)
        File(directory, entry.name).delete()
        evict()
        return true
    }

    /** Current user-managed offline items; the playback LRU is deliberately not included. */
    @Synchronized
    fun pinnedTracks(): List<PinnedTrack> = readIndex().mapNotNull { (id, entry) ->
        if (!entry.pinned) return@mapNotNull null
        val file = File(directory, entry.name)
        if (!file.isFile) return@mapNotNull null
        PinnedTrack(id, entry.title ?: "Track $id", entry.artist.orEmpty(), file.length(), entry.quality)
    }.sortedBy { it.title.lowercase() }

    /** Forgets a track, when its entry was deleted or found damaged. */
    @Synchronized
    fun forget(trackId: String) {
        val index = readIndex()
        if (index.remove(trackId) != null) writeIndex(index)
    }

    /** What the vault knows about [trackId] and the file behind it, or null when it has none. */
    @Synchronized
    fun lookup(trackId: String): Pair<IndexEntry, File>? {
        val entry = readIndex()[trackId] ?: return null
        val file = File(directory, entry.name)
        if (!file.isFile) {
            // The index outlived the entry it names - evicted, cleared, or deleted as damaged.
            // Drop the line rather than answer with a file that is not there.
            forget(trackId)
            return null
        }
        return entry to file
    }

    private fun seal(input: InputStream, output: OutputStream, facts: Facts) {
        val blockTag = ByteArray(BLOCK_TAG_BYTES).also { SecureRandom().nextBytes(it) }
        val document = facts.json().toByteArray(Charsets.UTF_8)
        output.write(MAGIC)
        output.write(blockTag)
        output.write(ByteBuffer.allocate(4).putInt(document.size).array())
        output.write(document)

        val buffer = ByteArray(CHUNK_BYTES)
        var index = 0L
        while (true) {
            var read = 0
            while (read < buffer.size) {
                val count = input.read(buffer, read, buffer.size - read)
                if (count < 0) break
                if (count > 0) read += count
            }
            if (read == 0) break
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(index, blockTag)))
            val sealed = cipher.doFinal(buffer, 0, read)
            output.write(ByteBuffer.allocate(4).putInt(sealed.size).array())
            output.write(sealed)
            index++
        }
        // Zero-length terminator: truncation inside the last chunk is caught by GCM, truncation
        // between chunks by this marker. Both delete the entry rather than playing short audio.
        output.write(ByteBuffer.allocate(4).putInt(0).array())
    }

    private fun unseal(input: InputStream): ByteArray {
        val magic = ByteArray(MAGIC.size)
        check(input.read(magic) == MAGIC.size && magic.contentEquals(MAGIC))
        val blockTag = input.readExactly(BLOCK_TAG_BYTES)
        check(blockTag.size == BLOCK_TAG_BYTES)
        val documentLength = ByteBuffer.wrap(input.readExactly(4)).order(ByteOrder.BIG_ENDIAN).int
        check(documentLength in 0..MAX_FACTS_BYTES)
        input.readExactly(documentLength)

        val out = ByteArrayOutputStream()
        var index = 0L
        while (true) {
            val header = input.readExactly(4)
            check(header.size == 4)
            val length = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).int
            if (length == 0) break
            check(length in 1..CHUNK_BYTES + TAG_BYTES)
            val sealed = input.readExactly(length)
            check(sealed.size == length)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(index, blockTag)))
            out.write(cipher.doFinal(sealed))
            index++
        }
        return out.toByteArray()
    }

    private fun nonce(index: Long, blockTag: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + BLOCK_TAG_BYTES).order(ByteOrder.BIG_ENDIAN)
            .putLong(index).put(blockTag).array()

    companion object {
        private const val CHUNK_BYTES = 64 * 1024
        private const val TAG_BYTES = 16
        private const val TAG_BITS = TAG_BYTES * 8
        private const val BLOCK_TAG_BYTES = 4
        private const val MAX_FACTS_BYTES = 4096
        private const val DEFAULT_MAX_BYTES = 512L * 1024 * 1024

        /** How long a half-written entry is left before it is presumed abandoned; `ABANDONED`. */
        private const val ABANDONED_MS = 24L * 60 * 60 * 1000

        /** The vault's own index. A leading dot keeps it out of eviction; see [isMetadata]. */
        private const val INDEX_NAME = ".vault-index.json"
        private val MAGIC = "TROSICV1".toByteArray(Charsets.US_ASCII)
        private val NAME_KEY: SecretKey = SecretKeySpec(
            "trosic stream vault names 1".toByteArray(Charsets.UTF_8),
            "HmacSHA256",
        )

        /** The one cache for the app process, keyed by a non-exportable KeyStore AES key. */
        @Volatile
        private var instance: SealedStreamCache? = null

        /**
         * The cache, opened with the limit the listener chose.
         *
         * [maxBytes] is the vault's own budget, which is not the same number as the metadata
         * cache tier in settings: the 512 MB default was a constant no setting could reach, so
         * "Low (50 MB)" limited the wrong thing. Passing it in takes the size from what the
         * listener picked instead of from the code.
         *
         * The instance is a process singleton, so the limit is fixed when the vault is first
         * opened. A change to the setting therefore applies from the next launch rather than
         * mid-session - deliberately, because evicting against a smaller budget while a track
         * is being written is how a stream loses its own entry.
         */
        fun get(context: Context, maxBytes: Long = DEFAULT_MAX_BYTES): SealedStreamCache =
            instance ?: synchronized(this) {
                instance ?: SealedStreamCache(
                    directory = File(context.filesDir, "stream-vault"),
                    key = StreamVaultKey.get(),
                    maxBytes = maxBytes,
                ).also { instance = it }
            }
    }
}

/** A non-exportable AES key: the cache can be read by this app, not by a copy of its files. */
object StreamVaultKey {
    private const val ALIAS = "trosic_stream_vault_v1"

    fun get(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(ALIAS, null)?.let { return it as SecretKey }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val generator = javax.crypto.KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        ).apply { init(spec) }
        return generator.generateKey() as SecretKey
    }
}


/**
 * API-33-free replacement for [InputStream.readNBytes].
 *
 * The repo already documents this trap in Http.kt: `readNBytes` is a JDK 9 member of
 * InputStream, so a call to it is a `NoSuchMethodError` on the Android 8-12 devices this app
 * still supports. The cache must never be the reason a song kills the process.
 */
private fun InputStream.readExactly(count: Int): ByteArray {
    val out = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = read(out, offset, count - offset)
        if (read < 0) break
        offset += read
    }
    return if (offset == count) out else out.copyOf(offset)
}
