package app.trosic.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import java.io.File
import java.io.IOException

/**
 * Publishes finished download files into shared storage.
 *
 * On Android 10 and up this is a MediaStore insert with a relative path - no storage
 * permission, and the file appears in every player's library. The audio lands at
 * `Music/Trosic/<Artist>/<Album>/<Title>.<ext>`; the `.lrc` sidecar takes the same folder
 * with the same stem so players that pair lyrics by name find it.
 *
 * Below Android 10 there is no relative-path MediaStore, so the file is written to the public
 * Music directory directly and indexed with a DATA-column row. The manifest's legacy
 * `WRITE_EXTERNAL_STORAGE` (maxSdk 28) covers the write where the system granted it.
 */
internal object MediaStoreWriter {

    /**
     * Copies [source] into the public Music folder as [displayName] under [relativePath] and
     * returns its content URI. An&#160;existing file with the same name in the same folder is
     * replaced, so re-downloading a track never leaves a `Title (1).mp3` twin behind.
     *
     * @throws IOException when the file cannot be published.
     */
    fun publishAudio(
        context: Context,
        source: File,
        relativePath: String,
        displayName: String,
    ): Uri {
        val mime = DownloadPaths.mimeForExtension(displayName.substringAfterLast('.', "mp3"))
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishModern(context, source, relativePath, displayName, mime, audio = true)
        } else {
            publishLegacy(context, source, relativePath, displayName, mime, audio = true)
        }
    }

    /**
     * Writes a text sidecar (the `.lrc`) beside the audio. Returns null instead of throwing:
     * lyrics are an enhancement to a download, never a reason to fail one.
     */
    fun publishText(
        context: Context,
        text: String,
        relativePath: String,
        displayName: String,
    ): Uri? = runCatching {
        val staging = File(context.cacheDir, "sidecar-$displayName")
        staging.writeText(text)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                publishModern(context, staging, relativePath, displayName, "text/plain", audio = false)
            } else {
                publishLegacy(context, staging, relativePath, displayName, "text/plain", audio = false)
            }
        } finally {
            staging.delete()
        }
    }.getOrNull()

    /** Deletes a published file by the URI string the registry kept for it. */
    fun delete(context: Context, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        val uri = runCatching { uriString.toUri() }.getOrNull() ?: return
        runCatching {
            when (uri.scheme) {
                "content" -> context.contentResolver.delete(uri, null, null)
                "file" -> uri.path?.let { File(it).delete() }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun publishModern(
        context: Context,
        source: File,
        relativePath: String,
        displayName: String,
        mime: String,
        audio: Boolean,
    ): Uri {
        val collection = if (audio) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        findExisting(context, collection, relativePath, displayName)?.let { existing ->
            runCatching { context.contentResolver.delete(existing, null, null) }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: throw IOException("MediaStore refused $displayName")
        try {
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IOException("No output stream for $displayName")
            source.inputStream().use { input -> out.use { output -> input.copyTo(output) } }
        } catch (error: Exception) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw error
        }
        val done = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        context.contentResolver.update(uri, done, null, null)
        return uri
    }

    private fun publishLegacy(
        context: Context,
        source: File,
        relativePath: String,
        displayName: String,
        mime: String,
        @Suppress("UNUSED_PARAMETER") audio: Boolean,
    ): Uri {
        val folder = relativePath.removePrefix("Music/")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            folder,
        )
        dir.mkdirs()
        val dest = File(dir, displayName)
        source.copyTo(dest, overwrite = true)
        val collection = if (audio) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DATA, dest.absolutePath)
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
        }
        return context.contentResolver.insert(collection, values) ?: Uri.fromFile(dest)
    }

    private fun findExisting(
        context: Context,
        collection: Uri,
        relativePath: String,
        displayName: String,
    ): Uri? = runCatching {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
            "${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        context.contentResolver.query(
            collection,
            projection,
            selection,
            arrayOf(displayName, relativePath),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                Uri.withAppendedPath(collection, id.toString())
            } else {
                null
            }
        }
    }.getOrNull()
}
