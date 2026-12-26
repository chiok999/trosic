package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.objects
import app.trosic.core.deezer.optBoolean
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import java.util.concurrent.atomic.AtomicReference

/** Word-timed Apple Music lyrics through BetterLyrics' documented-by-reference public endpoint. */
class BetterLyricsProvider(private val http: Http) : LyricsProvider {
    override val name: String = "BetterLyrics"
    override val trust: Int = 170

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        // This host matches the title literally and answers 401 for "Wonderwall (Remastered)"
        // while it has "Wonderwall". A remaster is the same recording, so ask once more by the
        // plain name; a live cut or a remix is not, and [withoutEditionLabel] refuses those.
        val parsed = fetch(query, query.title)
            ?: query.title.withoutEditionLabel()?.let { fetch(query, it) }
            ?: return emptyList()
        val hit = LyricsHit(
            source = name,
            trust = trust,
            title = query.title,
            artist = query.artist,
            album = query.album,
            durationMs = query.durationMs,
            lines = parsed.first,
            plain = parsed.second,
            attribution = LyricsAttribution("BetterLyrics", "https://lyrics-api.boidu.dev/"),
        )
        return listOfNotNull(hit.takeIf { usable(it, query, preferWordSynced = true) })
    }

    private suspend fun fetch(query: LyricsQuery, title: String): Pair<List<LyricsLine>, String>? {
        val params = buildList {
            add("s" to title)
            add("a" to query.artist)
            query.durationMs?.takeIf { it > 0 }?.let { add("d" to (it / 1000).toString()) }
            query.album?.takeIf(String::isNotBlank)?.let { add("al" to it) }
        }
        val response = http.getOrNull(queryUrl("lyrics-api.boidu.dev", "/getLyrics", params)) ?: return null
        return parseLyricsContent(lyricContent(response.body) ?: return null)
    }
}

/** LyricsPlus aggregates several catalogues and uses mirrors; a working mirror wins the race. */
class LyricsPlusProvider(private val http: Http) : LyricsProvider {
    override val name: String = "LyricsPlus"
    override val trust: Int = 155

    override suspend fun search(query: LyricsQuery): List<LyricsHit> = coroutineScope {
        val params = buildList {
            add("title" to query.title)
            add("artist" to query.artist)
            query.durationMs?.takeIf { it > 0 }?.let { add("duration" to (it / 1000).toString()) }
            query.album?.takeIf(String::isNotBlank)?.let { add("album" to it) }
            query.isrc?.takeIf(String::isNotBlank)?.let { add("isrc" to it) }
        }
        val preferredHost = lastGoodHost.get()
        val hosts = preferredHost?.let { preferred ->
            listOf(preferred) + MIRRORS.filterNot { it == preferred }
        } ?: MIRRORS
        val pending = hosts.map { host ->
            host to async(Dispatchers.IO) {
                val url = queryUrl(host, "/v2/lyrics/get", params)
                http.getOrNull(url)?.body?.let { parseProviderPayload(it, query) }
            }
        }.toMutableList()
        try {
            while (pending.isNotEmpty()) {
                val found = select<Pair<String, ParsedProviderPayload?>> {
                    pending.forEach { (host, deferred) ->
                        deferred.onAwait { host to it }
                    }
                }
                pending.removeAll { it.first == found.first }
                val parsed = found.second ?: continue
                val hit = LyricsHit(
                    source = name,
                    trust = trust,
                    title = parsed.title,
                    artist = parsed.artist,
                    album = parsed.album,
                    durationMs = parsed.durationMs,
                    lines = parsed.lines,
                    plain = parsed.plain,
                    attribution = LyricsAttribution("LyricsPlus", "https://lyricsplus.prjktla.my.id/"),
                )
                if (!usable(hit, query, preferWordSynced = true)) continue
                lastGoodHost.set(found.first)
                return@coroutineScope listOf(hit)
            }
            emptyList()
        } finally {
            pending.forEach { it.second.cancel() }
        }
    }

    private companion object {
        val MIRRORS = listOf(
            "lyricsplus.prjktla.my.id",
            "lyricsplus.atomix.one",
            "lyricsplus.binimum.org",
            "lyricsplus.prjktla.workers.dev",
            "lyricsplus-seven.vercel.app",
            "lyrics-plus-backend.vercel.app",
        )
        val lastGoodHost = AtomicReference<String?>(null)
    }
}

/** Community-submitted lyrics, following BitChord's Unison endpoint and format dispatch. */
class UnisonProvider(private val http: Http) : LyricsProvider {
    override val name: String = "Unison"
    override val trust: Int = 125

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val params = buildList {
            add("song" to query.title)
            add("artist" to query.artist)
            query.album?.takeIf(String::isNotBlank)?.let { add("album" to it) }
            query.durationMs?.takeIf { it > 0 }?.let { add("duration" to (it / 1000).toString()) }
        }
        val response = http.getOrNull(queryUrl("unison.boidu.dev", "/lyrics", params)) ?: return emptyList()
        val root = response.body.parseJson() as? JsonObject ?: return emptyList()
        if (root.optBoolean("success") != true) return emptyList()
        val data = root.get("data") as? JsonObject ?: return emptyList()
        val text = data.optString("lyrics")?.takeIf(String::isNotBlank) ?: return emptyList()
        val format = data.optString("format")
        val syncType = data.optString("syncType")

        val (lines, plain) = when {
            format.equals("ttml", ignoreCase = true) -> {
                val sheet = parseTtml(text) ?: return emptyList()
                if (sheet.timed) sheet.lines to "" else emptyList<LyricsLine>() to sheet.plain
            }
            syncType.equals("plain", ignoreCase = true) -> emptyList<LyricsLine>() to text
            else -> {
                val parsed = parseLrc(text)
                if (parsed.isEmpty()) return emptyList()
                parsed to ""
            }
        }
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = query.title,
                artist = query.artist,
                album = query.album,
                durationMs = query.durationMs,
                lines = lines,
                plain = plain,
                attribution = LyricsAttribution("Unison", "https://unison.boidu.dev"),
            ),
        )
    }
}

private data class ParsedProviderPayload(
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val lines: List<LyricsLine>,
    val plain: String,
)

/** Reads LyricsPlus v2's timed JSON lines before falling back to text/TTML/LRC envelopes. */
private fun parseProviderPayload(raw: String, query: LyricsQuery): ParsedProviderPayload? {
    val root = raw.parseJson() as? JsonObject ?: return null
    val title = query.title
    val artist = query.artist
    val album = query.album
    val durationMs = query.durationMs
    val lyricRows = root.get("lyrics") as? JsonArray
    if (lyricRows != null) {
        val lines = lyricRows.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val start = row.number("time") ?: return@mapNotNull null
            val duration = row.number("duration")
            val syllables = (row.get("syllabus") as? JsonArray)?.toList().orEmpty().mapNotNull { part ->
                val syllable = part as? JsonObject ?: return@mapNotNull null
                val text = syllable.optString("text") ?: return@mapNotNull null
                val time = syllable.number("time") ?: return@mapNotNull null
                val end = syllable.number("duration")?.let { time + it }
                LyricsWord(time, end, text)
            }
            val words = mergeSyllables(syllables)
            val text = row.optString("text")?.takeIf(String::isNotBlank)
                ?: words.joinToString(" ") { it.text }
            if (text.isBlank()) return@mapNotNull null
            LyricsLine(
                startMs = start,
                text = text,
                endMs = duration?.takeIf { it > 0 }?.let { start + it },
                words = words,
            )
        }.sortedBy { it.startMs }
        if (lines.isNotEmpty()) return ParsedProviderPayload(title, artist, album, durationMs, normalizeLines(lines), "")
    }
    val content = lyricContent(raw) ?: return null
    val parsed = parseLyricsContent(content) ?: return null
    return ParsedProviderPayload(title, artist, album, durationMs, parsed.first, parsed.second)
}

private fun mergeSyllables(syllables: List<LyricsWord>): List<LyricsWord> {
    val words = mutableListOf<LyricsWord>()
    val text = StringBuilder()
    var start = 0L
    var end = 0L

    fun flush() {
        if (text.isNotEmpty()) words += LyricsWord(start, end, text.toString())
        text.setLength(0)
    }

    syllables.forEach { syllable ->
        val raw = syllable.text
        val content = raw.trim()
        if (content.isEmpty()) {
            flush()
            return@forEach
        }
        if (text.isNotEmpty() && raw.first().isWhitespace()) flush()
        if (text.isEmpty()) {
            start = syllable.startMs
            end = syllable.startMs
        }
        text.append(content)
        end = maxOf(end, syllable.endMs ?: syllable.startMs)
        if (raw.last().isWhitespace()) flush()
    }
    flush()
    return words
}

private fun JsonObject.number(key: String): Long? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.toLong()

/** Extracts the provider's lyric field and parses the formats used by these source families. */
private fun lyricContent(raw: String): String? {
    val trimmed = raw.removePrefix("\uFEFF").trim()
    if (trimmed.isEmpty()) return null
    val json = trimmed.parseJson() ?: return trimmed
    return findLyricText(json)?.trim()?.takeIf(String::isNotBlank)
}

private fun findLyricText(element: JsonElement): String? = when {
    element.isJsonPrimitive && element.asJsonPrimitive.isString -> element.asString
    element.isJsonArray -> element.asJsonArray.mapNotNull(::findLyricText).joinToString("\n").takeIf(String::isNotBlank)
    element.isJsonObject -> {
        val obj = element.asJsonObject
        val keys = listOf("ttml", "ttmlContent", "lyrics", "lrc", "content", "text", "plainLyrics", "syncedLyrics", "data", "result")
        // An error envelope is not a sheet, whatever text it carries.
        if (obj.isErrorEnvelope()) null
        else keys.firstNotNullOfOrNull { key -> obj.get(key)?.takeUnless { it.isJsonNull }?.let(::findLyricText) }
    }
    else -> null
}

private fun JsonObject.isErrorEnvelope(): Boolean {
    fun flag(key: String, bad: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString == bad
    val error = get("error")?.takeUnless { it.isJsonNull }
    val failed = error != null && !(error.isJsonPrimitive && error.asString.let { it.isEmpty() || it == "false" })
    return failed || flag("isError", "true") || flag("ok", "false")
}

private val ERROR_NOTICE = Regex("(?i)\\b(?:lyrics? (?:not found|unavailable)|error)\\b")

private fun parseLyricsContent(content: String): Pair<List<LyricsLine>, String>? {
    val trimmed = content.trim()
    val text = if (trimmed.contains("&lt;tt", ignoreCase = true)) {
        trimmed.replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
    } else trimmed
    if (text.isEmpty()) return null
    if (text.contains(Regex("<tt(?:\\s|>)", RegexOption.IGNORE_CASE))) {
        val sheet = parseTtml(text) ?: return null
        return if (sheet.timed) sheet.lines to "" else emptyList<LyricsLine>() to sheet.plain
    }
    val lines = parseLrc(text)
    if (lines.isNotEmpty()) return lines to ""
    // Only untimed text can be an error message. The old check ran first, on everything, and
    // matched the letters "error" anywhere - so a real TTML sheet that sings "terror" (Thriller)
    // was thrown away as a failure.
    if (ERROR_NOTICE.containsMatchIn(text)) return null
    val plain = text.lineSequence().map(String::trim).filter(String::isNotBlank)
        .filterNot { it.matches(Regex("\\[[A-Za-z]+:.*]")) }
        .joinToString("\n")
    return if (plain.isNotBlank()) emptyList<LyricsLine>() to plain else null
}
