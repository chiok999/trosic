package app.trosic.core.deezer

/**
 * The releases on an artist page, split the way the page shows them.
 *
 * Deezer gives every release the artist appears on, in one flat list, with a `record_type` of
 * `album`, `single`, `ep` or `compile`. A page that shows "Albums" and "Singles and EPs" needs
 * three things this class does: a type split, a dedupe, and a sort. All three are rules rather
 * than rendering, so they live here and are tested on the JVM instead of being proved by
 * looking at a screenshot.
 *
 * Two of those rules exist because the raw list is not what a listener expects:
 *
 *  * **A featured appearance is not a release.** `ROLE_ID == 5` means "this artist is on it",
 *    not "this artist released it". Such an entry belongs in neither Albums nor Singles, and
 *    putting it there is how an artist page fills with soundtracks and compilations.
 *  * **Partial releases repeat.** Deezer lists regional and re-issued variants of the same
 *    record separately, so the same title and year can arrive two or three times. Deduping on
 *    title alone would merge a genuine `Live` album with the studio one; deduping on id would
 *    keep the duplicates. Title **and** year is the pair that identifies a release.
 *
 * Ordering is newest first, and a release with no parseable date sorts last rather than first -
 * an unknown date is not evidence of a new record, and putting it at the top pushes the newest
 * real release off the first row.
 */

/** One release as the artist page needs it. */
data class ArtistRelease(
    val album: Album,
    /** Album, single or EP. [AlbumType.FEATURED] entries never reach the page. */
    val kind: ReleaseKind,
    /** Parsed year, or null when Deezer sent no usable date. */
    val year: Int?,
) {
    val title: String get() = album.title.orEmpty()
    val id: String get() = album.id.orEmpty()
}

/** The three buckets the artist page draws, plus the "everything" list Show all needs. */
enum class ReleaseKind { ALBUM, SINGLE, EP }

/** A release list with the artist page's own ordering rules applied. */
data class ArtistDiscography(
    val albums: List<ArtistRelease> = emptyList(),
    val singlesAndEps: List<ArtistRelease> = emptyList(),
) {
    /** Every release, newest first. What the Show all page shows before its chips narrow it. */
    val all: List<ArtistRelease> get() = (albums + singlesAndEps).sortedWith(NEWEST_FIRST)

    fun of(kind: ReleaseKind): List<ArtistRelease> = when (kind) {
        ReleaseKind.ALBUM -> albums
        ReleaseKind.SINGLE -> singlesAndEps.filter { it.kind == ReleaseKind.SINGLE }
        ReleaseKind.EP -> singlesAndEps.filter { it.kind == ReleaseKind.EP }
    }

    val isEmpty: Boolean get() = albums.isEmpty() && singlesAndEps.isEmpty()

    companion object {
        /**
         * Newest first, then by title so the order is stable for releases sharing a date.
         * An unknown year sorts after every known one.
         */
        val NEWEST_FIRST: Comparator<ArtistRelease> =
            compareByDescending<ArtistRelease> { it.year ?: Int.MIN_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }

        /** Oldest first, for the Show all page's alternate order. Unknown years still last. */
        val OLDEST_FIRST: Comparator<ArtistRelease> =
            compareBy<ArtistRelease> { it.year ?: Int.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }

        /**
         * Split and order a raw release list.
         *
         * Featured appearances are dropped first, so a release the artist merely guests on can
         * never appear in either bucket. Duplicates are then removed per bucket: the same record
         * listed as both an album and a single in different regions keeps whichever Deezer
         * labelled last, because the labels are not a hierarchy.
         */
        fun from(releases: List<Album>): ArtistDiscography {
            val buckets = Array(ReleaseKind.entries.size) { mutableListOf<ArtistRelease>() }
            val seen = HashSet<String>()
            for (album in releases) {
                val kind = kindOf(album) ?: continue
                val year = yearOf(album.releaseDate)
                val key = dedupeKey(album.title, year)
                // An entry with no title or no id cannot be drawn or opened, so it is not a
                // release as far as this page is concerned.
                if (key == null || album.id.isNullOrBlank()) continue
                if (!seen.add(key)) continue
                buckets[kind.ordinal].add(ArtistRelease(album = album, kind = kind, year = year))
            }
            return ArtistDiscography(
                albums = buckets[ReleaseKind.ALBUM.ordinal].sortedWith(NEWEST_FIRST),
                singlesAndEps = (buckets[ReleaseKind.SINGLE.ordinal] + buckets[ReleaseKind.EP.ordinal])
                    .sortedWith(NEWEST_FIRST),
            )
        }

        /**
         * Which bucket a release belongs to, or null when it must not be shown.
         *
         * [AlbumType.FEATURED] is a role rather than a format, so it is excluded here instead of
         * being mapped onto one of the three.
         */
        fun kindOf(album: Album): ReleaseKind? = when (album.type) {
            AlbumType.FEATURED -> null
            AlbumType.SINGLE -> ReleaseKind.SINGLE
            AlbumType.EP -> ReleaseKind.EP
            AlbumType.ALBUM -> ReleaseKind.ALBUM
            // No type at all is a full-length release: that is what every endpoint that omits the
            // field means, and it is the safer bucket - an album wrongly listed as a single is a
            // visible mistake, while a single listed as an album is merely one row lower.
            null -> ReleaseKind.ALBUM
        }

        /**
         * The identity of a release for dedupe: title plus year, case- and space-insensitive.
         *
         * Null when there is no title at all - callers treat that as "not a release".
         */
        fun dedupeKey(title: String?, year: Int?): String? {
            val normalised = title?.trim()?.lowercase()?.replace(Regex("\\s+"), " ") ?: return null
            if (normalised.isEmpty()) return null
            return "$normalised|${year ?: ""}"
        }

        /** The year in a Deezer date (`2019-03-29`), or null when it is missing or nonsense. */
        fun yearOf(releaseDate: String?): Int? {
            val raw = releaseDate?.trim().orEmpty()
            if (raw.length < 4) return null
            val year = raw.take(4).toIntOrNull() ?: return null
            // Deezer uses 0000-00-00 for "unknown" on some catalogue entries.
            return year.takeIf { it in 1900..2200 }
        }
    }
}
