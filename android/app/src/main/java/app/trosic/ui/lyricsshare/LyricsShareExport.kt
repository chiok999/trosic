package app.trosic.ui.lyricsshare

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Writes the finished card where the phone keeps pictures, and hands it to
 * other apps — the two exits every share card needs.
 *
 * Saving is MediaStore-first (Pictures/Trosic) so the card shows up in the
 * gallery with no permission dance on modern Android; on Android 8 and 9
 * (the app's floor) the file is written to the public Pictures folder under
 * the storage permission the sheet requests, and handed to the media scanner
 * so the gallery sees it without a reboot. Sharing goes through the app's
 * FileProvider cache, the same authority the Replay exports use.
 *
 * Every failure is a [ShareExportException] carrying which stage failed and
 * the cause, logged with the stage attached: the sheet turns the stage into
 * an honest message ("couldn't save", not "try fewer lines" for a storage
 * denial), and a crash never replaces that message.
 */

private const val TAG = "LyricsShareExport"

/** Which stage of an export failed — the sheet phrases its message from this, never a guess. */
internal enum class ShareFailure { DRAW, SAVE, SHARE, NO_SHARE_TARGET, ENCODE }

/** An export failure with its stage attached; [cause] is always logged, never swallowed. */
internal class ShareExportException(
    val failure: ShareFailure,
    cause: Throwable? = null,
) : Exception("lyrics share failed at $failure", cause)

/** Copies [bitmap] into Pictures/Trosic as a PNG named for the song. */
internal suspend fun saveCardToGallery(context: Context, bitmap: Bitmap, title: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        try {
            val bytes = ByteArrayOutputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
            val name = galleryFileName(title, "png", System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                insertIntoMediaStore(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, "image/png", "${Environment.DIRECTORY_PICTURES}/Trosic", bytes.size.toLong()) { sink ->
                    sink.write(bytes)
                    bytes.size.toLong()
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Trosic")
                dir.mkdirs()
                val file = File(dir, name)
                file.writeBytes(bytes)
                scanIntoGallery(context, file, "image/png")
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "save picture failed", error)
            Result.failure(ShareExportException(ShareFailure.SAVE, error))
        }
    }

/** The card as a PNG in the share cache, ready for [shareCardIntent]. */
internal suspend fun cacheCardForSharing(context: Context, bitmap: Bitmap): Result<File> =
    withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
            val out = File(dir, "trosic-lyrics.png")
            out.outputStream().use { sink ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, sink))
            }
            Result.success(out)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "cache picture for sharing failed", error)
            Result.failure(ShareExportException(ShareFailure.SHARE, error))
        }
    }

/** Copies the exported [file] into Movies/Trosic as an MP4 named for the song. */
internal suspend fun saveVideoToGallery(context: Context, file: File, title: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        try {
            val name = galleryFileName(title, "mp4", System.currentTimeMillis())
            val expected = file.length()
            check(expected > 0L) { "empty export" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                insertIntoMediaStore(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, name, "video/mp4", "${Environment.DIRECTORY_MOVIES}/Trosic", expected) { sink ->
                    file.inputStream().use { source -> source.copyTo(sink) }
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Trosic")
                dir.mkdirs()
                val target = File(dir, name)
                file.copyTo(target, overwrite = true)
                scanIntoGallery(context, target, "video/mp4")
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e(TAG, "save video failed", error)
            Result.failure(ShareExportException(ShareFailure.SAVE, error))
        }
    }

/**
 * [file] handed to another app, through the FileProvider folder declared in
 * `app_update_paths.xml`. The URI travels both as the stream extra and as
 * clip data (receivers that read the clip on modern Android would otherwise
 * see nothing), under a read grant.
 */
internal fun shareCardIntent(context: Context, file: File, mimeType: String = "image/png"): Result<Intent> {
    val uri = try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (error: Throwable) {
        Log.e(TAG, "FileProvider refused ${file.absolutePath}", error)
        return Result.failure(ShareExportException(ShareFailure.SHARE, error))
    }
    val intent = Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newUri(context.contentResolver, "lyrics", uri)
    return Result.success(intent)
}

/**
 * Sweeps the share cache: renders and clips are working files, not keepsakes,
 * and an unread folder grows by a still picture or a clip per share until the
 * system reclaims it. Anything older than an hour goes, then the oldest
 * until the folder is back under the cap. Best effort, logged, never fatal.
 */
internal suspend fun sweepLyricsShareCache(context: Context) {
    withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, SHARE_CACHE_DIR)
            val files = dir.listFiles()?.filter { it.isFile } ?: return@withContext
            val now = System.currentTimeMillis()
            val fresh = files.filter { file ->
                val keep = now - file.lastModified() < SHARE_CACHE_MAX_AGE_MS
                if (!keep && !file.delete()) {
                    Log.w(TAG, "could not sweep stale share file ${file.name}")
                }
                keep
            }
            var total = fresh.sumOf { it.length() }
            for (file in fresh.sortedBy { it.lastModified() }) {
                if (total <= SHARE_CACHE_MAX_BYTES) break
                if (file.delete()) {
                    total -= file.length()
                } else {
                    Log.w(TAG, "could not sweep share file over cap ${file.name}")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(TAG, "share cache sweep failed", error)
        }
    }
}

/** The media-store insert both gallery saves share: pending while written, published whole. */
private fun insertIntoMediaStore(
    context: Context,
    collection: android.net.Uri,
    displayName: String,
    mimeType: String,
    relativePath: String,
    expectedBytes: Long,
    write: (java.io.OutputStream) -> Long,
) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(collection, values) ?: error("no row for $displayName")
    try {
        // Pending while it is written: the gallery doesn't list the row until
        // it is cleared, so "Saved" never names a half-written file.
        val written = resolver.openOutputStream(uri)?.use { sink -> write(sink) }
            ?: error("no stream for $displayName")
        check(written == expectedBytes) { "short write: $written of $expectedBytes" }
        val published = resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
        check(published == 1) { "not published" }
    } catch (error: Throwable) {
        try {
            resolver.delete(uri, null, null)
        } catch (cleanupError: Throwable) {
            // Best effort: an unpublished row is swept by the media store.
            Log.w(TAG, "could not delete unpublished row $uri", cleanupError)
        }
        throw error
    }
}

/** Android 8/9 writes land in the public folder; the scanner is what makes the gallery notice. */
private fun scanIntoGallery(context: Context, file: File, mimeType: String) {
    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType)) { _, _ -> }
}

/**
 * The gallery name for a saved share: the song's slug plus a timestamp.
 * The timestamp is what keeps a second verse of the same song from
 * overwriting the first — on the pre-Android-10 path the file is written
 * directly under this name, and two saves of one title used to collide.
 * Stamped in UTC so the name is the same whenever it is read back.
 */
internal fun galleryFileName(title: String, extension: String, nowMillis: Long): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(nowMillis))
    return "trosic-lyrics-${slug(title)}-$stamp.$extension"
}

/**
 * A file-name-safe form of the song title: letters in any script survive
 * (a kyiv or kyoto title is not "card"), everything else folds to dashes.
 */
private fun slug(title: String): String {
    val lowered = title.lowercase(Locale.ROOT)
    val out = StringBuilder(lowered.length)
    var lastWasDash = true // trims leading separators as it goes
    for (ch in lowered) {
        if (ch.isLetterOrDigit()) {
            out.append(ch)
            lastWasDash = false
        } else if (!lastWasDash) {
            out.append('-')
            lastWasDash = true
        }
        if (out.length >= 40) break
    }
    val slug = out.trimEnd('-').toString()
    return slug.ifEmpty { "card" }
}

/** The cache folder every share render and clip is written into. */
internal const val SHARE_CACHE_DIR = "lyrics-share"

/** Stale share files this old are swept on the next share-sheet open. */
private const val SHARE_CACHE_MAX_AGE_MS = 60L * 60L * 1_000L

/** Hard ceiling on the share cache, oldest first. */
private const val SHARE_CACHE_MAX_BYTES = 128L * 1024L * 1024L
