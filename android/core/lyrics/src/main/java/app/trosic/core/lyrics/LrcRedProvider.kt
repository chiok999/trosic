package app.trosic.core.lyrics

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** The recording metadata that both lrc.red and Binimum use for the BitChord matching rule. */
internal data class LrcRedCandidate(
    val isrc: String?,
    val title: String?,
    val artist: String?,
    val album: String? = null,
    val durationSeconds: Double? = null,
)

/** One implementation of BitChord's strict lrc.red recording selection, shared with Binimum. */
internal object LrcRedMatcher {
    private val BRACKETED = Regex("""[(\[][^)\]]*[)\]]""")
    private val COMBINING_MARKS = Regex("""\p{Mn}+""")
    private val WHITESPACE = Regex("""\s+""")
    private val ARTIST_SEPARATORS = Regex(
        """\s*(?:,|&|;|/|\s+and\s+|\s+x\s+|\s+with\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val VERSION_WORDS = setOf(
        "live", "remix", "remixed", "mix", "acoustic", "unplugged", "instrumental",
        "karaoke", "cappella", "acapella", "demo", "edit", "version", "cover",
        "sped", "slowed", "reverb", "nightcore", "lofi", "orchestral", "extended",
    )
    private val ISRC = Regex("""[A-Z]{2}[A-Z0-9]{3}\d{7}""")
    private const val DURATION_TOLERANCE_SECONDS = 3.0

    fun canonicalIsrc(value: String): String? = value.trim().uppercase(Locale.ROOT).takeIf(ISRC::matches)

    fun documentUrl(value: String): String? =
        canonicalIsrc(value)?.let { "https://lrc.red/s/$it.ttml" }

    fun best(candidates: List<LrcRedCandidate>, query: LyricsQuery): LrcRedCandidate? {
        val requestedTitle = coreOf(query.title)
        val requestedVersion = versionOf(query.title)
        val requestedArtists = artistsOf(query.artist)
        val requestedDuration = query.durationMs?.takeIf { it > 0 }?.div(1_000.0)

        fun distance(candidate: LrcRedCandidate): Double =
            if (requestedDuration != null && candidate.durationSeconds != null) {
                abs(requestedDuration - candidate.durationSeconds)
            } else {
                0.0
            }

        return candidates.filter { candidate ->
            val title = candidate.title ?: return@filter false
            val artist = candidate.artist.orEmpty()
            documentUrl(candidate.isrc.orEmpty()) != null &&
                coreOf(title) == requestedTitle &&
                versionOf(title) == requestedVersion &&
                (requestedArtists.isEmpty() || artistsOf(artist).any { it in requestedArtists }) &&
                distance(candidate) <= DURATION_TOLERANCE_SECONDS
        }.minByOrNull(::distance)
    }

    private fun coreOf(title: String): String =
        normalize(title.replace(BRACKETED, " ").substringBefore(" - "))
            .ifEmpty { normalize(title) }

    private fun versionOf(title: String): Set<String> {
        val extras = BRACKETED.findAll(title).joinToString(" ") { it.value } +
            " " + title.substringAfter(" - ", "")
        return normalize(extras).split(' ').filter { it in VERSION_WORDS }.toSet()
    }

    private fun artistsOf(artist: String): Set<String> =
        artist.split(ARTIST_SEPARATORS).map(::normalize).filter(String::isNotEmpty).toSet()

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(WHITESPACE, " ")
            .trim()
}

/**
 * lrc.red port of BitChord's `/search.json` and `/s/{ISRC}.ttml` flow.
 *
 * Search results are filtered by [LrcRedMatcher], the same strict recording matcher used by
 * BitChord's Binimum integration. A supplied ISRC is tried first; if that document is unavailable,
 * this provider falls back to search by title and artist.
 */
class LrcRedProvider(private val http: Http) : LyricsProvider {
    override val name: String = "lrc.red"
    override val trust: Int = 180
    override val answersByIsrcOnly: Boolean = true

    override suspend fun search(query: LyricsQuery): List<LyricsHit> = search(query) { url ->
        http.getOrNull(url)?.body
    }

    override suspend fun search(query: LyricsQuery, context: LyricsRequestContext): List<LyricsHit> =
        search(query, context::document)

    private suspend fun search(
        query: LyricsQuery,
        getDocument: suspend (String) -> String?,
    ): List<LyricsHit> {
        val knownIsrcUrl = query.isrc?.let(LrcRedMatcher::documentUrl)
        if (knownIsrcUrl != null) {
            document(knownIsrcUrl, getDocument)?.let { return listOf(it.toHit(query, candidate = null)) }
        }
        if (query.title.isBlank()) return emptyList()

        val searchUrl = queryUrl(
            "lrc.red",
            "/search.json",
            listOf("q" to "${query.title} ${query.artist}".trim()),
        )
        val search = http.getOrNull(searchUrl) ?: return emptyList()
        val root = search.body.parseJson() as? JsonObject ?: return emptyList()
        val hits = root.get("hits")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val candidates = hits.mapNotNull { entry ->
            entry.takeIf { it.isJsonObject }?.asJsonObject?.let(::candidate)
        }
        val best = LrcRedMatcher.best(candidates, query) ?: return emptyList()
        val documentUrl = LrcRedMatcher.documentUrl(best.isrc.orEmpty()) ?: return emptyList()
        val sheet = document(documentUrl, getDocument) ?: return emptyList()
        return listOf(sheet.toHit(query, best))
    }

    private suspend fun document(
        url: String,
        getDocument: suspend (String) -> String?,
    ): TtmlSheet? = getDocument(url)?.let(::parseTtml)?.takeUnless { it.isEmpty }

    private fun TtmlSheet.toHit(query: LyricsQuery, candidate: LrcRedCandidate?): LyricsHit = LyricsHit(
        source = name,
        trust = trust,
        title = candidate?.title ?: query.title,
        artist = candidate?.artist ?: query.artist,
        album = if (candidate == null) query.album else candidate.album,
        durationMs = if (candidate == null) query.durationMs else candidate.durationSeconds?.let { (it * 1_000).toLong() },
        lines = if (timed) lines else emptyList(),
        plain = if (timed) "" else plain,
        writers = writers,
        attribution = LyricsAttribution("lrc.red", "https://lrc.red"),
        isrc = candidate?.isrc ?: query.isrc?.let(LrcRedMatcher::canonicalIsrc),
    )

    private fun candidate(json: JsonObject): LrcRedCandidate = LrcRedCandidate(
        isrc = json.optString("isrc")?.let(LrcRedMatcher::canonicalIsrc),
        title = json.optString("title"),
        artist = json.optString("artist"),
        album = json.optString("album"),
        durationSeconds = json.get("duration")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asDouble?.takeIf { it > 0.0 },
    )

    companion object {
        internal fun documentUrl(value: String): String? = LrcRedMatcher.documentUrl(value)
    }
}
