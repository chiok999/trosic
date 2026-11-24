package app.trosic.core.crypto

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Deezer's stream crypto, ported from the Java this app ships today.
 *
 * Sources of truth, both in this repo:
 *  * `DeezerDecryptor.java` - key derivation, chunk decryption, whole-file decryption.
 *  * `Deezer.generateTrackUrl()` - the signed CDN URL (MD5 + AES-ECB).
 *
 * Deliberate differences from the Java, all of them fixes rather than ports:
 *  * a cipher failure throws instead of returning `new byte[0]` (the Java silently wrote
 *    zero bytes, turning a decryption bug into a truncated file);
 *  * [decryptStream] fills each chunk completely before deciding whether it is encrypted
 *    (the Java trusted `read(byte[])`, which is only correct for file streams);
 *  * [isEncryptedChunk] is a named rule instead of an inline `% 3` check.
 *
 * Verified by JVM tests against golden vectors generated independently of this file - see
 * `tools/gen_crypto_fixtures.py` and `DeezerCryptoTest`.
 */
object DeezerCrypto {

    /** Encrypted chunks are always this long; a shorter tail is plaintext. */
    const val CHUNK_SIZE = 2048

    /** Every third chunk is encrypted, counting from the first. */
    private const val CHUNK_CYCLE = 3

    /** A verified, runtime-extracted secret replaces this only when it passes the MD5 pin. */
    @Volatile
    private var activeSecret: ByteArray = StreamSecret.FALLBACK
    private const val URL_MAGIC = 164
    private const val URL_AES_KEY = "jo6aey6haid2Teih"

    /** Blowfish-CBC IV: the bytes 0..7. Not a secret; it is fixed by the protocol. */
    private val IV = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)

    /**
     * True when the chunk at [index] (0-based, over the whole stream) is encrypted.
     *
     * The rule is applied to *chunk index*, not byte offset: a range request that starts
     * mid-stream must still compute this from the stream's own chunk numbering.
     */
    fun isEncryptedChunk(index: Int): Boolean = index % CHUNK_CYCLE == 0

    /**
     * The 16-byte Blowfish key for a track: `hex(md5(trackId))`, then byte `i` is
     * `hex[i] xor hex[i+16] xor secret[i]`.
     *
     * Note this is *not* a hash of the track id: the XOR mixes hex digits with the secret,
     * and the result is used directly as a 16-byte key. Hashing it again would break every
     * stream, so it is constructed exactly as the Java does.
     */
    fun trackKey(trackId: String): ByteArray {
        val hex = MessageDigest.getInstance("MD5")
            .digest(trackId.toByteArray(Charsets.UTF_8))
            .toHex()
        // Read once: swapping the secret mid-track would splice bytes decrypted with two keys.
        val secret = activeSecret
        return ByteArray(16) { i ->
            (hex[i].code xor hex[i + 16].code xor (secret[i].toInt() and 0xFF)).toByte()
        }
    }

    /**
     * Install a secret learned at runtime. Invalid input is ignored: the fallback is known to
     * work, and an unvalidated rotation is worse than an old secret.
     */
    fun installSecret(secret: ByteArray): Boolean {
        if (!StreamSecret.isValid(secret)) return false
        activeSecret = secret.copyOf()
        return true
    }

    /**
     * Decrypts one ciphertext chunk. [chunk] must be a whole number of 8-byte blocks; the
     * encrypted chunks in a stream are always [CHUNK_SIZE] bytes.
     */
    fun decryptChunk(key: ByteArray, chunk: ByteArray): ByteArray {
        require(chunk.size % 8 == 0) {
            "a ${chunk.size}-byte chunk is not a whole number of Blowfish blocks"
        }
        val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "Blowfish"),
            IvParameterSpec(IV),
        )
        return cipher.doFinal(chunk)
    }

    /**
     * Decrypts a whole stream, mirroring `DeezerDecryptor.decryptFile`: every third chunk of
     * exactly [CHUNK_SIZE] bytes is decrypted, everything else - including a short tail - is
     * passed through untouched.
     *
     * Returns the number of bytes written.
     */
    fun decryptStream(input: InputStream, output: OutputStream, key: ByteArray): Long {
        val buffer = ByteArray(CHUNK_SIZE)
        var written = 0L
        var index = 0
        while (true) {
            val read = input.readFully(buffer)
            if (read <= 0) break
            val out = if (read == CHUNK_SIZE && isEncryptedChunk(index)) {
                decryptChunk(key, buffer)
            } else {
                buffer
            }
            output.write(out, 0, read)
            written += read
            index++
        }
        return written
    }

    /**
     * The signed CDN URL for a track, mirroring `Deezer.generateTrackUrl`.
     *
     * The payload is `md5origin ␤164␤quality␤164␤trackId␤164␤mediaVersion`, hashed with MD5,
     * then prefixed to the payload and padded with `.` to a 16-byte multiple before being
     * encrypted with AES-128-ECB (no padding) and hex-joined.
     */
    fun trackUrl(
        trackId: String,
        md5Origin: String,
        mediaVersion: String,
        quality: Int,
    ): String {
        require(md5Origin.isNotEmpty()) { "md5origin is required to pick the CDN host" }

        val payload = ByteArrayBuilder()
            .append(md5Origin.toByteArray(Charsets.UTF_8))
            .append(URL_MAGIC.toByte())
            .append(quality.toString().toByteArray(Charsets.UTF_8))
            .append(URL_MAGIC.toByte())
            .append(trackId.toByteArray(Charsets.UTF_8))
            .append(URL_MAGIC.toByte())
            .append(mediaVersion.toByteArray(Charsets.UTF_8))
            .toByteArray()

        val md5Hex = MessageDigest.getInstance("MD5").digest(payload).toHex()

        val toEncrypt = ByteArrayBuilder()
            .append(md5Hex.toByteArray(Charsets.UTF_8))
            .append(URL_MAGIC.toByte())
            .append(payload)
            .append(URL_MAGIC.toByte())
            .toByteArray()
            .let { body ->
                // Pad with '.' so the body is a whole number of AES blocks.
                val padded = ByteArray((body.size + 15) / 16 * 16) { 0x2E }
                body.copyInto(padded)
                padded
            }

        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(URL_AES_KEY.toByteArray(Charsets.US_ASCII), "AES"),
        )
        val encrypted = cipher.doFinal(toEncrypt).toHex()

        return "https://e-cdns-proxy-${md5Origin[0]}.dzcdn.net/mobile/1/$encrypted"
    }

    // ------------------------------------------------------------------ helpers

    /** Reads until [buffer] is full or the stream ends; returns the byte count. */
    private fun InputStream.readFully(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun ByteArray.toHex(): String {
        val chars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val value = this[i].toInt() and 0xFF
            chars[i * 2] = digits[value ushr 4]
            chars[i * 2 + 1] = digits[value and 0x0F]
        }
        return String(chars)
    }

    private class ByteArrayBuilder {
        private val out = java.io.ByteArrayOutputStream()

        fun append(bytes: ByteArray) = apply { out.write(bytes) }
        fun append(byte: Byte) = apply { out.write(byte.toInt()) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
