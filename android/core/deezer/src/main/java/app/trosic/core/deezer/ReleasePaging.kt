package app.trosic.core.deezer

/**
 * An artist's releases, paged in until Deezer runs out.
 *
 * The artist page shows a grid of releases with a "Show more" button, and the rule is that the
 * button must never stop at an arbitrary number: every tap asks Deezer for the next page until a
 * request comes back with nothing new. Two things make that harder than it reads, and both are
 * handled here rather than in the composable:
 *
 *  * **A page is not a batch of new releases.** Deezer repeats entries across page boundaries
 *    when the catalogue shifts under us, and regional variants of one release appear more than
 *    once. Appending blindly shows duplicates and, worse, makes the "more pages exist" test
 *    wrong - a page of pure duplicates must not be read as "there is more".
 *  * **Termination needs a rule other than the page size.** Asking for 50 and receiving 50 says
 *    nothing definite; the next page may still be empty. Paging stops when a page contributes no
 *    release this list has not already seen, which is true regardless of how Deezer chunks it.
 *
 * State is immutable and advanced by [withPage], so the presenter can hold it and the tests can
 * replay a sequence of pages without a network.
 */
data class ReleasePaging(
    /** Every release found so far, deduped and newest first. */
    val releases: List<ArtistRelease> = emptyList(),
    /** True when the last page added something, so another request is worth making. */
    val canLoadMore: Boolean = true,
    /**
     * How many raw entries have been consumed from the endpoint, duplicates included.
     *
     * This - not the number of pages - is what advances `start`. Multiplying a page count by the
     * requested page size assumes every page came back full, and Deezer does return short pages
     * near the end: two pages of 20 out of a requested 50 would put `start` at 100 and skip
     * everything in between. Counting what actually arrived cannot drift.
     */
    val consumed: Int = 0,
) {
    val isEmpty: Boolean get() = releases.isEmpty()

    /** The releases for one chip. Filtering always runs over everything loaded. */
    fun of(filter: ReleaseFilter): List<ArtistRelease> = when (filter) {
        ReleaseFilter.ALL -> releases
        ReleaseFilter.ALBUM -> releases.filter { it.kind == ReleaseKind.ALBUM }
        ReleaseFilter.SINGLE -> releases.filter { it.kind == ReleaseKind.SINGLE }
        ReleaseFilter.EP -> releases.filter { it.kind == ReleaseKind.EP }
    }

    /** How many releases a chip would show, which is what its label counts. */
    fun countOf(filter: ReleaseFilter): Int = of(filter).size

    /**
     * Fold in one page of raw albums.
     *
     * [albums] is what the endpoint returned; a page that adds no new release after dedupe is
     * the signal to stop. Note that this is deliberately *not* `albums.isEmpty()`: a page made
     * entirely of duplicates is also a reason to stop, because that is what the tail of a
     * discography looks like when Deezer starts repeating itself.
     *
     * The one exception is the very first discography page ([consumed] still zero) arriving made
     * entirely of releases that are already loaded. The grid can be seeded from `pageArtist`'s own
     * album block, which overlaps the start of the discography, so page one can legitimately add
     * nothing new while releases remain further down the list; stopping there would lose them.
     * Continuing is safe because [consumed] still advances by however many raw entries arrived, so
     * `start` moves and the loop terminates on a real empty page.
     *
     * That exception is deliberately narrow. It applies only when the page contained usable
     * releases that were all duplicates - never when the page was unusable, which is a malformed
     * answer rather than an overlap and must still end paging.
     */
    fun withPage(albums: List<Album>): ReleasePaging {
        val merged = mergeReleases(releases, albums)
        val added = merged.size - releases.size
        // Usable entries are the ones mergeReleases would consider at all; an entry with no id,
        // no title or no recognised kind is malformed rather than a duplicate.
        val usable = albums.filter { album ->
            !album.id.isNullOrBlank() && ArtistDiscography.kindOf(album) != null
        }
        val alreadyLoaded = releases.mapNotNullTo(HashSet()) {
            ArtistDiscography.dedupeKey(it.title, it.year)
        }
        val repeatOfLoaded = usable.isNotEmpty() && usable.all { album ->
            val key = ArtistDiscography.dedupeKey(album.title, ArtistDiscography.yearOf(album.releaseDate))
            key != null && key in alreadyLoaded
        }
        return copy(
            releases = merged,
            canLoadMore = added > 0 || (consumed == 0 && repeatOfLoaded),
            consumed = consumed + albums.size,
        )
    }

    /** The pages of a finished discography, for a caller that already has them all. */
    companion object {
        fun complete(albums: List<Album>): ReleasePaging = ReleasePaging(
            releases = mergeReleases(emptyList(), albums),
            canLoadMore = false,
            consumed = albums.size,
        )
    }
}

/** The chips above the release grid. Order is the order they are drawn in. */
enum class ReleaseFilter(val label: String) {
    ALL("All"),
    ALBUM("Albums"),
    SINGLE("Singles"),
    EP("EPs"),
}

/**
 * Combine an existing release list with a new page, deduped and newest first.
 *
 * Dedupe is by [ArtistDiscography.dedupeKey] - title plus year - so a release that arrives again
 * on a later page is dropped. The existing entry wins, because it is the one already on screen
 * and re-ordering under the user's finger is worse than keeping an older spelling.
 *
 * Featured appearances are dropped, for the same reason they are dropped elsewhere: this is the
 * artist's own discography.
 */
internal fun mergeReleases(existing: List<ArtistRelease>, page: List<Album>): List<ArtistRelease> {
    val seen = existing.mapTo(HashSet()) { ArtistDiscography.dedupeKey(it.title, it.year) ?: it.id }
    val added = mutableListOf<ArtistRelease>()
    for (album in page) {
        val kind = ArtistDiscography.kindOf(album) ?: continue
        if (album.id.isNullOrBlank()) continue
        val year = ArtistDiscography.yearOf(album.releaseDate)
        val key = ArtistDiscography.dedupeKey(album.title, year) ?: continue
        if (!seen.add(key)) continue
        added.add(ArtistRelease(album = album, kind = kind, year = year))
    }
    return (existing + added).sortedWith(ArtistDiscography.NEWEST_FIRST)
}

/**
 * Where the next "Show more" request should start.
 *
 * `start` is a release offset, not a page number: `album.getDiscography` takes `start` in items,
 * so this is simply how many raw entries have been read. Kept as a function so the off-by-one
 * that would skip or repeat a page is testable rather than inferred.
 */
internal fun nextPageStart(paging: ReleasePaging): Int = paging.consumed

/**
 * Whether this track is by a given artist.
 *
 * All of the track's credited artists are checked, not only the first: Deezer lists the primary
 * artist first and guests after, so a song the listener knows as "by" this artist can be credited
 * the other way round on a collaboration. The favourites row counts songs of this artist, and a
 * collaboration is one.
 */
internal fun Track.isBy(artistId: String): Boolean =
    artistId.isNotBlank() && artists.any { it.id == artistId }
