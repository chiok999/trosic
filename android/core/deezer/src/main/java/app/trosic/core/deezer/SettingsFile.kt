package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * The one file both UIs share: `settings.json`, written by `lib/settings.dart` into the app's
 * documents directory (`context.filesDir` on Android).
 *
 * Sharing it is deliberate. Two settings stores would mean two places a signed-in user can be
 * signed out of, and every migration ends with whichever one nobody updated. So the native UI
 * reads the ARL the Flutter app already saved - a user who logged in once does not log in
 * twice - and writes back through the same file when it signs in itself.
 *
 * Only the fields the native side needs are understood here. Everything else is preserved
 * byte for byte, because [withArl] parses the document, changes one key and re-serialises it:
 * a field this file has never heard of survives the round trip, which is the property that
 * makes it safe to write from two codebases.
 *
 * Pure functions on strings, no file access - the file lives in `:app`, where a `Context` does.
 */
object SettingsFile {

    const val FILE_NAME = "settings.json"

    /** The account cookie, or null when the user is not signed in (or the file is unreadable). */
    fun arl(json: String?): String? {
        val value = json.parseJson()?.optString("arl")
        return if (value.isNullOrEmpty()) null else value
    }

    /** What the gateway should localise results with. English/US when unset. */
    fun locale(json: String?): DeezerLocale {
        val root = json.parseJson()
        val language = root?.optString("deezerLanguage")
        val country = root?.optString("deezerCountry")
        return DeezerLocale(
            language = if (language.isNullOrEmpty()) "en" else language,
            country = if (country.isNullOrEmpty()) "US" else country,
        )
    }

    /**
     * The same document with `arl` set, or with it removed when [arl] is null.
     *
     * A missing or corrupt file yields a document containing only the ARL, which is what Dart's
     * `Settings.fromJson` expects to fill in with defaults: it would rather have one key than
     * no file.
     */
    fun withArl(json: String?, arl: String?): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        if (arl == null) {
            root.remove("arl")
        } else {
            root.put("arl", arl)
        }
        return root.toString()
    }
}
