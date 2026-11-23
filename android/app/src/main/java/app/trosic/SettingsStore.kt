package app.trosic

import app.trosic.core.deezer.AppSettings
import app.trosic.core.deezer.DeezerLocale
import app.trosic.core.deezer.SettingsFile
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File

/**
 * The app's side of the shared settings contract.
 *
 * `settings.json` is written by `lib/settings.dart`, so until Flutter is deleted this file has
 * two writers. Every write here goes through [SettingsFile.withArl], which re-serialises the
 * parsed document after changing exactly one key: writing a fresh `{"arl":"…"}` would delete
 * the user's language, cache flags and download folder, and the Dart side would silently reset
 * them on next launch.
 *
 * Reads are cheap and unconditional rather than cached. The file is a few hundred bytes, the
 * reads happen on a background dispatcher at sign-in, and a cache would go stale the moment
 * the Dart side saves something.
 */
class SettingsStore(private val dir: File, private val context: Context? = null) : AppSettings {

    private val file: File get() = File(dir, SettingsFile.FILE_NAME)

    /**
     * The quality to stream at, chosen by the connection the user is on.
     *
     * The Dart has two settings for this - `wifiQuality` and `mobileQuality` - and picks between
     * them per track, because FLAC on a phone network is a bill. Reading only one of them would
     * silently ignore a choice the user made in a settings screen that is still on screen.
     *
     * Falls back to the wifi quality when there is no `Context` or no connectivity service, which
     * is the wrong answer on mobile data and the right one everywhere else; the alternative -
     * refusing to pick - would stream nothing.
     */
    val streamQuality: Int
        get() = runCatching {
            val json = if (file.exists()) file.readText() else null
            if (onMeteredNetwork()) SettingsFile.mobileQuality(json) else SettingsFile.wifiQuality(json)
        }.getOrDefault(SettingsFile.QUALITY_MP3_320)

    private fun onMeteredNetwork(): Boolean {
        val service = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = service.activeNetwork ?: return false
        val capabilities = service.getNetworkCapabilities(network) ?: return false
        // The absence of NOT_METERED rather than the presence of a cellular transport, because
        // a hotspot and a metered wifi network are metered too and neither is cellular.
        // `isValidated` is deliberately not part of this: a captive portal is still wifi, and
        // treating it as mobile data would stream 128 kbps to someone on their home network.
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    override val arl: String?
        get() = runCatching {
            if (!file.exists()) null else SettingsFile.arl(file.readText())
        }.getOrNull()

    override val locale: DeezerLocale
        get() = runCatching {
            if (!file.exists()) DeezerLocale() else SettingsFile.locale(file.readText())
        }.getOrDefault(DeezerLocale())

    override fun saveArl(arl: String?) {
        runCatching {
            val updated = SettingsFile.withArl(
                json = if (file.exists()) file.readText() else null,
                arl = arl,
            )
            dir.mkdirs()
            file.writeText(updated)
        }
        // A failure to persist is not worth crashing the app over: the session still works for
        // as long as this process lives, and the sign-in screen shows again on next launch.
    }
}
