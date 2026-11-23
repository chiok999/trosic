package app.trosic.updates

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.objects
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonObject
import java.io.IOException
import java.net.URI

private const val RELEASES_API = "https://api.github.com/repos/chiok999/trosic/releases/latest"
internal const val UPDATE_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
/** One APK asset that the native app is prepared to install. */
data class ReleaseApk(val name: String, val downloadUrl: String)

/** The latest GitHub release and its installable APK assets. */
data class AppRelease(
    val tag: String,
    val version: AppVersion,
    val notes: String,
    val pageUrl: String,
    val apks: List<ReleaseApk>,
) {
    /** Prefer the universal native APK; older releases have one APK per supported ABI. */
    fun apkFor(supportedAbis: List<String>): ReleaseApk? =
        apks.firstOrNull { it.name == "app-release.apk" }
            ?: supportedAbis.firstNotNullOfOrNull { abi ->
                apks.firstOrNull { it.name == "app-$abi-release.apk" }
            }
}

/**
 * A SemVer subset for the release tags and Android versionName used by this repository.
 * Build metadata is ignored; prereleases sort before the stable release with the same numbers.
 */
data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: List<String> = emptyList(),
) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        val numericOrder = compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)
        if (numericOrder != 0) return numericOrder

        if (prerelease.isEmpty() && other.prerelease.isNotEmpty()) return 1
        if (prerelease.isNotEmpty() && other.prerelease.isEmpty()) return -1
        for (index in 0 until minOf(prerelease.size, other.prerelease.size)) {
            val left = prerelease[index]
            val right = other.prerelease[index]
            val leftNumber = left.toLongOrNull()
            val rightNumber = right.toLongOrNull()
            val compared = when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
            if (compared != 0) return compared
        }
        return prerelease.size.compareTo(other.prerelease.size)
    }

    companion object {
        private val pattern = Regex(
            """^[vV]?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""",
        )

        fun parse(raw: String?): AppVersion? {
            val match = pattern.matchEntire(raw?.trim().orEmpty()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val prerelease = match.groupValues[4].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList()
            if (prerelease.any { it.isEmpty() }) return null
            return AppVersion(major, minor, patch, prerelease)
        }
    }
}

/**
 * Fetches the stable GitHub release through the same injectable HTTP seam as the rest of the app.
 * This is a user-initiated request from Settings, not a startup poll.
 */
class GitHubUpdateChecker(private val http: Http) {
    fun latest(): AppRelease {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = RELEASES_API,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "Trosic-Android",
                ),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000,
            ),
        )
        if (response.status != 200) throw IOException("GitHub returned HTTP ${response.status}")
        return parseGitHubRelease(response.body)
            ?: throw IOException("GitHub returned a release without a valid Trosic APK")
    }
}

/** Parse and validate the untrusted release response before showing or downloading anything. */
fun parseGitHubRelease(json: String): AppRelease? {
    val root = json.parseJson() as? JsonObject ?: return null
    val tag = root.optString("tag_name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val version = AppVersion.parse(tag) ?: return null
    val pageUrl = root.optString("html_url")?.takeIf(::isReleasePageUrl) ?: return null
    val notes = root.optString("body").orEmpty()
    val apks = root.objects("assets").mapNotNull { asset ->
        val name = asset.optString("name")?.trim() ?: return@mapNotNull null
        if (name !in SUPPORTED_APK_NAMES) return@mapNotNull null
        val url = asset.optString("browser_download_url")?.takeIf(::isReleaseDownloadUrl)
            ?: return@mapNotNull null
        ReleaseApk(name, url)
    }
    return AppRelease(tag, version, notes, pageUrl, apks)
}

fun hasNewerRelease(release: AppRelease, currentVersion: String): Boolean {
    val current = AppVersion.parse(currentVersion) ?: return false
    return release.version > current
}

internal fun updateCheckIsDue(nowMillis: Long, lastCheckMillis: Long): Boolean =
    lastCheckMillis <= 0L || nowMillis < lastCheckMillis ||
        nowMillis - lastCheckMillis >= UPDATE_CHECK_INTERVAL_MS

internal fun hasHigherAndroidVersionCode(installed: Long, candidate: Long): Boolean =
    candidate > installed

internal fun isReleasePageUrl(raw: String): Boolean =
    safeHttpsUri(raw)?.let { uri ->
        val host = uri.host ?: return@let false
        val path = uri.path ?: return@let false
        host.equals("github.com", ignoreCase = true) &&
            path.startsWith("/chiok999/trosic/releases/")
    } == true

internal fun isReleaseDownloadUrl(raw: String): Boolean =
    safeHttpsUri(raw)?.let { uri ->
        val host = uri.host ?: return@let false
        val path = uri.path ?: return@let false
        host.equals("github.com", ignoreCase = true) &&
            path.startsWith("/chiok999/trosic/releases/download/")
    } == true

private fun safeHttpsUri(raw: String): URI? = runCatching { URI(raw) }
    .getOrNull()
    ?.takeIf {
        it.scheme.equals("https", ignoreCase = true) &&
            it.userInfo == null && (it.port == -1 || it.port == 443)
    }

private val SUPPORTED_APK_NAMES = setOf(
    "app-release.apk",
    "app-arm64-v8a-release.apk",
    "app-armeabi-v7a-release.apk",
    "app-x86_64-release.apk",
)
