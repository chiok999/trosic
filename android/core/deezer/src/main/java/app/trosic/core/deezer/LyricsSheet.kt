package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * One synchronised lyric line as Deezer sends it, from either of the two endpoints that
 * serve lyrics.
 *
 * The two spell their fields differently - the pipe API says `lrcTimestamp`, the legacy
 * gateway says `lrc_timestamp` - and both are read here, because which one answers depends on
 * what Deezer has for the track rather than on anything the caller chooses.
 */
data class SynchronizedLyric(
    val offsetMs: Long? = null,
    val durationMs: Long? = null,
    val text: String? = null,
    val lrcTimestamp: String? = null,
) {
    companion object {
        /**
         * An empty line when either the time or the text is missing.
         *
         * The Dart read `int.parse(json['duration'].toString())` unconditionally, so a line
         * Deezer sent without a duration threw while the sheet was being built - and a sheet
         * that fails to parse looks exactly like a song with no lyrics. A missing duration is
         * ordinary: it just means the line runs until the next one starts.
         */
        fun fromPrivateJson(json: JsonObject?): SynchronizedLyric {
            val milliseconds = json?.optLong("milliseconds")
            val line = json?.optString("line")
            if (milliseconds == null || line == null) return SynchronizedLyric()
            return SynchronizedLyric(
                offsetMs = milliseconds,
                durationMs = json.optLong("duration"),
                text = line,
                lrcTimestamp = json.optString("lrcTimestamp") ?: json.optString("lrc_timestamp"),
            )
        }
    }
}

/**
 * A lyrics sheet from Deezer, in the shape both of its endpoints reduce to.
 *
 * [errorMessage] is set instead of throwing: "this track has no lyrics" is the common answer
 * and the caller decides what to show, which for most tracks is nothing at all.
 */
data class LyricsSheet(
    val id: String? = null,
    val writers: String? = null,
    val syncedLyrics: List<SynchronizedLyric> = emptyList(),
    val unsyncedLyrics: String? = null,
    val errorMessage: String? = null,
    val isExplicit: Boolean? = null,
    val copyright: String? = null,
) {
    /** True when there is anything to show, timed or not. */
    val isLoaded: Boolean
        get() = syncedLyrics.isNotEmpty() || !unsyncedLyrics.isNullOrEmpty()

    /** A synchronised list needs at least two lines to be worth scrolling against. */
    val isSynced: Boolean get() = syncedLyrics.size > 1

    companion object {
        /** From the pipe API's GraphQL answer: `data.track.lyrics`. */
        fun fromFullJson(json: JsonObject?): LyricsSheet {
            val lyrics = json.optObject("track", "lyrics")
            return LyricsSheet(
                id = lyrics?.optString("id"),
                writers = lyrics?.optString("writers"),
                syncedLyrics = lyrics.objects("synchronizedLines").map(SynchronizedLyric::fromPrivateJson),
                unsyncedLyrics = lyrics?.optString("text"),
                isExplicit = json.optBoolean("track", "isExplicit"),
                copyright = lyrics?.optString("copyright"),
            )
        }

        /** From the legacy gateway's `song.getLyrics`, whose keys are all capitals. */
        fun fromClassicJson(json: JsonObject?): LyricsSheet = LyricsSheet(
            id = json?.optString("LYRICS_ID"),
            writers = json?.optString("LYRICS_WRITERS"),
            // The Dart dropped lines with no offset here and nowhere else; keeping that, since
            // an untimed line in a "synchronised" list has nothing to be drawn against.
            syncedLyrics = json.objects("LYRICS_SYNC_JSON")
                .map(SynchronizedLyric::fromPrivateJson)
                .filter { it.offsetMs != null },
            unsyncedLyrics = json?.optString("LYRICS_TEXT"),
        )
    }
}
