package app.trosic.youtube

import java.time.Instant

/**
 * The YouTube side of the app, as Trosic understands it.
 *
 * Nothing under `com.metrolist.innertubex` appears in this file, and that is the point.
 * The library is a dependency that Google's changes can push us off at any time; the UI,
 * the queue and the player should not have to care which inner-tube shape the music came
 * out of. Keeping the boundary this narrow means a library swap - or a rewrite of the
 * extraction layer - is a change to one adapter class instead of a change to the app.
 *
 * Two interfaces, one direction each:
 *  - [YtCatalog] answers questions ("what matches this search?").
 *  - [YtStreamResolver] hands the player something it can actually play.
 */

/**
 * A track as the app renders it.
 *
 * Deliberately flat and small. YouTube Music nests artists, albums, durations and
 * thumbnails several renderers deep, and none of that structure is useful above this line.
 *
 * [videoId] is the identity. It is YouTube's, it is stable, and it is what the resolver
 * takes back - so a queue can be persisted and replayed without holding a signed URL that
 * expires in six hours.
 */
data class YtTrack(
    val videoId: String,
    val title: String,
    /** Empty when YouTube Music did not list one, which happens on playlist rows. */
    val artists: List<String> = emptyList(),
    /** Null when the row had no duration, rather than guessing zero. */
    val durationSeconds: Int? = null,
    val thumbnailUrl: String? = null,
    val isExplicit: Boolean = false,
) {
    /** "Artist A, Artist B", or null so callers can decide their own fallback. */
    val artistLine: String?
        get() = artists.takeIf { it.isNotEmpty() }?.joinToString(", ")
}

/**
 * A playable audio stream, plus everything needed to fetch it correctly.
 *
 * [headers] is not decoration. YouTube's CDN rejects media requests that carry the wrong
 * header set, and the deep-dive documents four that are allowed and everything else that
 * is not - no cookies, no visitor id, nothing from the extraction request. Carrying the
 * allowlist explicitly means the player layer cannot quietly add to it.
 *
 * [expiresAt] is real: signed URLs live about six hours, and a long queue will outlive one.
 * Callers are expected to re-resolve, not to retry a dead URL.
 */
data class YtStreamSpec(
    val url: String,
    val headers: Map<String, String>,
    val expiresAt: Instant?,
    val mimeType: String?,
    /** Which client profile produced this, for telemetry and for failure attribution. */
    val clientProfile: String,
    /**
     * Everything the extractor decided about how to fetch this URL.
     *
     * These four values exist on `ExtractedStream` and were previously dropped at the seam.
     * Dropping them is how a working resolver becomes a failing player: `requireBoundedRange`
     * is the extractor saying *this stream demands bounded ranges*, and a straight read is
     * then refused or truncated by the CDN.
     */
    val media: YtMediaRequest = YtMediaRequest(headers = headers),
)

/**
 * Thrown when YouTube has no playable stream for a track, for a reason worth telling the user.
 *
 * [attempts] is the per-client trail from the extractor: one line per profile it tried and
 * what came back. It is empty when the failure happened before any client was consulted.
 *
 * This is diagnostic, not model data, and it is kept on the exception because a resolution
 * failure is the one place where "which clients were refused, and how" is the entire answer.
 * Without it, every failure reads as the same sentence.
 */
class YtPlaybackException(
    message: String,
    cause: Throwable? = null,
    val attempts: List<String> = emptyList(),
) : Exception(message, cause)

/**
 * Search and browse.
 *
 * Every method is suspend and returns domain types, so callers never see a ktor response
 * or a serialized renderer tree.
 */
interface YtCatalog {

    /**
     * Music search. Returns an empty list rather than throwing when the query simply has no
     * results - "no matches" is an answer, not a failure.
     */
    suspend fun searchSongs(query: String, limit: Int = 20): List<YtTrack>

    /** Up-next style related tracks for a video. */
    suspend fun related(videoId: String, limit: Int = 20): List<YtTrack>

    /** The anonymous home feed, for a user who has not signed in to anything. */
    suspend fun home(limit: Int = 20): List<YtTrack>
}

/**
 * Turns a [YtTrack] identity into something ExoPlayer can open.
 *
 * Implementations are expected to be slow on a cold call - extraction is a network round
 * trip with its own internal budget - so this must be called off the playback thread. The
 * existing `StreamUrlResolver` in the app already resolves lazily for the same reason.
 */
interface YtStreamResolver {
    suspend fun resolve(videoId: String): YtStreamSpec
}
