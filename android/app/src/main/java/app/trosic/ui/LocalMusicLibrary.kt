package app.trosic.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** A device-owned audio row. The content URI is its stable identity and playback source. */
data class LocalTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val artworkUri: String,
    val path: String?,
    val trackNumber: Int?,
)

/**
 * MediaStore-backed local music, following BitChord's useful invariants without importing its
 * account/download model: one canonical content URI per file, tolerant metadata, and a second
 * vendor-independent junk-audio filter.
 */
object LocalMusicRepository {
    private val musicExtensions = setOf("mp3", "m4a", "mp4", "flac", "ogg", "opus", "aac", "wav", "3gp")
    private val nonMusicPathSegments = listOf(
        "/alarms/", "/notifications/", "/ringtones/", "/podcasts/", "/audiobooks/",
        "/recordings/", "/voice recorder/", "/sound_recorder/", "/call_rec/", "/whatsapp voice notes/",
    )

    fun permission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    suspend fun scan(context: Context): List<LocalTrack> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext emptyList()
        val rows = ArrayList<LocalTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TRACK,
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val pathColumn = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val trackColumn = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameColumn).orEmpty()
                    val path = pathColumn.takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getString)
                    val duration = cursor.getLong(durationColumn).coerceAtLeast(0L)
                    if (!isEligible(duration, displayName, path)) continue
                    val id = cursor.getLong(idColumn)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val rawTitle = cursor.getString(titleColumn).cleanTag()
                    val title = rawTitle?.removeExtension() ?: displayName.removeExtension().ifBlank { "Track $id" }
                    val artist = cursor.getString(artistColumn).cleanTag() ?: "Unknown Artist"
                    val album = cursor.getString(albumColumn).cleanTag()
                    val rawTrack = trackColumn.takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getInt)
                    rows += LocalTrack(
                        uri = uri.toString(),
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = duration,
                        artworkUri = Uri.withAppendedPath(uri, "albumart").toString(),
                        path = path,
                        trackNumber = trackNumber(rawTrack),
                    )
                }
            }
        }
        rows
    }

    internal fun isEligible(durationMs: Long, displayName: String, path: String?): Boolean {
        if (durationMs in 1L until MIN_MUSIC_DURATION_MS) return false
        val name = path?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: displayName
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension !in musicExtensions) return false
        val normalizedPath = path?.replace('\\', '/')?.lowercase(Locale.ROOT) ?: return true
        return nonMusicPathSegments.none(normalizedPath::contains)
    }

    internal fun trackNumber(raw: Int?): Int? {
        if (raw == null || raw <= 0) return null
        val unpacked = if (raw >= 1000) raw % 1000 else raw
        return unpacked.takeIf { it in 1..999 }
    }

    private fun String?.cleanTag(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }

    private fun String.removeExtension(): String = substringBeforeLast('.', this).trim().ifBlank { this }

    private const val MIN_MUSIC_DURATION_MS = 30_000L
}
