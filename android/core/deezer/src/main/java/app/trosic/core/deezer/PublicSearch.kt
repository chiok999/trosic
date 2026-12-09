package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * The four searches behind the results page, from the public catalog.
 *
 * The private `deezer.pageSearch` call answers all four kinds at once, but it cannot be split:
 * one request, one answer, so every section appears together or none does. The page wants each
 * section to fill as its own answer lands, which means four calls - and the public API is the one
 * that has them per kind (`/search/album`, `/search/artist`, `/search/playlist`, `/search`), the
 * same four Sonora issues.
 *
 * The shapes here follow that API, which spells its fields in snake_case and sometimes leaves the
 * private names in place, so every read tries both. A key the response omits is skipped rather
 * than treated as a failure. Nothing is invented: an entry without an id is dropped, because it
 * cannot be opened or played, and a row that does nothing is worse than a row that is absent.
 */
data class PublicSearchResults(
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

/** One public `/search` answer, read as a [Track]. */
fun trackFromPublicJson(json: JsonObject): Track? {
    val id = (json.optString("id") ?: json.optString("SNG_ID"))?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    // `versionedTitle` refuses to append a version the title already carries, which is the
    // public API's normal shape: its `title` ends with the version already.
    val title = versionedTitle(
        json.firstText("title", "SNG_TITLE"),
        json.optString("title_version") ?: json.optString("VERSION"),
    )
    val albumJson = json.optObject("album")
    val artists = publicArtists(json)
    return Track(
        id = id,
        title = title,
        artists = artists,
        album = Album(
            id = (albumJson?.optString("id") ?: json.optString("ALB_ID"))?.takeIf { it.isNotBlank() },
            title = albumJson?.firstText("title") ?: json.firstText("ALB_TITLE"),
        ),
        albumArt = publicImage(albumJson?.optString("cover_xl") ?: json.optString("cover_xl"))
            ?: publicImage(json.optString("ALB_PICTURE")),
        durationSeconds = json.optInt("duration") ?: json.optInt("DURATION"),
        explicit = json.optBoolean("explicit_lyrics") ?: (json.optString("EXPLICIT_LYRICS") == "1"),
        // A public track carries no stream tokens. Playing one is a second, private round-trip
        // (`resolvePublicTrack`), which is what makes the row playable at all.
        playbackDetails = null,
    )
}

/** One public `/search/artist` answer. */
fun artistFromPublicJson(json: JsonObject): Artist? {
    val id = (json.optString("id") ?: json.optString("ART_ID"))?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val name = json.optString("name") ?: json.optString("ART_NAME")
    if (name.isNullOrBlank()) return null
    return Artist(
        id = id,
        name = name,
        fans = json.optInt("nb_fan") ?: json.optInt("NB_FAN"),
        picture = publicImage(json.optString("picture_xl") ?: json.optString("picture_big") ?: json.optString("picture_medium"))
            ?: publicImage(json.optString("ART_PICTURE")),
    )
}

/** One public `/search/album` answer. */
fun albumFromPublicJson(json: JsonObject): Album? {
    val id = (json.optString("id") ?: json.optString("ALB_ID"))?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val title = json.optString("title") ?: json.optString("ALB_TITLE")
    if (title.isNullOrBlank()) return null
    return Album(
        id = id,
        title = title,
        artists = publicArtists(json),
        art = publicImage(json.optString("cover_xl") ?: json.optString("cover_big") ?: json.optString("cover_medium"))
            ?: publicImage(json.optString("ALB_PICTURE")),
        type = albumTypeFromPublicJson(json),
    )
}

/** One public `/search/playlist` answer. */
fun playlistFromPublicJson(json: JsonObject): Playlist? {
    val id = (json.optString("id") ?: json.optString("PLAYLIST_ID"))?.takeIf { it.isNotBlank() && it != "0" }
        ?: return null
    val title = json.optString("title") ?: json.optString("TITLE")
    if (title.isNullOrBlank()) return null
    // A playlist Deezer serves from a search names its owner `user`; one fetched by id names it
    // `creator`. Both are checked, in that order.
    val owner = json.optObject("user") ?: json.optObject("creator")
    return Playlist(
        id = id,
        title = title,
        image = publicImage(json.optString("picture_xl") ?: json.optString("picture_big") ?: json.optString("picture_medium"))
            ?: publicImage(json.optString("PLAYLIST_PICTURE")),
        trackCount = json.optInt("nb_tracks") ?: json.optInt("NB_SONG"),
        fans = json.optInt("nb_fan") ?: json.optInt("NB_FAN"),
        user = owner?.let { User(id = it.optString("id"), name = it.optString("name")) },
    )
}

/**
 * The artists of a public track or album.
 *
 * `artist` is the single credited name, `artists` the full list. The list is preferred when it is
 * there, because a collaboration has more than one and the single field names only the first.
 */
private fun publicArtists(json: JsonObject): List<Artist> {
    val list = json.objects("artists").mapNotNull { entry ->
        val id = entry.optString("id")?.takeIf(String::isNotBlank)
        val name = entry.optString("name")?.takeIf(String::isNotBlank)
        if (name == null) null else Artist(id = id, name = name)
    }
    if (list.isNotEmpty()) return list
    val single = json.optObject("artist") ?: return emptyList()
    val name = single.optString("name")?.takeIf(String::isNotBlank) ?: return emptyList()
    return listOf(Artist(id = single.optString("id")?.takeIf(String::isNotBlank), name = name))
}

/** A public image is already a full URL, unlike the private API's bare hash. */
private fun publicImage(url: String?): ImageDetails? {
    val value = url?.takeIf { it.isNotBlank() && it.startsWith("http") } ?: return null
    return ImageDetails(fullUrl = value, thumbUrl = value)
}

private fun albumTypeFromPublicJson(json: JsonObject): AlbumType? = when (json.optString("record_type")?.lowercase()) {
    "single" -> AlbumType.SINGLE
    "ep" -> AlbumType.EP
    "compile", "compilation" -> AlbumType.FEATURED
    "album" -> AlbumType.ALBUM
    else -> null
}
