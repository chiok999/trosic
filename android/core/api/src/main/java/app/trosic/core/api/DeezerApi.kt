package app.trosic.core.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A track as the UI needs it. Durations are seconds; Deezer has no sub-second precision. */
data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val albumId: Long?,
    val albumTitle: String?,
    val cover: String?,
    val durationSec: Int,
) {
    val coverLarge: String? get() = cover?.let { "$it?size=big" }
}

data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val cover: String?,
    val trackCount: Int,
    val releaseDate: String?,
)

data class AlbumPage(val album: Album, val tracks: List<Track>)

data class PlaylistSummary(
    val id: Long,
    val title: String,
    val cover: String?,
    val trackCount: Int,
    val owner: String?,
)

data class PlaylistPage(val playlist: PlaylistSummary, val tracks: List<Track>)

/**
 * Deezer's public API (`api.deezer.com`) - the read path the screens need: search, album,
 * playlist, artist, track.
 *
 * Blocking on purpose: the app is a player, calls are small, and callers already run them off
 * the main thread. Adding a coroutines dependency to wrap `enqueue` would buy nothing here.
 *
 * Not in this class: the private gateway (`gw-light.php`) with the ARL cookie, track tokens and
 * license, which is what makes a track *playable*. That already works inside `:app`'s Java
 * client and moves over when the player stops depending on it, so this class stays a pure
 * metadata reader that can be unit tested without an account.
 */
class DeezerApi(
    private val client: OkHttpClient = OkHttpClient(),
    private val baseUrl: String = "https://api.deezer.com",
) {

    fun search(query: String, limit: Int = 30): List<Track> {
        val root = get("search", mapOf("q" to query, "limit" to limit.toString())) ?: return emptyList()
        return root["data"]?.jsonArray.orEmpty().mapNotNull { track(it.jsonObject) }
    }

    fun album(id: Long): AlbumPage? {
        val root = get("album/$id") ?: return null
        val albumObj = (root["album"] as? JsonObject) ?: root
        val album = Album(
            id = albumObj.long("id") ?: id,
            title = albumObj.str("title") ?: return null,
            artist = albumObj.obj("artist")?.str("name").orEmpty(),
            cover = root.str("cover_xl") ?: root.str("cover_big") ?: root.str("cover_medium"),
            trackCount = root.int("nb_tracks") ?: 0,
            releaseDate = root.str("release_date"),
        )
        val tracks = root["tracks"]?.jsonObject?.get("data")?.jsonArray.orEmpty()
            .mapNotNull { track(it.jsonObject) }
        return AlbumPage(album, tracks)
    }

    fun playlist(id: Long): PlaylistPage? {
        val root = get("playlist/$id") ?: return null
        val summary = PlaylistSummary(
            id = root.long("id") ?: id,
            title = root.str("title") ?: return null,
            cover = root.str("picture_xl") ?: root.str("picture_big"),
            trackCount = root.int("nb_tracks") ?: 0,
            owner = root.obj("creator")?.str("name") ?: root.obj("owner")?.str("name"),
        )
        val tracks = root["tracks"]?.jsonObject?.get("data")?.jsonArray.orEmpty()
            .mapNotNull { track(it.jsonObject) }
        return PlaylistPage(summary, tracks)
    }

    fun artistTop(id: Long): List<Track> {
        val root = get("artist/$id/top", mapOf("limit" to "50")) ?: return emptyList()
        return root["data"]?.jsonArray.orEmpty().mapNotNull { track(it.jsonObject) }
    }

    fun track(id: Long): Track? = get("track/$id")?.let { track(it) }

    // ------------------------------------------------------------------ plumbing

    /** Builds the request URL. Exposed for tests, which is where encoding bugs are cheap. */
    fun url(path: String, params: Map<String, String> = emptyMap()): HttpUrl {
        val builder = "$baseUrl/$path".toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun get(path: String, params: Map<String, String> = emptyMap()): JsonObject? {
        val request = Request.Builder()
            .url(url(path, params))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: return null
                val root = Json.parseToJsonElement(body).jsonObject
                // Deezer answers 200 with {"error": {...}} for everything it does not like.
                if (root["error"] != null) null else root
            }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            // Malformed JSON is a bug on their side; the UI shows an empty list, not a crash.
            null
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/79.0.3945.130 Safari/537.36"

        internal fun track(obj: JsonObject): Track? {
            val id = obj.long("id") ?: return null
            val title = obj.str("title_short") ?: obj.str("title") ?: return null
            val album = obj.obj("album")
            return Track(
                id = id,
                title = title,
                artist = obj.obj("artist")?.str("name").orEmpty(),
                albumId = album?.long("id"),
                albumTitle = album?.str("title"),
                cover = album?.str("cover_xl") ?: album?.str("cover_big") ?: album?.str("cover_medium"),
                durationSec = obj.int("duration") ?: 0,
            )
        }
    }
}

// kotlinx.serialization's JsonObject accessors are verbose enough that every screen would
// otherwise repeat `(this["x"] as? JsonPrimitive)?.content`. These keep the mappers readable.

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
