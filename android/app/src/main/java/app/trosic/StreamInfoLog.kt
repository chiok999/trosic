package app.trosic

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * What the player screen's quality chip shows: `MP3 320kbps`, `FLAC 1411kbps`.
 *
 * It replaces `StreamServer.StreamInfo`. The localhost proxy knew the format and the size
 * because every byte went through it; now bytes go straight from the CDN to the decoder, so the
 * [DeezerDataSource] reports them here when it opens a stream, and the offline answer is read
 * off the downloaded file. Keyed by the id the *UI* knows the track by, which is not always the
 * id whose bytes are fetched - Deezer's fallback rule means those can differ.
 *
 * The map is a cache, not state: losing it costs a blank chip, never a wrong one, so it is
 * bounded and cleared on logout rather than persisted.
 */
object StreamInfoLog {

    data class StreamInfo(val format: String, val size: Long, val source: String) {
        /** The shape `StreamQualityInfo.fromJson` in Dart reads. */
        fun toMap(): Map<String, Any> = mapOf(
            "format" to format,
            "size" to size,
            "source" to source,
        )
    }

    /** The format Deezer actually served, not the one the settings screen asked for. */
    fun formatFor(quality: Int): String = when (quality) {
        QUALITY_FLAC -> "FLAC"
        QUALITY_MP3_320 -> "MP3 320 kbps"
        QUALITY_ASK -> "Auto"
        else -> "MP3 128 kbps"
    }

    /** Translate the broker's winning wire format into the player chip's label. */
    fun formatForWireFormat(format: String?, fallbackQuality: Int): String = when (format) {
        "FLAC_24" -> "FLAC 24"
        "FLAC" -> "FLAC"
        "MP3_320" -> "MP3 320 kbps"
        "MP3_128" -> "MP3 128 kbps"
        "MP3_MISC" -> "Upload"
        else -> formatFor(fallbackQuality)
    }

    private const val QUALITY_FLAC = 9
    private const val QUALITY_MP3_320 = 3
    private const val QUALITY_ASK = 8
    private const val MAX_ENTRIES = 200

    private val infos = ConcurrentHashMap<String, StreamInfo>()

    /** Records a streamed track. @param size the whole file, not the range that was opened. */
    fun recordStream(trackId: String, quality: Int, size: Long) =
        recordStream(trackId, formatFor(quality), size)

    /** Records the resolver's actual wire format, falling back only for legacy/unknown formats. */
    fun recordStream(trackId: String, format: String?, quality: Int, size: Long) {
        recordStream(trackId, formatForWireFormat(format, quality), size)
    }

    private fun recordStream(trackId: String, label: String, size: Long) {
        if (trackId.isEmpty()) return
        // A queue can be thousands of tracks long; the chip only ever asks about the current one.
        if (infos.size >= MAX_ENTRIES) infos.clear()
        infos[trackId] = StreamInfo(label, size, "Stream")
    }

    fun get(trackId: String): StreamInfo? = infos[trackId]

    fun clear() = infos.clear()

    /**
     * The answer for a downloaded track, whose bytes never reach a [DeezerDataSource] at all:
     * media3 opens the `file://` URI directly.
     *
     * Format comes from the file's magic bytes, which is how `StreamServer` told them apart -
     * the offline directory stores files under the bare track id, so there is no extension to
     * look at.
     */
    fun forOfflineFile(file: File): StreamInfo? {
        if (!file.isFile) return null
        return StreamInfo(if (isFlac(file)) "FLAC" else "MP3", file.length(), "Offline")
    }

    private fun isFlac(file: File): Boolean = try {
        file.inputStream().use { input ->
            val magic = ByteArray(4)
            if (input.read(magic) != magic.size) return false
            // "fLaC"
            magic[0] == 0x66.toByte() && magic[1] == 0x4C.toByte() &&
                magic[2] == 0x61.toByte() && magic[3] == 0x43.toByte()
        }
    } catch (e: Exception) {
        false
    }
}
