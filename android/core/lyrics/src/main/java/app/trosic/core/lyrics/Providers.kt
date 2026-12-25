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
        val album = query.album
        val params = buildList {
            add("track_name" to query.title)
            add("artist_name" to query.artist)
            if (!album.isNullOrBlank()) add("album_name" to album)
            val seconds = query.durationMs?.let { it / 1000 } ?: 0L
            if (seconds > 0) add("duration" to seconds.toString())
        }
        val response = http.getOrNull(queryUrl("lrclib.net", "/api/search", params)) ?: return emptyList()

        // The answer is a bare array, which is why this one does not use `objects(...)`.
        val array = response.body.parseJson() as? JsonArray ?: return emptyList()

        return array.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val synced = entry.optString("syncedLyrics")
            val lines = if (!synced.isNullOrBlank()) parseLrc(synced) else emptyList()
            LyricsHit(
                source = name,
                trust = trust,
                title = entry.optString("trackName") ?: query.title,
                artist = entry.optString("artistName") ?: query.artist,
                album = entry.optString("albumName"),
                durationMs = entry.secondsAsMs("duration"),
                lines = lines,
                plain = entry.optString("plainLyrics") ?: "",
                instrumental = entry.optBoolean("instrumental") == true,
            )
        }
    }
}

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
 * KuGou: word-timed KRC sheets for the Asian catalogue.
 *
 * Three calls per song - search, list the sheets for its hash, download one - and the sheet
 * itself is base64, XOR'd and deflated, which is what [unpackKrc] is for.
 */
class KugouProvider(private val http: Http) : LyricsProvider {
    override val name: String = "KuGou"
    override val trust: Int = 0

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val found = http.getOrNull(
            queryUrl(
                "mobiles.kugou.com",
                "/api/v3/search/song",
                listOf(
                    "format" to "json",
                    "keyword" to "${query.artist} ${query.title}",
                    "page" to "1",
                    "pagesize" to "20",
                    "showtype" to "1",
                ),
            ),
        )?.json()?.optArray("data", "info") ?: return emptyList()

        val wanted = query.durationMs?.let { it / 1000 } ?: 0L
        val shortlist = found.objects()
            .sortedWith(
                Comparator { a, b ->
                    val left = a.number("duration") ?: 0L
                    val right = b.number("duration") ?: 0L
                    // With no length to compare against, the shortest cut is the likeliest.
                    if (wanted == 0L) left.compareTo(right)
                    else abs(left - wanted).compareTo(abs(right - wanted))
                },
            )
            .take(SONGS)

        return coroutineScope {
            shortlist.map { song ->
                async(Dispatchers.IO) {
                    try {
                        hitsFor(song, query.title)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
    }

    private suspend fun hitsFor(song: JsonObject, wantedTitle: String): List<LyricsHit> {
        val hash = song.optString("hash")?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val millis = song.secondsAsMs("duration") ?: 0L

        val candidates = http.getOrNull(
            queryUrl(
                "lyrics.kugou.com",
                "/search",
                listOf(
                    "ver" to "1",
                    "man" to "yes",
                    "client" to "mobi",
                    "hash" to hash,
                    "duration" to millis.toString(),
                ),
            ),
        )?.json()?.optArray("candidates") ?: return emptyList()

        // krctype 2 is the word-timed sheet, which is the whole reason to ask KuGou.
        val sheets = candidates.objects()
            .sortedBy { if (it.optLong("krctype") == 2L) 0 else 1 }
            .take(SHEETS)

        val hits = mutableListOf<LyricsHit>()
        for (candidate in sheets) {
            val krc = download(candidate) ?: continue
            val hit = hitFrom(song, krc, wantedTitle)
            if (hit != null) hits.add(hit)
        }
        return hits
    }

    private suspend fun download(candidate: JsonObject): String? {
        val response = http.getOrNull(
            queryUrl(
                "lyrics.kugou.com",
                "/download",
                listOf(
                    "ver" to "1",
                    "client" to "pc",
                    "id" to candidate.optString("id").orEmpty(),
                    "accesskey" to candidate.optString("accesskey").orEmpty(),
                    "fmt" to "krc",
                    "charset" to "utf8",
                ),
            ),
        ) ?: return null
        val content = response.json()?.optString("content")
        if (content.isNullOrEmpty()) return null
        return unpackKrc(content)
    }

    private fun hitFrom(song: JsonObject, krc: String, wantedTitle: String): LyricsHit? {
        var lines = parseKrc(krc)
        val quiet = lines.isNotEmpty() && looksInstrumental(lines)
        lines = normalizeLines(lines)
        if (lines.isEmpty() && !quiet) return null

        val album = song.optString("album_name")
        return LyricsHit(
            source = name,
            trust = trust,
            title = song.optString("songname") ?: wantedTitle,
            artist = song.optString("singername") ?: "",
            // An empty album name is no album; the ranking treats one as a miss either way,
            // but a caption reading "Late Roads" vs "" is the difference a user sees.
            album = album?.takeIf { it.isNotEmpty() },
            durationMs = song.secondsAsMs("duration")?.takeIf { it > 0 },
            lines = if (quiet) emptyList() else lines,
            plain = "",
            instrumental = quiet,
        )
    }

    private companion object {
        const val SONGS = 4
        const val SHEETS = 2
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

    override suspend fun search(query: LyricsQuery): List<LyricsHit> {
        val album = query.album?.takeIf { it.isNotBlank() }
        var found = find(query, album)
        if (found.isEmpty() && album != null) {
            // An album edition may be named differently in the catalogue; ask again without it.
            found = find(query, null)
        }

        // Word- and syllable-timed sheets first: they are why this source is trusted. `sortedBy`
        // is stable, so within each group the catalogue's own order survives - Dart sorted the
        // same way with an unstable sort, which could pick either of two equal sheets.
        val best = found
            .sortedByDescending { match -> match.optString("timing_type") in WORD_TIMINGS }
            .firstOrNull { match -> !match.optString("lyricsUrl").isNullOrBlank() }
            ?: return emptyList()
        val title = best.optString("track_name")?.takeIf(String::isNotBlank) ?: return emptyList()
        val artist = best.optString("artist_name")?.takeIf(String::isNotBlank) ?: return emptyList()
        val durationMs = best.secondsAsMs("duration")?.takeIf { it > 0 }
        if (!strictRecordingMatch(query, title, artist, durationMs)) return emptyList()
        val sheetUrl = best.optString("lyricsUrl").orEmpty()
        // Never fetch a sheet over plain http, whatever the catalogue says, and do not go looking
        // for another one: a sheet served insecurely is not a sheet this app will read.
        if (!sheetUrl.startsWith("https://")) return emptyList()

        val response = http.getOrNull(sheetUrl) ?: return emptyList()
        val sheet = parseTtml(response.body) ?: return emptyList()
        if (sheet.isEmpty) return emptyList()

        val albumName = best.optString("album_name")
        return listOf(
            LyricsHit(
                source = name,
                trust = trust,
                title = title,
                artist = artist,
                album = albumName?.takeIf { it.isNotEmpty() },
                durationMs = durationMs?.takeIf { it > 0 },
                lines = if (sheet.timed) sheet.lines else emptyList(),
                plain = if (sheet.timed) "" else sheet.plain,
                writers = sheet.writers,
                attribution = LyricsAttribution("Apple Music via Binimum", "https://lyrics-api.binimum.org/"),
            ),
        )
    }

    private suspend fun find(query: LyricsQuery, album: String?): List<JsonObject> {
        val params = buildList {
            add("track" to query.title)
            add("artist" to query.artist)
            if (album != null) add("album" to album)
            val seconds = query.durationMs?.let { it / 1000 } ?: 0L
            if (seconds > 0) add("duration" to seconds.toString())
        }
        val response = http.getOrNull(queryUrl("lyrics-api.binimum.org", "/", params))
            ?: return emptyList()
        // A 404 is "nothing in the catalogue", which `getOrNull` already turns into null.
        return response.body.parseJson().objects("results")
    }

    private companion object {
        /** The `timing_type` values that mean the sheet is timed below the line. */
        val WORD_TIMINGS = setOf("word", "syllable")
    }
}
