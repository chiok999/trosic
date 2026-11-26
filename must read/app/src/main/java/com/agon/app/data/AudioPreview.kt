package com.agon.app.data

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

data class AudioPreview(val url: String, val title: String, val artist: String, val storeUrl: String)

/** Only explicitly matched, provider-supplied preview URLs; never substitute a different song. */
fun findAudioPreview(root: JsonElement, track: Track): AudioPreview? {
    fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")
    fun title(text: String): String = normalized(text.replace(
        Regex("[\\[(](?:official (?:music )?(?:video|audio)|lyrics?)[\\])]", RegexOption.IGNORE_CASE), ""))
    fun allowed(url: String): Boolean = runCatching {
        val uri = URI(url)
        val host = uri.host.orEmpty().lowercase(Locale.ROOT)
        uri.scheme == "https" && uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
            (host.endsWith(".itunes.apple.com") || host.endsWith(".mzstatic.com"))
    }.getOrDefault(false)
    val artists = track.artist.split(Regex(",| & | feat\\.? | featuring ", RegexOption.IGNORE_CASE))
        .map(::normalized).filter { it.isNotEmpty() }.toSet() + normalized(track.artist)
    val rows = (root as? JsonObject)?.get("results") as? JsonArray ?: return null
    return rows.firstNotNullOfOrNull { entry ->
        val row = entry as? JsonObject ?: return@firstNotNullOfOrNull null
        fun field(key: String) = (row[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val url = field("previewUrl")
        val name = field("trackName")
        val artist = field("artistName")
        if (title(name).isNotEmpty() && title(name) == title(track.title) && normalized(artist).isNotEmpty() && normalized(artist) in artists && allowed(url)) {
            val store = field("trackViewUrl").takeIf { runCatching { val u = URI(it); u.scheme == "https" && u.host in setOf("music.apple.com", "itunes.apple.com") }.getOrDefault(false) }.orEmpty()
            AudioPreview(url, name, artist, store)
        } else null
    }
}

suspend fun loadAudioPreview(track: Track): AudioPreview = withContext(Dispatchers.IO) {
    val term = URLEncoder.encode("${track.artist} ${track.title}".take(250), "UTF-8")
    val connection = URL("https://itunes.apple.com/search?term=$term&entity=song&limit=25&country=US").openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 15_000
    connection.setRequestProperty("Accept", "application/json")
    try {
        check(connection.responseCode == 200) { "Couldn't reach the preview provider. Please try again." }
        val bytes = connection.inputStream.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count == -1) break
                check(output.size() + count <= 2 * 1024 * 1024) { "The preview response was too large." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        findAudioPreview(Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)), track)
            ?: error("No matching audio preview is available for this recording. Full-track playback still requires YouTube.")
    } finally { connection.disconnect() }
}
