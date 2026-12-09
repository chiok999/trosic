package app.trosic.core.deezer

/**
 * What an artist appears on but does not release themselves.
 *
 * Mirrors Sonora's `artist_catalogue` (`crates/deezer/src/client.rs:1293`). The page already
 * holds the artist's own releases, so this is the other side: the records they are featured on,
 * which Deezer only lists under a different role filter.
 *
 * Two deliberate differences from the albums the page shows:
 *
 *  * every row is **featured**, because `filter_role_id: [5]` is what asks for them; asking
 *    without it returns their own albums a second time;
 *  * a release that Deezer lists twice - a clean and an explicit edition share a title and a
 *    set of artists - is kept once, which is the same duplication rule used elsewhere.
 */
object AppearsOn {

    /**
     * Deezer's role id for "featured on". Sonora names it `FEATURED_ROLE`
     * (`client.rs:104`).
     *
     * Role id 0 is the artist's own releases, and is deliberately not what this asks for.
     */
    const val FEATURED_ROLE = 5

    /**
     * How many appearances one request asks for; Sonora's `APPEARANCES` (`client.rs:102`).
     *
     * One request rather than a walk: an artist's appearances run to dozens, not thousands, and
     * this is a secondary section of the page.
     */
    const val APPEARANCES = 100

    /**
     * The albums an artist appears on, one per title and artist.
     *
     * The key is the lowercased title together with the artist names, because that is exactly
     * what a clean and an explicit edition of one release share - and what two different
     * releases by different people do not.
     */
    fun dedupe(albums: List<Album>): List<Album> {
        val seen = mutableSetOf<String>()
        return albums.filter { album ->
            val key = (album.title.orEmpty().lowercase()) to (album.artistString.orEmpty().lowercase())
            seen.add("${key.first}\u0000${key.second}")
        }
    }
}
