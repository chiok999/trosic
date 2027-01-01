package app.trosic.downloads

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Writes the catalogue metadata into a finished audio file - ID3v2.3 for MP3, a Vorbis
 * comment plus a front-cover picture block for FLAC - so the plain files in `Music/Trosic`
 * carry their title, artist, album and cover into any other player, not just Trosic (the
 * local library reads those same tags back through MediaStore, artwork included).
 *
 * Written by hand, deliberately. The previous implementation went through jaudiotagger, a
 * desktop-JVM library whose Android story is a pile of `-dontwarn` rules for classes that
 * do not exist here (see the git history of `proguard-rules.pro`): on a phone its write
 * path died inside this file's swallow-all wrapper and downloaded files carried no tags at
 * all - no artist, no cover - while Refreezer's downloads arrive with both. ID3v2.3 and
 * FLAC metadata are small, fixed formats; writing them directly is deterministic on every
 * build type and testable byte for byte (`DownloadTagsTest`).
 *
 * Detection is by magic bytes, never by extension: the broker's format naming has fooled
 * extensions before, and a tagger that trusts the name tags the wrong format or none.
 * The audio itself is never loaded whole - kept metadata ranges and frames are copied
 * from the staging file into a sibling temp file, renamed over the original only when
 * complete. Every failure leaves the audio exactly as it was: a file that refuses tags is
 * still a playable download, and failing the whole download over a picture would lose the
 * listener the audio.
 */
internal object DownloadTags {

    fun apply(file: File, spec: DownloadSpec, coverBytes: ByteArray?) {
        runCatching { write(file, spec, coverBytes) }
    }

    private fun write(file: File, spec: DownloadSpec, coverBytes: ByteArray?): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        val cover = coverBytes?.takeIf { it.isNotEmpty() }
        val fields = tagFields(spec)
        if (fields.isEmpty() && cover == null) return false
        return RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4).also { raf.readFully(it) }
            when {
                isFlac(magic) -> replaceFlacTags(raf, file, fields, cover)
                isMp3(magic) -> replaceMp3Tags(raf, file, fields, cover)
                else -> false
            }
        }
    }

    /** The metadata a [DownloadSpec] carries, in canonical order, blanks already dropped. */
    private fun tagFields(spec: DownloadSpec): List<Pair<String, String>> {
        val fields = mutableListOf<Pair<String, String>>()
        fun add(key: String, value: String?) {
            if (!value.isNullOrBlank()) fields += key to value.trim()
        }
        add("TITLE", spec.title)
        add("ARTIST", spec.artist)
        add("ALBUM", spec.album)
        add("ALBUMARTIST", spec.albumArtist)
        spec.trackNumber?.takeIf { it > 0 }?.let { fields += "TRACKNUMBER" to it.toString() }
        spec.discNumber?.takeIf { it > 0 }?.let { fields += "DISCNUMBER" to it.toString() }
        add("DATE", spec.year)
        return fields
    }

    // --------------------------------------------------------------------- MP3 (ID3v2.3)

    private fun replaceMp3Tags(
        raf: RandomAccessFile,
        file: File,
        fields: List<Pair<String, String>>,
        cover: ByteArray?,
    ): Boolean {
        val tag = buildId3Tag(fields, cover) ?: return false
        val audioStart = mp3AudioStart(raf)
        val length = raf.length()
        val tmp = taggedSibling(file)
        tmp.outputStream().use { out ->
            out.write(tag)
            copyRange(raf, audioStart, length, out)
        }
        return replaceWith(tmp, file)
    }

    /** Where the audio begins, past any ID3v2 tag the CDN file arrived with. */
    private fun mp3AudioStart(raf: RandomAccessFile): Long {
        val header = ByteArray(10)
        raf.seek(0)
        raf.readFully(header)
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != 'T'.code.toByte()) {
            return 0L
        }
        val size = synchsafe(header, 6)
        val footer = if (header[5].toInt() and 0x10 != 0) 10L else 0L
        return (10L + size + footer).coerceAtMost(raf.length())
    }

    private fun buildId3Tag(fields: List<Pair<String, String>>, cover: ByteArray?): ByteArray? {
        val frames = ByteArrayOutputStream()
        for ((key, value) in fields) {
            val frameId = FRAME_IDS[key] ?: continue
            writeFrame(frames, frameId, textPayload(value))
        }
        if (cover != null) {
            writeFrame(frames, "APIC", apicPayload(cover))
        }
        val body = frames.toByteArray()
        if (body.isEmpty()) return null
        val tag = ByteArrayOutputStream(body.size + 10)
        tag.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), 'T'.code.toByte(), 3, 0, 0))
        tag.write(synchsafeBytes(body.size))
        tag.write(body)
        return tag.toByteArray()
    }

    /** ID3v2.3 text frame body: encoding 1 (UTF-16 with BOM, little-endian here). */
    private fun textPayload(value: String): ByteArray =
        byteArrayOf(1, 0xFF.toByte(), 0xFE.toByte()) + value.toByteArray(Charsets.UTF_16LE)

    /** APIC body: latin-1 encoding byte, MIME, terminator, front-cover type, empty description, image. */
    private fun apicPayload(cover: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(cover.size + 32)
        out.write(0)
        out.write(coverMime(cover).toByteArray(Charsets.US_ASCII))
        out.write(0)
        out.write(3) // front cover
        out.write(0) // empty description terminator (encoding 0 strings end at one NUL)
        out.write(cover)
        return out.toByteArray()
    }

    private fun writeFrame(out: ByteArrayOutputStream, frameId: String, payload: ByteArray) {
        out.write(frameId.toByteArray(Charsets.US_ASCII))
        out.write(payload.size ushr 24)
        out.write(payload.size ushr 16)
        out.write(payload.size ushr 8)
        out.write(payload.size)
        out.write(0)
        out.write(0)
        out.write(payload)
    }

    private fun synchsafeBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 21 and 0x7F).toByte(),
        (value ushr 14 and 0x7F).toByte(),
        (value ushr 7 and 0x7F).toByte(),
        (value and 0x7F).toByte(),
    )

    private fun synchsafe(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0x7F) shl 21) or
            ((bytes[offset + 1].toLong() and 0x7F) shl 14) or
            ((bytes[offset + 2].toLong() and 0x7F) shl 7) or
            (bytes[offset + 3].toLong() and 0x7F)

    // -------------------------------------------------------------------- FLAC (Vorbis)

    private class FlacBlock(val type: Int, val payloadOffset: Long, val payloadLength: Int)

    private fun replaceFlacTags(
        raf: RandomAccessFile,
        file: File,
        fields: List<Pair<String, String>>,
        cover: ByteArray?,
    ): Boolean {
        val length = raf.length()
        val blocks = mutableListOf<FlacBlock>()
        var offset = 4L
        while (offset + 4 <= length) {
            raf.seek(offset)
            val header = raf.read()
            if (header < 0) break
            val blockLength = (raf.read() shl 16) or (raf.read() shl 8) or raf.read()
            if (blockLength < 0) return false
            blocks += FlacBlock(header and 0x7F, offset + 4, blockLength)
            offset += 4 + blockLength
            if (header and 0x80 != 0) break
        }
        val framesStart = offset.coerceAtMost(length)
        // STREAMINFO must stay first and byte-identical; without it this is not a FLAC a
        // decoder will accept, tags or no tags, so leave the file alone.
        val streamInfo = blocks.firstOrNull { it.type == FLAC_STREAMINFO } ?: return false

        val comment = if (fields.isEmpty()) null else vorbisComment(fields)
        val picture = cover?.let { flacPicture(it) }
        val kept = blocks.filter { it.type != FLAC_STREAMINFO && it.type != FLAC_VORBIS_COMMENT && it.type != FLAC_PICTURE }

        // New block order: STREAMINFO (byte-identical), our comment, our picture, then
        // everything the file already had that is none of those (padding included);
        // the audio frames follow untouched. Each step knows its type, its payload
        // length for the header, and how to write the payload (copied range or bytes).
        val steps = mutableListOf<Triple<Int, Long, (java.io.OutputStream) -> Unit>>()
        steps += Triple(FLAC_STREAMINFO, streamInfo.payloadLength.toLong()) { out ->
            copyRange(raf, streamInfo.payloadOffset, streamInfo.payloadOffset + streamInfo.payloadLength, out)
        }
        if (comment != null) {
            steps += Triple(FLAC_VORBIS_COMMENT, comment.size.toLong()) { out -> out.write(comment) }
        }
        if (picture != null) {
            steps += Triple(FLAC_PICTURE, picture.size.toLong()) { out -> out.write(picture) }
        }
        for (block in kept) {
            steps += Triple(block.type, block.payloadLength.toLong()) { out ->
                copyRange(raf, block.payloadOffset, block.payloadOffset + block.payloadLength, out)
            }
        }

        val tmp = taggedSibling(file)
        tmp.outputStream().use { out ->
            out.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))
            steps.forEachIndexed { index, (type, payloadLength, writePayload) ->
                out.write((if (index == steps.lastIndex) 0x80 else 0) or type)
                out.write((payloadLength ushr 16 and 0xFF).toInt())
                out.write((payloadLength ushr 8 and 0xFF).toInt())
                out.write((payloadLength and 0xFF).toInt())
                writePayload(out)
            }
            copyRange(raf, framesStart, length, out)
        }
        return replaceWith(tmp, file)
    }

    /** A Vorbis comment block body: vendor "Trosic", then KEY=value entries, all little-endian lengths. */
    private fun vorbisComment(fields: List<Pair<String, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        fun le32(value: Int) {
            out.write(value)
            out.write(value ushr 8)
            out.write(value ushr 16)
            out.write(value ushr 24)
        }
        val vendor = "Trosic".toByteArray(Charsets.UTF_8)
        le32(vendor.size)
        out.write(vendor)
        le32(fields.size)
        for ((key, value) in fields) {
            val entry = "$key=$value".toByteArray(Charsets.UTF_8)
            le32(entry.size)
            out.write(entry)
        }
        return out.toByteArray()
    }

    /** A FLAC picture block body: front cover, MIME, no description, unmeasured dimensions, image. */
    private fun flacPicture(cover: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(cover.size + 48)
        fun be32(value: Int) {
            out.write(value ushr 24)
            out.write(value ushr 16)
            out.write(value ushr 8)
            out.write(value)
        }
        be32(3) // front cover
        val mime = coverMime(cover).toByteArray(Charsets.US_ASCII)
        be32(mime.size)
        out.write(mime)
        be32(0) // no description
        be32(0) // width, height, colour depth, colours: unknown is honest zero
        be32(0)
        be32(0)
        be32(0)
        be32(cover.size)
        out.write(cover)
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------- shared

    private fun isFlac(magic: ByteArray): Boolean =
        magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
            magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte()

    private fun isMp3(magic: ByteArray): Boolean =
        (magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() && magic[2] == 'T'.code.toByte()) ||
            (magic[0] == 0xFF.toByte() && (magic[1].toInt() and 0xE0) == 0xE0)

    private fun coverMime(cover: ByteArray): String =
        if (cover.size >= 4 &&
            cover[0] == 0x89.toByte() && cover[1] == 0x50.toByte() &&
            cover[2] == 0x4E.toByte() && cover[3] == 0x47.toByte()
        ) {
            "image/png"
        } else {
            "image/jpeg"
        }

    private fun taggedSibling(file: File): File {
        val dir = file.absoluteFile.parentFile ?: error("No parent directory for ${file.path}")
        val tmp = File(dir, file.name + ".tagged")
        tmp.delete()
        return tmp
    }

    /** Renames the finished temp file over the original; on any failure the original stands. */
    private fun replaceWith(tmp: File, file: File): Boolean {
        if (tmp.renameTo(file)) return true
        tmp.delete()
        return false
    }

    private fun copyRange(raf: RandomAccessFile, from: Long, to: Long, out: java.io.OutputStream) {
        raf.seek(from)
        var remaining = to - from
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private val FRAME_IDS = mapOf(
        "TITLE" to "TIT2",
        "ARTIST" to "TPE1",
        "ALBUM" to "TALB",
        "ALBUMARTIST" to "TPE2",
        "TRACKNUMBER" to "TRCK",
        "DISCNUMBER" to "TPOS",
        "DATE" to "TYER",
    )

    private const val FLAC_STREAMINFO = 0
    private const val FLAC_VORBIS_COMMENT = 4
    private const val FLAC_PICTURE = 6
}
