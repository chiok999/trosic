package app.trosic.core.lyrics

/**
 * Matching, grading, scoring and de-duplication of lyric sheets, ported from
 * `lib/lyrics/rank.dart` (itself from Sonora's `music/src/lyrics/mod.rs`, GPL-3.0-or-later).
 *
 * The point of the whole exercise is that several sources answer for the same song in parallel
 * and the app has to pick one deterministically: wrong-song sheets are dropped, a synced sheet
 * beats a plain one, a sheet that stops after 60 % of the track is demoted, and identical
 * sheets from different sources collapse into the best-ranked copy.
 *
 * Every number in here is the Dart one. They are not tuned values so much as an equilibrium -
 * changing one changes which provider wins on real songs - so the tests pin the outcomes rather
 * than the arithmetic.
 */

/** Strict query-source match used where a provider returns its own catalog metadata. */
internal fun strictRecordingMatch(
    query: LyricsQuery,
    title: String,
    artist: String,
    durationMs: Long?,
): Boolean {
    val wantedTitle = query.title.forLyricsSearch()
    val wantedArtist = query.artist.artistForLyricsSearch()
    if (fold(wantedTitle) != fold(title) || !artistsAlike(wantedArtist, artist)) return false
    val wanted = query.durationMs ?: return true
    val found = durationMs ?: return true
    return kotlin.math.abs(wanted - found) <= 3_000L
}

/** A hit is only considered when title, artist and (if both known) duration agree. */
fun matched(query: LyricsQuery, hit: LyricsHit): Boolean {
    if (!alike(query.title.forLyricsSearch(), hit.title)) return false
    if (!artistsAlike(query.artist.artistForLyricsSearch(), hit.artist)) return false

    val wanted = query.durationMs
    val found = hit.durationMs
    if (wanted != null && found != null) {
        if (wanted / 1000 > 0 && kotlin.math.abs(wanted / 1000 - found / 1000) > 10) return false
    }
    return true
}

/** 3 word-timed, 2 synced, 1 plain, 0 truncated. `-1` means unusable. */
fun grade(hit: LyricsHit, query: LyricsQuery, preferWordSynced: Boolean = false): Int {
    if (hit.instrumental) return 2

    if (hit.synced) {
        if (preferWordSynced && hit.wordSynced) return 3
        val wanted = query.durationMs
        if (wanted != null && wanted > 0) {
            if (hit.lastEndMs < wanted * 0.6) return 0
        }
        return 2
    }

    return if (hit.plain.trim().isEmpty()) -1 else 1
}

fun usable(hit: LyricsHit, query: LyricsQuery, preferWordSynced: Boolean = false): Boolean {
    if (!matched(query, hit)) return false
    if (grade(hit, query, preferWordSynced) < 0) return false
    if (hit.synced && looksInstrumental(hit.lines)) return false
    return true
}

fun score(hit: LyricsHit, query: LyricsQuery, preferWordSynced: Boolean = false): Int {
    var total = hit.trust

    val wanted = query.durationMs
    val found = hit.durationMs
    if (wanted != null && found != null) {
        val drift = kotlin.math.abs(wanted / 1000 - found / 1000)
        when {
            drift <= 3 -> total += 100 - 10 * drift.toInt()
            drift > 10 -> total -= 50
        }
    }

    if (alike(query.title.forLyricsSearch(), hit.title)) total += 40
    if (artistsAlike(query.artist.artistForLyricsSearch(), hit.artist)) total += 30
    val album = query.album
    if (album != null && hit.album != null && fold(album) == fold(hit.album)) total += 15

    total += when {
        hit.wordSynced -> 400
        hit.synced -> 200
        else -> 0
    }

    if (grade(hit, query, preferWordSynced) == 0) total -= 500
    return total
}

/** Two sheets with the same kind and the same text are the same sheet. */
fun fingerprint(hit: LyricsHit): String = buildString {
    append(if (hit.synced) "synced:${hit.wordSynced}:" else "plain:")
    if (hit.synced) {
        for (line in hit.lines) append(fold(line.text))
    } else {
        append(fold(hit.plain))
    }
}

/**
 * Filters, de-duplicates, and sorts best-first.
 *
 * @param priority the user's provider order; providers absent from it rank after the listed
 *   ones, which is what makes "prefer Musixmatch" mean something without hiding the others.
 */
fun rank(
    candidates: List<LyricsHit>,
    query: LyricsQuery,
    priority: List<String> = emptyList(),
    preferWordSynced: Boolean = false,
): List<LyricsHit> {
    fun positionOf(hit: LyricsHit): Int {
        val index = priority.indexOf(hit.source)
        return if (index < 0) priority.size else index
    }

    val comparator = Comparator<LyricsHit> { a, b ->
        grade(b, query, preferWordSynced).compareTo(grade(a, query, preferWordSynced))
            .takeIf { it != 0 }
            ?: positionOf(a).compareTo(positionOf(b)).takeIf { it != 0 }
            ?: score(b, query, preferWordSynced).compareTo(score(a, query, preferWordSynced))
                .takeIf { it != 0 }
            ?: a.source.compareTo(b.source).takeIf { it != 0 }
            ?: a.title.compareTo(b.title)
    }

    val hits = candidates
        .filter { usable(it, query, preferWordSynced) }
        .sortedWith(comparator)

    val seen = mutableSetOf<String>()
    return hits.filter { seen.add(fingerprint(it)) }
}
