package app.trosic.updates

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Downloads the checked GitHub APK into app-private cache storage. Call on Dispatchers.IO. */
class AppUpdateDownloader(private val cacheDir: File) {
    fun download(asset: ReleaseApk): File {
        if (!isReleaseDownloadUrl(asset.downloadUrl)) {
            throw IOException("The update URL is not a Trosic GitHub release asset")
        }
        val directory = File(cacheDir, "updates")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the update cache directory")
        }
        val temporary = File(directory, "trosic-update.apk.part")
        val destination = File(directory, "trosic-update.apk")
        temporary.delete()

        val connection = openTrustedConnection(asset.downloadUrl)
        try {
            val expectedBytes = connection.contentLengthLong
            var receivedBytes = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        receivedBytes += count
                    }
                    output.fd.sync()
                }
            }
            if (receivedBytes == 0L || (expectedBytes >= 0 && receivedBytes != expectedBytes)) {
                throw IOException("The downloaded APK was incomplete")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Could not replace the previous update download")
            }
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
            return destination
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun openTrustedConnection(rawUrl: String): HttpURLConnection {
        var current = URL(rawUrl)
        var redirects = 0
        while (true) {
            if (!isTrustedDownloadHost(current)) {
                throw IOException("GitHub redirected the APK download to an untrusted host")
            }
            val connection = current.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "Trosic-Android")
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("GitHub returned an invalid APK redirect")
                }
                current = URL(current, location)
                redirects++
                continue
            }
            if (status != 200) {
                connection.disconnect()
                throw IOException("APK download returned HTTP $status")
            }
            return connection
        }
    }

    private fun isTrustedDownloadHost(url: URL): Boolean {
        val host = url.host.lowercase()
        return url.protocol.equals("https", ignoreCase = true) && url.userInfo == null &&
            (url.port == -1 || url.port == 443) &&
            (host == "github.com" || host.endsWith(".githubusercontent.com"))
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}

/**
 * Opens Android's package installer. The OS verifies the APK signature against the installed
 * application before replacing it; Trosic never bypasses or suppresses that confirmation.
 */
object AppUpdateInstaller {
    /** Returns false after opening the system permission page, true after launching the installer. */
    @Suppress("DEPRECATION")
    fun open(context: Context, apk: File): Boolean {
        if (!apk.isFile) throw IOException("The update APK is no longer in the cache")
        val updateInfo = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
            ?: throw IOException("The downloaded file is not a valid Android APK")
        if (updateInfo.packageName != context.packageName) {
            throw IOException("This APK belongs to a different app and cannot update this installation")
        }
        val installedInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrElse { throw IOException("Could not read the installed app version", it) }
        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            installedInfo.versionCode.toLong()
        }
        val updateCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            updateInfo.longVersionCode
        } else {
            updateInfo.versionCode.toLong()
        }
        if (!hasHigherAndroidVersionCode(installedCode, updateCode)) {
            throw IOException(
                "This release APK does not have a higher Android versionCode. " +
                    "The release must be rebuilt with an increased versionCode before it can update this app.",
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permissionIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
