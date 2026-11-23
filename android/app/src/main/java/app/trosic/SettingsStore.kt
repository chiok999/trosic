package app.trosic

import app.trosic.core.deezer.AppSettings
import app.trosic.core.deezer.DeezerLocale
import app.trosic.core.deezer.SettingsFile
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
class SettingsStore(private val dir: File) : AppSettings {

    private val file: File get() = File(dir, SettingsFile.FILE_NAME)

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
