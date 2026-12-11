package app.trosic

import app.trosic.core.stream.ByteSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import javax.crypto.spec.SecretKeySpec

/**
 * The copy-into-the-vault wrapper must be invisible when it works and *absent* when it fails.
 *
 * This is the regression test for the bug that made v1.7.0 silent on a fresh install: the tee
 * opened its temp file in a field initialiser with no guard, so a vault directory that did not
 * exist yet threw `FileNotFoundException` straight out of `DataSource.open()`. The bytes never
 * reached the decoder and every track looked unavailable. The cache is an accelerator; the one
 * thing it may never do is fail a stream.
 */
class TeeByteSourceTest {

    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    /** A network stand-in: hands out [bytes] in small pieces, the way a CDN range does. */
    private class FakeBytes(private val bytes: ByteArray, private val step: Int = 97) : ByteSource {
        private var cursor = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (cursor >= bytes.size) return -1
            val count = minOf(length, step, bytes.size - cursor)
            System.arraycopy(bytes, cursor, buffer, offset, count)
            cursor += count
            return count
        }

        override fun close() = Unit
    }

    @Test
    fun `a completed stream records what the next play needs offline`() {
        // The index is what makes the second play need no network: it holds the id the CDN
        // served, which is what the decryption key is derived from.
        val dir = File.createTempFile("trosic-tee-index", "").also {
            it.delete()
            it.mkdirs()
        }
        val vault = SealedStreamCache(dir, key)
        val entry = vault.fileFor("3135556", "MP3_320")
        val partial = File(dir, "${entry.name}.1.part")
        val bytes = ByteArray(50_000) { (it % 251).toByte() }

        val tee = DeezerDataSource.TeeByteSource(
            FakeBytes(bytes),
            partial,
            vault,
            entry,
            "served-99",
            index = DeezerDataSource.TeeByteSource.Kept(
                uiTrackId = "3135556",
                format = "MP3_320",
                quality = 3,
            ),
        )
        readAll(tee)

        val (recorded, file) = vault.lookup("3135556") ?: error("nothing was recorded")
        assertEquals("served-99", recorded.effectiveId)
        assertEquals(3, recorded.quality)
        assertEquals("MP3_320", recorded.format)
        assertEquals(entry.name, file.name)
    }

    private fun readAll(source: ByteSource): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (true) {
            val read = source.read(buffer, 0, buffer.size)
            if (read < 0) break
            if (read > 0) out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun vaultDir(): File = File.createTempFile("trosic-tee", "").also {
        it.delete()
        it.mkdirs()
    }

    @Test
    fun `the player gets every byte and the vault gets the whole file`() {
        val dir = vaultDir()
        val vault = SealedStreamCache(dir, key)
        val payload = ByteArray(50_000) { (it % 251).toByte() }
        val entry = vault.fileFor("3135556", "MP3 320 kbps")
        val partial = File(dir, "${entry.name}.test.part")

        val tee = DeezerDataSource.TeeByteSource(
            FakeBytes(payload), partial, vault, entry, "3135556",
        )
        val delivered = readAll(tee)
        tee.close()

        assertArrayEquals(payload, delivered)
        assertArrayEquals("a clean EOF must seal the entry", payload, vault.read(entry)!!)
        assertFalse("the partial file is gone once sealed", partial.exists())
    }

    /**
     * The exact shape of the shipped bug: the directory does not exist, so the temp file cannot
     * be created. The player must still receive the audio.
     */
    @Test
    fun `a temp file that cannot be created does not stop the stream`() {
        val dir = vaultDir()
        val vault = SealedStreamCache(dir, key)
        val payload = ByteArray(20_000) { (it % 97).toByte() }
        val entry = vault.fileFor("42", "FLAC")
        // A parent that is a *file*, not a directory: mkdirs() and outputStream() both fail here
        // on every platform, which is a stronger guarantee than relying on filesystem permissions.
        val blocker = File(dir, "not-a-directory").apply { writeText("x") }
        val impossible = File(blocker, "${entry.name}.part")

        val tee = DeezerDataSource.TeeByteSource(FakeBytes(payload), impossible, vault, entry, "42")
        val delivered = readAll(tee)
        tee.close()

        assertArrayEquals("playback must survive an un-cacheable track", payload, delivered)
        assertNull("nothing may be sealed from a failed tee", vault.read(entry))
    }

    /**
     * A track the user skips halfway: some bytes were tee'd, but there was no clean EOF. That
     * must never become a cache entry — otherwise the next play of the same track would be
     * served a file that is short, and the song would end early or decrypt into garbage.
     */
    @Test
    fun `a stream abandoned before EOF leaves no cache entry`() {
        val dir = vaultDir()
        val vault = SealedStreamCache(dir, key)
        val payload = ByteArray(30_000) { (it % 31).toByte() }
        val entry = vault.fileFor("9", "MP3 128 kbps")
        val partial = File(dir, "${entry.name}.abandoned.part")

        val tee = DeezerDataSource.TeeByteSource(FakeBytes(payload), partial, vault, entry, "9")

        // Read only the first few KB, then close, exactly as a skip does.
        val head = ByteArray(2048)
        var got = 0
        while (got < 4096) {
            val read = tee.read(head, 0, head.size)
            if (read < 0) break
            got += read
        }
        tee.close()

        // FakeBytes hands out 97 bytes at a time, so this is "at least 4 KB", not "exactly".
        assertTrue("the tee must deliver the bytes it read", got >= 4096)
        assertNull("an abandoned download may not be sealed", vault.read(entry))
        assertFalse("the partial file is cleaned up on close", partial.exists())
    }
}
