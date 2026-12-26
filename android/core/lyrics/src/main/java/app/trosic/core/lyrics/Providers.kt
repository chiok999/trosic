package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.Http
import app.trosic.core.deezer.json
import app.trosic.core.deezer.objects
import app.trosic.core.deezer.optArray
import app.trosic.core.deezer.optBoolean
import app.trosic.core.deezer.optLong
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The providers that are asked for every lookup, in the order the tie-break prefers them.
 *
 * Endpoints, parameters and limits follow Sonora's providers
 * (https://github.com/sonorahq/sonora, GPL-3.0-or-later); see NOTICE. Musixmatch is not here,
 * for the reason given at `LyricsLookup.defaultProviders`.
 */

// --------------------------------------------------------------------------- LRCLIB

/** [LRCLIB](https://lrclib.net/docs): plain and LRC sheets for a large public catalogue. */
class LrcLibProvider(private val http: Http) : LyricsProvider {
    override val name: String = "LRCLIB"
    override val trust: Int = 0

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val title = cleanLrcLibQuery(query.title)
        val artist = cleanLrcLibQuery(query.artist)
        val seconds = query.durationMs?.takeIf { it > 0 }?.div(1000) ?: 0L
        val exact = http.getOrNull(
            queryUrl(
                "lrclib.net",
                "/api/get",
                listOf(
                    "track_name" to title,
                    "artist_name" to artist,
                    "duration" to seconds.toString(),
                ),
            ),
        )?.body?.parseJson() as? JsonObject
        val exactLyrics = exact?.optString("syncedLyrics")?.takeIf(String::isNotBlank)
        if (exact != null && exactLyrics != null) {
            val lines = parseLrc(exactLyrics)
            if (lines.isNotEmpty()) {
                return listOf(
                    LyricsHit(
                        source = name,
                        trust = trust,
                        title = exact.optString("trackName") ?: title,
                        artist = exact.optString("artistName") ?: artist,
                        album = exact.optString("albumName") ?: query.album,
                        durationMs = exact.secondsAsMs("duration") ?: query.durationMs,
                        lines = lines,
                    ),
                )
            }
        }

        val array = http.getOrNull(
            queryUrl(
                "lrclib.net",
                "/api/search",
                listOf("track_name" to title, "artist_name" to artist),
            ),
        )?.body?.parseJson() as? JsonArray ?: return emptyList()
        val wantedSeconds = seconds.toDouble()
        val best = array.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val synced = entry.optString("syncedLyrics")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val lines = parseLrc(synced).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val duration = entry.optString("duration")?.toDoubleOrNull() ?: 0.0
            Triple(entry, lines, kotlin.math.abs(duration - wantedSeconds))
        }.minByOrNull { it.third } ?: return emptyList()
        val entry = best.first
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = entry.optString("trackName") ?: title,
                artist = entry.optString("artistName") ?: artist,
                album = entry.optString("albumName") ?: query.album,
                durationMs = entry.secondsAsMs("duration") ?: query.durationMs,
                lines = best.second,
            ),
        )
    }
}

private val LRCLIB_NOISE = Regex(
    """\((?:from|feat\.?|official|lyrical|video|audio|remix)[^)]*\)|\[[^]]*]|""" +
        """\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\b""",
    RegexOption.IGNORE_CASE,
)

private fun cleanLrcLibQuery(value: String): String = value
    .replace(LRCLIB_NOISE, " ")
    .substringBefore(" | ")
    .replace(Regex("\\s+"), " ")
    .trim()
    .ifBlank { value }

// --------------------------------------------------------------------------- NetEase

/**
 * NetEase Cloud Music.
 *
 * Two calls per song: a search, then the sheet. The sheet arrives as YRC (word-timed) with an
 * LRC fallback, and credits are smuggled in as `{"c":[{"tx":"作词: …"}]}` lines inside the text,
 * which is the only place this provider puts them.
 */
class NeteaseProvider(private val http: Http) : LyricsProvider {
    override val name: String = "NetEase"
    override val trust: Int = 0

    private val headers = mapOf("Referer" to "https://music.163.com")

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val found = http.getOrNull(
            queryUrl(
                "music.163.com",
                "/api/search/get",
                listOf("s" to "${query.title} ${query.artist}", "type" to "1", "limit" to "5"),
            ),
            headers,
        )?.json()?.optArray("result", "songs") ?: return emptyList()

        // Three sheets is the compromise between coverage and hammering a host that throttles.
        val shortlist = found.objects().sortedBy { distanceTo(it, query) }.take(CANDIDATES)
            .filter { songMatches(query, it) }
        return coroutineScope {
            shortlist.map { song ->
                async(Dispatchers.IO) {
                    try {
                        sheet(song)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
    }

    private fun songMatches(query: LyricsQuery, song: JsonObject): Boolean = matched(
        query,
        LyricsHit(
            source = name,
            title = song.optString("name") ?: "",
            artist = song.objects("artists").mapNotNull { it.optString("name") }.joinToString(", "),
            durationMs = song.number("duration"),
        ),
    )

    /** How far this result's length is from the track's, in milliseconds. */
    private fun distanceTo(song: JsonObject, query: LyricsQuery): Long {
        val millis = song.number("duration") ?: 0L
        val wanted = query.durationMs ?: 0L
        // An unknown length on either side cannot be compared, so it sorts last.
        if (millis == 0L || wanted == 0L) return Long.MAX_VALUE
        return abs(millis - wanted)
    }

    private suspend fun sheet(song: JsonObject): List<LyricsHit> {
        val id = song.optString("id") ?: return emptyList()
        val response = http.getOrNull(
            queryUrl(
                "music.163.com",
                "/api/song/lyric/v1",
                listOf(
                    "id" to id,
                    "cp" to "false",
                    "lv" to "0",
                    "tv" to "0",
                    "rv" to "0",
                    "kv" to "0",
                    "yv" to "0",
                    "ytv" to "0",
                    "yrv" to "0",
                ),
            ),
            headers,
        )?.json() ?: return emptyList()

        val yrc = response.verse("yrc")
        val lrc = response.verse("lrc")
        var lines = if (yrc != null) parseYrc(yrc) else emptyList()
        if (lines.isEmpty() && lrc != null) lines = parseLrc(lrc)

        // "Pure music" is NetEase's own word for an instrumental; the shouts test catches the
        // ones it does not label.
        val quiet = response.optBoolean("pureMusic") == true ||
            (lines.isNotEmpty() && looksInstrumental(lines))
        if (!quiet && lines.isEmpty() && lrc == null) return emptyList()

        val millis = song.number("duration") ?: 0L
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = song.optString("name") ?: "",
                artist = song.objects("artists").mapNotNull { it.optString("name") }.joinToString(", "),
                album = song.optString("album", "name"),
                durationMs = if (millis > 0) millis else null,
                lines = if (quiet) emptyList() else lines,
                plain = "",
                instrumental = quiet,
                writers = writersOf(yrc ?: lrc ?: ""),
            ),
        )
    }

    /** The `lyric` field of one of `lrc`/`yrc`, or null when the verse is empty. */
    private fun JsonElement.verse(key: String): String? =
        optString(key, "lyric")?.takeIf { it.isNotBlank() }

    /**
     * Credits NetEase embeds as JSON lines: `{"c":[{"tx":"作词: A / B"}]}`.
     *
     * Only the writing credits are kept - the same lines also carry the arranger, the producer
     * and the studio, which are not who wrote the song.
     */
    internal fun writersOf(sheet: String): List<String> {
        val writers = mutableListOf<String>()
        for (line in sheet.split('\n')) {
            if (!line.startsWith("{")) continue
            val credit = line.parseJson() as? JsonObject ?: continue
            val text = credit.optArray("c").objects().mapNotNull { it.optString("tx") }.joinToString("")
            val colon = listOf(text.indexOf(':'), text.indexOf('：')).filter { it >= 0 }.minOrNull()
                ?: continue
            val label = text.substring(0, colon)
            if (!label.contains("作词") && !label.contains("作詞") && !label.contains("作曲")) continue
            for (name in text.substring(colon + 1).split('/')) {
                val trimmed = name.trim()
                if (trimmed.isNotEmpty() && !writers.contains(trimmed)) writers.add(trimmed)
            }
        }
        return writers
    }

    private companion object {
        const val CANDIDATES = 3
    }
}

// --------------------------------------------------------------------------- KuGou

/**
 * KuGou's BitChord LRC flow: search songs for duration-matched hashes, try lyric candidates,
 * then download and decode the selected base64 LRC. Keyword search is the fallback when hashes miss.
 */
class KugouProvider(private val http: Http) : LyricsProvider {
    override val name: String = "KuGou"
    override val trust: Int = 0

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val keyword = buildString {
            append(stripParenthetical(query.title))
            append(" - ")
            append(stripParenthetical(query.artist))
            query.album?.takeIf(String::isNotBlank)?.let { append(" ").append(it) }
        }
        val seconds = (query.durationMs?.takeIf { it > 0 }?.div(1_000) ?: 0L).toInt()
        val songHits = http.getOrNull(
            queryUrl(
                "mobileservice.kugou.com",
                "/api/v3/search/song",
                listOf(
                    "version" to "9108",
                    "plat" to "0",
                    "pagesize" to "8",
                    "showtype" to "0",
                    "keyword" to keyword,
                ),
            ),
        )?.body?.parseJson()?.objects("data", "info").orEmpty()

        val orderedHashes = songHits
            .filter { song ->
                val duration = song.optString("duration")?.toIntOrNull() ?: -1
                seconds <= 0 || kotlin.math.abs(duration - seconds) <= DURATION_TOLERANCE_SECONDS
            }
            .sortedBy { song ->
                val duration = song.optString("duration")?.toIntOrNull() ?: -1
                if (seconds <= 0 || duration <= 0) Int.MAX_VALUE else kotlin.math.abs(duration - seconds)
            }
            .mapNotNull { it.optString("hash")?.takeIf(String::isNotBlank) }

        var candidate = orderedHashes.firstNotNullOfOrNull { hash -> searchLyrics(hash = hash).firstOrNull() }
        if (candidate == null) candidate = searchLyrics(keyword = keyword, seconds = seconds).firstOrNull()
        val selectedCandidate = candidate ?: return emptyList()
        val lyricId = selectedCandidate.optString("id")?.takeIf(String::isNotBlank) ?: return emptyList()
        val accessKey = selectedCandidate.optString("accesskey")?.takeIf(String::isNotBlank) ?: return emptyList()

        val download = http.getOrNull(
            queryUrl(
                "lyrics.kugou.com",
                "/download",
                listOf(
                    "fmt" to "lrc",
                    "charset" to "utf8",
                    "client" to "pc",
                    "ver" to "1",
                    "id" to lyricId,
                    "accesskey" to accessKey,
                ),
            ),
        )?.body?.parseJson() as? JsonObject ?: return emptyList()
        val encoded = download.optString("content")?.takeIf(String::isNotBlank) ?: return emptyList()
        val lrc = runCatching { java.util.Base64.getDecoder().decode(encoded).toString(Charsets.UTF_8) }
            .getOrNull()?.stripKugouCredits()?.takeIf(String::isNotBlank) ?: return emptyList()
        if (isKugouInstrumentalNotice(lrc)) return emptyList()
        val lines = parseLrc(lrc)
        if (lines.isEmpty()) return emptyList()
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = query.title,
                artist = query.artist,
                album = query.album,
                durationMs = query.durationMs,
                lines = lines,
            ),
        )
    }

    private suspend fun searchLyrics(hash: String? = null, keyword: String? = null, seconds: Int = 0): List<JsonObject> {
        val params = buildList {
            add("ver" to "1")
            add("man" to "yes")
            add("client" to "pc")
            when {
                hash != null -> add("hash" to hash)
                keyword != null -> {
                    add("keyword" to keyword)
                    if (seconds > 0) add("duration" to (seconds * 1000).toString())
                }
                else -> return emptyList()
            }
        }
        val json = http.getOrNull(queryUrl("lyrics.kugou.com", "/search", params))
            ?.body?.parseJson() as? JsonObject ?: return emptyList()
        return json.objects("candidates")
    }

    private fun stripParenthetical(value: String): String =
        value.replace(Regex("""[(（].*?[)）]"""), "").trim().ifBlank { value }

    private fun String.stripKugouCredits(): String {
        val lines = lineSequence().filter { KUGOU_STAMPED.matches(it) }.toList()
        if (lines.isEmpty()) return ""
        val headLimit = minOf(30, lines.lastIndex)
        val headCut = (headLimit downTo 0).firstOrNull { KUGOU_CREDIT.matches(lines[it]) }?.let { it + 1 } ?: 0
        val body = lines.drop(headCut)
        val tailLimit = minOf(30, body.lastIndex)
        val tailCut = if (tailLimit < 0) 0 else
            (0..tailLimit).firstOrNull { KUGOU_CREDIT.matches(body[body.lastIndex - it]) }?.let { it + 1 } ?: 0
        return body.dropLast(tailCut).joinToString("\n")
    }

    private fun isKugouInstrumentalNotice(lrc: String): Boolean {
        val lines = lrc.lineSequence().map { KUGOU_STAMP.replace(it, "").trim() }.filter(String::isNotEmpty).toList()
        return lines.isNotEmpty() && lines.all { KUGOU_INSTRUMENTAL.containsMatchIn(it) }
    }

    private companion object {
        const val DURATION_TOLERANCE_SECONDS = 8
        val KUGOU_STAMP = Regex("""\[\d{2}:\d{2}\.\d{2,3}]""")
        val KUGOU_STAMPED = Regex("""\[\d{2}:\d{2}\.\d{2,3}].*""")
        val KUGOU_CREDIT = Regex(""".+][^\[]+[:：].+""")
        val KUGOU_INSTRUMENTAL = Regex("""纯音乐.*欣赏""")
    }
}

// --------------------------------------------------------------------------- Deezer

/**
 * The app's own catalogue, and so the most trusted source there is.
 *
 * It is also the only one that can answer without a title: it asks by track id, which is why a
 * lookup with nothing but an id still asks this provider.
 */
class DeezerProvider(private val api: DeezerApi) : LyricsProvider {
    override val name: String = "Deezer"
    override val trust: Int = 100
    override val answersByIdOnly: Boolean = true

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val trackId = query.trackId?.takeIf { it.isNotEmpty() } ?: return emptyList()

        val sheet = try {
            api.lyrics(trackId)
        } catch (error: RuntimeException) {
            // No lyrics, or no session: both are an empty answer, and the other providers
            // still get their say.
            return emptyList()
        }
        if (!sheet.isLoaded) return emptyList()

        val lines = sheet.syncedLyrics.mapNotNull { line ->
            val start = line.offsetMs ?: return@mapNotNull null
            val text = line.text?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            LyricsLine(
                startMs = start,
                text = text,
                endMs = line.durationMs?.let { start + it },
            )
        }

        val writers = sheet.writers?.trim().orEmpty()
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                // The sheet is the app's own, so its metadata is the query's rather than the
                // answer's: nothing here can disagree with what is on screen.
                title = query.title,
                artist = query.artist,
                album = query.album,
                durationMs = query.durationMs,
                lines = normalizeLines(lines, query.durationMs),
                plain = sheet.unsyncedLyrics ?: "",
                writers = if (writers.isEmpty()) emptyList() else listOf(writers),
            ),
        )
    }
}

/**
 * A length field, which the four hosts spell as an integer, a double or a string.
 *
 * Dart read all three with `as num?`; `optLong` would silently drop `"193.5"`, and a sheet whose
 * length reads as unknown is then compared against nothing and loses its place in the ranking.
 */
private fun JsonObject.number(vararg path: String): Long? =
    optString(*path)?.trim()?.toDoubleOrNull()?.roundToLong()

/**
 * A length the host reports in **seconds**, as the milliseconds this model speaks.
 *
 * Multiplied before it is rounded, which is the only order that keeps the fraction: a 193.5 s
 * track is 193 500 ms, and rounding the seconds first makes it 194 000. Half a second changes
 * nothing for the ranking's 10 s tolerance, but a duration that reads a second long is a duration
 * that is wrong, and the next field to use this helper will not be as forgiving.
 */
private fun JsonObject.secondsAsMs(vararg path: String): Long? =
    optString(*path)?.trim()?.toDoubleOrNull()?.let { (it * 1000).roundToLong() }

// ----------------------------------------------------------------------- Apple Music

/**
 * Apple's sheets, through the [Binimum](https://lyrics-api.binimum.org/) catalogue.
 *
 * The best lyrics this app can get, and the reason is in the timing: Apple times the syllables
 * rather than the lines, so each word lights up as it is sung, and a second voice is carried in
 * its own lane. That is worth more than any other source's sheet for the same song, which is why
 * the trust here is above Deezer's own catalogue.
 *
 * Two calls: a catalogue search, then the TTML document it points at. At most one hit comes back,
 * because the sheet is already the best one in the catalogue.
 */
class BinimumProvider(private val http: Http) : LyricsProvider {
    override val name: String = "Apple Music"
    override val trust: Int = 180
    override val answersByIsrcOnly: Boolean = true

    override suspend fun search(query: LyricsQuery): List<LyricsHit> = searchWith(query, identify(query), null)

    override suspend fun search(query: LyricsQuery, context: LyricsRequestContext): List<LyricsHit> {
        val result = if (context.binimumIdentificationAttempted) context.binimumMatch else identify(query)
        if (!context.binimumIdentificationAttempted) context.rememberBinimum(result)
        return searchWith(query, result, context::document)
    }

    internal fun requestContext(scope: kotlinx.coroutines.CoroutineScope) = LyricsRequestContext(scope, http)

    /** Lightweight recording-identification call, intentionally separate from document retrieval. */
    internal suspend fun identify(query: LyricsQuery): JsonObject? {
        val knownIsrc = query.isrc?.let(LrcRedMatcher::canonicalIsrc)
        val providerQuery = query.copy(isrc = knownIsrc)
        val found = find(providerQuery, providerQuery.album?.takeIf(String::isNotBlank))
        if (knownIsrc == null) {
            val candidates = found.map { item -> item to item.asLrcRedCandidate() }
            val best = LrcRedMatcher.best(candidates.map { it.second }, providerQuery) ?: return null
            return candidates.firstOrNull { it.second.isrc == best.isrc }?.first
        }
        return found.firstOrNull { item ->
            item.optString("isrc")?.let(LrcRedMatcher::canonicalIsrc) == knownIsrc
        }
    }

    private suspend fun searchWith(
        query: LyricsQuery,
        result: JsonObject?,
        getDocument: (suspend (String) -> String?)?,
    ): List<LyricsHit> {
        result ?: return emptyList()
        val matched = result.asLrcRedCandidate()
        val title = matched.title?.takeIf(String::isNotBlank) ?: return emptyList()
        val artist = matched.artist?.takeIf(String::isNotBlank) ?: return emptyList()
        val sheetUrl = result.optString("lyricsUrl")?.takeIf(String::isNotBlank) ?: return emptyList()
        if (!sheetUrl.startsWith("https://")) return emptyList()

        val body = (if (getDocument != null) getDocument(sheetUrl) else http.getOrNull(sheetUrl)?.body)
            ?: return emptyList()
        val sheet = parseTtml(body) ?: return emptyList()
        if (sheet.isEmpty) return emptyList()

        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = title,
                artist = artist,
                album = matched.album?.takeIf(String::isNotEmpty),
                durationMs = matched.durationSeconds?.takeIf { it > 0 }?.let { (it * 1_000).toLong() },
                lines = if (sheet.timed) sheet.lines else emptyList(),
                plain = if (sheet.timed) "" else sheet.plain,
                writers = sheet.writers,
                attribution = LyricsAttribution("Apple Music via Binimum", "https://lyrics-api.binimum.org/"),
                isrc = matched.isrc,
            ),
        )
    }

    private fun JsonObject.asLrcRedCandidate() = LrcRedCandidate(
        isrc = optString("isrc"),
        title = optString("track_name"),
        artist = optString("artist_name"),
        album = optString("album_name"),
        durationSeconds = optString("duration")?.toDoubleOrNull(),
    )

    private suspend fun find(query: LyricsQuery, album: String?): List<JsonObject> {
        val params = buildList {
            if (!query.isrc.isNullOrBlank()) {
                add("isrc" to query.isrc)
            } else {
                add("track" to query.title)
                add("artist" to query.artist)
                if (album != null) add("album" to album)
                val seconds = query.durationMs?.let { it / 1000 } ?: 0L
                if (seconds > 0) add("duration" to seconds.toString())
            }
        }
        val response = http.getOrNull(queryUrl("lyrics-api.binimum.org", "/", params)) ?: return emptyList()
        return response.body.parseJson().objects("results")
    }
}
