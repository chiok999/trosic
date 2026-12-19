package app.trosic.core.stream

import app.trosic.core.crypto.DeezerCrypto
import java.io.IOException
import java.io.InputStream

/**
 * A byte source beneath [ChunkedDecryptingStream] - an HTTP range body, in practice.
 *
 * It exists so the stream can be unit tested on the JVM without a server, and so the HTTP
 * client stays in `:app` where it has an Android context.
 */
interface ByteSource {
    /**
     * Returns the number of bytes read, 0 if none are available yet, or -1 at the end.
     * A zero-byte result is temporary: callers must not treat it as EOF or discard bytes already
     * read for the current encrypted block.
     */
    fun read(buffer: ByteArray, offset: Int, length: Int): Int

    fun close()
}

/**
 * Where a media position lands inside the 2048-byte chunk grid.
 *
 * Deezer encrypts every third 2048-byte chunk, so a byte range starting mid-chunk cannot be
 * fetched as-is: the request has to start on the chunk boundary before it, the leading
 * [skipBytes] then get dropped, and the chunk index has to travel with the reader so it knows
 * whether the first chunk it sees is one of the encrypted ones. Getting this wrong is exactly
 * how seeking lands on garbage.
 */
data class ChunkAlignment(
    /** Byte offset to ask the CDN for. Always a multiple of [DeezerCrypto.CHUNK_SIZE]. */
    val alignedPosition: Long,
    /** Chunk index of [alignedPosition], i.e. what the reader must start counting from. */
    val startChunkIndex: Int,
    /** Bytes at the front of the aligned range that belong to before the requested position. */
    val skipBytes: Int,
) {
    companion object {
        fun of(position: Long): ChunkAlignment {
            require(position >= 0) { "negative media position $position" }
            val chunk = DeezerCrypto.CHUNK_SIZE.toLong()
            return ChunkAlignment(
                alignedPosition = position - position % chunk,
                startChunkIndex = (position / chunk).toInt(),
                skipBytes = (position % chunk).toInt(),
            )
        }
    }
}

/**
 * Decrypts a Deezer stream on the fly, for one byte range.
 *
 * Mirrors what `StreamServer` did for every HTTP request it proxied, minus the socket:
 *
 *  * the upstream source is already positioned at [ChunkAlignment.alignedPosition];
 *  * every third full 2048-byte chunk is Blowfish-decrypted, using the chunk index - not an
 *    offset, and not a counter that restarts at the range boundary;
 *  * a short chunk (the tail of the file) is passed through untouched, as the CDN leaves it;
 *  * the first [ChunkAlignment.skipBytes] bytes are dropped, because Media3 asked for a
 *    position inside that chunk;
 *  * reads never run past [plaintextLength] when it is known, so the caller sees the exact
 *    extent it requested and then EOF.
 *
 * Two deliberate differences from the Java proxy, both bug fixes: decryption failures throw
 * instead of silently yielding zero bytes (the Java returned `new byte[0]`, which turned a
 * crypto bug into a truncated file), and the skip is applied even when the first chunk is
 * short (the Java skipped that combination, which only worked because it cannot happen at
 * offset > 0).
 */
class ChunkedDecryptingStream(
    private val upstream: ByteSource,
    private val key: ByteArray,
    alignment: ChunkAlignment,
    /** Plaintext bytes available to the caller, or [UNKNOWN_LENGTH]. */
    private val plaintextLength: Long = UNKNOWN_LENGTH,
) : InputStream() {

    private val chunk = ByteArray(DeezerCrypto.CHUNK_SIZE)
    private var chunkIndex = alignment.startChunkIndex
    private var skip = alignment.skipBytes

    /** Start of unread plaintext inside [chunk]. */
    private var chunkOffset = 0

    /** Unread plaintext bytes inside [chunk]. */
    private var chunkAvailable = 0

    private var remaining = if (plaintextLength == UNKNOWN_LENGTH) -1L else plaintextLength
    private var closed = false

    override fun read(): Int {
        val one = ByteArray(1)
        val read = read(one, 0, 1)
        return if (read == -1) -1 else one[0].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("stream is closed")
        if (length == 0) return 0
        if (offset < 0 || length < 0 || offset + length > buffer.size) {
            throw IndexOutOfBoundsException("offset=$offset length=$length size=${buffer.size}")
        }
        if (remaining == 0L) return -1

        while (chunkAvailable == 0) {
            if (!fillChunk()) return -1
        }

        var count = minOf(length, chunkAvailable)
        if (remaining >= 0 && remaining < count) count = remaining.toInt()
        System.arraycopy(chunk, chunkOffset, buffer, offset, count)
        chunkOffset += count
        chunkAvailable -= count
        if (remaining > 0) remaining -= count
        return count
    }

    /** Pulls the next chunk from upstream. Returns false at the end of the stream. */
    private fun fillChunk(): Boolean {
        var total = 0
        var idleReads = 0
        while (total < chunk.size) {
            val read = upstream.read(chunk, total, chunk.size - total)
            when {
                read > 0 -> {
                    total += read
                    idleReads = 0
                }
                read == 0 -> {
                    if (++idleReads > MAX_IDLE_READS) {
                        throw IOException("byte source made no progress while filling an encrypted block")
                    }
                    try {
                        Thread.sleep(IDLE_READ_DELAY_MS)
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("interrupted while waiting for encrypted block bytes", interrupted)
                    }
                }
                read == -1 -> break
                else -> throw IOException("byte source returned invalid read count $read")
            }
        }
        if (total <= 0) return false

        // Only whole chunks were encrypted; a short tail is the CDN's own padding-free end.
        if (total == chunk.size && DeezerCrypto.isEncryptedChunk(chunkIndex)) {
            val plain = DeezerCrypto.decryptChunk(key, chunk)
            System.arraycopy(plain, 0, chunk, 0, chunk.size)
        }

        var start = 0
        if (skip > 0) {
            start = minOf(skip, total)
            skip -= start
        }

        chunkIndex++
        chunkOffset = start
        chunkAvailable = total - start
        return chunkAvailable > 0
    }

    override fun close() {
        if (closed) return
        closed = true
        upstream.close()
    }

    companion object {
        const val UNKNOWN_LENGTH = -1L
        private const val MAX_IDLE_READS = 1_000
        private const val IDLE_READ_DELAY_MS = 1L
    }
}
