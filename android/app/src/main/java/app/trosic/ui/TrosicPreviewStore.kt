package app.trosic.ui

import androidx.core.content.edit
import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import app.trosic.ui.amll.model.BackgroundRendererMode
import app.trosic.ui.amll.model.LyricSettings
import app.trosic.ui.amll.model.PaletteCategory
import app.trosic.ui.amll.model.PaletteColors
import app.trosic.ui.amll.model.PaletteLibrary
import app.trosic.ui.amll.model.PalettePreset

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
    val lyricsEnabled: Boolean = true,
    /** When false, lyric lookups use only existing cached sheets and never contact providers. */
    val lyricsOnlineLookupEnabled: Boolean = true,
    /** On: word-timed sheets win over source order. Off: the provider order below is final. */
    val lyricsPreferWordSynced: Boolean = true,
    /** Persisted controls for the full-screen AMLL-style lyric player and gradient renderer. */
    val lyricsVisual: LyricSettings = LyricSettings(),
    val lyricsEnabledSources: Set<String> = app.trosic.core.lyrics.LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER.toSet(),
    val lyricsSourceOrder: List<String> = app.trosic.core.lyrics.LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER,
)

internal data class RecentListen(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSeconds: Int,
)

/** One locally confirmed playback record used by Replays; never fetched from a service. */
internal data class ReplayListen(
    val trackId: String,
    val title: String,
    val artistNames: List<String>,
    val albumId: String?,
    val albumTitle: String?,
    val genreId: Int?,
    val artworkUrl: String?,
    val durationSeconds: Int,
    val playedAtEpochMs: Long,
    /** Stable per-play session key; null means a legacy/unmigrated entry. */
    val sessionId: String? = null,
    /** 1 = historical UI record, 2 = measured playback-session duration. */
    val schemaVersion: Int = 1,
    /** Owning replay file for service-side recording; not serialized into the event. */
    val replayScope: String? = null,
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
private data class ReplayHistoryCacheEntry(
    val lastModified: Long,
    val length: Long,
    val records: List<ReplayListen>,
) {
    fun matches(file: File): Boolean = file.isFile && length == file.length() && lastModified == file.lastModified()
}

internal class TrosicPreviewStore(context: Context) {
    private val preferences = context.getSharedPreferences("trosic.prototype", Context.MODE_PRIVATE)
    private val filesDir = context.filesDir

    fun readSettings(): PreviewSettings {
        val json = runCatching { JSONObject(preferences.getString(SETTINGS_KEY, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val lyricsNames = app.trosic.core.lyrics.LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER
        val savedLyrics = json.optJSONArray("lyricsEnabledSources")
        val seenLyrics = json.optJSONArray("lyricsSourcesSeen")
        val enabledLyrics = if (savedLyrics == null) {
            lyricsNames.toSet()
        } else {
            buildSet {
                for (index in 0 until savedLyrics.length()) savedLyrics.optString(index).takeIf(String::isNotBlank)?.let(::add)
                lyricsNames.forEachIndexed { index, name ->
                    if ((0 until (seenLyrics?.length() ?: 0)).none { seenLyrics?.optString(it) == name }) add(name)
                }
            }
        }
        val orderArray = json.optJSONArray("lyricsSourceOrder")
        val lyricsOrder = if (orderArray == null) lyricsNames else buildList {
            for (index in 0 until orderArray.length()) orderArray.optString(index).takeIf(String::isNotBlank)?.let(::add)
        }
        val savedVisual = json.optJSONObject("lyricsVisual") ?: JSONObject()
        val legacyMode = runCatching {
            BackgroundRendererMode.valueOf(json.optString("lyricsBackdropStyle", "ISOLATION").uppercase())
        }.getOrDefault(BackgroundRendererMode.ISOLATION)
        val rendererMode = runCatching {
            BackgroundRendererMode.valueOf(savedVisual.optString("rendererMode", ""))
        }.getOrDefault(legacyMode)
        val legacyArtworkPalette = json.optBoolean("lyricsArtworkBackdrop", true)
        val storedPaletteId = savedVisual.optString("selectedPalettePresetId", "").ifBlank {
            if (legacyArtworkPalette) "album" else "trosic_midnight"
        }
        val paletteId = if (
            storedPaletteId == "album" && json.has("lyricsArtworkBackdrop") && !legacyArtworkPalette
        ) "trosic_midnight" else storedPaletteId
        val customPaletteArray = savedVisual.optJSONArray("customPalettes") ?: JSONArray()
        val customPalettes = buildList {
            for (index in 0 until customPaletteArray.length()) {
                val item = customPaletteArray.optJSONObject(index) ?: continue
                val id = item.optString("id")
                if (!id.startsWith("custom_") || id == "custom_draft" && item.optString("name").isBlank()) continue
                val name = item.optString("name").takeIf(String::isNotBlank) ?: "My Gradient"
                add(
                    PalettePreset(
                        id = id,
                        name = name,
                        colors = PaletteColors(
                            item.optInt("c0", 0xFF17171C.toInt()),
                            item.optInt("c1", 0xFF212129.toInt()),
                            item.optInt("c2", 0xFF121217.toInt()),
                            item.optInt("c3", 0xFF1C1C21.toInt()),
                        ),
                        category = PaletteCategory.CUSTOM,
                    ),
                )
            }
        }.distinctBy { it.id }.take(PaletteLibrary.MAX_CUSTOM_PALETTES + 1)
        val visual = LyricSettings(
            rendererMode = rendererMode,
            selectedPalettePresetId = paletteId,
            enableLightWave = savedVisual.optBoolean("enableLightWave", false),
            enableDithering = savedVisual.optBoolean("enableDithering", true),
            titaniumGrain = savedVisual.optDouble("titaniumGrain", .70).toFloat().coerceIn(0f, 1f),
            titaniumSparkle = savedVisual.optDouble("titaniumSparkle", .75).toFloat().coerceIn(0f, 1f),
            titaniumSheen = savedVisual.optDouble("titaniumSheen", .50).toFloat().coerceIn(0f, 1f),
            titaniumMetalness = savedVisual.optDouble("titaniumMetalness", .35).toFloat().coerceIn(0f, 1f),
            flowSpeed = savedVisual.optDouble("flowSpeed", 1.0).toFloat().coerceIn(.1f, 3f),
            enableBlur = savedVisual.optBoolean("enableBlur", true),
            enableScale = savedVisual.optBoolean("enableScale", true),
            enableSpring = savedVisual.optBoolean("enableSpring", true),
            showTranslation = savedVisual.optBoolean("showTranslation", true),
            showRomanization = savedVisual.optBoolean("showRomanization", true),
            hidePassedLines = savedVisual.optBoolean("hidePassedLines", false),
            alwaysPostpositionBg = savedVisual.optBoolean("alwaysPostpositionBg", false),
            wordFadeWidth = savedVisual.optDouble("wordFadeWidth", .5).toFloat().coerceIn(.1f, 1.4f),
            alignPosition = savedVisual.optDouble("alignPosition", .35).toFloat().coerceIn(.1f, .9f),
            fontSizeSp = savedVisual.optDouble("fontSizeSp", 32.0).toFloat().coerceIn(18f, 64f),
            paletteBrightness = savedVisual.optDouble("paletteBrightness", 1.0).toFloat().coerceIn(.35f, 1.5f),
            paletteSaturation = savedVisual.optDouble("paletteSaturation", 1.0).toFloat().coerceIn(0f, 1.8f),
            customPalettes = customPalettes,
        )
        return PreviewSettings(
            autoplay = json.optBoolean("autoplay", true),
            normalize = json.optBoolean("normalize", false),
            explicit = json.optBoolean("explicit", true),
            reduceMotion = json.optBoolean("motion", false),
            haptics = json.optBoolean("haptics", true),
            saveHistory = json.optBoolean("history", true),
            darkAccentId = json.optString("darkAccent", "violet").ifBlank { "violet" },
            lightAccentId = json.optString("lightAccent", "violet").ifBlank { "violet" },
            lyricsEnabled = json.optBoolean("lyricsEnabled", true),
            lyricsOnlineLookupEnabled = json.optBoolean("lyricsOnlineLookupEnabled", true),
            lyricsPreferWordSynced = json.optBoolean("lyricsPreferWordSynced", true),
            lyricsVisual = visual,
            lyricsEnabledSources = enabledLyrics.filterTo(linkedSetOf()) { it in lyricsNames },
            lyricsSourceOrder = lyricsOrder.filter { it in lyricsNames }.distinct() +
                lyricsNames.filterNot { it in lyricsOrder },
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
            .put("lyricsEnabled", value.lyricsEnabled)
            .put("lyricsOnlineLookupEnabled", value.lyricsOnlineLookupEnabled)
            .put("lyricsPreferWordSynced", value.lyricsPreferWordSynced)
            .put("lyricsVisual", JSONObject().apply {
                val visual = value.lyricsVisual
                put("rendererMode", visual.rendererMode.name)
                put("selectedPalettePresetId", visual.selectedPalettePresetId)
                put("enableLightWave", visual.enableLightWave)
                put("enableDithering", visual.enableDithering)
                put("titaniumGrain", visual.titaniumGrain.toDouble())
                put("titaniumSparkle", visual.titaniumSparkle.toDouble())
                put("titaniumSheen", visual.titaniumSheen.toDouble())
                put("titaniumMetalness", visual.titaniumMetalness.toDouble())
                put("flowSpeed", visual.flowSpeed.toDouble())
                put("enableBlur", visual.enableBlur)
                put("enableScale", visual.enableScale)
                put("enableSpring", visual.enableSpring)
                put("showTranslation", visual.showTranslation)
                put("showRomanization", visual.showRomanization)
                put("hidePassedLines", visual.hidePassedLines)
                put("alwaysPostpositionBg", visual.alwaysPostpositionBg)
                put("wordFadeWidth", visual.wordFadeWidth.toDouble())
                put("alignPosition", visual.alignPosition.toDouble())
                put("fontSizeSp", visual.fontSizeSp.toDouble())
                put("paletteBrightness", visual.paletteBrightness.toDouble())
                put("paletteSaturation", visual.paletteSaturation.toDouble())
                put("customPalettes", JSONArray().also { palettes ->
                    visual.customPalettes.forEach { palette ->
                        palettes.put(
                            JSONObject()
                                .put("id", palette.id)
                                .put("name", palette.name)
                                .put("c0", palette.colors.c0)
                                .put("c1", palette.colors.c1)
                                .put("c2", palette.colors.c2)
                                .put("c3", palette.colors.c3),
                        )
                    }
                })
            })
            .put("lyricsEnabledSources", JSONArray().also { array -> value.lyricsEnabledSources.forEach(array::put) })
            .put("lyricsSourcesSeen", JSONArray().also { array ->
                app.trosic.core.lyrics.LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER.forEach(array::put)
            })
            .put("lyricsSourceOrder", JSONArray().also { array -> value.lyricsSourceOrder.forEach(array::put) })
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

    /** Local track favourites are device-owned and must never be overwritten by Deezer refreshes. */
    fun readLocalFavourites(): Set<String> = runCatching {
        val array = JSONArray(preferences.getString(LOCAL_FAVOURITES_KEY, "[]") ?: "[]")
        buildSet { for (index in 0 until array.length()) array.optString(index).takeIf(String::isNotBlank)?.let(::add) }
    }.getOrDefault(emptySet())

    fun writeLocalFavourites(uris: Set<String>) {
        val json = JSONArray().also { array -> uris.forEach(array::put) }
        preferences.edit { putString(LOCAL_FAVOURITES_KEY, json.toString()) }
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

    /** Replay records are append-only local events; unlike RecentListen, repeated plays remain distinct. */
    fun readReplayHistory(scope: String?): List<ReplayListen> {
        val file = replayFile(scope) ?: return emptyList()
        return synchronized(REPLAY_LOCK) {
            val cached = REPLAY_CACHE[file.path]
            if (!file.isFile) {
                REPLAY_CACHE.remove(file.path)
                return@synchronized emptyList()
            }
            if (cached != null && cached.matches(file)) return@synchronized cached.records
            runCatching {
                file.readLines().mapNotNull(::parseReplayLine).also { cacheReplayHistory(file, it) }
            }.getOrDefault(emptyList())
        }
    }

    fun recordReplayListen(scope: String?, listen: ReplayListen) {
        if (scope.isNullOrBlank() || listen.trackId.isBlank() || listen.title.isBlank() ||
            listen.playedAtEpochMs < 0L
        ) return
        val file = replayFile(scope) ?: return
        synchronized(REPLAY_LOCK) {
            runCatching {
                file.parentFile?.mkdirs()
                val cached = REPLAY_CACHE[file.path]?.takeIf { it.matches(file) }
                val existing = cached?.records
                    ?: if (file.isFile) file.readLines().mapNotNull(::parseReplayLine) else emptyList()
                val updated = (if (listen.sessionId == null) existing + listen
                    else existing.filterNot { it.sessionId == listen.sessionId } + listen).takeLast(MAX_REPLAY_RECORDS)
                val content = updated.joinToString(separator = "\n", postfix = "\n", transform = ::replayLine)
                val temporary = File(file.path + ".tmp")
                temporary.writeText(content)
                try {
                    // rename(2) atomically replaces an existing file on the same filesystem; never
                    // delete the last good history before the replacement is ready.
                    android.system.Os.rename(temporary.absolutePath, file.absolutePath)
                } catch (error: Exception) {
                    temporary.delete()
                    throw error
                }
                cacheReplayHistory(file, updated)
            }.getOrDefault(Unit)
        }
    }

    fun clearReplayHistory(scope: String?) {
        val file = replayFile(scope) ?: return
        synchronized(REPLAY_LOCK) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText("")
                cacheReplayHistory(file, emptyList())
            }.getOrDefault(Unit)
        }
    }

    private fun cacheReplayHistory(file: File, records: List<ReplayListen>) {
        REPLAY_CACHE[file.path] = ReplayHistoryCacheEntry(file.lastModified(), file.length(), records)
    }

    private fun replayFile(scope: String?): File? {
        if (scope.isNullOrBlank()) return null
        // The old unscoped JSONL file has no trustworthy owner, so it is deliberately never read or migrated.
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        return File(filesDir, "trosic-replays-$digest.jsonl")
    }

    private fun parseReplayLine(line: String): ReplayListen? = runCatching {
        val item = JSONObject(line)
        val trackId = item.optString("trackId").takeIf(String::isNotBlank) ?: return@runCatching null
        val title = item.optString("title").takeIf(String::isNotBlank) ?: return@runCatching null
        val playedAt = item.optLong("playedAt", -1L)
        if (playedAt < 0L) return@runCatching null
        val artists = item.optJSONArray("artists")?.let { values ->
            buildList {
                for (artistIndex in 0 until values.length()) {
                    values.optString(artistIndex).trim().takeIf(String::isNotBlank)?.let(::add)
                }
            }
        }.orEmpty()
        ReplayListen(
            trackId = trackId,
            title = title,
            artistNames = artists,
            albumId = item.optString("albumId").takeIf(String::isNotBlank),
            albumTitle = item.optString("albumTitle").takeIf(String::isNotBlank),
            genreId = item.optString("genreId").toIntOrNull()?.takeIf { it > 0 },
            artworkUrl = item.optString("artwork").takeIf(String::isNotBlank),
            durationSeconds = item.optInt("duration").coerceAtLeast(0),
            playedAtEpochMs = playedAt,
            sessionId = item.optString("sessionId").takeIf(String::isNotBlank),
            schemaVersion = item.optInt("v", 1).coerceIn(1, 2),
        )
    }.getOrNull()

    private fun replayLine(item: ReplayListen): String = JSONObject()
        .put("trackId", item.trackId)
        .put("title", item.title)
        .put("artists", JSONArray(item.artistNames))
        .put("albumId", item.albumId)
        .put("albumTitle", item.albumTitle)
        .put("genreId", item.genreId)
        .put("artwork", item.artworkUrl)
        .put("duration", item.durationSeconds.coerceAtLeast(0))
        .put("playedAt", item.playedAtEpochMs)
        .put("v", item.schemaVersion.coerceIn(1, 2))
        .put("sessionId", item.sessionId)
        .toString()

    private companion object {
        val REPLAY_LOCK = Any()
        val REPLAY_CACHE = mutableMapOf<String, ReplayHistoryCacheEntry>()
        const val MAX_REPLAY_RECORDS = 100_000
        const val SETTINGS_KEY = "trosic.settings.v3"
        const val FAVOURITES_KEY = "trosic.favourites.v3"
        const val LOCAL_FAVOURITES_KEY = "trosic.local-favourites.v1"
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
