package app.trosic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/** The sealed cache's on-disk contract, tested without Android: only JCE and a temp dir. */
class SealedStreamCacheTest {

    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    private fun cache(maxBytes: Long = 64L * 1024 * 1024): Pair<File, SealedStreamCache> {
        val dir = File.createTempFile("trosic-vault", "").also {
            it.delete()
            it.mkdirs()
        }
        return dir to SealedStreamCache(dir, key, maxBytes = maxBytes)
    }

    @Test
    fun `a sealed entry round trips its encrypted bytes and facts`() {
        val (dir, vault) = cache()
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(150_000) { (it % 251).toByte() })
        }
        val entry = vault.fileFor("3135556", "MP3 320 kbps")

        vault.write(entry, source, SealedStreamCache.Facts("3135556", 200_000L, -14.2f))
        val read = vault.read(entry)

        assertEquals(source.readBytes().toList(), read!!.toList())
        assertEquals("3135556", vault.facts(entry).effectiveId)
        assertEquals(200_000L, vault.facts(entry).durationMs)
        assertEquals(-14.2f, vault.facts(entry).lufs)
        assertNotEquals("3135556", entry.name)
        source.delete()
    }

    @Test
    fun `a torn or reordered entry is deleted instead of played short`() {
        val (dir, vault) = cache()
        val source = File.createTempFile("trosic-incoming", "").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val entry = vault.fileFor("42", "FLAC")
        vault.write(entry, source, SealedStreamCache.Facts("42"))
        val bytes = entry.readBytes()

        // Flip a byte inside the first sealed chunk: GCM must refuse it.
        val damaged = File(dir, "damaged")
        // Flip a byte in the sealed chunk, not the facts header (which is not authenticated).
        damaged.writeBytes(bytes.copyOf().also { it[it.size - 10] = (it[it.size - 10] + 1).toByte() })
        assertNull(vault.read(damaged))
        assertFalse(damaged.exists())

        // Truncate the terminator: a short file must not be a successful hit.
        vault.write(entry, source)
        val truncated = File(dir, "truncated")
        truncated.writeBytes(entry.readBytes().copyOfRange(0, entry.length().toInt() - 2))
        assertNull(vault.read(truncated))
        assertFalse(truncated.exists())
        source.delete()
    }

    @Test
    fun `the least recently used entry is evicted first`() {
        val (dir, vault) = cache(maxBytes = 12_000)
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(4000) { Random(7).nextInt(256).toByte() })
        }
        val first = vault.fileFor("one", "MP3 128 kbps")
        val second = vault.fileFor("two", "MP3 128 kbps")
        val third = vault.fileFor("three", "MP3 128 kbps")
        vault.write(first, source)
        Thread.sleep(5)
        vault.write(second, source)
        Thread.sleep(5)
        // Refresh the first entry so the third write has to evict the second one.
        assertTrue(vault.read(first)!!.isNotEmpty())
        vault.write(third, source)

        assertTrue(first.exists())
        assertFalse(second.exists())
        assertTrue(third.exists())
        source.delete()
    }

    @Test
    fun `a different format gets a different opaque name`() {
        val (_, vault) = cache()
        assertNotEquals(vault.fileFor("3135556", "FLAC").name, vault.fileFor("3135556", "MP3 320 kbps").name)
    }

    /**
     * The regression that muted the whole app on a fresh install.
     *
     * The vault directory is created by the cache itself, not by whoever constructs it, because
     * the first thing that touches it is a *partial* download opened by `DeezerDataSource`
     * before any `write()` has ever run. When this was only done inside `write()`, opening the
     * partial threw `FileNotFoundException` out of `DataSource.open()` and every track failed.
     */
    @Test
    fun `a vault whose directory does not exist yet creates it instead of throwing`() {
        val dir = File.createTempFile("trosic-vault-absent", "").also { it.delete() }
        assertFalse("precondition: the directory must not exist", dir.exists())

        val vault = SealedStreamCache(dir, key)

        assertTrue("constructing the cache must create its directory", dir.isDirectory)
        // And a write into it still works, so the directory is the usable one.
        val source = File.createTempFile("trosic-incoming", "").apply { writeBytes(ByteArray(3000)) }
        val entry = vault.fileFor("7", "MP3 128 kbps")
        vault.write(entry, source)
        assertEquals(source.readBytes().toList(), vault.read(entry)!!.toList())
        source.delete()
    }
}
