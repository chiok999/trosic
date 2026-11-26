package com.agon.app.data

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class Track(val id: String, val title: String, val artist: String, val artwork: String = "", val duration: String = "")

/** App-owned catalogue boundary; no provider model leaks into the UI. */
interface YtCatalog { suspend fun search(query: String): List<Track> }

class AnonymousCatalog(private val app: Application) : YtCatalog {
    private val prefs = app.getSharedPreferences("anonymous_session", 0)
    private var version: String? = null
    private var visitor: String? = prefs.getString("visitor", null)
    private val agent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun request(url: String, body: String? = null): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 18000
        connection.instanceFollowRedirects = body == null
        connection.setRequestProperty("User-Agent", agent)
        connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        if (body != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("X-YouTube-Client-Name", "67")
            connection.setRequestProperty("X-YouTube-Client-Version", version)
            connection.setRequestProperty("Origin", "https://music.youtube.com")
            visitor?.let { connection.setRequestProperty("X-Goog-Visitor-Id", it) }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode !in 200..299) error("Music service returned HTTP ${connection.responseCode}. Please try again.")
            val bytes = connection.inputStream.use { it.readBytesBounded(4 * 1024 * 1024) }
            return bytes.toString(Charsets.UTF_8)
        } finally { connection.disconnect() }
    }
    private fun java.io.InputStream.readBytesBounded(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) { val n = read(buffer); if (n == -1) break; require(out.size() + n <= max) { "The music response was too large." }; out.write(buffer, 0, n) }
        return out.toByteArray()
    }
    override suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (version == null) {
            val html = request("https://music.youtube.com")
            version = Regex("\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: error("Music discovery is temporarily unavailable. Please try again later.")
            if (visitor == null) {
                visitor = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                visitor?.let { prefs.edit().putString("visitor", it).apply() }
            }
        }
        val body = buildJsonObject {
            put("context", buildJsonObject { put("client", buildJsonObject {
                put("clientName", "WEB_REMIX"); put("clientVersion", version!!); put("hl", "en"); put("gl", "US")
                visitor?.let { put("visitorData", it) }
            }) })
            put("query", query.take(160)); put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")
        }.toString()
        val raw = try { request("https://music.youtube.com/youtubei/v1/search?prettyPrint=false", body) }
        catch (e: Exception) { currentCoroutineContext().ensureActive(); request("https://www.youtube.com/youtubei/v1/search?prettyPrint=false", body) }
        parseTracks(Json.parseToJsonElement(raw))
    }
    fun clearSession() { visitor = null; version = null; prefs.edit().clear().apply() }
}

fun parseTracks(root: JsonElement): List<Track> {
    val found = linkedMapOf<String, Track>()
    fun JsonElement.at(vararg keys: String): JsonElement? { var value: JsonElement? = this; for (key in keys) value = (value as? JsonObject)?.get(key); return value }
    fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun JsonElement?.runs(): List<JsonElement> = ((this as? JsonObject)?.get("runs") as? JsonArray)?.toList().orEmpty()
    fun visit(node: JsonElement) {
        if (found.size >= 24) return
        when (node) {
            is JsonObject -> {
                val row = node["musicResponsiveListItemRenderer"]
                if (row != null) {
                    val id = (row.at("playlistItemData", "videoId") ?: row.at("navigationEndpoint", "watchEndpoint", "videoId")).str()
                    val cols = (row.at("flexColumns") as? JsonArray).orEmpty().mapNotNull { it.at("musicResponsiveListItemFlexColumnRenderer", "text") }
                    val title = cols.firstOrNull().runs().joinToString("") { it.at("text").str() }
                    val sub = cols.getOrNull(1).runs()
                    val artistRuns = sub.filter { it.at("navigationEndpoint", "browseEndpoint", "browseId").str().startsWith("UC") }
                    val texts = sub.map { it.at("text").str() }.filterNot { it in listOf(" • ", "•", " · ", "Song", "Video") }
                    val artist = artistRuns.joinToString(", ") { it.at("text").str() }.ifBlank { texts.firstOrNull().orEmpty() }
                    val thumb = (row.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray)?.lastOrNull()?.at("url").str()
                    val duration = texts.lastOrNull { Regex("\\d{1,2}:\\d{2}(:\\d{2})?").matches(it.trim()) }.orEmpty()
                    if (Regex("[A-Za-z0-9_-]{11}").matches(id) && title.isNotBlank()) found.putIfAbsent(id, Track(id, title, artist, thumb, duration))
                }
                node.values.forEach(::visit)
            }
            is JsonArray -> node.forEach(::visit)
            else -> Unit
        }
    }
    visit(root)
    return found.values.toList()
}

class MusicViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("trosic", 0)
    private val catalog = AnonymousCatalog(app)
    var results by mutableStateOf<List<Track>>(emptyList()); private set
    var homeTracks by mutableStateOf<List<Track>>(emptyList()); private set
    var favorites by mutableStateOf(readTracks("favorites")); private set
    var recent by mutableStateOf(readTracks("recent")); private set
    var loading by mutableStateOf(false); private set
    var homeLoading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var homeError by mutableStateOf<String?>(null); private set
    var query by mutableStateOf("")
    var lastQuery by mutableStateOf(""); private set
    var current by mutableStateOf<Track?>(null); private set
    var dark by mutableStateOf(prefs.getBoolean("dark", true)); private set
    private var searchJob: Job? = null
    init { loadHome() }
    private fun readTracks(key: String): List<Track> = runCatching { Json.decodeFromString<List<Track>>(prefs.getString(key, "[]")!!) }.getOrDefault(emptyList())
    private fun persist(key: String, values: List<Track>) { prefs.edit().putString(key, Json.encodeToString(values)).apply() }
    fun search(text: String = query) {
        if (text.isBlank()) return
        searchJob?.cancel(); query = text; lastQuery = text
        searchJob = viewModelScope.launch {
            loading = true; error = null; results = emptyList()
            try { results = catalog.search(text) }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { error = if (e is java.io.IOException) "Couldn't connect to music discovery. Check your connection and try again." else e.message ?: "Discovery isn't available right now." }
            finally { loading = false }
        }
    }
    fun loadHome() { viewModelScope.launch {
        homeLoading = true; homeError = null
        try { homeTracks = catalog.search("Khruangbin") }
        catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { homeError = "Couldn't reach music discovery. Your saved music is still here." }
        finally { homeLoading = false }
    } }
    fun favorite(track: Track) { favorites = if (favorites.any { it.id == track.id }) favorites.filterNot { it.id == track.id } else listOf(track) + favorites; persist("favorites", favorites) }
    fun select(track: Track) { current = track; recent = (listOf(track) + recent.filterNot { it.id == track.id }).take(30); persist("recent", recent) }
    fun clearHistory() { recent = emptyList(); persist("recent", recent) }
    fun setAppearance(value: Boolean) { dark = value; prefs.edit().putBoolean("dark", value).apply() }
    fun resetSession() { catalog.clearSession(); loadHome() }
}
