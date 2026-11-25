// Trosic — P1 seam interfaces (drop into the module where your player/repository layer lives,
// e.g. app/src/main/kotlin/trosic/youtube/). innertubex types never leak past this file set.
// Full rationale: p1-youtube-mvp/BLUEPRINT.md §1

package trosic.youtube

import java.time.Instant

/** Search/browse surface (WEB_REMIX). */
interface YtCatalog {
    suspend fun searchSongs(query: String, gl: String = "US", hl: String = "en"): List<YtTrack>
    suspend fun related(videoId: String): List<YtTrack>
}

/** Stream surface — the ONLY object the player layer ever sees. */
interface YtStreamResolver {
    suspend fun resolve(videoId: String): YtStreamSpec
}

data class YtTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long?,
    val thumbnailUrl: String?,
)

data class YtStreamSpec(
    val url: String,                  // direct googlevideo URL in P1; HLS manifest URL in P2 fallback
    val headers: Map<String, String>, // MEDIA_REQUEST_HEADERS allowlist ONLY:
                                      // Accept, Accept-Language, Range, User-Agent
    val expiresAt: Instant,           // ~6 h after extraction — renew 15 min early
    val itag: Int,                    // 249/250/251 = Opus (AUTO), 140 = AAC (MP4)
    val clientProfile: String,        // e.g. "WEB_REMIX" — feeds health tracker + telemetry
    val mimeType: String,             // "audio/webm" | "audio/mp4"
)

/**
 * Per-profile success/failure streaks for demotion, mirroring upstream's
 * ClientHealthTracker. A failing profile goes BEHIND every healthy one, not
 * just -1 point. 30 lines is enough for P1.
 */
interface ClientHealthTracker {
    fun onSuccess(profile: String)
    fun onFailure(profile: String)
    fun orderedCandidates(preferred: List<String>): List<String>
}
