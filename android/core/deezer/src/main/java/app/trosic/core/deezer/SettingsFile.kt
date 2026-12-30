package app.trosic.core.deezer

import com.google.gson.JsonObject

/** The three theme modes supported by the current native UI. */
enum class SettingsTheme { SYSTEM, DARK, LIGHT }

/**
 * The one file both UIs share: `settings.json`, written by `lib/settings.dart` into the app's
 * documents directory (`context.filesDir` on Android).
 *
 * Sharing it is deliberate. Two settings stores would mean two places a signed-in user can be
 * signed out of, and every migration ends with whichever one nobody updated. So the native UI
 * reads the ARL the Flutter app already saved - a user who logged in once does not log in
 * twice - and writes back through the same file when it signs in itself.
 *
 * Only the fields the native side needs are understood here. Every write parses the document,
 * changes only the field(s) owned by that setting, and re-serialises it. Unknown key/value pairs
 * survive the round trip (JSON whitespace and formatting may be normalised), which is the
 * property that makes it safe to write from two codebases.
 *
 * Pure functions on strings, no file access - the file lives in `:app`, where a `Context` does.
 */
object SettingsFile {

    const val FILE_NAME = "settings.json"
    private const val MUSIC_MODE_KEY = "trosicMusicMode"

    /** The selected music-source mode; older settings default to Hybrid to preserve current access. */
    fun musicMode(json: String?): MusicMode =
        json.parseJson()?.optString(MUSIC_MODE_KEY)?.let { stored ->
            MusicMode.entries.firstOrNull { it.name == stored }
        } ?: MusicMode.DEFAULT

    /** Persist source policy independently; changing it never changes the saved Deezer ARL. */
    fun withMusicMode(json: String?, mode: MusicMode): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        root.addProperty(MUSIC_MODE_KEY, mode.name)
        return root.toString()
    }

    /** The account cookie, or null when the user is not signed in (or the file is unreadable). */
    fun arl(json: String?): String? {
        val value = json.parseJson()?.optString("arl")
        return if (value.isNullOrEmpty()) null else value
    }

    /**
     * The family profile chosen for this account, stored next to the ARL it belongs to.
     *
     * A profile id is meaningless with a different ARL, so any ARL change clears it; keeping
     * both together is what makes a cold start re-select the same member instead of silently
     * reverting to the account owner.
     */
    fun familyProfile(json: String?): String? =
        json.parseJson()?.optString("trosicFamilyProfile")?.takeIf { it.isNotEmpty() }

    fun withFamilyProfile(json: String?, id: String?): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        if (id.isNullOrEmpty()) {
            root.remove("trosicFamilyProfile")
        } else {
            root.addProperty("trosicFamilyProfile", id)
        }
        return root.toString()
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
     * The stream quality to ask for on a metered connection.
     *
     * MP3 128 when unset, which is the default `lib/settings.dart` writes for mobile data.
     */
    fun mobileQuality(json: String?): Int = quality(json, "mobileQuality", QUALITY_MP3_128)

    /** The quality plain-file downloads are fetched at; its own setting, defaulting to FLAC. */
    fun downloadQuality(json: String?): Int = quality(json, "downloadQuality", QUALITY_FLAC)

    /** The stream quality to ask for on wifi. MP3 320 when unset, as in the Dart. */
    fun wifiQuality(json: String?): Int = quality(json, "wifiQuality", QUALITY_MP3_320)

    /** Deezer's quality numbers, as `settings.getQualityInt` spells them. */
    const val QUALITY_MP3_128 = 1
    const val QUALITY_MP3_320 = 3
    const val QUALITY_ASK = 8
    const val QUALITY_FLAC = 9

    /**
     * The metadata cache size tier the user chose: 50 MB Low or 200 MB Normal.
     */
    const val CACHE_SIZE_NORMAL_MB: Long = 200L
    const val CACHE_SIZE_LOW_MB: Long = 50L

    /** The metadata cache size in MB, or the Normal default when unset. */
    fun cacheSizeMb(json: String?): Long =
        json.parseJson()?.optLong("cacheSizeMb")?.takeIf { it > 0 } ?: CACHE_SIZE_NORMAL_MB

    /**
     * A quality setting as Deezer's number.
     *
     * The Dart stores `AudioQuality` by name - `"MP3_320"`, not `3` - so this reads the name and
     * maps it. Anything unrecognised falls back to the default rather than to a number nobody
     * chose: a quality the account is not entitled to is not an error at this layer, it is a
     * stream that refuses to resolve.
     */
    private fun quality(json: String?, key: String, default: Int): Int =
        when (json.parseJson()?.optString(key)) {
            "MP3_128" -> QUALITY_MP3_128
            "MP3_320" -> QUALITY_MP3_320
            "FLAC" -> QUALITY_FLAC
            "ASK" -> QUALITY_ASK
            else -> default
        }

    /**
     * The display theme selected by the native UI, read from the keys the Dart app already
     * writes. Dark is the design prototype's default when no choice exists; a user's saved
     * System/Light/Dark choice continues to win after the migration.
     */
    fun themeMode(json: String?): SettingsTheme {
        val root = json.parseJson()
        if (root.optBoolean("useSystemTheme") == true) return SettingsTheme.SYSTEM
        return when (root.optString("theme")) {
            "Light" -> SettingsTheme.LIGHT
            "Dark", "Deezer", "Black" -> SettingsTheme.DARK
            else -> SettingsTheme.DARK
        }
    }

    /** Write a quality using the enum names the Flutter app expects, not Deezer's integer IDs. */
    fun withWifiQuality(json: String?, quality: Int): String =
        withQuality(json, "wifiQuality", quality)

    fun withMobileQuality(json: String?, quality: Int): String =
        withQuality(json, "mobileQuality", quality)

    fun withDownloadQuality(json: String?, quality: Int): String =
        withQuality(json, "downloadQuality", quality)

    /**
     * Store the theme in the existing Dart shape. `System` is `useSystemTheme=true`; Light and
     * Dark set the existing enum plus `useSystemTheme=false`, so an older build can still read it.
     */
    fun withThemeMode(json: String?, theme: SettingsTheme): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        when (theme) {
            SettingsTheme.SYSTEM -> root.addProperty("useSystemTheme", true)
            SettingsTheme.LIGHT -> {
                root.addProperty("theme", "Light")
                root.addProperty("useSystemTheme", false)
            }
            SettingsTheme.DARK -> {
                root.addProperty("theme", "Dark")
                root.addProperty("useSystemTheme", false)
            }
        }
        return root.toString()
    }

    private fun withQuality(json: String?, key: String, quality: Int): String {
        val name = when (quality) {
            QUALITY_MP3_128 -> "MP3_128"
            QUALITY_MP3_320 -> "MP3_320"
            QUALITY_FLAC -> "FLAC"
            QUALITY_ASK -> "ASK"
            else -> throw IllegalArgumentException("Unsupported Deezer quality: $quality")
        }
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        root.addProperty(key, name)
        return root.toString()
    }

    /** Stores [mb] beside the other settings; unknown to the Dart build, which ignores it. */
    fun withCacheSizeMb(json: String?, mb: Long): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        root.addProperty("cacheSizeMb", mb)
        return root.toString()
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
