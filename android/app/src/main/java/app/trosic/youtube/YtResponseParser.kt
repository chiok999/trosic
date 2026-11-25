package app.trosic.youtube

import com.metrolist.innertubex.models.MusicResponsiveListItemRenderer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Turns YouTube Music response JSON into [YtTrack]s.
 *
 * Split out from [InnertubexCatalog] so it can be tested against captured payloads with no
 * network and no ktor. That matters more than usual here: the shapes this reads are
 * Google's, they change without notice, and a parser bug is indistinguishable from "that
 * song is not available" on a phone. A test over real JSON is the only cheap way to tell
 * the two apart.
 *
 * The one rule the walker enforces: a row is a track only if it carries a video id. Artist
 * and playlist rows use the identical renderer and differ only by having a browse endpoint
 * where a track has a watch endpoint.
 */
internal class YtResponseParser(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    /**
     * Collects every playable row under [roots], in document order, de-duplicated by video
     * id and truncated to [limit].
     *
     * A recursive walk rather than path-specific extraction: search, `next` and `browse`
     * each nest the same leaf renderer differently, and one walker is less code and fewer
     * places to disagree than three parsers.
     */
    fun parse(roots: List<JsonElement>, limit: Int): List<YtTrack> {
        val found = LinkedHashMap<String, YtTrack>()

        fun visit(element: JsonElement) {
            if (found.size >= limit) return
            when (element) {
                is JsonObject -> {
                    element["musicResponsiveListItemRenderer"]?.let { row ->
                        runCatching {
                            json.decodeFromJsonElement(
                                MusicResponsiveListItemRenderer.serializer(),
                                row,
                            )
                        }.getOrNull()?.let(::toTrack)?.let { found.putIfAbsent(it.videoId, it) }
                    }
                    if (found.size < limit) element.values.forEach(::visit)
                }
                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }

        roots.forEach(::visit)
        return found.values.take(limit)
    }

    private fun toTrack(renderer: MusicResponsiveListItemRenderer): YtTrack? {
        val videoId =
            renderer.playlistItemData?.videoId
                ?: renderer.navigationEndpoint?.watchEndpoint?.videoId
                ?: return null

        val columns = renderer.flexColumns
            .mapNotNull { it.musicResponsiveListItemFlexColumnRenderer.text }

        val title = columns.firstOrNull()?.runs?.firstOrNull()?.text?.trim()
        if (title.isNullOrBlank()) return null

        // Web-client subtitle: "Artist • Album • 3:42", separators arriving as their own
        // runs. Take the trailing clock if present; what remains minus separators and the
        // "Song"/"Video" label is the artist line.
        val parts = columns.getOrNull(1)?.runs.orEmpty()
            .mapNotNull { it.text.trim().takeIf(String::isNotEmpty) }

        // The last segment is a clock when the row has a length, and "LIVE" or similar when
        // it does not. Either way it is a property of the row, not an artist, so the trailing
        // segment is dropped whenever there is more than one - otherwise a live stream ends
        // up credited to an artist called "LIVE".
        val durationSeconds = parts.lastOrNull()?.let(::parseClock)
        val subtitle = if (parts.size > 1) parts.dropLast(1) else emptyList()
        val artists =
            subtitle
                .filterNot { it in SEPARATORS }
                .filterNot { it.equals("Song", true) || it.equals("Video", true) }
                .filterNot { it.equals("Explicit", true) }
                .distinct()

        return YtTrack(
            videoId = videoId,
            title = title,
            artists = artists,
            durationSeconds = durationSeconds,
            thumbnailUrl = renderer.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails
                ?.lastOrNull()?.url,
            isExplicit = columns.any { column ->
                column.runs.orEmpty().any { it.text.equals("Explicit", true) }
            },
        )
    }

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

    private companion object {
        val SEPARATORS = setOf("•", "·", "&", ",", "-")
    }
}
