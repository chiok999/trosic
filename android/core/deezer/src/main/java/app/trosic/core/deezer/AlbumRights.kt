package app.trosic.core.deezer

import com.google.gson.JsonArray

/**
 * When an album's held-back songs unlock, and how far a paged tracklist has got.
 *
 * Both mirror Sonora's `wire::unlocks_at` (`crates/deezer/src/wire.rs:718`) and the paging loop
 * in `album_songs` (`client.rs:890`). They are pure functions here so they can be proven
 * off-device, which matters: the failure mode of each is a silent one - an album that shows an
 * empty tracklist, or a page loop that stops after the first 1000 songs.
 */
object AlbumRights {

    /**
     * The moment the songs a gateway tracklist still holds back become playable, in Unix
     * seconds, while that is in the future.
     *
     * Deezer stamps the instant on each held-back song's `RIGHTS`, under
     * `STREAM_SUB_TIMESTAMP` or `STREAM_ADS_TIMESTAMP`. The latest such instant is the answer:
     * the album is complete once its last withheld song unlocks. A stamp already in the past is
     * not an unlock time, so the whole answer is null in that case.
     *
     * @param now unix seconds, injected so the rule is testable.
     */
    fun unlocksAt(songs: JsonArray?, now: Long): Long? {
        if (songs == null) return null
        val ahead = songs.mapNotNull { element ->
            val rights = (element as? com.google.gson.JsonObject)?.optObject("RIGHTS")
                ?: return@mapNotNull null
            rights.optLong("STREAM_SUB_TIMESTAMP")
                ?: rights.optLong("STREAM_ADS_TIMESTAMP")
        }.filter { it > now }
        return ahead.maxOrNull()
    }

    /**
     * The next page offset, or null when the listing is complete.
     *
     * Shared by every paged listing - an album's tracklist and a playlist's songs alike - because
     * they are the same loop over the same `{data, total}` shape.
     *
     * Sonora's loop advances by the number of rows actually listed rather than by the requested
     * limit, and stops when a page is empty or the offset reaches the reported total. Advancing
     * by the limit instead loses rows whenever Deezer returns a short page - which it does for
     * an album whose last page is partial and for any response trimmed by licensing.
     *
     * @param offset the offset of the page just read
     * @param listed how many rows that page actually contained
     * @param total the listing's reported total, or 0 when it did not say
     */
    fun nextOffset(offset: Int, listed: Int, total: Int): Int? {
        if (listed <= 0) return null
        val next = offset + listed
        // A total of 0 means the answer did not report one; only an empty page ends the walk.
        if (total > 0 && next >= total) return null
        return next
    }
}
