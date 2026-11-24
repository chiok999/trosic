package app.trosic.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persisted settings used by the design-preview controls (the server does not expose these). */
internal data class PreviewSettings(
    val autoplay: Boolean = true,
    val crossfade: Boolean = true,
    val gapless: Boolean = false,
    val normalize: Boolean = false,
    val explicit: Boolean = true,
    val dataSaver: Boolean = false,
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
    val saveHistory: Boolean = true,
    val personalised: Boolean = false,
    val notifyNewMusic: Boolean = true,
    val notifyPlaylistUpdates: Boolean = false,
    val quality: String = "Auto",
    val cacheLimit: Int = 2,
)

internal data class RecentListen(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSeconds: Int,
)

/**
 * Android persistence for the prototype's localStorage contract. The exact v3 keys are kept as
 * SharedPreferences entries; account credentials and existing stream-quality settings remain in
 * the app's original `settings.json` and are not rewritten here.
 */
internal class TrosicPreviewStore(context: Context) {
    private val preferences = context.getSharedPreferences("trosic.prototype", Context.MODE_PRIVATE)

    fun readSettings(): PreviewSettings {
        val json = runCatching { JSONObject(preferences.getString(SETTINGS_KEY, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        return PreviewSettings(
            autoplay = json.optBoolean("autoplay", true),
            crossfade = json.optBoolean("crossfade", true),
            gapless = json.optBoolean("gapless", false),
            normalize = json.optBoolean("normalize", false),
            explicit = json.optBoolean("explicit", true),
            dataSaver = json.optBoolean("datasaver", false),
            reduceMotion = json.optBoolean("motion", false),
            haptics = json.optBoolean("haptics", true),
            saveHistory = json.optBoolean("history", true),
            personalised = json.optBoolean("personal", false),
            notifyNewMusic = json.optBoolean("notifnew", true),
            notifyPlaylistUpdates = json.optBoolean("notifpl", false),
            quality = json.optString("quality", "Auto").takeIf { it in QUALITIES } ?: "Auto",
            cacheLimit = json.optInt("cacheLimit", 2).coerceIn(1, 10),
        )
    }

    fun writeSettings(value: PreviewSettings) {
        val json = JSONObject()
            .put("autoplay", value.autoplay)
            .put("crossfade", value.crossfade)
            .put("gapless", value.gapless)
            .put("normalize", value.normalize)
            .put("explicit", value.explicit)
            .put("datasaver", value.dataSaver)
            .put("motion", value.reduceMotion)
            .put("haptics", value.haptics)
            .put("history", value.saveHistory)
            .put("personal", value.personalised)
            .put("notifnew", value.notifyNewMusic)
            .put("notifpl", value.notifyPlaylistUpdates)
            .put("quality", value.quality)
            .put("cacheLimit", value.cacheLimit.coerceIn(1, 10))
        preferences.edit().putString(SETTINGS_KEY, json.toString()).apply()
    }

    fun readFavourites(): Set<String> = runCatching {
        val array = JSONArray(preferences.getString(FAVOURITES_KEY, "[]") ?: "[]")
        buildSet { for (index in 0 until array.length()) array.optString(index).takeIf(String::isNotBlank)?.let(::add) }
    }.getOrDefault(emptySet())

    fun writeFavourites(ids: Set<String>) {
        val json = JSONArray().also { array -> ids.forEach(array::put) }
        preferences.edit().putString(FAVOURITES_KEY, json.toString()).apply()
    }

    fun readHistory(): List<RecentListen> = runCatching {
        val array = JSONArray(preferences.getString(HISTORY_KEY, "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val title = item.optString("title")
                if (id.isNotBlank() && title.isNotBlank()) {
                    add(
                        RecentListen(
                            id = id,
                            title = title,
                            artist = item.optString("artist"),
                            artworkUrl = item.optString("artwork").takeIf(String::isNotBlank),
                            durationSeconds = item.optInt("duration").coerceAtLeast(0),
                        ),
                    )
                }
            }
        }.take(MAX_HISTORY)
    }.getOrDefault(emptyList())

    fun remember(listen: RecentListen) {
        val updated = (listOf(listen) + readHistory().filterNot { it.id == listen.id }).take(MAX_HISTORY)
        val array = JSONArray().also { json ->
            updated.forEach { item ->
                json.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("title", item.title)
                        .put("artist", item.artist)
                        .put("artwork", item.artworkUrl)
                        .put("duration", item.durationSeconds),
                )
            }
        }
        preferences.edit().putString(HISTORY_KEY, array.toString()).apply()
    }

    fun clearHistory() {
        preferences.edit().putString(HISTORY_KEY, "[]").apply()
    }

    private companion object {
        const val SETTINGS_KEY = "trosic.settings.v3"
        const val FAVOURITES_KEY = "trosic.favourites.v3"
        const val HISTORY_KEY = "trosic.history.v3"
        const val MAX_HISTORY = 20
        val QUALITIES = setOf("Auto", "Balanced", "High", "HiFi")
    }
}
