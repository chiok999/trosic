package app.trosic.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local preferences that something actually reads.
 *
 * Eight fields were deleted here because no code consumed them: `crossfade`, `gapless`,
 * `dataSaver`, `cacheLimit`, `notifyNewMusic`, `notifyPlaylistUpdates`, `personalised` and
 * `quality`. Each had a Settings control that persisted a value and changed nothing, which reads
 * as a broken feature rather than a prototype. A preference is only kept if a player, a filter or
 * the history writer consults it.
 *
 * In particular the real streaming quality lives in `settings.json` as the separate Wi-Fi and
 * mobile choices the "Streaming quality" group writes; the deleted `quality` field here was a
 * third, unused label for the same idea, and storing it twice invited the two to disagree.
 */
internal data class PreviewSettings(
    /** Past the end of the queue, keep playing (applied as repeat-all on the controller). */
    val autoplay: Boolean = true,
    /** Apply Deezer's GAIN as a per-track volume correction. */
    val normalize: Boolean = false,
    /** Filters [E] tracks out of every list and queue. */
    val explicit: Boolean = true,
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
    /** Gates the recently-played writer. */
    val saveHistory: Boolean = true,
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
            normalize = json.optBoolean("normalize", false),
            explicit = json.optBoolean("explicit", true),
            reduceMotion = json.optBoolean("motion", false),
            haptics = json.optBoolean("haptics", true),
            saveHistory = json.optBoolean("history", true),
        )
    }

    fun writeSettings(value: PreviewSettings) {
        val json = JSONObject()
            .put("autoplay", value.autoplay)
            .put("normalize", value.normalize)
            .put("explicit", value.explicit)
            .put("motion", value.reduceMotion)
            .put("haptics", value.haptics)
            .put("history", value.saveHistory)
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

    /**
     * The queries this listener actually typed, newest first.
     *
     * Separate from [readHistory], which is what they *played*. The search screen used to offer
     * listening history as if it were search suggestions - tapping "Song Title" ran a search for
     * that track's name, which is not the same thing as a search the user made. A suggestion that
     * was never typed is a guess dressed as a memory.
     */
    fun readRecentSearches(): List<String> = runCatching {
        val array = JSONArray(preferences.getString(SEARCHES_KEY, "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val query = array.optString(index).trim()
                if (query.isNotBlank()) add(query)
            }
        }.take(MAX_RECENT_SEARCHES)
    }.getOrDefault(emptyList())

    /** Records a query. Repeating one moves it to the front instead of adding a duplicate. */
    fun rememberSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        val updated = (listOf(trimmed) + readRecentSearches().filterNot { it.equals(trimmed, ignoreCase = true) })
            .take(MAX_RECENT_SEARCHES)
        val array = JSONArray().also { json -> updated.forEach(json::put) }
        preferences.edit().putString(SEARCHES_KEY, array.toString()).apply()
    }

    fun clearRecentSearches() {
        preferences.edit().putString(SEARCHES_KEY, "[]").apply()
    }

    fun clearHistory() {
        preferences.edit().putString(HISTORY_KEY, "[]").apply()
    }

    private companion object {
        const val SETTINGS_KEY = "trosic.settings.v3"
        const val FAVOURITES_KEY = "trosic.favourites.v3"
        const val HISTORY_KEY = "trosic.history.v3"
        const val MAX_HISTORY = 20
        const val SEARCHES_KEY = "trosic.searches.v3"
        const val MAX_RECENT_SEARCHES = 10
    }
}
