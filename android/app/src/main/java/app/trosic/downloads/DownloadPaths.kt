package app.trosic.downloads

import app.trosic.core.lyrics.LyricsLine
import java.util.Locale

/**
 * Pure naming rules for downloaded files: the folder layout under the public Music directory,
 * the file names inside it, and the `.lrc` rendering. Kept free of Android types so the rules
 * can be pinned by JVM tests - a path that only fails on a device is a path nobody tests.
 */
internal object DownloadPaths {

    /** Public-music layout: `Music/Trosic/<Artist>/<Album>/`. */
    fun musicRelativePath(artist: String?, album: String?): String =
        "Music/Trosic/${sanitizeSegment(artist, "Unknown artist")}/${sanitizeSegment(album, "Unknown album")}"

    /**
     * One path segment (folder or file name stem) made safe for every filesystem a listener
     * might copy the file to afterwards: path separators and the characters Windows and
     * several archives forbid are flattened to spaces, whitespace is collapsed, and a blank
     * result falls back instead of naming a folder "".
     */
    fun sanitizeSegment(raw: String?, fallback: String): String {
        if (raw.isNullOrBlank()) return fallback
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == '/' || ch == '\\' || ch == ':' || ch == '*' || ch == '?' ||
                    ch == '"' || ch == '<' || ch == '>' || ch == '|' ||
                    ch.code < 0x20 || ch.code == 0x7F -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        var cleaned = sb.toString().replace(WHITESPACE, " ").trim().trim('.', ' ')
        if (cleaned.length > MAX_SEGMENT_LENGTH) {
            cleaned = cleaned.take(MAX_SEGMENT_LENGTH).trim().trimEnd('.', ' ')
        }
        return cleaned.ifBlank { fallback }
    }

    /**
     * File extension for a finished download. The format the broker licensed wins over the
     * requested quality, because a FLAC request served as MP3 320 must not be named `.flac` -
     * players and taggers trust the extension.
     */
    fun audioExtension(format: String?, quality: Int): String {
        val served = format?.uppercase(Locale.ROOT).orEmpty()
        return when {
            served.contains("FLAC") -> "flac"
            served.contains("MP3") -> "mp3"
            quality == 9 -> "flac"
            else -> "mp3"
        }
    }

    fun mimeForExtension(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        else -> "audio/mpeg"
    }

    fun audioFileName(title: String?, extension: String): String =
        "${sanitizeSegment(title, "Unknown title")}.$extension"

    fun lrcFileName(title: String?): String =
        "${sanitizeSegment(title, "Unknown title")}.lrc"

    /**
     * Renders synced lines as an `.lrc` sidecar other players pick up by naming convention:
     * same folder, same stem as the audio file. Timestamps are `[mm:ss.cc]` with total minutes
     * (a long mix passes 59 and keeps counting in the minutes field, as LRC readers expect).
     */
    fun renderLrc(
        lines: List<LyricsLine>,
        title: String?,
        artist: String?,
        album: String?,
    ): String = buildString {
        if (!title.isNullOrBlank()) append("[ti:").append(title.trim()).append("]\n")
        if (!artist.isNullOrBlank()) append("[ar:").append(artist.trim()).append("]\n")
        if (!album.isNullOrBlank()) append("[al:").append(album.trim()).append("]\n")
        append("[by:Trosic]\n")
        for (line in lines) {
            val ms = line.startMs.coerceAtLeast(0L)
            val totalSeconds = ms / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            val centiseconds = (ms % 1000) / 10
            append('[')
                .append(minutes.toString().padStart(2, '0')).append(':')
                .append(seconds.toString().padStart(2, '0')).append('.')
                .append(centiseconds.toString().padStart(2, '0'))
                .append(']')
                .append(line.text.replace('\n', ' ').trim())
                .append('\n')
        }
    }

    private val WHITESPACE = Regex("\\s+")

    /** Comfortably under the 255-byte component limits of the filesystems files get copied to. */
    private const val MAX_SEGMENT_LENGTH = 120
}
