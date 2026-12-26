package app.trosic.core.lyrics

/**
 * The lyrics data model, ported from `lib/lyrics/models.dart`.
 *
 * The shape is deliberately close to the one used by Sonora
 * (https://github.com/sonorahq/sonora, GPL-3.0-or-later), whose lyrics pipeline the Dart was
 * itself ported from: a hit carries its *own* title/artist/album/duration, so the ranking code
 * can reject a sheet that belongs to a different song.
 *
 * Times are `Long` milliseconds rather than a duration type, because that is what media3 and
 * every player API in this app already speak.
 */

/** A single timed word or syllable inside a line. */
data class LyricsWord(
    val startMs: Long,
    val endMs: Long? = null,
    val text: String,
)

/**
 * One lyric line. [words] is filled only when the provider handed over word timing (NetEase YRC,
 * enhanced LRC, or Apple TTML); the selected KuGou path returns line-synced LRC.
 *
 * [text] comes before [endMs] even though the Dart declares them the other way round, because
 * Dart's parameters are named and Kotlin's are positional: with the optional one second,
 * `LyricsLine(0, "One")` silently binds the text to `endMs`. Required parameters first.
 */
data class LyricsLine(
    val startMs: Long,
    val text: String,
    val endMs: Long? = null,
    val words: List<LyricsWord> = emptyList(),
    /**
     * What a second voice sings *under* this line: Apple's `ttm:role="x-bg"` spans. It is kept
     * out of [text] so the sung line still reads cleanly, and drawn as a smaller lane above it
     * when the screen has room for one.
     */
    val background: String = "",
) {
    val wordTimed: Boolean get() = words.isNotEmpty()

    val hasBackground: Boolean get() = background.trim().isNotEmpty()
}

/** What every provider is asked for. */
data class LyricsQuery(
    val title: String,
    val artist: String,
    val album: String? = null,
    /** Track length when known: used both for the provider search and for ranking. */
    val durationMs: Long? = null,
    /** Deezer track id, when the query comes from the app's own catalogue. */
    val trackId: String? = null,
    /**
     * Optional local cache identity, independent of [trackId]. Device URIs must never be sent to
     * id-based providers as though they were catalogue ids, but a local recording still needs a
     * stable persistent lyrics-cache key.
     */
    val cacheKey: String? = null,
    /** Recording code supplied by a catalogue when it is known; never inferred from trackId. */
    val isrc: String? = null,
)

/** User-controlled lyrics feature and source order. Names are stable persisted provider keys. */
data class LyricsPreferences(
    val enabled: Boolean = true,
    /** Whether a cache miss may contact lyric providers; cached sheets remain available when false. */
    val onlineLookupEnabled: Boolean = true,
    val enabledSources: Set<String> = DEFAULT_LYRICS_SOURCE_ORDER.toSet(),
    val sourceOrder: List<String> = DEFAULT_LYRICS_SOURCE_ORDER,
    /**
     * On: a word-timed sheet beats a line-timed one from a source higher in [sourceOrder].
     * Off: the first source in [sourceOrder] that has a timed sheet wins, word-timed or not,
     * which is the only setting under which a line-only source such as LRCLIB can be put first.
     */
    val preferWordSynced: Boolean = true,
) {
    /** Drops removed keys and appends providers introduced by a later app version. */
    fun normalized(): LyricsPreferences {
        val order = (sourceOrder.filter { it in DEFAULT_LYRICS_SOURCE_ORDER }.distinct() +
            DEFAULT_LYRICS_SOURCE_ORDER.filterNot { it in sourceOrder }).distinct()
        val enabled = enabledSources.filterTo(linkedSetOf()) { it in DEFAULT_LYRICS_SOURCE_ORDER }
        // Newly introduced source keys default on for upgrades too; older saved preferences are
        // completed by the store reader before they reach this model.
        return copy(enabledSources = enabled, sourceOrder = order)
    }

    companion object {
        val DEFAULT_LYRICS_SOURCE_ORDER = listOf(
            "lrc.red",
            "Apple Music",
            "BetterLyrics",
            "LyricsPlus",
            "Unison",
            "KuGou",
            "LRCLIB",
            "Deezer",
            "NetEase",
        )
    }
}

/** Required source and community-contributor credit, when a provider requires attribution. */
data class LyricsAttribution(
    val name: String,
    val url: String,
    val contributorName: String? = null,
    val contributorUrl: String? = null,
)

/** One candidate sheet from one provider. */
data class LyricsHit(
    /** Provider name; also the key used for the per-provider preference order. */
    val source: String,
    /** Ranking bonus for sources the app trusts more than others. */
    val trust: Int = 0,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val durationMs: Long? = null,
    val lines: List<LyricsLine> = emptyList(),
    val plain: String = "",
    val instrumental: Boolean = false,
    val writers: List<String> = emptyList(),
    val attribution: LyricsAttribution? = null,
    /** Recording code returned by a source; cache it for an exact lrc.red document lookup later. */
    val isrc: String? = null,
) {
    val synced: Boolean get() = lines.isNotEmpty()

    val wordSynced: Boolean get() = lines.any { it.wordTimed }

    /** Where the sheet stops, which is how a truncated sheet is caught. Zero when empty. */
    val lastEndMs: Long get() = lines.maxOfOrNull { it.endMs ?: it.startMs } ?: 0L
}

/**
 * The line being sung at [positionMs]: the last one that has started.
 *
 * `-1` before the first line, which is a state the screen has to handle rather than a case to
 * hide — a sheet that starts four bars in spends its first ten seconds with nothing to
 * highlight, and clamping that to line 0 would light up a line the singer has not reached.
 *
 * Assumes the lines are in time order, which [normalizeLines] guarantees for every sheet the
 * providers produce.
 */
fun LyricsHit.activeLineAt(positionMs: Long): Int {
    var active = -1
    for ((index, line) in lines.withIndex()) {
        if (line.startMs <= positionMs) active = index else break
    }
    return active
}
