package app.trosic.core.deezer

/**
 * The browse tree that Android Auto, Android Wear and every other media browser walks.
 *
 * It lives here rather than in the service for one reason: the part of this that breaks in
 * front of a user is the id scheme. A head unit asks for a parent it was handed ten minutes
 * ago, over a process restart, and a malformed or stale id must produce an error the browser
 * can show - not an exception in a service that is also playing audio. That is testable on a
 * JVM, and the service above it is then only "ask Deezer, map the rows".
 *
 * Ids are opaque to the browser and meaningful to us: `album:302127`. They are deliberately
 * short and printable, because some head units log them and a few truncate them.
 */
object AutoLibrary {

    /**
     * The stream quality every native surface asks for, until the storage port reads the
     * user's setting. 3 is MP3 320, which is what the Dart UI picks unless it is changed, so
     * a constant here is the only default that cannot silently disagree with the other UI.
     */
    const val DEFAULT_QUALITY = 3

    const val ROOT = "root"
    const val FAVOURITES = "favourites"
    const val PLAYLISTS = "playlists"
    const val ALBUMS = "albums"
    const val ARTISTS = "artists"

    private const val PLAYLIST_PREFIX = "playlist:"
    private const val ALBUM_PREFIX = "album:"
    private const val ARTIST_PREFIX = "artist:"
    private const val TRACK_PREFIX = "track:"

    fun playlistId(id: String): String = PLAYLIST_PREFIX + id

    fun albumId(id: String): String = ALBUM_PREFIX + id

    fun artistId(id: String): String = ARTIST_PREFIX + id

    fun trackId(id: String): String = TRACK_PREFIX + id

    /**
     * What an id points at, or null when it is not one of ours.
     *
     * An empty suffix is rejected: `album:` with nothing after it is what a truncated id looks
     * like, and asking Deezer for it would be a request that cannot succeed.
     */
    fun parse(id: String?): AutoTarget? {
        if (id.isNullOrEmpty()) return null
        return when {
            id == ROOT -> AutoTarget.Root
            id == FAVOURITES -> AutoTarget.Favourites
            id == PLAYLISTS -> AutoTarget.Playlists
            id == ALBUMS -> AutoTarget.Albums
            id == ARTISTS -> AutoTarget.Artists
            id.startsWith(PLAYLIST_PREFIX) -> id.afterPrefix(PLAYLIST_PREFIX)?.let { AutoTarget.Playlist(it) }
            id.startsWith(ALBUM_PREFIX) -> id.afterPrefix(ALBUM_PREFIX)?.let { AutoTarget.Album(it) }
            id.startsWith(ARTIST_PREFIX) -> id.afterPrefix(ARTIST_PREFIX)?.let { AutoTarget.Artist(it) }
            id.startsWith(TRACK_PREFIX) -> id.afterPrefix(TRACK_PREFIX)?.let { AutoTarget.Track(it) }
            else -> null
        }
    }

    private fun String.afterPrefix(prefix: String): String? =
        substringAfter(prefix).takeIf { it.isNotEmpty() }

    /** The four folders on the root screen, in the order they should appear. */
    fun rootRows(): List<BrowseRow> = listOf(
        BrowseRow(FAVOURITES, "Favourites", kind = BrowseRowKind.FOLDER),
        BrowseRow(PLAYLISTS, "Playlists", kind = BrowseRowKind.FOLDER),
        BrowseRow(ALBUMS, "Albums", kind = BrowseRowKind.FOLDER),
        BrowseRow(ARTISTS, "Artists", kind = BrowseRowKind.FOLDER),
    )

    /**
     * Browsable rows: tapping one asks for its children rather than playing it.
     *
     * Items with no id are dropped instead of being shown dead. Deezer omits ids on entries
     * that are placeholders, and a row in a car dashboard that does nothing when tapped is
     * worse than a row that is not there.
     */
    fun playlistRows(playlists: List<Playlist>): List<BrowseRow> = playlists.mapNotNull { playlist ->
        val id = playlist.id ?: return@mapNotNull null
        BrowseRow(
            id = playlistId(id),
            title = playlist.title ?: "Untitled playlist",
            subtitle = playlist.user?.name,
            imageUrl = playlist.image?.full,
            kind = BrowseRowKind.PLAYLIST,
        )
    }

    fun albumRows(albums: List<Album>): List<BrowseRow> = albums.mapNotNull { album ->
        val id = album.id ?: return@mapNotNull null
        BrowseRow(
            id = albumId(id),
            title = album.title ?: "Untitled album",
            subtitle = album.artistString,
            imageUrl = album.art?.full,
            kind = BrowseRowKind.ALBUM,
        )
    }

    fun artistRows(artists: List<Artist>): List<BrowseRow> = artists.mapNotNull { artist ->
        val id = artist.id ?: return@mapNotNull null
        BrowseRow(
            id = artistId(id),
            title = artist.name ?: "Unknown artist",
            imageUrl = artist.picture?.full,
            kind = BrowseRowKind.ARTIST,
        )
    }

    /**
     * Playable rows: the leaves of the tree.
     *
     * A track with no id cannot be queued or resumed, and one with no playback details cannot
     * be streamed, so both are dropped here rather than becoming a silence the user has to
     * skip.
     */
    fun trackRows(tracks: List<Track>): List<BrowseRow> = tracks.mapNotNull { track ->
        val id = track.id ?: return@mapNotNull null
        // The fallback rule is the same one the rest of the app uses: when Deezer cannot serve
        // a track's own stream, the *fallback's id and tokens* are what actually play. The key
        // is derived from that id, so carrying only the tokens here would hand the service a
        // mismatched pair - the white-noise bug, this time in the Android Auto path.
        val effective = track.fallback ?: track
        val source = effective.playbackDetails ?: track.playbackDetailsFallback
        if (source == null || !source.isComplete) return@mapNotNull null
        BrowseRow(
            id = trackId(id),
            title = track.title ?: "Unknown track",
            subtitle = track.artistString,
            imageUrl = track.albumArt?.full,
            kind = BrowseRowKind.TRACK,
            source = source,
            streamTrackId = effective.id ?: id,
        )
    }

    /** One page of a list, which is all a browser ever asks for at a time. */
    fun <T> page(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0 || page < 0) return emptyList()
        return items.drop(page * pageSize).take(pageSize)
    }
}

/** What a browser's parent id resolved to. */
sealed interface AutoTarget {
    data object Root : AutoTarget
    data object Favourites : AutoTarget
    data object Playlists : AutoTarget
    data object Albums : AutoTarget
    data object Artists : AutoTarget
    data class Playlist(val id: String) : AutoTarget
    data class Album(val id: String) : AutoTarget
    data class Artist(val id: String) : AutoTarget
    data class Track(val id: String) : AutoTarget
}

/** What kind of thing a row is, so the caller can tell a folder from a track. */
enum class BrowseRowKind { FOLDER, PLAYLIST, ALBUM, ARTIST, TRACK }

/**
 * One row of the tree, in terms this module understands.
 *
 * It is not a media3 `MediaItem` on purpose: `:core:deezer` has no Android in it, and the
 * translation to a `MediaItem` - browsable or playable, which `MEDIA_TYPE_*` - is four lines in
 * the service, where the media3 dependency already lives.
 */
data class BrowseRow(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val kind: BrowseRowKind,
    /**
     * What it takes to stream a playable row, and null for a folder.
     *
     * Carried here so a browser gets a ready-to-play item in one answer. Without it, playing a
     * track from a head unit would mean the service resolving an id back into a stream after
     * the fact - a second round trip per track, in the one place the user cannot see it happen.
     */
    val source: StreamSource? = null,
    /**
     * The id Deezer actually serves, when it differs from the id in [id].
     *
     * A FALLBACK is another release of the same recording: its tokens and its id belong
     * together, and the Blowfish key comes from this one. Null for folders and for ordinary
     * tracks, whose stream id is their own id.
     */
    val streamTrackId: String? = null,
) {
    val playable: Boolean get() = kind == BrowseRowKind.TRACK
    val browsable: Boolean get() = kind != BrowseRowKind.TRACK
}
