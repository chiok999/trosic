package app.trosic.ui.lyricsshare

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Writes the finished card where the phone keeps pictures, and hands it to
 * other apps — the two exits every share card needs.
 *
 * Saving is MediaStore-first (Pictures/Trosic) so the card shows up in the
 * gallery with no permission dance on modern Android; sharing goes through
 * the app's FileProvider cache, the same authority the Replay exports use.
 * Everything here fails soft into `false`/`null`: an export problem is a
 * message in the sheet, never a crash.
 */

/** Copies [bitmap] into Pictures/Trosic as a PNG named for the song. */
internal suspend fun saveCardToGallery(context: Context, bitmap: Bitmap, title: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val bytes = ByteArrayOutputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
            val name = "trosic-lyrics-${slug(title)}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                // Pending while it is written: the gallery doesn't list the row
                // until it is cleared, so "Saved" never names a half-written file.
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Trosic")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("no row")
                try {
                    val written = resolver.openOutputStream(uri)?.use { sink ->
                        sink.write(bytes)
                        bytes.size
                    } ?: error("no stream")
                    check(written == bytes.size) { "short write" }
                    val published = resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                        null,
                        null,
                    )
                    check(published == 1) { "not published" }
                } catch (error: Throwable) {
                    try {
                        resolver.delete(uri, null, null)
                    } catch (cleanupError: Throwable) {
                        // Best effort: an unpublished row is swept by the media store.
                    }
                    throw error
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Trosic")
                dir.mkdirs()
                File(dir, name).writeBytes(bytes)
            }
            true
        }.getOrDefault(false)
    }

/** The card as a PNG in the share cache, ready for [shareCardIntent]. */
internal suspend fun cacheCardForSharing(context: Context, bitmap: Bitmap): File? =
    withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "lyrics-share").apply { mkdirs() }
            val out = File(dir, "trosic-lyrics.png")
            out.outputStream().use { sink ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, sink))
            }
            out
        }.getOrNull()
    }

/** Copies the exported [file] into Movies/Trosic as an MP4 named for the song. */
internal suspend fun saveVideoToGallery(context: Context, file: File, title: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val name = "trosic-lyrics-${slug(title)}.mp4"
            val expected = file.length()
            if (expected == 0L) error("empty export")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Trosic")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("no row")
                try {
                    val written = resolver.openOutputStream(uri)?.use { sink ->
                        file.inputStream().use { source -> source.copyTo(sink) }
                    } ?: error("no stream")
                    check(written == expected) { "short write" }
                    val published = resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                        null,
                        null,
                    )
                    check(published == 1) { "not published" }
                } catch (error: Throwable) {
                    try {
                        resolver.delete(uri, null, null)
                    } catch (cleanupError: Throwable) {
                        // Best effort: an unpublished row is swept by the media store.
                    }
                    throw error
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Trosic")
                dir.mkdirs()
                file.copyTo(File(dir, name), overwrite = true)
            }
            true
        }.getOrDefault(false)
    }

/** [file] handed to another app, through the same FileProvider folder the Replay uses. */
internal fun shareCardIntent(context: Context, file: File, mimeType: String = "image/png"): Intent? = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}.getOrNull()

private fun slug(title: String): String {
    val slug = title.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(40)
    return slug.ifEmpty { "card" }
}
