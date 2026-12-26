package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.objects
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * lrc.red lookup ported from BitChord's LrcRed source and matching fixtures.
 *
 * Search through `/search.json`, reject wrong recordings using its title/artist/length rules,
 * then fetch only the accepted hit's validated `/s/{ISRC}.ttml` document.
 * https://github.com/TeamBitChord/BitChord/blob/main/shared/src/jvmSharedMain/kotlin/com/music/bitchord/data/lyrics/LrcRed.kt
 */
class LrcRedProvider(private val http: Http) : LyricsProvider {
    override val name: String = "lrc.red"
    override val trust: Int = 180

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        if (query.title.isBlank()) return emptyList()
        val searchUrl = queryUrl(
            "lrc.red",
            "/search.json",
            listOf("q" to "${query.title} ${query.artist}".trim()),
        )
        val response = http.getOrNull(searchUrl) ?: return emptyList()
        val root = response.body.parseJson() as? JsonObject ?: return emptyList()
        val candidates = root.objects("hits").mapNotNull(::candidate)
        val best = bestCandidate(candidates, query) ?: return emptyList()
        val documentUrl = documentUrl(best.isrc) ?: return emptyList()
        val sheet = http.getOrNull(documentUrl) ?: return emptyList()
        val parsed = parseTtml(sheet.body)?.takeUnless { it.isEmpty } ?: return emptyList()
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = best.title,
                artist = best.artist,
                album = best.album,
                durationMs = best.durationSeconds?.let { (it * 1_000).toLong() },
                lines = if (parsed.timed) parsed.lines else emptyList(),
                plain = if (parsed.timed) "" else parsed.plain,
                writers = parsed.writers,
                attribution = LyricsAttribution("lrc.red", "https://lrc.red"),
            ),
        )
    }

    private fun candidate(entry: JsonObject): Candidate? {
        val isrc = entry.optString("isrc")?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf(ISRC::matches) ?: return null
        val title = entry.optString("title")?.takeIf(String::isNotBlank) ?: return null
        val artist = entry.optString("artist")?.takeIf(String::isNotBlank) ?: return null
        val duration = entry.get("duration")?.takeIf { it.isJsonPrimitive }
            ?.asString?.toDoubleOrNull()?.takeIf { it > 0 }
        val album = entry.optString("album")?.takeIf(String::isNotBlank)
        return Candidate(isrc, title, artist, album, duration)
    }

    private fun bestCandidate(candidates: List<Candidate>, query: LyricsQuery): Candidate? {
        val wantedTitle = coreTitle(query.title)
        val wantedVersion = versionWords(query.title)
        val wantedArtists = artistNames(query.artist)
        val wantedDurationSeconds = query.durationMs?.takeIf { it > 0 }?.div(1_000.0)

        fun distance(candidate: Candidate): Double =
            if (wantedDurationSeconds != null && candidate.durationSeconds != null) {
                abs(wantedDurationSeconds - candidate.durationSeconds)
            } else {
                0.0
            }

        return candidates.filter { candidate ->
            coreTitle(candidate.title) == wantedTitle &&
                versionWords(candidate.title) == wantedVersion &&
                (wantedArtists.isEmpty() || artistNames(candidate.artist).any { it in wantedArtists }) &&
                distance(candidate) <= DURATION_TOLERANCE_SECONDS
        }.minByOrNull(::distance)
    }

    private fun documentUrl(isrc: String): String? =
        isrc.takeIf(ISRC::matches)?.let { "https://lrc.red/s/$it.ttml" }

    private data class Candidate(
        val isrc: String,
        val title: String,
        val artist: String,
        val album: String?,
        val durationSeconds: Double?,
    )

    private companion object {
        val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}")
        val BRACKETED = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
        val COMBINING_MARKS = Regex("\\p{Mn}+")
        val WHITESPACE = Regex("\\s+")
        val ARTIST_SEPARATORS = Regex(
            "\\s*(?:,|&|;|/|\\s+and\\s+|\\s+x\\s+|\\s+with\\s+|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+)\\s*",
            RegexOption.IGNORE_CASE,
        )
        val VERSION_WORDS = setOf(
            "live", "remix", "remixed", "mix", "acoustic", "unplugged", "instrumental",
            "karaoke", "cappella", "acapella", "demo", "edit", "version", "cover",
            "sped", "slowed", "reverb", "nightcore", "lofi", "orchestral", "extended",
        )
        const val DURATION_TOLERANCE_SECONDS = 3.0

        fun coreTitle(title: String): String {
            val core = normalize(title.replace(BRACKETED, " ").substringBefore(" - "))
            return core.ifEmpty { normalize(title) }
        }

        fun versionWords(title: String): Set<String> {
            val extras = BRACKETED.findAll(title).joinToString(" ") { it.value } +
                " " + title.substringAfter(" - ", "")
            return normalize(extras).split(' ').filterTo(linkedSetOf()) { it in VERSION_WORDS }
        }

        fun artistNames(value: String): Set<String> = value.split(ARTIST_SEPARATORS)
            .map(::normalize)
            .filter(String::isNotEmpty)
            .toSet()

        fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(WHITESPACE, " ")
            .trim()
    }
}

/** Word-timed Apple Music lyrics through BetterLyrics' documented-by-reference public endpoint. */
class BetterLyricsProvider(private val http: Http) : LyricsProvider {
    override val name: String = "BetterLyrics"
    override val trust: Int = 170

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val params = buildList {
            add("s" to query.title)
            add("a" to query.artist)
            query.durationMs?.takeIf { it > 0 }?.let { add("d" to (it / 1000).toString()) }
            query.album?.takeIf(String::isNotBlank)?.let { add("al" to it) }
        }
        val response = http.getOrNull(queryUrl("lyrics-api.boidu.dev", "/getLyrics", params)) ?: return emptyList()
        val payload = response.body.parseJson() as? JsonObject ?: return emptyList()
        val title = payload.optString("title")?.takeIf(String::isNotBlank) ?: return emptyList()
        val artist = payload.optString("artist")?.takeIf(String::isNotBlank) ?: return emptyList()
        // This response shape does not establish a duration unit, so match on returned title/artist.
        val durationMs: Long? = null
        if (!strictRecordingMatch(query, title, artist, durationMs)) return emptyList()
        val parsed = parseLyricsContent(lyricContent(response.body) ?: return emptyList()) ?: return emptyList()
        val hit = LyricsHit(
            source = name,
            trust = trust,
            title = title,
            artist = artist,
            album = payload.optString("album"),
            durationMs = durationMs,
            lines = parsed.first,
            plain = parsed.second,
            attribution = LyricsAttribution("BetterLyrics", "https://lyrics-api.boidu.dev/"),
        )
        return listOfNotNull(hit.takeIf { usable(it, query, preferWordSynced = true) })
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
        }
        val hosts = listOf(
            "lyricsplus.prjktla.my.id",
            "lyricsplus.atomix.one",
            "lyricsplus.binimum.org",
            "lyricsplus.prjktla.workers.dev",
            "lyricsplus-seven.vercel.app",
            "lyrics-plus-backend.vercel.app",
        )
        val pending = hosts.map { host ->
            async(Dispatchers.IO) {
                val url = queryUrl(host, "/v2/lyrics/get", params)
                http.getOrNull(url)?.body?.let(::parseProviderPayload)
            }
        }.toMutableList()
        try {
            while (pending.isNotEmpty()) {
                val found = select<Pair<Int, ParsedProviderPayload?>> {
                    pending.forEachIndexed { index, deferred ->
                        deferred.onAwait { index to it }
                    }
                }
                pending.removeAt(found.first)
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
                if (!strictRecordingMatch(query, hit.title, hit.artist, hit.durationMs)) continue
                if (!usable(hit, query, preferWordSynced = true)) continue
                return@coroutineScope listOf(hit)
            }
            emptyList()
        } finally {
            pending.forEach { it.cancel() }
        }
    }
}

/** Community-submitted lyrics from Unison (the host used by Sonora's registered source). */
class UnisonProvider(private val http: Http) : LyricsProvider {
    override val name: String = "Unison"
    override val trust: Int = 125

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val params = buildList {
            add("song" to query.title)
            add("artist" to query.artist)
            query.durationMs?.takeIf { it > 0 }?.let { add("duration" to (it / 1000).toString()) }
        }
        val response = http.getOrNull(queryUrl("unison.betterlyrics.org", "/lyrics", params)) ?: return emptyList()
        val data = response.body.parseJson()?.let { (it as? JsonObject)?.get("data") as? JsonObject } ?: return emptyList()
        val title = data.optString("song")?.takeIf(String::isNotBlank) ?: return emptyList()
        val artist = data.optString("artist")?.takeIf(String::isNotBlank) ?: return emptyList()
        // Keep the source's duration unset unless its response documents the unit.
        val durationMs: Long? = null
        if (!strictRecordingMatch(query, title, artist, durationMs)) return emptyList()
        val text = data.optString("lyrics")?.takeIf(String::isNotBlank) ?: return emptyList()
        val parsed = parseLyricsContent(text) ?: return emptyList()
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = title,
                artist = artist,
                album = data.optString("album") ?: query.album,
                durationMs = durationMs,
                lines = parsed.first,
                plain = parsed.second,
                attribution = run {
                    val submitter = data.get("submitter") as? JsonObject
                    val submitterId = submitter?.optString("keyId")?.takeIf(String::isNotBlank)
                    LyricsAttribution(
                        name = "Unison",
                        url = data.optString("videoId")?.takeIf(String::isNotBlank)
                            ?.let { "https://unison.betterlyrics.org/song/$it" }
                            ?: "https://unison.betterlyrics.org",
                        contributorName = submitter?.optString("displayName")?.takeIf(String::isNotBlank),
                        contributorUrl = submitterId?.let { "https://unison.betterlyrics.org/curator/$it" },
                    )
                },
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
private fun parseProviderPayload(raw: String): ParsedProviderPayload? {
    val root = raw.parseJson() as? JsonObject ?: return null
    val title = root.optString("title")?.takeIf(String::isNotBlank) ?: return null
    val artist = root.optString("artist")?.takeIf(String::isNotBlank) ?: return null
    val album = root.optString("album")
    // The API's duration unit is not guaranteed by this payload shape; omit it rather than
    // manufacture a duration match from an ambiguous numeric field.
    val durationMs = null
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
            val text = row.optString("text")?.takeIf(String::isNotBlank)
                ?: syllables.joinToString("") { it.text }.trim()
            if (text.isBlank()) return@mapNotNull null
            LyricsLine(
                startMs = start,
                text = text,
                endMs = duration?.takeIf { it > 0 }?.let { start + it },
                words = syllables,
            )
        }.sortedBy { it.startMs }
        if (lines.isNotEmpty()) return ParsedProviderPayload(title, artist, album, durationMs, normalizeLines(lines), "")
    }
    val content = lyricContent(raw) ?: return null
    val parsed = parseLyricsContent(content) ?: return null
    return ParsedProviderPayload(title, artist, album, durationMs, parsed.first, parsed.second)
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
        keys.firstNotNullOfOrNull { key -> obj.get(key)?.takeUnless { it.isJsonNull }?.let(::findLyricText) }
    }
    else -> null
}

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
    if (text.isEmpty() || text.contains(Regex("(?i)lyrics? (not found|unavailable)|error"))) return null
    if (text.contains(Regex("<tt(?:\\s|>)", RegexOption.IGNORE_CASE))) {
        val sheet = parseTtml(text) ?: return null
        return if (sheet.timed) sheet.lines to "" else emptyList<LyricsLine>() to sheet.plain
    }
    val lines = parseLrc(text)
    if (lines.isNotEmpty()) return lines to ""
    val plain = text.lineSequence().map(String::trim).filter(String::isNotBlank)
        .filterNot { it.matches(Regex("\\[[A-Za-z]+:.*]")) }
        .joinToString("\n")
    return if (plain.isNotBlank()) emptyList<LyricsLine>() to plain else null
}
