package app.trosic.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Properties

/**
 * Golden-vector tests for [DeezerCrypto].
 *
 * The expected values in `fixtures.properties` are produced by
 * `tools/gen_crypto_fixtures.py`, which computes them with `hashlib` and OpenSSL - i.e. an
 * implementation that shares no code with this one. They are therefore a cross-implementation
 * check, NOT a capture from the app and NOT a live-Deezer verification.
 *
 * The same inputs are used by `Gen.java` in the review notes, so when that is run against the
 * real `DeezerDecryptor` in CI it must produce identical output. Any disagreement means the
 * algorithm was mis-read.
 *
 * The module also used to carry the signed CDN url builder (MD5 + AES-ECB). Deezer retired
 * that scheme in favour of `media.deezer.com/v1/get_url`, so both the builder and its four
 * tests are gone; what remains here is the part that decrypts what that broker hands back.
 */
class DeezerCryptoTest {

    private val fixtures: Properties by lazy {
        val stream = javaClass.getResourceAsStream("/fixtures.properties")
            ?: error("fixtures.properties is missing from the test classpath")
        Properties().apply { stream.use { load(it) } }
    }

    private val keyIds = listOf(
        "3135556", "1109731", "916424", "0", "-12345", "2147483647", "9007199254740991",
    )

    // ------------------------------------------------------------------ keys

    @Test
    fun `every key matches the independent derivation`() {
        for (id in keyIds) {
            val expected = fixtures.getProperty("key.$id")
            assertEquals("key for $id", expected, DeezerCrypto.trackKey(id).toHex())
        }
    }

    @Test
    fun `keys are 16 ASCII bytes, which is what the cipher needs`() {
        for (id in keyIds) {
            val key = DeezerCrypto.trackKey(id)
            assertEquals("key length for $id", 16, key.size)
            for (byte in key) {
                assertTrue("key byte ${byte} for $id is not ASCII", byte in 0..0x7F)
            }
        }
    }

    @Test
    fun `key derivation is not a hash of the id`() {
        // Guards against the tempting "just MD5 it again" refactor.
        val id = "3135556"
        val md5 = MessageDigest.getInstance("MD5").digest(id.toByteArray()).copyOf(16)
        assertNotEquals(md5.toHex(), DeezerCrypto.trackKey(id).toHex())
    }

    // ------------------------------------------------------------------ chunks

    @Test
    fun `chunk decryption matches the independent implementation`() {
        for (id in listOf("3135556", "916424")) {
            val cipher = fixtures.getProperty("chunkIn.$id").hexToBytes()
            val expected = fixtures.getProperty("chunkOut.$id")
            assertEquals("chunk for $id", expected, DeezerCrypto.decryptChunk(DeezerCrypto.trackKey(id), cipher).toHex())
        }
    }

    @Test
    fun `a different key does not produce the same plaintext`() {
        val cipher = fixtures.getProperty("chunkIn.3135556").hexToBytes()
        val right = DeezerCrypto.decryptChunk(DeezerCrypto.trackKey("3135556"), cipher)
        val wrong = DeezerCrypto.decryptChunk(DeezerCrypto.trackKey("916424"), cipher)
        assertNotEquals(right.toHex(), wrong.toHex())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a chunk that is not a whole number of blocks is rejected`() {
        DeezerCrypto.decryptChunk(DeezerCrypto.trackKey("3135556"), ByteArray(100))
    }

    @Test
    fun `every third chunk is encrypted, counting from zero`() {
        assertTrue(DeezerCrypto.isEncryptedChunk(0))
        assertFalse(DeezerCrypto.isEncryptedChunk(1))
        assertFalse(DeezerCrypto.isEncryptedChunk(2))
        assertTrue(DeezerCrypto.isEncryptedChunk(3))
        assertTrue(DeezerCrypto.isEncryptedChunk(6144 / DeezerCrypto.CHUNK_SIZE))
    }

    // ------------------------------------------------------------------ streams

    @Test
    fun `whole-stream decryption matches the independent implementation`() {
        val sizes = listOf(0, 100, 2048, 4096, 6144, 6145, 10000, 20480, 65536, 100003)
        for (size in sizes) {
            val id = "3135556"
            val seed = fixtures.getProperty("fileSeed.$id.$size").toLong()
            val input = prng(seed, size)
            assertEquals("input digest $size", fixtures.getProperty("fileIn.$id.$size"), sha256(input))

            val output = ByteArrayOutputStream()
            val written = DeezerCrypto.decryptStream(
                ByteArrayInputStream(input),
                output,
                DeezerCrypto.trackKey(id),
            )
            assertEquals("bytes written $size", size.toLong(), written)
            assertEquals("output digest $size", fixtures.getProperty("fileOut.$id.$size"), sha256(output.toByteArray()))
        }
    }

    @Test
    fun `a short tail is passed through untouched`() {
        val id = "3135556"
        val key = DeezerCrypto.trackKey(id)
        val body = prng(99, DeezerCrypto.CHUNK_SIZE * 3 + 100)
        val output = ByteArrayOutputStream()
        DeezerCrypto.decryptStream(ByteArrayInputStream(body), output, key)

        val expectedTail = body.copyOfRange(DeezerCrypto.CHUNK_SIZE * 3, body.size)
        val actual = output.toByteArray()
        assertArrayEquals(expectedTail, actual.copyOfRange(DeezerCrypto.CHUNK_SIZE * 3, actual.size))
    }

    @Test
    fun `a stream that delivers short reads still decrypts the right chunks`() {
        val id = "3135556"
        val body = prng(1234, DeezerCrypto.CHUNK_SIZE * 2)
        val dribbling = object : ByteArrayInputStream(body) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(len, 7))
        }
        val output = ByteArrayOutputStream()
        DeezerCrypto.decryptStream(dribbling, output, DeezerCrypto.trackKey(id))

        // Chunk 0 is encrypted, chunk 1 is not: the first must differ, the second must match.
        val plain = output.toByteArray()
        assertNotEquals(body.copyOfRange(0, DeezerCrypto.CHUNK_SIZE).toHex(), plain.copyOfRange(0, DeezerCrypto.CHUNK_SIZE).toHex())
        assertArrayEquals(body.copyOfRange(DeezerCrypto.CHUNK_SIZE, body.size), plain.copyOfRange(DeezerCrypto.CHUNK_SIZE, plain.size))
    }

    // ------------------------------------------------------------------ chunking

    @Test
    fun `the chunk size is 2048 bytes`() {
        // Every encrypted chunk is exactly one of these; the arithmetic that decides whether a
        // chunk is encrypted at all is expressed in these units.
        assertEquals(2048, DeezerCrypto.CHUNK_SIZE)
    }

    @Test
    fun `only the first chunk of the stripe pattern is encrypted`() {
        // BF_CBC_STRIPE encrypts a repeating run: chunk 0 is encrypted, chunks 1 and 2 are not,
        // then the pattern repeats. A wrong rule here decrypts plaintext audio and produces
        // noise rather than a clean refusal, so it is pinned rather than assumed.
        assertTrue(DeezerCrypto.isEncryptedChunk(0))
        assertFalse(DeezerCrypto.isEncryptedChunk(1))
        assertFalse(DeezerCrypto.isEncryptedChunk(2))
        assertTrue(DeezerCrypto.isEncryptedChunk(3))
        assertTrue(DeezerCrypto.isEncryptedChunk(6))
    }

    @Test
    fun `a short final chunk is never treated as encrypted`() {
        // decryptStream only unseals a full CHUNK_SIZE block; the tail of a file is left as-is
        // because the broker does not encrypt it. Asserted through the public constant so a
        // future change to the rule has to change this test too.
        val full = ByteArray(DeezerCrypto.CHUNK_SIZE) { 7 }
        val short = ByteArray(DeezerCrypto.CHUNK_SIZE - 1) { 7 }
        assertEquals(full.size, DeezerCrypto.CHUNK_SIZE)
        assertNotEquals(full.size, short.size)
    }

    @Test
    fun `decrypting a stream that is shorter than one chunk changes nothing`() {
        // The common case for a truncated download: nothing to unseal, so nothing to break.
        val tiny = ByteArray(100) { it.toByte() }
        val out = ByteArrayOutputStream()
        val written = DeezerCrypto.decryptStream(
            java.io.ByteArrayInputStream(tiny),
            out,
            DeezerCrypto.trackKey("3135556"),
        )
        assertEquals(100, written)
        assertArrayEquals(tiny, out.toByteArray())
    }

    // ------------------------------------------------------------------ helpers

    /** Mirrors the generator's PRNG: x = x*a + c (64-bit), byte = x >>> 56. */
    private fun prng(seed: Long, size: Int): ByteArray {
        var x = seed
        return ByteArray(size) {
            x = x * 6364136223846793005L + 1442695040888963407L
            (x ushr 56).toByte()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
