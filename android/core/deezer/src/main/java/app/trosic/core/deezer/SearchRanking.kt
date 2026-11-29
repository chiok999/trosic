package app.trosic.core.deezer

/**
 * How search results are ordered, and what the "Top result" is.
 *
 * A port of Sonora's ranking (`crates/state/src/search.rs`), kept to the same numbers so the two
 * clients put the same answer at the top. The behaviour that matters most is the one that made
 * this necessary: searching "juice wrld" must lead with the artist, not with a song by them.
 * Deezer's own order cannot be trusted for that - its first track hit is whichever track it feels
 * like - so the ordering is computed here rather than assumed.
 *
 * The model:
 *
 *  * Every field a hit carries is scored against every word of the query, and the *best* field
 *    wins. A track whose title misses but whose artist matches is still a hit for that artist.
 *  * An exact match beats a prefix, which beats a word-start, which beats a substring. The gaps
 *    are wide (100/80/60/40) so a title that starts with the query always outranks one that only
 *    contains it, however popular the latter is.
 *  * Fields are weighted by how identifying they are: title 3, artist 2, album 1, plain name 1.
 *  * **Every word of the query must land somewhere.** "juice wrld" is not satisfied by an artist
 *    called Juice, which is what makes multi-word artist searches behave.
 *  * Deezer's own ordering is a *floor*, not a bonus: a hit it ranked first still scores 95, just
 *    under an exact match's 100, so a real textual match always wins but a result the query does
 *    not describe at all is still shown where Deezer put it instead of being thrown away.
 *  * Ties break on popularity, then on Deezer's own order (the sort is stable).
 *
 * Nothing here invents a result. Every hit exists because either a field genuinely matched or
 * Deezer genuinely returned it.
 */
object SearchRanking {

    /** Exact, prefix, word-start and substring scores. Sonora's EXACT/PREFIX/WORD/INSIDE. */
    private const val EXACT = 100
    private const val PREFIX = 80
    private const val WORD = 60
    private const val INSIDE = 40

    /** Field weights: a title says more about a hit than its album does. TITLE/ARTIST/ALBUM/NAME. */
    private const val TITLE = 3
    private const val ARTIST = 2
    private const val ALBUM = 1
    private const val NAME = 1

    /** The score Deezer's first row is worth. Just under [EXACT], so an exact match still wins. */
    private const val TOP = 95

    /** The score Deezer's last row is worth: `placed()` fades from [TOP] down to this. */
    private const val TAIL = 35

    /** Albums and playlists inherit only part of Deezer's ordering (Sonora's DERIVED). */
    private const val DERIVED = 80

    /** What a hit is. Declaration order is the page's section order: Songs, Artists, Albums, Playlists. */
    enum class Kind { SONG, ARTIST, ALBUM, PLAYLIST }

    /** One ranked hit. The concrete type is the section it belongs to. */
    sealed interface Hit {
        val kind: Kind
        val score: Int

        data class Song(val track: Track, override val score: Int) : Hit {
            override val kind: Kind get() = Kind.SONG
        }

        data class Performer(val artist: Artist, override val score: Int) : Hit {
            override val kind: Kind get() = Kind.ARTIST
        }

        data class Release(val album: Album, override val score: Int) : Hit {
            override val kind: Kind get() = Kind.ALBUM
        }

        data class Mix(val playlist: Playlist, override val score: Int) : Hit {
            override val kind: Kind get() = Kind.PLAYLIST
        }
    }

    /**
     * Everything one search returned, ranked as one list.
     *
     * The top of this list is what the page shows as its Top result. The page then groups by
     * [Kind], which is why the ranking happens across kinds rather than inside each one: an artist
     * and a song have to be comparable to decide which is the better answer to the query.
     */
    fun ranked(results: SearchResults, query: String): List<Hit> {
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val whole = terms.joinToString(" ")

        val out = mutableListOf<Hit>()

        // Songs are judged on title, credited artists and album together.
        results.tracks.forEachIndexed { index, track ->
            val score = combined(
                fields = listOf(
                    TITLE to track.title.orEmpty(),
                    ARTIST to track.artistString.orEmpty(),
                    ALBUM to track.album?.title.orEmpty(),
                ),
                terms = terms,
                whole = whole,
                floor = placed(index, results.tracks.size),
            )
            out += Hit.Song(track, score)
        }

        // Artists are judged on their name alone, weighted NAME - the case this whole file exists
        // for. Their Deezer position is the floor, as for songs.
        results.artists.forEachIndexed { index, artist ->
            val score = combined(
                fields = listOf(NAME to artist.name.orEmpty()),
                terms = terms,
                whole = whole,
                floor = placed(index, results.artists.size),
            )
            out += Hit.Performer(artist, score)
        }

        // Albums are matched on title and artist, and inherit less of Deezer's ordering.
        results.albums.forEachIndexed { index, album ->
            val score = combined(
                fields = listOf(TITLE to album.title.orEmpty(), ARTIST to album.artistString.orEmpty()),
                terms = terms,
                whole = whole,
                floor = inherited(index, results.albums.size),
            )
            out += Hit.Release(album, score)
        }

        // Playlists are matched on title and owner, so "made by" and "named" both find them.
        results.playlists.forEachIndexed { index, playlist ->
            val score = combined(
                fields = listOf(TITLE to playlist.title.orEmpty(), ARTIST to playlist.user?.name.orEmpty()),
                terms = terms,
                whole = whole,
                floor = inherited(index, results.playlists.size),
            )
            out += Hit.Mix(playlist, score)
        }

        // A stable sort keeps Deezer's own order for hits that tie on both keys, which is exactly
        // Sonora's "catalog keeps the order it answered with".
        return out.sortedWith(
            compareByDescending<Hit> { it.score }.thenByDescending {
                when (it) {
                    is Hit.Song -> it.track.album?.fans ?: 0
                    is Hit.Performer -> it.artist.fans ?: 0
                    is Hit.Release -> it.album.fans ?: 0
                    is Hit.Mix -> it.playlist.fans ?: 0
                }
            },
        )
    }

    /**
     * The card shown as the Top result.
     *
     * This is [ranked]`().first()` except in one case: when an artist's name matches the query as
     * an exact string or a prefix, that artist leads the page even if a popular song out-scores it
     * on Deezer's position alone. "exact or close" is the rule the page promises - typing an
     * artist's name and getting a track by them is the bug this exists to prevent.
     */
    fun topResult(results: SearchResults, query: String): Hit? {
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return null
        val whole = terms.joinToString(" ")
        val named = results.artists
            .map { artist -> artist to (fit(listOf(NAME to artist.name.orEmpty()), terms, whole) ?: 0) }
            .filter { (_, score) -> score >= PREFIX }
            .maxByOrNull { (_, score) -> score }
        if (named != null) return Hit.Performer(named.first, EXACT)
        return ranked(results, query).firstOrNull()
    }

    /**
     * A hit's final score: the better of what its text matches and where Deezer placed it.
     *
     * [floor] is never zero for a real answer, so a hit Deezer returned is always kept - dropping
     * it would silently lose a result the catalogue says exists.
     */
    private fun combined(
        fields: List<Pair<Int, String>>,
        terms: List<String>,
        whole: String,
        floor: Int,
    ): Int = maxOf(fit(fields, terms, whole) ?: 0, floor)

    /**
     * How well one hit fits the query, or null when it does not fit at all.
     *
     * A null means "no field matched", not "a bad hit": [combined] then leans on Deezer's floor.
     */
    private fun fit(fields: List<Pair<Int, String>>, terms: List<String>, whole: String): Int? {
        val ceiling = fields.maxOf { (weight, _) -> weight } * EXACT
        fun bestFor(term: String): Int = fields.maxOf { (weight, value) -> weight * score(value, term) }

        // Every term has to land somewhere, exactly as Sonora's `try_fold` requires.
        var spread = 0
        for (term in terms) {
            val hit = bestFor(term)
            if (hit == 0) return null
            spread += hit
        }
        val mean = spread * 100 / (ceiling * terms.size)
        val asWhole = bestFor(whole) * 100 / ceiling
        // The better of "all words separately" and "the phrase as typed": a hit whose whole title
        // is the query must not be under-rated by the mean over its parts.
        return maxOf(mean, asWhole).coerceAtMost(100)
    }

    /** Exact, prefix, word-start, substring, or nothing. */
    private fun score(value: String, term: String): Int {
        val trimmed = value.trim().lowercase()
        if (trimmed.isEmpty()) return 0
        if (trimmed == term) return EXACT
        if (trimmed.startsWith(term)) return PREFIX
        if (trimmed.split(Regex("\\s+")).any { it.startsWith(term) }) return WORD
        return if (trimmed.contains(term)) INSIDE else 0
    }

    /** Sonora's `placed`: [TOP] at the first row fading linearly to [TAIL] at the last. */
    private fun placed(at: Int, total: Int): Int {
        if (total <= 1) return TOP
        val last = total - 1
        return TOP - (TOP - TAIL) * at.coerceAtMost(last) / last
    }

    /** [placed] scaled down by [DERIVED], for the kinds Deezer orders less confidently. */
    private fun inherited(at: Int, total: Int): Int = placed(at, total) * DERIVED / 100
}
