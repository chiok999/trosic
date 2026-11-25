package app.trosic.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.bodyAsTextLimited
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.response.BrowseResponse
import com.metrolist.innertubex.models.response.NextResponse
import com.metrolist.innertubex.models.response.SearchResponse
import kotlinx.serialization.json.Json

/**
 * The only file that reads the catalogue through `innertubex`. Callers get [YtTrack].
 *
 * ## WEB_REMIX here is a catalogue choice, not a playback one
 *
 * The client table in the deep-dive is about *playback*: WEB_REMIX is `webGvsRequired`
 * there because a player request returns signed media URLs that Google wants attested.
 * Search and browse are a different surface - the response carries no media URLs, so there
 * is nothing for a token to bind to, and the request succeeds anonymously.
 *
 * The supplied rescue kit blurs those two and makes WEB_REMIX the first entry of a
 * "tokenless playback lineup", which is precisely where it gets rejected. Keeping catalogue
 * and playback in separate classes is what stops that mistake from being made by accident:
 * this class has no way to resolve a stream.
 */
internal class InnertubexCatalog(
    private val innerTube: InnerTube,
    private val parser: YtResponseParser = YtResponseParser(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : YtCatalog {

    override suspend fun searchSongs(query: String, limit: Int): List<YtTrack> {
        val body = innerTube.search(client = WEB_REMIX, query = query, params = SONGS_FILTER)
            .bodyAsTextLimited(MAX_RESPONSE_BYTES)
        val parsed = runCatching { json.decodeFromString(SearchResponse.serializer(), body) }
            .getOrNull()
            ?: return emptyList()
        return parser.parse(
            listOfNotNull(
                parsed.contents?.tabbedSearchResultsRenderer,
                parsed.contents?.sectionListRenderer,
            ),
            limit,
        )
    }

    override suspend fun related(videoId: String, limit: Int): List<YtTrack> {
        val body = innerTube.next(client = WEB_REMIX, videoId = videoId)
            .bodyAsTextLimited(MAX_RESPONSE_BYTES)
        val parsed = runCatching { json.decodeFromString(NextResponse.serializer(), body) }
            .getOrNull()
            ?: return emptyList()
        return parser.parse(
            listOfNotNull(
                parsed.contents?.singleColumnMusicWatchNextResultsRenderer,
                parsed.contents?.twoColumnWatchNextResults,
            ),
            limit,
        )
    }

    override suspend fun home(limit: Int): List<YtTrack> {
        val body = innerTube.browse(client = WEB_REMIX, browseId = HOME_BROWSE_ID)
            .bodyAsTextLimited(MAX_RESPONSE_BYTES)
        val parsed = runCatching { json.decodeFromString(BrowseResponse.serializer(), body) }
            .getOrNull()
            ?: return emptyList()
        return parser.parse(
            listOfNotNull(
                parsed.contents?.singleColumnBrowseResultsRenderer,
                parsed.contents?.sectionListRenderer,
                parsed.contents?.twoColumnBrowseResultsRenderer,
            ),
            limit,
        )
    }

    private companion object {
        /** YouTube Music's own web client (id 67) - the right shapes for catalogue reads. */
        val WEB_REMIX: YouTubeClient = YouTubeClient.WEB_REMIX

        /** Restricts search to songs, so rows are playable tracks rather than albums. */
        const val SONGS_FILTER = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

        /** YouTube Music's home feed browse id. */
        const val HOME_BROWSE_ID = "FEmusic_home"

        /**
         * Ceiling on any single response. Home feeds run to megabytes, and the library
         * offers a bounded reader for exactly this reason - reading it all to keep twenty
         * rows is a memory bug waiting for a slow network.
         */
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
