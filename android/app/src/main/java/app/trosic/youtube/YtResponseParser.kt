package app.trosic.youtube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Turns YouTube Music response JSON into [YtTrack]s.
 *
 * Split out from the adapter so it runs on the JVM against captured payloads with no
 * network and no ktor. That matters more than usual here: a parser bug is invisible in
 * production - it reads as "that song is not available", which is plausible and
 * unreportable - so the cases that actually bite get pinned by tests instead.
 *
 * ## Why this reads JSON by hand instead of decoding the library's models
 *
 * The library ships `@Serializable` models for these responses, and the first version of
 * this class used them. It failed: `MusicResponsiveListItemRenderer.flexColumns` is a
 * required `List` with a required inner renderer, so any row whose shape differs by a
 * field - which YouTube changes without notice - fails the *whole* decode and takes every
 * row with it. A `runCatching` turned that into "no results", which is indistinguishable
 * from an empty search.
 *
 * Reading the few fields needed directly is more code and strictly more robust: a missing
 * key costs one row, never the page. It also means the seam does not inherit a model that
 * this repo cannot exercise locally.
 */
internal class YtResponseParser(
    @Suppress("unused") private val json: Json = Json { ignoreUnknownKeys = true },
) {

    /**
     * Collects every playable row under [root], in document order, de-duplicated by video
     * id and truncated to [limit].
     *
     * A recursive walk rather than path-specific extraction: search, `next` and `browse`
     * each nest the same leaf differently, and one walker is less code and fewer places to
     * disagree than three parsers.
     */
    fun parse(root: JsonElement, limit: Int): List<YtTrack> {
        val found = LinkedHashMap<String, YtTrack>()

        fun visit(element: JsonElement) {
            if (found.size >= limit) return
            when (element) {
                is JsonObject -> {
                    (element["musicResponsiveListItemRenderer"] as? JsonObject)
                        ?.let(::toTrack)
                        ?.let { found.putIfAbsent(it.videoId, it) }
                    if (found.size < limit) element.values.forEach(::visit)
                }
                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }

        visit(root)
        return found.values.take(limit)
    }

    /**
     * A row is a track only when it carries a video id.
     *
     * Artist and playlist rows reuse this exact renderer and are distinguishable only by
     * having a browse endpoint where a track has a watch endpoint - not by row position and
     * not by the label, both of which change between surfaces.
     */
    private fun toTrack(row: JsonObject): YtTrack? {
        val videoId =
            row.stringAt("playlistItemData", "videoId")
                ?: row.stringAt("navigationEndpoint", "watchEndpoint", "videoId")
                ?: return null

        val columns = (row["flexColumns"] as? JsonArray)
            .orEmpty()
            .mapNotNull { column ->
                ((column as? JsonObject)
                    ?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject)
                    ?.get("text")
                        as? JsonObject
            }

        val title = columns.firstOrNull()?.runTexts()?.firstOrNull()?.trim()
        if (title.isNullOrBlank()) return null

        // Web-client subtitle: "Artist • Album • 3:42", with the separators arriving as
        // their own runs. Two kinds of run in there are not artists, and dropping only one
        // of them is how this line went wrong twice.
        //
        // A trailing segment is a property of the row - a duration when there is one, "LIVE"
        // when there is not - so it is dropped whenever there is more than one segment.
        // Filtering it only when it parsed as a clock left live tracks credited to an artist
        // called "LIVE".
        //
        // The album is the subtler one. "Queen • A Night at the Opera • 5:55" is three runs
        // and only the first is an artist; without a discriminator the album is credited as
        // a second artist, which reads as a plausible collaboration rather than as a bug and
        // is therefore never reported. The text cannot tell them apart, and neither can the
        // position - a row with no album has an artist where the album would have been.
        //
        // The browse id can. Album browse ids carry the "MPRE" prefix or contain
        // "release_detail"; artist ids are UC-prefixed channels. That rule is not invented
        // here: it is ytmusicapi's `parse_song_run`, which has run against the live service
        // for years, and it is the reason this is checked on the raw runs rather than on the
        // extracted text.
        val albumNames =
            columns.getOrNull(1)?.subtitleRuns()
                .orEmpty()
                .filter { run -> run.text !in SEPARATORS && isAlbumBrowseId(run.browseId) }
                .map { run -> run.text }
                .toSet()

        val parts = columns.getOrNull(1)?.runTexts().orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val durationSeconds = parts.lastOrNull()?.let(::parseClock)
        val subtitle = if (parts.size > 1) parts.dropLast(1) else emptyList()
        val artists =
            subtitle
                .filterNot { it in SEPARATORS }
                .filterNot { it.equals("Song", true) || it.equals("Video", true) }
                .filterNot { it.equals("Explicit", true) }
                .filterNot { it in albumNames }
                .distinct()

        val thumbnail =
            row.stringAt("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")

        return YtTrack(
            videoId = videoId,
            title = title,
            artists = artists,
            durationSeconds = durationSeconds,
            thumbnailUrl = thumbnail,
            isExplicit = columns.any { column ->
                column.runTexts().any { it.equals("Explicit", true) }
            },
        )
    }

    /** The plain text of each run in a `Runs` object, in order. */
    private fun JsonObject.runTexts(): List<String> =
        (this["runs"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("text")?.asString() }

    /**
     * Walks a chain of keys and returns the string at the end, tolerating any level missing.
     *
     * The last step accepts an array and takes its largest entry by `width`, which is how
     * thumbnails arrive - they are listed smallest first.
     */
    private fun JsonObject.stringAt(vararg path: String): String? {
        var current: JsonElement = this
        for ((index, key) in path.withIndex()) {
            val obj = current as? JsonObject ?: return null
            val next = obj[key] ?: return null
            if (index == path.lastIndex) {
                (next as? JsonArray)?.let { thumbs ->
                    return thumbs.asReversed()
                        .firstNotNullOfOrNull { (it as? JsonObject)?.get("url")?.asString() }
                }
                return next.asString()
            }
            current = next
        }
        return null
    }

    private fun JsonElement.asString(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    /**
     * "3:42" or "1:02:03" to seconds; null for "LIVE" and anything else that is not a clock,
     * so an unknown length stays unknown instead of rendering as 0:00.
     */
    private fun parseClock(text: String): Int? {
        val pieces = text.split(":")
        if (pieces.size !in 2..3) return null
        val numbers = pieces.map { it.trim().toIntOrNull() ?: return null }
        if (numbers.any { it < 0 }) return null
        return if (numbers.size == 2) {
            numbers[0] * 60 + numbers[1]
        } else {
            numbers[0] * 3600 + numbers[1] * 60 + numbers[2]
        }
    }

    /** One subtitle run's text, plus the browse id when the run links somewhere. */
    private data class SubtitleRun(
        val text: String,
        val browseId: String?,
    )

    /**
     * The subtitle's runs with their browse endpoints, so a run can be classified by where it
     * points rather than by what it says.
     *
     * A run with no navigation endpoint - a duration, the word LIVE, a bare artist name -
     * carries a null [SubtitleRun.browseId], which is also why this cannot simply reuse
     * [runTexts]: the text alone has thrown the discriminator away.
     */
    private fun JsonObject.subtitleRuns(): List<SubtitleRun> =
        (this["runs"] as? JsonArray).orEmpty()
            .mapNotNull { element ->
                val run = element as? JsonObject ?: return@mapNotNull null
                val text = run["text"]?.asString()?.trim() ?: return@mapNotNull null
                SubtitleRun(text = text, browseId = run.stringAt("navigationEndpoint", "browseEndpoint", "browseId"))
            }

    /**
     * True for a YouTube Music album browse id.
     *
     * "MPRE" is the album entity prefix; "release_detail" appears in the release pages an
     * album row links to. Both come from ytmusicapi, which has run these against the real
     * service for years, and both are checked because the shapes differ by surface.
     */
    private fun isAlbumBrowseId(browseId: String?): Boolean =
        browseId != null && (browseId.startsWith("MPRE") || browseId.contains("release_detail"))

    private companion object {
        val SEPARATORS = setOf("•", "·", "&", ",", "-")
    }
}
