package app.trosic.core.deezer

import app.trosic.core.stream.DeezerStreamUri
import com.google.gson.JsonObject

/**
 * The models of Deezer's private gateway, ported from `lib/api/definitions.dart`.
 *
 * These are the shapes the *private* API returns (`SNG_ID`, `ALB_PICTURE`, `NB_FAN`), not the
 * public `api.deezer.com` ones - the whole app is built on the private gateway because it is
 * the only one that returns stream tokens, and the field names here are what make a Dart
 * `Track` and a Kotlin [Track] interchangeable.
 *
 * Differences from the Dart, all deliberate:
 *
 *  * Nothing throws on a missing field. `Track.fromPrivateJson` in Dart does
 *    `String title = json['SNG_TITLE']`, which is a runtime `TypeError` when Deezer omits the
 *    key, and the same pattern is repeated for `SNG_ID`, `DURATION` and every picture hash.
 *    Here those become nulls and the screen decides what to show.
 *  * Durations are `Int` seconds, not `Duration`. Same number, no import, and it is what the
 *    media3 `MediaItem` wants anyway.
 *  * `playbackDetails` is a typed [StreamSource] instead of a `List<String>` where index 0 is
 *    the md5 origin, 1 the media version and 2 the token. The indices were read in four
 *    places in Dart and each one was a chance to swap two of them.
 *  * No `toJson`/`fromJson`/`toSQL` twins yet. Persistence is still Dart's (`sqflite` plus the
 *    JSON files), so writing a second serialiser now would only create a second thing to keep
 *    in step; it lands with the storage port.
 */

/** Album kind. The order is the Dart enum's, because that order is what the SQL stores. */
enum class AlbumType { ALBUM, SINGLE, EP, FEATURED }

enum class ArtistHighlightType { ALBUM }

/** The three values that identify a stream Deezer is willing to serve. */
data class StreamSource(
    val md5Origin: String? = null,
    val mediaVersion: String? = null,
    val trackToken: String? = null,
) {
    /** Deezer only serves the track when all three are present. */
    val isComplete: Boolean
        get() = !md5Origin.isNullOrEmpty() && !mediaVersion.isNullOrEmpty() && !trackToken.isNullOrEmpty()
}

/**
 * A Deezer CDN image. Deezer sends only a hash; the size and quality are part of the URL, so
 * every size the UI wants is a string template over [imageHash].
 */
data class ImageDetails(
    val fullUrl: String? = null,
    val thumbUrl: String? = null,
    val type: String? = null,
    val imageHash: String? = null,
) {
    val full: String? get() = fullUrl ?: thumbUrl
    val thumb: String? get() = thumbUrl ?: fullUrl

    /** Any size, e.g. `customUrl("300", "300")` for a grid tile. */
    fun customUrl(height: String, width: String, quality: String = "80"): String? {
        if (imageHash.isNullOrEmpty()) return null
        return "$CDN/$type/$imageHash/${height}x$width-000000-$quality-0-0.jpg"
    }

    companion object {
        const val CDN = "https://e-cdns-images.dzcdn.net/images"

        /**
         * From a picture hash.
         *
         * The Dart took a non-nullable `String imageHash` and was called with values it never
         * checked (`json['ALB_PICTURE']`, `json['PLAYLIST_PICTURE']`), so a track without
         * artwork threw while the list was being built. A null hash here yields an
         * [ImageDetails] with no URLs instead of a URL containing the word "null".
         */
        fun fromPrivateHash(imageHash: String?, type: String = "cover"): ImageDetails {
            if (imageHash.isNullOrEmpty()) return ImageDetails(type = type, imageHash = null)
            return ImageDetails(
                type = type,
                imageHash = imageHash,
                fullUrl = "$CDN/$type/$imageHash/1000x1000-000000-80-0-0.jpg",
                thumbUrl = "$CDN/$type/$imageHash/140x140-000000-80-0-0.jpg",
            )
        }

        fun fromPrivateJson(json: JsonObject?, type: String = "cover"): ImageDetails? {
            if (json == null) return null
            return fromPrivateHash(json.optString("MD5") ?: json.optString("md5"), json.optString("TYPE") ?: json.optString("type") ?: type)
        }
    }
}

/** A Deezer logo rather than a square picture: height only, PNG, no quality suffix. */
data class LogoDetails(
    val fullUrl: String? = null,
    val thumbUrl: String? = null,
    val type: String? = null,
    val imageHash: String? = null,
) {
    val full: String? get() = fullUrl ?: thumbUrl
    val thumb: String? get() = thumbUrl ?: fullUrl

    fun customUrl(height: String, width: String = "0", quality: String = "100"): String? {
        if (imageHash.isNullOrEmpty()) return null
        return "${ImageDetails.CDN}/$type/$imageHash/${height}x$width-none-$quality-0-0.png"
    }

    companion object {
        fun fromPrivateHash(imageHash: String?, type: String = "misc"): LogoDetails {
            if (imageHash.isNullOrEmpty()) return LogoDetails(type = type, imageHash = null)
            return LogoDetails(
                type = type,
                imageHash = imageHash,
                fullUrl = "${ImageDetails.CDN}/$type/$imageHash/208x0-none-100-0-0.png",
                thumbUrl = "${ImageDetails.CDN}/$type/$imageHash/52x0-none-100-0-0.png",
            )
        }

        fun fromPrivateJson(json: JsonObject?): LogoDetails? {
            if (json == null) return null
            return fromPrivateHash(
                json.optString("MD5") ?: json.optString("md5"),
                json.optString("TYPE") ?: json.optString("type") ?: "misc",
            )
        }
    }
}

data class User(
    val id: String? = null,
    val name: String? = null,
    val picture: ImageDetails? = null,
)

/** The banner on an artist page. Only albums are handled, because that is all Deezer sends. */
data class ArtistHighlight(
    val album: Album? = null,
    val type: ArtistHighlightType? = null,
    val title: String? = null,
) {
    companion object {
        fun fromPrivateJson(json: JsonObject?): ArtistHighlight? {
            val item = json?.optObject("ITEM") ?: return null
            return when (json.optString("TYPE")) {
                "album" -> ArtistHighlight(
                    album = Album.fromPrivateJson(item),
                    type = ArtistHighlightType.ALBUM,
                    title = json.optString("TITLE"),
                )
                else -> null
            }
        }
    }
}

/** A loggable child profile on a Deezer family plan. */
data class FamilyProfile(val id: String, val name: String)

data class Track(
    val id: String? = null,
    val title: String? = null,
    val album: Album? = null,
    val artists: List<Artist> = emptyList(),
    val durationSeconds: Int? = null,
    val albumArt: ImageDetails? = null,
    val trackNumber: Int? = null,
    val offline: Boolean? = null,
    val lyricsId: String? = null,
    val favorite: Boolean? = null,
    val diskNumber: Int? = null,
    val explicit: Boolean? = null,
    /** Seconds since the epoch, as Deezer sends it for favourites and playlist entries. */
    val addedDate: Int? = null,
    /** Set when Deezer cannot serve this track's own stream and offers another take. */
    val fallback: Track? = null,
    val playbackDetails: StreamSource? = null,
    val playbackDetailsFallback: StreamSource? = null,
    /** Deezer's integrated loudness in LUFS, filtered to the sane range (-70, 0]. */
    val gainLufs: Float? = null,
) {
    val artistString: String? get() = if (artists.isEmpty()) null else artists.joinToString(", ") { it.name ?: "" }

    val durationString: String? get() = durationSeconds?.let { formatMinutesSeconds(it) }

    val firstArtistName: String? get() = artists.firstOrNull()?.name

    companion object {
        /**
         * From a private-API song object.
         *
         * Titles, artists and numbers all go through the tolerant readers in `Json.kt`,
         * because the same record is spelled one way by the gateway and another by the public
         * API. `artistsOf` covers the five artist shapes; the object-as-artist fallback is
         * kept last for a record that carries only `ART_NAME`.
         */
        fun fromPrivateJson(json: JsonObject, favorite: Boolean = false): Track {
            // The version is joined only when the title does not already carry it: a public
            // answer's title ends with it, and appending unconditionally produced
            // "Song (Remix) (Remix)".
            val title = versionedTitle(
                json.firstText("SNG_TITLE", "title", "TITLE"),
                json.optString("VERSION") ?: json.optString("title_version"),
            )

            // Five shapes, because the gateway and the public API disagree. See artistsOf.
            val artists = artistsOf(json).ifEmpty { listOf(Artist.fromPrivateJson(json)) }

            val fallbackJson = json.optObject("FALLBACK")
            return Track(
                id = (json.optString("SNG_ID") ?: json.optString("id"))?.takeIf { it.isNotBlank() },
                title = title,
                durationSeconds = json.firstInt("DURATION", "duration"),
                albumArt = ImageDetails.fromPrivateHash(json.optString("ALB_PICTURE")),
                album = Album.fromPrivateJson(json),
                artists = artists,
                trackNumber = json.firstInt("TRACK_NUMBER", "track_position") ?: 0,
                playbackDetails = StreamSource(
                    md5Origin = json.optString("MD5_ORIGIN"),
                    mediaVersion = json.optString("MEDIA_VERSION"),
                    trackToken = json.optString("TRACK_TOKEN"),
                ),
                lyricsId = json.optString("LYRICS_ID"),
                favorite = favorite,
                diskNumber = json.firstInt("DISK_NUMBER", "disk_number") ?: 1,
                explicit = json.firstBoolean("explicit_lyrics", "EXPLICIT_LYRICS") ?: false,
                addedDate = json.firstInt("DATE_ADD", "time_add", "ADDED_AT"),
                gainLufs = json.optString("GAIN")?.toFloatOrNull()
                    ?.takeIf { it.isFinite() && it in -70f..0f },
                fallback = fallbackJson?.let { fromPrivateJson(it) },
                playbackDetailsFallback = fallbackJson?.let {
                    StreamSource(
                        md5Origin = it.optString("MD5_ORIGIN"),
                        mediaVersion = it.optString("MEDIA_VERSION"),
                        trackToken = it.optString("TRACK_TOKEN"),
                    )
                },
            )
        }
    }
}

/**
 * The URI to hand the player for this track.
 *
 * Mirrors `AudioPlayerHandler._getTrackUrl` in Dart, including its one non-obvious rule: when
 * Deezer supplied a [Track.fallback], the *fallback's* id and stream tokens are what get
 * played, because the original stream is the one that is unavailable. Null when Deezer gave no
 * usable tokens, which the caller must treat as "do not queue this".
 *
 * @param quality 1 = MP3 128, 3 = MP3 320, 8 = "ask", 9 = FLAC.
 */
fun Track.deezerStreamUri(quality: Int): DeezerStreamUri? {
    val effective = fallback ?: this
    val source = effective.playbackDetails
    val trackId = id ?: return null
    val streamTrackId = effective.id ?: return null
    if (source == null || !source.isComplete) return null
    return DeezerStreamUri(
        quality = quality,
        trackId = trackId,
        streamTrackId = streamTrackId,
        trackToken = source.trackToken!!,
        mediaVersion = source.mediaVersion!!,
        md5Origin = source.md5Origin!!,
    )
}

data class Album(
    val id: String? = null,
    val title: String? = null,
    val artists: List<Artist> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val art: ImageDetails? = null,
    val fans: Int? = null,
    val offline: Boolean? = null,
    val library: Boolean? = null,
    val type: AlbumType? = null,
    /** Deezer genre identifier when the saved catalogue record includes it. */
    val genreId: Int? = null,
    val releaseDate: String? = null,
    val favoriteDate: String? = null,
    /**
     * Unix seconds at which this release's held-back songs become playable.
     *
     * Null when nothing is withheld, which includes every album already out. Deezer stamps the
     * instant on each song's `RIGHTS`; the detail screen can explain a short tracklist instead
     * of leaving it looking broken.
     */
    val unlocksAt: Long? = null,
) {
    val artistString: String? get() = if (artists.isEmpty()) null else artists.joinToString(", ") { it.name ?: "" }

    val durationSeconds: Int get() = tracks.sumOf { it.durationSeconds ?: 0 }

    val durationString: String get() = formatMinutesSeconds(durationSeconds)

    val fansString: String get() = compactNumber(fans)

    companion object {
        /**
         * @param songsJson the `SONGS` object that sits next to `DATA` in an album or playlist
         *   response; tracks are not nested in the album object itself.
         */
        fun fromPrivateJson(json: JsonObject, songsJson: JsonObject? = null, library: Boolean = false): Album {
            // Three different spellings of the same fact, because three endpoints send it:
            //  * `record_type` is the public API's word: "album" | "single" | "ep" | "compile".
            //  * `TYPE == "0"` is the gateway's, meaning a single.
            //  * `ROLE_ID == 5` is not a format at all - it means the artist is featured on
            //    someone else's release.
            // EPs used to collapse into ALBUM here, because only the gateway spelling was read
            // and it has no EP value. An artist page that separates singles and EPs then had an
            // empty EP list no matter what Deezer returned.
            val recordType = json.optString("record_type")?.lowercase()
            val type = when {
                json.optInt("ROLE_ID") == 5 -> AlbumType.FEATURED
                recordType == "single" -> AlbumType.SINGLE
                recordType == "ep" -> AlbumType.EP
                recordType == "album" -> AlbumType.ALBUM
                // A compilation is a full-length release, so it belongs with the albums rather
                // than being hidden: it is a record the artist put out.
                recordType == "compile" -> AlbumType.ALBUM
                json.optString("TYPE") == "0" -> AlbumType.SINGLE
                else -> AlbumType.ALBUM
            }

            // Same five shapes a track uses; an album's ARTISTS list is usually present, but
            // the public API sends `artist` and some listings send only ART_NAME.
            val artists = artistsOf(json)

            return Album(
                id = (json.optString("ALB_ID") ?: json.optString("id"))?.takeIf { it.isNotBlank() },
                title = json.firstText("ALB_TITLE", "title"),
                art = ImageDetails.fromPrivateHash(json.optString("ALB_PICTURE")),
                artists = artists,
                tracks = songsJson?.objects("data")?.map { Track.fromPrivateJson(it) } ?: emptyList(),
                fans = json.optInt("NB_FAN"),
                library = library,
                type = type,
                genreId = json.firstInt("genre_id", "GENRE_ID", "ALB_GENRE_ID")?.takeIf { it > 0 },
                releaseDate = json.firstText("release_date", "DIGITAL_RELEASE_DATE", "PHYSICAL_RELEASE_DATE"),
                favoriteDate = json.optString("DATE_FAVORITE"),
            )
        }
    }
}

data class Artist(
    val id: String? = null,
    val name: String? = null,
    val albums: List<Album> = emptyList(),
    val albumCount: Int? = null,
    val topTracks: List<Track> = emptyList(),
    val picture: ImageDetails? = null,
    val fans: Int? = null,
    val offline: Boolean? = null,
    val library: Boolean? = null,
    /** Whether this artist has a smart radio; drives whether the button is shown. */
    val radio: Boolean? = null,
    val favoriteDate: String? = null,
    val highlight: ArtistHighlight? = null,
) {
    val fansString: String get() = compactNumber(fans)

    companion object {
        fun fromPrivateJson(
            json: JsonObject,
            albumsJson: JsonObject? = null,
            topJson: JsonObject? = null,
            highlight: JsonObject? = null,
            library: Boolean = false,
        ): Artist {
            return Artist(
                id = (json.optString("ART_ID") ?: json.optString("id"))?.takeIf { it.isNotBlank() },
                name = json.firstText("ART_NAME", "name"),
                fans = json.firstInt("NB_FAN", "nb_fan"),
                // No ART_PICTURE means no picture at all: the CDN would return a placeholder
                // for a null hash, and the Dart deliberately checked for it here.
                picture = json.optString("ART_PICTURE")?.let { ImageDetails.fromPrivateHash(it, type = "artist") },
                albumCount = albumsJson?.optInt("total"),
                albums = albumsJson?.objects("data")?.map { Album.fromPrivateJson(it) } ?: emptyList(),
                topTracks = topJson?.objects("data")?.map { Track.fromPrivateJson(it) } ?: emptyList(),
                library = library,
                radio = json.optBoolean("SMARTRADIO") ?: false,
                favoriteDate = json.optString("DATE_FAVORITE"),
                highlight = ArtistHighlight.fromPrivateJson(highlight),
            )
        }
    }
}

data class Playlist(
    val id: String? = null,
    val title: String? = null,
    val tracks: List<Track> = emptyList(),
    val image: ImageDetails? = null,
    val durationSeconds: Int? = null,
    val trackCount: Int? = null,
    val user: User? = null,
    val fans: Int? = null,
    val library: Boolean? = null,
    val description: String? = null,
    /** When the account saved this playlist, for the Library's "Recently added" sort. */
    val favoriteDate: String? = null,
    /** Gateway visibility flag, preserved across a rename so renaming never unshares. */
    val status: Int? = null,
) {
    /** `h:mm:ss` - playlists are long enough that hours matter, unlike tracks and albums. */
    val durationString: String
        get() {
            val total = durationSeconds ?: 0
            val hours = total / 3600
            val minutes = (total % 3600) / 60
            val seconds = total % 60
            return "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        }

    companion object {
        fun fromPrivateJson(json: JsonObject, songsJson: JsonObject? = null, library: Boolean = false): Playlist {
            val pictureType = json.optString("PICTURE_TYPE")
            return Playlist(
                id = json.optString("PLAYLIST_ID"),
                title = json.optString("TITLE"),
                trackCount = json.optInt("NB_SONG") ?: songsJson?.optInt("total"),
                image = if (pictureType.isNullOrEmpty()) null else ImageDetails.fromPrivateHash(json.optString("PLAYLIST_PICTURE"), pictureType),
                fans = json.optInt("NB_FAN"),
                durationSeconds = json.optInt("DURATION") ?: 0,
                description = json.optString("DESCRIPTION"),
                favoriteDate = json.optString("DATE_FAVORITE"),
                status = json.optInt("STATUS"),
                user = User(
                    id = json.optString("PARENT_USER_ID"),
                    name = json.optString("PARENT_USERNAME") ?: "",
                    picture = ImageDetails.fromPrivateHash(json.optString("PARENT_USER_PICTURE"), type = "user"),
                ),
                tracks = songsJson?.objects("data")?.map { Track.fromPrivateJson(it) } ?: emptyList(),
                library = library,
            )
        }
    }
}

data class Show(
    val id: String? = null,
    val name: String? = null,
    val description: String? = null,
    val art: ImageDetails? = null,
) {
    companion object {
        fun fromPrivateJson(json: JsonObject): Show = Show(
            id = json.optString("SHOW_ID"),
            name = json.optString("SHOW_NAME"),
            art = ImageDetails.fromPrivateHash(json.optString("SHOW_ART_MD5"), type = "talk"),
            description = json.optString("SHOW_DESCRIPTION"),
        )
    }
}

data class ShowEpisode(
    val id: String? = null,
    val title: String? = null,
    val description: String? = null,
    /** Direct file URL; episodes are not encrypted and do not go through the stream source. */
    val url: String? = null,
    val durationSeconds: Int? = null,
    val publishedDate: String? = null,
    val show: Show? = null,
) {
    val durationString: String? get() = durationSeconds?.let { formatMinutesSeconds(it) }

    companion object {
        fun fromPrivateJson(json: JsonObject): ShowEpisode = ShowEpisode(
            id = json.optString("EPISODE_ID"),
            title = json.optString("EPISODE_TITLE"),
            description = json.optString("EPISODE_DESCRIPTION"),
            url = json.optString("EPISODE_DIRECT_STREAM_URL"),
            durationSeconds = json.optInt("DURATION"),
            publishedDate = json.optString("EPISODE_PUBLISHED_TIMESTAMP"),
            show = Show.fromPrivateJson(json),
        )
    }
}

/**
 * One `deezer.pageSearch` response.
 *
 * Every list is empty rather than null when Deezer omits the section: the Dart indexed
 * `json['SHOW']['data']` unconditionally, so a search with no shows threw instead of returning
 * the results it did have.
 */
data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val shows: List<Show> = emptyList(),
    val episodes: List<ShowEpisode> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() &&
            playlists.isEmpty() && shows.isEmpty() && episodes.isEmpty()

    companion object {
        fun fromPrivateJson(json: JsonObject?): SearchResults = SearchResults(
            tracks = json?.objects("TRACK", "data")?.map { Track.fromPrivateJson(it) } ?: emptyList(),
            albums = json?.objects("ALBUM", "data")?.map { Album.fromPrivateJson(it) } ?: emptyList(),
            artists = json?.objects("ARTIST", "data")?.map { Artist.fromPrivateJson(it) } ?: emptyList(),
            playlists = json?.objects("PLAYLIST", "data")?.map { Playlist.fromPrivateJson(it) } ?: emptyList(),
            shows = json?.objects("SHOW", "data")?.map { Show.fromPrivateJson(it) } ?: emptyList(),
            episodes = json?.objects("EPISODE", "data")?.map { ShowEpisode.fromPrivateJson(it) } ?: emptyList(),
        )
    }
}

enum class DeezerLinkType { TRACK, ALBUM, ARTIST, PLAYLIST }

/** A deezer.com or dzr.page.link URL resolved to something the app can open. */
data class DeezerLinkResponse(
    val type: DeezerLinkType? = null,
    val id: String? = null,
) {
    companion object {
        fun typeFromString(value: String?): DeezerLinkType? = when (value?.trim()?.lowercase()) {
            "album" -> DeezerLinkType.ALBUM
            "artist" -> DeezerLinkType.ARTIST
            "playlist" -> DeezerLinkType.PLAYLIST
            "track" -> DeezerLinkType.TRACK
            else -> null
        }
    }
}

// --------------------------------------------------------------------------- formatting

/** `m:ss`, as every duration in the app is written. */
internal fun formatMinutesSeconds(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * `1234` -> `1.2K`, matching `NumberFormat.compact()` closely enough for a subtitle.
 *
 * Written out rather than using `NumberFormat.getCompactNumberInstance()` because that one is
 * locale-sensitive: the same fan count renders differently on a German and an English device,
 * and the tests would then only pass in one locale.
 */
internal fun compactNumber(value: Int?): String {
    val count = value ?: return ""
    val negative = count < 0
    val magnitude = if (negative) -count.toLong() else count.toLong()
    val (scaled, suffix) = when {
        magnitude >= 1_000_000_000L -> magnitude / 1_000_000_000.0 to "B"
        magnitude >= 1_000_000L -> magnitude / 1_000_000.0 to "M"
        magnitude >= 1_000L -> magnitude / 1_000.0 to "K"
        else -> return count.toString()
    }
    val rounded = Math.round(scaled * 10.0) / 10.0
    val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    return (if (negative) "-" else "") + text + suffix
}
