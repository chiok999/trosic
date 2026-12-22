package app.trosic

import app.trosic.core.stream.DeezerStreamUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.spec.SecretKeySpec

/**
 * A kept track plays with no network, and refuses to play when the kept copy is not the copy
 * that was asked for.
 *
 * The decryption key needs only the track id and the fallback secret
 * (`DeezerCrypto.trackKey`), so what this proves is that everything else a stream needs is
 * recoverable from the vault alone.
 */
class OfflineLookupTest {

    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    private fun vault(maxBytes: Long = 64L * 1024 * 1024): Pair<File, SealedStreamCache> {
        val dir = File.createTempFile("trosic-offline", "").also {
            it.delete()
            it.mkdirs()
        }
        return dir to SealedStreamCache(dir, key, maxBytes = maxBytes)
    }

    /** Writes a real sealed entry and records it, which is what a completed stream does. */
    private fun keep(
        vault: SealedStreamCache,
        uiTrackId: String,
        servedId: String = uiTrackId,
        quality: Int = 3,
        format: String? = "MP3_320",
    ): File {
        val source = File.createTempFile("trosic-incoming", "").apply {
            writeBytes(ByteArray(40 * 1024) { (it % 251).toByte() })
        }
        val entry = vault.fileFor(servedId, format ?: "MP3_320")
        vault.write(entry, source, SealedStreamCache.Facts(effectiveId = servedId))
        vault.remember(uiTrackId, entry, servedId, format = format, quality = quality)
        source.delete()
        return entry
    }

    private fun uri(trackId: String, quality: Int = 3) = DeezerStreamUri(
        quality = quality,
        trackId = trackId,
        streamTrackId = trackId,
        trackToken = "token",
        mediaVersion = "1",
        md5Origin = "md5",
    )

    @Test
    fun aKeptTrackIsFoundWithNoResolve() {
        val (_, vault) = vault()
        keep(vault, uiTrackId = "3135556", servedId = "3135556")

        val hit = OfflineLookup.hit(vault, uri("3135556"))

        assertTrue("a kept track must be playable offline", hit != null)
        assertEquals("3135556", hit!!.stream.effectiveTrackId)
        assertTrue(hit.stream.encrypted)
        assertEquals(3, hit.stream.quality)
        assertEquals("MP3_320", hit.stream.format)
        assertTrue(hit.file.isFile)
    }

    @Test
    fun localMusicRequiresUserPinnedEntriesButHybridMayUseTheStreamCache() {
        val (_, vault) = vault()
        keep(vault, uiTrackId = "pin-me")
        assertTrue(OfflineLookup.hit(vault, uri("pin-me")) != null)
        assertNull(OfflineLookup.hit(vault, uri("pin-me"), requirePinned = true))

        assertTrue(vault.pin("pin-me", "Pinned", "Artist"))
        assertTrue(OfflineLookup.hit(vault, uri("pin-me"), requirePinned = true) != null)
    }

    @Test
    fun theIdDeezerActuallyServedIsTheOneUsedForTheKey() {
        // Fallback means the entry holds another id's bytes; the key follows the served id.
        val (_, vault) = vault()
        keep(vault, uiTrackId = "3135556", servedId = "999999")

        val hit = OfflineLookup.hit(vault, uri("3135556"))

        assertEquals("999999", hit!!.stream.effectiveTrackId)
    }

    @Test
    fun anAutoQualityRequestFindsItsSavedServedFormatOffline() {
        val (_, vault) = vault()
        // The URI asks for Auto (8), while Deezer's resolver selects and reports MP3_320.
        // The vault must key the match by the requested quality and retain the actual format.
        keep(vault, uiTrackId = "auto-track", quality = 8, format = "MP3_320")

        val hit = OfflineLookup.hit(vault, uri("auto-track", quality = 8))

        assertEquals(8, hit!!.stream.quality)
        assertEquals("MP3_320", hit.stream.format)
    }

    @Test
    fun aTrackThatWasNeverKeptIsResolvedAsBefore() {
        val (_, vault) = vault()

        assertNull(OfflineLookup.hit(vault, uri("nothing")))
    }

    @Test
    fun aKeptCopyAtAnotherQualityIsNotServed() {
        // Serving the wrong quality silently is the failure this guards.
        val (_, vault) = vault()
        keep(vault, uiTrackId = "1", quality = 3)

        assertNull(OfflineLookup.hit(vault, uri("1", quality = 9)))
        assertTrue(OfflineLookup.hit(vault, uri("1", quality = 3)) != null)
    }

    @Test
    fun anEntryWhoseFileIsGoneIsNotAHitAndItsIndexLineGoes() {
        // Evicted or cleared between runs: the index must not answer with a missing file.
        val (_, vault) = vault()
        val entry = keep(vault, uiTrackId = "1")
        assertTrue(entry.delete())

        assertNull(OfflineLookup.hit(vault, uri("1")))
        assertNull("the stale line should have been dropped", vault.lookup("1"))
    }

    @Test
    fun aDamagedEntryIsRemovedSoItCostsOneDownloadAndNoMore() {
        val (_, vault) = vault()
        val entry = keep(vault, uiTrackId = "1")
        // Flip a byte in the middle of the sealed body: authentication must fail.
        val bytes = entry.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        entry.writeBytes(bytes)

        val hit = OfflineLookup.hit(vault, uri("1"))

        assertTrue("the hit is answered from the index, which cannot know yet", hit != null)
        assertNull("reading it must fail and delete it", vault.read(hit!!.file))
        assertTrue("a damaged entry is removed, not retried", !hit.file.exists())
    }

    @Test
    fun theIndexIsMetadataAndNotCountedOrEvicted() {
        val (dir, vault) = vault(maxBytes = 1024L * 1024L)
        keep(vault, uiTrackId = "1")
        val before = vault.used()

        vault.evict()

        assertTrue("the index must survive eviction", File(dir, ".vault-index.json").isFile)
        assertEquals("the index is not music and must not be counted", before, vault.used())
    }

    @Test
    fun theIndexSurvivesABudgetOfNothing() {
        // evict() with a zero budget removes every entry, and the index must still be there for
        // the next launch to find out that nothing is kept.
        val (dir, vault) = vault(maxBytes = 0)
        keep(vault, uiTrackId = "1")

        vault.evict()

        assertTrue(File(dir, ".vault-index.json").isFile)
    }

    @Test
    fun theIndexIsWrittenAtomicallyAndReadBack() {
        val (dir, vault) = vault()
        keep(vault, uiTrackId = "a", servedId = "a")
        keep(vault, uiTrackId = "b", servedId = "b", quality = 9, format = "FLAC")

        // A reopened vault reads the same index, which is what the next launch does.
        val reopened = SealedStreamCache(dir, key)
        assertEquals("a", reopened.lookup("a")!!.first.effectiveId)
        assertEquals(9, reopened.lookup("b")!!.first.quality)
        assertEquals("FLAC", reopened.lookup("b")!!.first.format)
    }
}
