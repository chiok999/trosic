package app.trosic.downloads

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The download tagger, byte for byte: downloaded files must carry their title, artist,
 * album and cover into any player (Refreezer embeds all of them; Trosic's previous
 * jaudiotagger path silently embedded nothing on a phone, which is how this writer came
 * to exist - see `DownloadTags`). These tests build tiny synthetic MP3/FLAC files, tag
 * them, and parse the results back with readers written here, not with the writer's own
 * code, so a framing bug cannot agree with itself.
 */
class DownloadTagsTest {

    private val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5)

    private fun spec() = DownloadSpec(
        trackId = "42",
        streamUriString = "",
        title = "Song Ü",
        artist = "The Artist",
        album = "The Album",
        albumArtist = "Album Artist",
        trackNumber = 3,
        discNumber = 1,
        year = "2024",
        coverUrl = null,
        durationMs = null,
        quality = 3,
    )

    private fun indexOfByte(bytes: ByteArray, value: Int, from: Int): Int {
        for (i in from until bytes.size) {
            if (bytes[i].toInt() == value) return i
        }
        return -1
    }

    private fun tempFile(name: String, bytes: ByteArray): File {
        val dir = Files.createTempDirectory("trosic-tags").toFile()
        return File(dir, name).apply { writeBytes(bytes) }
    }

    // ------------------------------------------------------------------ synthetic files

    /** Fake MP3 audio: frame-sync bytes plus a recognisable payload. */
    private val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x44) +
        "fake-mpeg-frames".toByteArray(Charsets.US_ASCII)

    /** A minimal pre-existing ID3v2.3 tag holding one stale TIT2, as a CDN file may carry. */
    private fun existingId3(): ByteArray {
        val payload = byteArrayOf(1, 0xFF.toByte(), 0xFE.toByte()) + "Old".toByteArray(Charsets.UTF_16LE)
        val frame = ByteArrayOutputStream().apply {
            write("TIT2".toByteArray(Charsets.US_ASCII))
            write(payload.size ushr 24); write(payload.size ushr 16); write(payload.size ushr 8); write(payload.size)
            write(0); write(0)
            write(payload)
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), 'T'.code.toByte(), 3, 0, 0))
            write(byteArrayOf(0, 0, 0, frame.size.toByte()))
            write(frame)
        }.toByteArray()
    }

    private fun flacBlock(type: Int, payload: ByteArray, last: Boolean): ByteArray =
        ByteArrayOutputStream().apply {
            write((if (last) 0x80 else 0) or type)
            write(payload.size ushr 16); write(payload.size ushr 8); write(payload.size)
            write(payload)
        }.toByteArray()

    private val streamInfo = ByteArray(34) { it.toByte() }

    /** A Vorbis comment body by hand, the old one a tagged file would already carry. */
    private fun existingComment(): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(v: Int) { out.write(v); out.write(v ushr 8); out.write(v ushr 16); out.write(v ushr 24) }
        val vendor = "old".toByteArray(Charsets.UTF_8)
        le32(vendor.size); out.write(vendor)
        le32(1)
        val entry = "TITLE=Old".toByteArray(Charsets.UTF_8)
        le32(entry.size); out.write(entry)
        return out.toByteArray()
    }

    private val frames = "fake-flac-frames".toByteArray(Charsets.US_ASCII)

    // --------------------------------------------------------------------- MP3 readers

    private fun parseId3(bytes: ByteArray): Pair<Map<String, ByteArray>, Int> {
        assertEquals("ID3", String(bytes, 0, 3, Charsets.UTF_8))
        assertEquals(3, bytes[3].toInt())
        var size = 0L
        for (i in 6..9) size = (size shl 7) or (bytes[i].toLong() and 0x7F)
        val frames = mutableMapOf<String, ByteArray>()
        var offset = 10
        val end = 10 + size.toInt()
        while (offset + 10 <= end) {
            val id = String(bytes, offset, 4, Charsets.UTF_8)
            val frameSize = ((bytes[offset + 4].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 5].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 6].toInt() and 0xFF) shl 8) or
                (bytes[offset + 7].toInt() and 0xFF)
            frames[id] = bytes.copyOfRange(offset + 10, offset + 10 + frameSize)
            offset += 10 + frameSize
        }
        assertEquals(end, offset)
        return frames to end
    }

    private fun textOf(payload: ByteArray): String {
        // Encoding 1: FF FE BOM, then UTF-16LE.
        assertEquals(1, payload[0].toInt())
        return String(payload, 3, payload.size - 3, Charsets.UTF_16LE)
    }

    // -------------------------------------------------------------------- FLAC readers

    private data class ParsedBlock(val type: Int, val last: Boolean, val payload: ByteArray)

    private fun parseFlac(bytes: ByteArray): Pair<List<ParsedBlock>, ByteArray> {
        assertEquals("fLaC", String(bytes, 0, 4, Charsets.UTF_8))
        val blocks = mutableListOf<ParsedBlock>()
        var offset = 4
        while (true) {
            val header = bytes[offset].toInt() and 0xFF
            val length = ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
            blocks += ParsedBlock(header and 0x7F, header and 0x80 != 0, bytes.copyOfRange(offset + 4, offset + 4 + length))
            offset += 4 + length
            if (header and 0x80 != 0) break
        }
        return blocks to bytes.copyOfRange(offset, bytes.size)
    }

    private fun parseVorbis(payload: ByteArray): Map<String, String> {
        fun le32(at: Int) =
            (payload[at].toInt() and 0xFF) or ((payload[at + 1].toInt() and 0xFF) shl 8) or
                ((payload[at + 2].toInt() and 0xFF) shl 16) or ((payload[at + 3].toInt() and 0xFF) shl 24)
        var offset = 0
        val vendorLength = le32(offset); offset += 4 + vendorLength
        val count = le32(offset); offset += 4
        val entries = mutableMapOf<String, String>()
        repeat(count) {
            val length = le32(offset); offset += 4
            val entry = String(payload, offset, length, Charsets.UTF_8)
            offset += length
            val split = entry.indexOf('=')
            entries[entry.substring(0, split)] = entry.substring(split + 1)
        }
        return entries
    }

    private fun be32(bytes: ByteArray, at: Int): Int =
        ((bytes[at].toInt() and 0xFF) shl 24) or ((bytes[at + 1].toInt() and 0xFF) shl 16) or
            ((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF)

    // -------------------------------------------------------------------------- tests

    @Test
    fun `an MP3 gains ID3v2_3 frames and the cover, replacing any tag it arrived with`() {
        val file = tempFile("song.mp3", existingId3() + audio)

        DownloadTags.apply(file, spec(), cover)

        val bytes = file.readBytes()
        val (framesById, audioStart) = parseId3(bytes)
        assertEquals("Song Ü", textOf(framesById.getValue("TIT2")))
        assertEquals("The Artist", textOf(framesById.getValue("TPE1")))
        assertEquals("Album Artist", textOf(framesById.getValue("TPE2")))
        assertEquals("The Album", textOf(framesById.getValue("TALB")))
        assertEquals("3", textOf(framesById.getValue("TRCK")))
        assertEquals("1", textOf(framesById.getValue("TPOS")))
        assertEquals("2024", textOf(framesById.getValue("TYER")))

        val apic = framesById.getValue("APIC")
        assertEquals(0, apic[0].toInt())
        val mimeEnd = indexOfByte(apic, 0, 1)
        assertEquals("image/jpeg", String(apic, 1, mimeEnd - 1, Charsets.US_ASCII))
        assertEquals(3, apic[mimeEnd + 1].toInt())
        assertArrayEquals(cover, apic.copyOfRange(apic.size - cover.size, apic.size))

        // The stale tag is gone and the audio is byte-identical after the new one.
        assertArrayEquals(audio, bytes.copyOfRange(audioStart, bytes.size))
        assertTrue(String(bytes, audioStart, 4, Charsets.ISO_8859_1) != "ID3")
    }

    @Test
    fun `an untagged MP3 gains the tag in front of its first frame`() {
        val file = tempFile("song.mp3", audio)

        DownloadTags.apply(file, spec(), cover)

        val bytes = file.readBytes()
        val (_, audioStart) = parseId3(bytes)
        assertArrayEquals(audio, bytes.copyOfRange(audioStart, bytes.size))
    }

    @Test
    fun `a FLAC gains a comment and a picture block after STREAMINFO`() {
        val original = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.US_ASCII))
            write(flacBlock(0, streamInfo, last = false))
            write(flacBlock(4, existingComment(), last = false))
            write(flacBlock(7, ByteArray(8), last = true)) // padding
            write(frames)
        }.toByteArray()
        val file = tempFile("song.flac", original)

        DownloadTags.apply(file, spec(), cover)

        val (blocks, remaining) = parseFlac(file.readBytes())
        assertEquals(listOf(0, 4, 6, 7), blocks.map { it.type })
        assertEquals(listOf(false, false, false, true), blocks.map { it.last })
        assertArrayEquals(streamInfo, blocks[0].payload)

        val comment = parseVorbis(blocks[1].payload)
        assertEquals("Song Ü", comment["TITLE"])
        assertEquals("The Artist", comment["ARTIST"])
        assertEquals("The Album", comment["ALBUM"])
        assertEquals("Album Artist", comment["ALBUMARTIST"])
        assertEquals("3", comment["TRACKNUMBER"])
        assertEquals("1", comment["DISCNUMBER"])
        assertEquals("2024", comment["DATE"])

        val picture = blocks[2].payload
        assertEquals(3, be32(picture, 0))
        val mimeLength = be32(picture, 4)
        assertEquals("image/jpeg", String(picture, 8, mimeLength, Charsets.UTF_8))
        val dataLengthAt = 8 + mimeLength + 4 + 16 // type, mime length+bytes, description length, dimensions
        val dataLength = be32(picture, dataLengthAt)
        assertEquals(cover.size, dataLength)
        assertArrayEquals(cover, picture.copyOfRange(dataLengthAt + 4, dataLengthAt + 4 + dataLength))

        // Padding and frames survive untouched; the old comment did not.
        assertArrayEquals(ByteArray(8), blocks[3].payload)
        assertArrayEquals(frames, remaining)
    }

    @Test
    fun `a minimal FLAC keeps its frames after the inserted blocks`() {
        val original = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.US_ASCII))
            write(flacBlock(0, streamInfo, last = true))
            write(frames)
        }.toByteArray()
        val file = tempFile("song.flac", original)

        DownloadTags.apply(file, spec(), null)

        val (blocks, remaining) = parseFlac(file.readBytes())
        assertEquals(listOf(0, 4), blocks.map { it.type })
        assertEquals(listOf(false, true), blocks.map { it.last })
        assertArrayEquals(frames, remaining)
    }

    @Test
    fun `unknown formats and empty specs leave the file alone`() {
        val ogg = tempFile("song.ogg", "OggS-not-really-ogg".toByteArray(Charsets.US_ASCII))
        val before = ogg.readBytes()
        DownloadTags.apply(ogg, spec(), cover)
        assertArrayEquals(before, ogg.readBytes())

        val blank = spec().copy(title = null, artist = null, album = null, albumArtist = null, trackNumber = null, discNumber = null, year = null)
        val mp3 = tempFile("song.mp3", audio)
        DownloadTags.apply(mp3, blank, null)
        assertArrayEquals(audio, mp3.readBytes())
    }
}
