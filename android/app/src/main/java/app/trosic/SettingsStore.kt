package app.trosic

import app.trosic.core.deezer.AppSettings
import app.trosic.core.deezer.AtomicFile
import app.trosic.core.deezer.DeezerLocale
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.QueueOwnership
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File

/** The small, renderable slice of `settings.json` used by the native Settings page. */
data class SettingsPreferences(
    val wifiQuality: Int = SettingsFile.QUALITY_MP3_320,
    val mobileQuality: Int = SettingsFile.QUALITY_MP3_128,
    val theme: SettingsTheme = SettingsTheme.DARK,
    /** The metadata cache size tier: 50 MB Low or 200 MB Normal. */
    val cacheSizeMb: Long = SettingsFile.CACHE_SIZE_NORMAL_MB,
    /** Quality for plain-file downloads into Music/Trosic. */
    val downloadQuality: Int = SettingsFile.QUALITY_FLAC,
    val musicMode: MusicMode = MusicMode.DEFAULT,
)

/**
 * The app's side of the shared settings contract.
 *
 * `settings.json` is a file this app inherited. It was written by `lib/settings.dart` in the
 * Flutter build, and anyone upgrading from that build arrives with one already on disk, holding
 * keys nothing here knows about - language, cache flags, the download folder. Every write
 * therefore goes through a `SettingsFile.with…` writer, which re-serialises the *parsed* document
 * after changing only the key or related keys that setting owns. Writing a fresh object would be
 * a one-line function and would delete all of it.
 *
 * Reads are cheap and unconditional rather than cached. The file is a few hundred bytes and the
 * reads happen on a background dispatcher at sign-in, so a cache would buy nothing and could
 * only go stale.
 */
class SettingsStore(private val dir: File, private val context: Context? = null) : AppSettings {

    private val file: File get() = File(dir, SettingsFile.FILE_NAME)
    private val writeLock = Any()

    private fun readJson(): String? = synchronized(writeLock) {
        if (file.exists()) file.readText() else null
    }

    /** Read the shared quality preferences and native appearance choice shown in Settings. */
    fun readPreferences(): SettingsPreferences = runCatching {
        val json = readJson()
        SettingsPreferences(
            wifiQuality = SettingsFile.wifiQuality(json),
            mobileQuality = SettingsFile.mobileQuality(json),
            theme = SettingsFile.themeMode(json),
            cacheSizeMb = SettingsFile.cacheSizeMb(json),
            downloadQuality = SettingsFile.downloadQuality(json),
            musicMode = SettingsFile.musicMode(json),
        )
    }.getOrDefault(SettingsPreferences())

    /** Change only one existing setting key, preserving the rest of the shared document. */
    fun saveWifiQuality(quality: Int): Boolean =
        updateDocument { SettingsFile.withWifiQuality(it, quality) }

    fun saveMobileQuality(quality: Int): Boolean =
        updateDocument { SettingsFile.withMobileQuality(it, quality) }

    fun saveTheme(theme: SettingsTheme): Boolean =
        updateDocument { SettingsFile.withThemeMode(it, theme) }

    /** Change only the cache-size tier, preserving the rest of the shared document. */
    fun saveCacheSizeMb(mb: Long): Boolean =
        updateDocument { SettingsFile.withCacheSizeMb(it, mb) }

    /** Change only the download-quality key, preserving the rest of the shared document. */
    fun saveDownloadQuality(quality: Int): Boolean =
        updateDocument { SettingsFile.withDownloadQuality(it, quality) }

    private fun updateDocument(update: (String?) -> String): Boolean = synchronized(writeLock) {
        try {
            val current = if (file.exists()) file.readText() else null
            val updated = update(current)
            dir.mkdirs()
            AtomicFile.write(file, updated)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** The quality to stream at, chosen by the connection the user is on. */
    val streamQuality: Int
        get() = runCatching {
            val json = readJson()
            if (onMeteredNetwork()) SettingsFile.mobileQuality(json) else SettingsFile.wifiQuality(json)
        }.getOrDefault(SettingsFile.QUALITY_MP3_320)

    private fun onMeteredNetwork(): Boolean {
        val service = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = service.activeNetwork ?: return false
        val capabilities = service.getNetworkCapabilities(network) ?: return false
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    override val arl: String?
        get() = runCatching { SettingsFile.arl(readJson()) }.getOrNull()

    override val locale: DeezerLocale
        get() = runCatching {
            SettingsFile.locale(readJson())
        }.getOrDefault(DeezerLocale())

    override val familyProfile: String?
        get() = runCatching { SettingsFile.familyProfile(readJson()) }.getOrNull()

    override val musicMode: MusicMode
        get() = runCatching { SettingsFile.musicMode(readJson()) }.getOrDefault(MusicMode.DEFAULT)

    override fun saveMusicMode(mode: MusicMode) {
        updateDocument { SettingsFile.withMusicMode(it, mode) }
    }

    override fun saveFamilyProfile(id: String?) {
        if (!updateDocument { SettingsFile.withFamilyProfile(it, id) }) return
    }

    override val queueAccount: String?
        get() = runCatching {
            val current = if (file.exists()) file.readText() else null
            QueueOwnership.read(current)
        }.getOrNull()

    override fun saveQueueAccount(account: String?) {
        if (!updateDocument { QueueOwnership.with(it, account) }) return
    }

    override fun saveArl(arl: String?) {
        try {
            synchronized(writeLock) {
                val current = if (file.exists()) file.readText() else null
                var updated = SettingsFile.withArl(json = current, arl = arl)
                // A profile id belongs to one credential. Reusing it with a new ARL would put
                // the user in someone else's family (or fail the switch at every cold start).
                if (SettingsFile.arl(current) != SettingsFile.arl(updated)) {
                    updated = SettingsFile.withFamilyProfile(updated, null)
                }
                dir.mkdirs()
                AtomicFile.write(file, updated)
            }
        } catch (error: Exception) {
            android.util.Log.w("TrosicSettings", "Could not save the account credentials", error)
        }
        // A failure to persist is not worth crashing the app over: the session still works for
        // as long as this process lives, and the sign-in screen shows again on next launch.
    }
}
