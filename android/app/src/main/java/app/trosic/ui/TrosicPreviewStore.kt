package app.trosic.ui

import androidx.core.content.edit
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
    /** Per-appearance accent selection; each maps to a contrast-checked seven-colour palette. */
    val darkAccentId: String = "violet",
    val lightAccentId: String = "violet",
)

internal data class RecentListen(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSeconds: Int,
)

/**
 * One entry in "Recent searches".
 *
 * It used to be a bare [String], which meant an artist search could only ever be remembered as
 * text: tapping it again typed the name back in instead of opening the artist. Carrying the kind
 * and the id lets the row do the thing it looks like it will do - a text entry runs the search
 * again, an artist or album opens that page - and [name] is what has to be shown even if the
 * catalogue stops answering.
 *
 * The kind is stored as the [RecentSearchType] name, not its ordinal, so reordering the enum
 * later cannot reinterpret an entry that is already on disk.
 */
internal data class RecentSearch(
    val type: RecentSearchType,
    val id: String?,
    val name: String,
    val image: String?,
) {
    /**
     * What makes two entries the same one.
     *
     * Keyed on the id when there is one - two different artists can share a name, and opening the
     * wrong one is worse than showing both - and on the text otherwise. The type is part of it so
     * searching "juice wrld" and opening the Juice WRLD artist are two rows: the first searches,
     * the second opens a page.
     */
    val key: String
        get() = "${type.name}:${id ?: name.trim().lowercase()}"
}

/** What a remembered search was. Only these three can be reopened directly. */
internal enum class RecentSearchType { QUERY, ARTIST, ALBUM, PLAYLIST }

/**
 * The app's own persisted UI state: settings, favourites, history and recent searches.
 *
 * The class name and the SharedPreferences file are both called "prototype" after the browser
 * design it was written against, and neither is a prototype now - every one of these reads feeds
 * a screen. The name is left alone deliberately: renaming the *file* would strand every existing
 * install's favourites, history and settings on upgrade, and renaming the class would be churn
 * across six screens for no behaviour. What it must not be mistaken for is leftover preview data.
 *
 * Account credentials and stream-quality settings stay in the app's `settings.json`, which this
 * does not touch.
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
            darkAccentId = json.optString("darkAccent", "violet").ifBlank { "violet" },
            lightAccentId = json.optString("lightAccent", "violet").ifBlank { "violet" },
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
            .put("darkAccent", value.darkAccentId)
            .put("lightAccent", value.lightAccentId)
        preferences.edit { putString(SETTINGS_KEY, json.toString()) }
    }

    fun readFavourites(): Set<String> = runCatching {
        val array = JSONArray(preferences.getString(FAVOURITES_KEY, "[]") ?: "[]")
        buildSet { for (index in 0 until array.length()) array.optString(index).takeIf(String::isNotBlank)?.let(::add) }
    }.getOrDefault(emptySet())

    fun writeFavourites(ids: Set<String>) {
        val json = JSONArray().also { array -> ids.forEach(array::put) }
        preferences.edit { putString(FAVOURITES_KEY, json.toString()) }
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
        preferences.edit { putString(HISTORY_KEY, array.toString()) }
    }

    /**
     * The searches this listener made, newest first.
     *
     * Separate from [readHistory], which is what they *played*. These used to be bare strings
     * under `trosic.searches.v3`; an entry now carries what it is, so an artist or album search
     * can be reopened instead of only re-typed. Old string entries are still read - a listener
     * who updates the app keeps the searches they made - and arrive as [RecentSearchType.QUERY].
     */
    fun readRecentSearches(): List<RecentSearch> = runCatching {
        val text = preferences.getString(SEARCHES_KEY, null)
        if (text.isNullOrBlank()) return@runCatching legacyRecentSearches()
        val array = JSONArray(text)
        buildList {
            for (index in 0 until array.length()) {
                when (val entry = array.opt(index)) {
                    // The previous schema: one string per search.
                    is String -> entry.trim().takeIf(String::isNotBlank)?.let { add(RecentSearch(RecentSearchType.QUERY, null, it, null)) }
                    is JSONObject -> {
                        val name = entry.optString("name").trim()
                        if (name.isBlank()) continue
                        val type = runCatching { RecentSearchType.valueOf(entry.optString("type")) }
                            .getOrDefault(RecentSearchType.QUERY)
                        add(
                            RecentSearch(
                                type = type,
                                id = entry.optString("id").takeIf(String::isNotBlank),
                                name = name,
                                image = entry.optString("image").takeIf(String::isNotBlank),
                            ),
                        )
                    }
                }
            }
        }.distinctBy { it.key }.take(MAX_RECENT_SEARCHES)
    }.getOrDefault(emptyList())

    /** The pre-update list, if it was never migrated. Empty once anything is written. */
    private fun legacyRecentSearches(): List<RecentSearch> = runCatching {
        val array = JSONArray(preferences.getString(LEGACY_SEARCHES_KEY, "[]") ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val query = array.optString(index).trim()
                if (query.isNotBlank()) add(RecentSearch(RecentSearchType.QUERY, null, query, null))
            }
        }.take(MAX_RECENT_SEARCHES)
    }.getOrDefault(emptyList())

    /**
     * Records a search at the front, moving an existing entry instead of duplicating it.
     *
     * Two entries are "the same" when they would do the same thing when tapped: the same artist,
     * or the same query text. Searching "juice" twice moves one row rather than filling the list
     * with it.
     */
    fun rememberSearch(entry: RecentSearch) {
        val name = entry.name.trim()
        if (name.isBlank()) return
        val cleaned = entry.copy(name = name, id = entry.id?.takeIf(String::isNotBlank))
        val updated = (listOf(cleaned) + readRecentSearches().filterNot { it.key.equals(cleaned.key, ignoreCase = true) })
            .take(MAX_RECENT_SEARCHES)
        writeRecentSearches(updated)
    }

    /** Drops one row. The others keep their order; an empty list stays empty. */
    fun removeRecentSearch(key: String) {
        writeRecentSearches(readRecentSearches().filterNot { it.key.equals(key, ignoreCase = true) })
    }

    fun clearRecentSearches() {
        writeRecentSearches(emptyList())
    }

    private fun writeRecentSearches(entries: List<RecentSearch>) {
        val array = JSONArray().also { json ->
            entries.forEach { entry ->
                json.put(
                    JSONObject()
                        .put("type", entry.type.name)
                        .put("id", entry.id)
                        .put("name", entry.name)
                        .put("image", entry.image),
                )
            }
        }
        preferences.edit { putString(SEARCHES_KEY, array.toString()) }
    }

    /** Drops one played track from the list. The rest keep their order. */
    fun forget(listen: RecentListen) {
        val updated = readHistory().filterNot { it.id == listen.id }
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
        preferences.edit { putString(HISTORY_KEY, array.toString()) }
    }

    fun clearHistory() {
        preferences.edit { putString(HISTORY_KEY, "[]") }
    }

    private companion object {
        const val SETTINGS_KEY = "trosic.settings.v3"
        const val FAVOURITES_KEY = "trosic.favourites.v3"
        const val HISTORY_KEY = "trosic.history.v3"
        /** Ten recently played, as the search screen promises. */
        const val MAX_HISTORY = 10
        const val SEARCHES_KEY = "trosic.searches.v4"
        /** Written by the plain-string schema. Read once, never written again. */
        const val LEGACY_SEARCHES_KEY = "trosic.searches.v3"
        /** Five, not ten: a mobile list five rows deep still fits above the fold. */
        const val MAX_RECENT_SEARCHES = 5
    }
}
