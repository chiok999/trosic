package app.trosic.core.stream

import app.trosic.core.crypto.DeezerCrypto
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeezerStreamUriTest {

    private val uri = DeezerStreamUri(
        quality = 3,
        trackId = "3135556",
        streamTrackId = "916424",
        trackToken = "a+b/c==",
        mediaVersion = "5",
        md5Origin = "4d5d3f0d0b1a2c3d4e5f60718293a4b5",
    )

    @Test
    fun `every field survives the round trip`() {
        val parsed = DeezerStreamUri.parse(uri.toUriString())!!
        assertEquals(uri, parsed)
    }

    @Test
    fun `the sonora uri carries the same tokens without a proxy`() {
        assertEquals(
            "trosic-stream://track?q=3&id=3135556&streamTrackId=916424" +
                "&trackToken=a%2Bb%2Fc%3D%3D&mv=5" +
                "&md5origin=4d5d3f0d0b1a2c3d4e5f60718293a4b5",
            uri.toUriString(),
        )
    }

    @Test
    fun `a plus sign is a plus sign, not a space`() {
        // Track tokens are opaque. Decoding + as ' ' would corrupt a token that contains one,
        // and the CDN would answer 403 for every seek.
        val parsed = DeezerStreamUri.parse(uri.toUriString())!!
        assertEquals("a+b/c==", parsed.trackToken)
    }

    @Test
    fun `separators inside values are escaped`() {
        val nasty = uri.copy(trackToken = "a&b=c%20d#e?f")
        assertFalse(nasty.toUriString().contains("b=c"))
        assertEquals("a&b=c%20d#e?f", DeezerStreamUri.parse(nasty.toUriString())!!.trackToken)
    }

    @Test
    fun `other schemes are not ours and parse to null`() {
        assertNull(DeezerStreamUri.parse("https://cdns-preview.dzcdn.net/stream/x.mp3"))
        assertNull(DeezerStreamUri.parse("file:///storage/emulated/0/offline/3135556"))
        assertNull(DeezerStreamUri.parse("http://localhost:36958/?id=3135556"))
    }

    @Test
    fun `our scheme is recognised before it is parsed`() {
        assertTrue(DeezerStreamUri.isDeezerStream(uri.toUriString()))
        assertFalse(DeezerStreamUri.isDeezerStream("https://media.deezer.com/v1/get_url"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a missing token is an error, not a silent non-play`() {
        DeezerStreamUri.parse("trosic-stream://track?q=3&id=1&streamTrackId=1&mv=5&md5origin=abc")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a quality outside the Deezer range is rejected`() {
        DeezerStreamUri.parse(
            "trosic-stream://track?q=0&id=1&streamTrackId=1&trackToken=t&mv=5&md5origin=abc",
        )
    }

    @Test
    fun `quality 8 - ask - is accepted, because it is the default setting`() {
        // settings.getQualityInt returns 8 for AudioQuality.ASK via its default branch, and
        // StreamServer always accepted it. A parser that only knows 1/3/9 would stop playback
        // for every user who never changed the quality setting.
        assertEquals(8, DeezerStreamUri.parse(uri.copy(quality = 8).toUriString())!!.quality)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a truncated percent escape is an error`() {
        DeezerStreamUri.parse(
            "trosic-stream://track?q=1&id=1&streamTrackId=1&trackToken=a%2&mv=5&md5origin=abc",
        )
    }

    @Test
    fun `every quality the app can send is accepted`() {
        for (quality in listOf(1, 3, 8, 9)) {
            assertEquals(quality, DeezerStreamUri.parse(uri.copy(quality = quality).toUriString())!!.quality)
        }
    }
}

class ChunkAlignmentTest {

    private val chunk = DeezerCrypto.CHUNK_SIZE

    @Test
    fun `position zero needs no skip`() {
        assertEquals(ChunkAlignment(0, 0, 0), ChunkAlignment.of(0))
    }

    @Test
    fun `one byte before a boundary skips almost the whole chunk`() {
        assertEquals(ChunkAlignment(0, 0, chunk - 1), ChunkAlignment.of(chunk - 1L))
    }

    @Test
    fun `an exact boundary asks for the chunk it starts`() {
        assertEquals(ChunkAlignment(chunk.toLong(), 1, 0), ChunkAlignment.of(chunk.toLong()))
    }

    @Test
    fun `a deep seek keeps its chunk index`() {
        val alignment = ChunkAlignment.of(2L * chunk + 7)
        assertEquals(chunk * 2L, alignment.alignedPosition)
        assertEquals(2, alignment.startChunkIndex)
        assertEquals(7, alignment.skipBytes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a negative position is rejected`() {
        ChunkAlignment.of(-1)
    }
}

class ChunkedDecryptingStreamTest {

    private val chunk = DeezerCrypto.CHUNK_SIZE
    private val trackId = "3135556"
    private val key = DeezerCrypto.trackKey(trackId)

    /** 7 chunks: covers chunk indexes 0..6, i.e. two encrypted chunks and one non-encrypted. */
    private val plaintext = ByteArray(chunk * 7 + 100) { (it * 31 + 7).toByte() }
    private val ciphertext = encryptLikeDeezer(plaintext, key)

    @Test
    fun `a whole stream reads back as the original bytes`() {
        assertEquals(plaintext.toList(), readAll(start = 0L, bufferSize = 4096).toList())
    }

    @Test
    fun `a one byte buffer reads back as the original bytes`() {
        assertEquals(plaintext.toList(), readAll(start = 0L, bufferSize = 1).toList())
    }

    @Test
    fun `every offset in the first three chunks reads exactly the tail it asked for`() {
        for (start in listOf(0L, 1L, 7L, 2047L, 2048L, 2049L, 4095L, 4096L, 4097L, 5000L)) {
            val actual = readAll(start = start, bufferSize = 333)
            assertEquals(
                "offset $start",
                plaintext.copyOfRange(start.toInt(), plaintext.size).toList(),
                actual.toList(),
            )
        }
    }

    @Test
    fun `an offset inside an encrypted chunk decrypts that chunk before dropping bytes`() {
        // 2048 * 3 is chunk 3, one of the encrypted ones; a reader that started counting at 0
        // would return ciphertext here.
        val start = chunk * 3L + 1234
        val actual = readAll(start = start, bufferSize = 512)
        assertEquals(plaintext.copyOfRange(start.toInt(), plaintext.size).toList(), actual.toList())
    }

    @Test
    fun `the short tail is passed through undecrypted`() {
        val start = plaintext.size.toLong() - 100
        val actual = readAll(start = start, bufferSize = 8)
        assertEquals(100, actual.size)
        assertEquals(plaintext.copyOfRange(plaintext.size - 100, plaintext.size).toList(), actual.toList())
    }

    @Test
    fun `a bounded read inside an encrypted chunk decrypts the whole chunk before slicing`() {
        val start = chunk * 3L + 1234L
        val length = 100
        val stream = newStream(start = start, maxRead = chunk, length = length.toLong())
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64)
        while (true) {
            val read = stream.read(buffer, 0, buffer.size)
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        assertEquals(
            plaintext.copyOfRange(start.toInt(), start.toInt() + length).toList(),
            out.toByteArray().toList(),
        )
        assertEquals(-1, stream.read(buffer, 0, 1))
    }

    @Test
    fun `single byte reads cross chunk boundaries correctly`() {
        val stream = newStream(start = 2047, maxRead = 2048)
        val out = ByteArrayOutputStream()
        while (true) {
            val b = stream.read()
            if (b == -1) break
            out.write(b)
        }
        assertEquals(plaintext.copyOfRange(2047, plaintext.size).toList(), out.toByteArray().toList())
    }

    @Test
    fun `a zero length read is not the end of the stream`() {
        val stream = newStream(start = 0, maxRead = 2048)
        assertEquals(0, stream.read(ByteArray(4), 0, 0))
        assertEquals(plaintext[0].toInt() and 0xFF, stream.read())
    }

    @Test
    fun `short upstream reads do not desynchronise the chunk index`() {
        assertEquals(
            plaintext.toList(),
            readAll(start = 0L, bufferSize = 97, maxRead = 61).toList(),
        )
    }

    @Test
    fun `temporary zero reads preserve the partial encrypted block`() {
        for (zeroAtCalls in listOf(setOf(0), setOf(1))) {
            val source = ZeroOnReadSource(
                FakeSource(ciphertext, maxRead = 61),
                zeroAtCalls,
            )
            val stream = ChunkedDecryptingStream(source, key, ChunkAlignment.of(0))
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(97)
            while (true) {
                val read = stream.read(buffer, 0, buffer.size)
                if (read == -1) break
                out.write(buffer, 0, read)
            }
            assertEquals("zero on calls $zeroAtCalls", plaintext.toList(), out.toByteArray().toList())
        }
    }

    @Test
    fun `a permanently stalled byte source fails instead of spinning forever`() {
        val source = object : ByteSource {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
            override fun close() = Unit
        }
        val stream = ChunkedDecryptingStream(source, key, ChunkAlignment.of(0))
        try {
            stream.read()
            throw AssertionError("expected stalled source to fail")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("made no progress"))
        }
    }

    @Test
    fun `reading from the wrong chunk index produces wrong bytes`() {
        // Guards the test itself: chunk 0 is encrypted, so a reader that thinks it is looking
        // at chunk 1 hands the ciphertext straight through - which is what users would hear if
        // the chunk index were ever restarted at the range boundary.
        val misaligned = ChunkAlignment(alignedPosition = 0, startChunkIndex = 1, skipBytes = 0)
        val stream = ChunkedDecryptingStream(FakeSource(ciphertext, 2048), key, misaligned)
        val wrong = ByteArray(chunk)
        var total = 0
        while (total < wrong.size) {
            val read = stream.read(wrong, total, wrong.size - total)
            if (read == -1) break
            total += read
        }
        assertFalse(plaintext.copyOfRange(0, chunk).toList() == wrong.toList())
    }

    @Test
    fun `closing the stream closes the source`() {
        val source = FakeSource(ciphertext, maxRead = 2048)
        val stream = ChunkedDecryptingStream(source, key, ChunkAlignment.of(0))
        stream.read()
        stream.close()
        assertTrue(source.closed)
    }

    // ------------------------------------------------------------------ helpers

    private fun newStream(start: Long, maxRead: Int, length: Long = ChunkedDecryptingStream.UNKNOWN_LENGTH) =
        ChunkedDecryptingStream(
            FakeSource(ciphertext, maxRead, from = ChunkAlignment.of(start).alignedPosition.toInt()),
            key,
            ChunkAlignment.of(start),
            length,
        )

    private fun readAll(
        start: Long,
        bufferSize: Int,
        maxRead: Int = 2048,
    ): ByteArray {
        val stream = newStream(start, maxRead)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(bufferSize)
        while (true) {
            val read = stream.read(buffer, 0, buffer.size)
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Rebuilds what the CDN sends: every third full chunk encrypted, the tail left alone.
     * Uses encryption rather than fixtures so the test can vary the size freely; the crypto
     * itself is covered by :core:crypto against independent vectors.
     */
    private fun encryptLikeDeezer(plain: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "Blowfish"),
            IvParameterSpec(ByteArray(8) { it.toByte() }),
        )
        val out = ByteArrayOutputStream(plain.size)
        var index = 0
        var offset = 0
        while (offset < plain.size) {
            val size = minOf(chunk, plain.size - offset)
            val piece = plain.copyOfRange(offset, offset + size)
            out.write(if (size == chunk && DeezerCrypto.isEncryptedChunk(index)) cipher.doFinal(piece) else piece)
            offset += size
            index++
        }
        return out.toByteArray()
    }

    private class FakeSource(
        private val data: ByteArray,
        private val maxRead: Int,
        private val from: Int = 0,
    ) : ByteSource {
        private var position = from
        var closed = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(length, maxRead, data.size - position)
            System.arraycopy(data, position, buffer, offset, count)
            position += count
            return count
        }

        override fun close() {
            closed = true
        }
    }

    private class ZeroOnReadSource(
        private val delegate: ByteSource,
        private val zeroAtCalls: Set<Int>,
    ) : ByteSource {
        private var calls = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val call = calls++
            return if (call in zeroAtCalls) 0 else delegate.read(buffer, offset, length)
        }

        override fun close() = delegate.close()
    }
}
