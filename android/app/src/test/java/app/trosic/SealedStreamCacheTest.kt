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

    // ------------------------------------------------------------------ partials and the sweep

    private fun partialIn(dir: File, name: String, ageMs: Long? = null): File =
        File(dir, name).apply {
            writeBytes(ByteArray(1024))
            if (ageMs != null) setLastModified(System.currentTimeMillis() - ageMs)
        }

    @Test
    fun `a partial is never counted toward the budget`() {
        // A partial is on its way in. Counting it spends the budget on bytes that cannot play.
        val (dir, vault) = cache(maxBytes = 1024L * 1024L)
        partialIn(dir, "abc.123.part")
        partialIn(dir, "abc.456.tmp")

        assertEquals(0L, vault.used())
    }

    @Test
    fun `a fresh partial is left alone because a track may be arriving into it`() {
        // Evicting a live partial deletes the download currently being written.
        val (dir, vault) = cache(maxBytes = 1024L * 1024L)
        val live = partialIn(dir, "abc.789.part")

        vault.evict()

        assertTrue(live.exists())
    }

    @Test
    fun `a sweep drops a partial older than a day`() {
        val (dir, vault) = cache()
        val abandoned = partialIn(dir, "abc.1.part", ageMs = 25L * 60 * 60 * 1000)

        vault.sweep()

        assertFalse(abandoned.exists())
    }

    @Test
    fun `a sweep keeps a partial younger than a day`() {
        val (dir, vault) = cache()
        val recent = partialIn(dir, "abc.2.part", ageMs = 60L * 1000)

        vault.sweep()

        assertTrue(recent.exists())
    }

    @Test
    fun `the entry just written is not evicted by its own write`() {
        // A budget smaller than one track: the track just fetched must still survive it, or the
        // cache is emptied every time it is filled.
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(600 * 1024) { (it % 251).toByte() })
        }
        val (_, vault) = cache(maxBytes = 64 * 1024L)
        val entry = vault.fileFor("3135556", "MP3 320 kbps")

        vault.write(entry, source, SealedStreamCache.Facts("3135556", 1_000L, null))

        assertTrue("the entry that just finished writing must survive", entry.exists())
        source.delete()
    }

    @Test
    fun `used reports whole entries only`() {
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(10 * 1024))
        }
        val (dir, vault) = cache()
        val entry = vault.fileFor("1", "MP3 320 kbps")
        vault.write(entry, source, SealedStreamCache.Facts("1", 1_000L, null))
        partialIn(dir, "someone.9.part")

        assertEquals(entry.length(), vault.used())
        assertEquals(64L * 1024 * 1024, vault.limit())
        source.delete()
    }

    // ------------------------------------------------------------------ the limit (P8)

    @Test
    fun `the vault evicts to the budget it was opened with`() {
        // 1 MB budget, three 600 KB entries: the oldest has to go for the newest to fit.
        val (dir, vault) = cache(maxBytes = 1024L * 1024L)
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(600 * 1024) { (it % 251).toByte() })
        }
        val first = vault.fileFor("1", "MP3 320 kbps")

        vault.write(first, source, SealedStreamCache.Facts("1", 1_000L, null))
        first.setLastModified(1_000L)
        val second = vault.fileFor("2", "MP3 320 kbps")
        vault.write(second, source, SealedStreamCache.Facts("2", 1_000L, null))
        second.setLastModified(2_000L)

        // The third write is what forces the total back under 1 MB.
        val third = vault.fileFor("3", "MP3 320 kbps")
        vault.write(third, source, SealedStreamCache.Facts("3", 1_000L, null))

        val kept = dir.listFiles()?.filter { it.isFile }.orEmpty()
        assertTrue("the total should be within the budget", kept.sumOf { it.length() } <= 1024L * 1024L)
        assertFalse("the oldest entry should have gone", first.exists())
        assertTrue("the newest entry must survive", third.exists())
        source.delete()
    }

    @Test
    fun `a larger budget keeps what a smaller one would have evicted`() {
        // The same writes under a budget the listener raised: nothing needs to go.
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(600 * 1024) { (it % 251).toByte() })
        }
        val (dir, vault) = cache(maxBytes = 16L * 1024L * 1024L)
        val entries = (1..3).map { index ->
            vault.fileFor("$index", "MP3 320 kbps").also { entry ->
                vault.write(entry, source, SealedStreamCache.Facts("$index", 1_000L, null))
                // Distinct mtimes, so the LRU order is a fact rather than a tie.
                entry.setLastModified(index * 1_000L)
            }
        }
        vault.evict()

        assertTrue("every entry fits the budget and must survive", entries.all { it.exists() })
        assertEquals(3, dir.listFiles()?.count { it.isFile })
        source.delete()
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
    fun `pinned offline entries survive LRU eviction and retain their labels`() {
        val (dir, vault) = cache(maxBytes = 1024L * 1024L)
        val source = File.createTempFile("trosic-pinned", "").apply {
            writeBytes(ByteArray(700 * 1024) { (it % 251).toByte() })
        }
        val pinned = vault.fileFor("keep-me", "MP3_320")
        vault.write(pinned, source, SealedStreamCache.Facts("keep-me"))
        vault.remember("keep-me", pinned, "keep-me", format = "MP3_320", quality = 3)
        assertTrue(vault.pin("keep-me", "Offline title", "Offline artist"))

        val disposable = vault.fileFor("recent-cache", "MP3_320")
        vault.write(disposable, source, SealedStreamCache.Facts("recent-cache"))
        vault.evict()

        assertTrue("explicit downloads must not be LRU victims", pinned.isFile)
        assertFalse("un-pinned playback cache is the eviction candidate", disposable.exists())
        assertEquals(
            listOf(SealedStreamCache.PinnedTrack("keep-me", "Offline title", "Offline artist", pinned.length(), 3)),
            vault.pinnedTracks(),
        )
        source.delete()
        dir.deleteRecursively()
    }

    @Test
    fun `removing a pinned download deletes its bytes and index entry`() {
        val (_, vault) = cache()
        val source = File.createTempFile("trosic-remove-pinned", "").apply { writeBytes(ByteArray(128)) }
        val entry = vault.fileFor("remove-me", "MP3_320")
        vault.write(entry, source)
        vault.remember("remove-me", entry, "remove-me", format = "MP3_320", quality = 3)
        assertTrue(vault.pin("remove-me", "Title", "Artist"))

        assertTrue(vault.removePinned("remove-me"))
        assertFalse(entry.exists())
        assertTrue(vault.pinnedTracks().isEmpty())
        assertNull(vault.lookup("remove-me"))
        source.delete()
    }

    @Test
    fun `pinned downloads cannot collectively exceed the configured limit`() {
        val (_, vault) = cache(maxBytes = 1024L * 1024L)
        val source = File.createTempFile("trosic-pin-budget", "").apply {
            writeBytes(ByteArray(600 * 1024) { (it % 251).toByte() })
        }
        val first = vault.fileFor("first", "MP3_320")
        vault.write(first, source)
        vault.remember("first", first, "first", format = "MP3_320", quality = 3)
        assertTrue(vault.pin("first", "First", "Artist"))

        val second = vault.fileFor("second", "MP3_320")
        vault.write(second, source)
        vault.remember("second", second, "second", format = "MP3_320", quality = 3)

        assertFalse("the second item would exceed the pinned-byte budget", vault.pin("second", "Second", "Artist"))
        assertTrue(first.isFile)
        source.delete()
    }

    @Test
    fun `a track larger than the configured cache limit cannot be pinned`() {
        val (_, vault) = cache(maxBytes = 1024)
        val source = File.createTempFile("trosic-too-large", "").apply { writeBytes(ByteArray(4096)) }
        val entry = vault.fileFor("large", "MP3_320")
        vault.write(entry, source)
        vault.remember("large", entry, "large", format = "MP3_320", quality = 3)

        assertFalse(vault.pin("large", "Large", "Artist"))
        assertTrue(vault.pinnedTracks().isEmpty())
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
