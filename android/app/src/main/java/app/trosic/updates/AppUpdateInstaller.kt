package app.trosic.updates

import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.EOFException
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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

        var lastError: IOException? = null
        for (attempt in 1..MAX_DOWNLOAD_ATTEMPTS) {
            try {
                return downloadOnce(asset.downloadUrl, directory)
            } catch (error: IOException) {
                lastError = error
                if (attempt == MAX_DOWNLOAD_ATTEMPTS || !isRetryableApkDownloadError(error)) {
                    if (error is SocketTimeoutException) {
                        throw IOException(
                            "GitHub's APK download timed out. Try again, or open the release page and download app-release.apk.",
                            error,
                        )
                    }
                    throw error
                }
                try {
                    Thread.sleep(RETRY_DELAY_MS * attempt)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("The APK download was interrupted", interrupted)
                }
            }
        }
        throw IOException("The APK download failed", lastError)
    }

    private fun downloadOnce(rawUrl: String, directory: File): File {
        val temporary = File(directory, "trosic-update.apk.part")
        val destination = File(directory, "trosic-update.apk")
        temporary.delete()

        val connection = openTrustedConnection(rawUrl)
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
                throw IncompleteApkDownloadException()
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
            connection.useCaches = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "Trosic-Android")
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("Accept-Encoding", "identity")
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
                throw ApkDownloadHttpException(status)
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
        const val MAX_DOWNLOAD_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 1_000L
        const val CONNECT_TIMEOUT_MS = 30_000
        const val READ_TIMEOUT_MS = 120_000
    }
}

internal class ApkDownloadHttpException(val status: Int) : IOException("APK download returned HTTP $status")
internal class IncompleteApkDownloadException : IOException("The downloaded APK was incomplete")

internal fun isRetryableApkDownloadError(error: IOException): Boolean = when (error) {
    is SocketTimeoutException,
    is SocketException,
    is UnknownHostException,
    is EOFException,
    is IncompleteApkDownloadException -> true
    is ApkDownloadHttpException -> error.status == 408 || error.status == 429 || error.status in 500..599
    else -> false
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
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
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
