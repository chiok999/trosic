package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * The unauthenticated REST shapes used by the native Explore screen.
 *
 * Field names and types here were derived from the captured subsets in
 * `docs/trosic-port/samples/`; they deliberately do not reuse the private-gateway parsers.
 * Public track metadata does not contain the stream tokens required by Media3.
 */
data class DeezerPublicArtist(
    val id: String? = null,
    val name: String? = null,
    val link: String? = null,
    val pictureMedium: String? = null,
    val pictureXl: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject?): DeezerPublicArtist? = json?.let {
            DeezerPublicArtist(
                id = it.optString("id"),
                name = it.optString("name"),
                link = it.optString("link"),
                pictureMedium = it.optString("picture_medium"),
                pictureXl = it.optString("picture_xl"),
            )
        }
    }
}

data class DeezerPublicAlbum(
    val id: String? = null,
    val title: String? = null,
    val link: String? = null,
    val coverMedium: String? = null,
    val coverXl: String? = null,
    val explicitLyrics: Boolean? = null,
    val position: Int? = null,
    val artist: DeezerPublicArtist? = null,
) {
    companion object {
        fun fromJson(json: JsonObject?): DeezerPublicAlbum? = json?.let {
            DeezerPublicAlbum(
                id = it.optString("id"),
                title = it.optString("title"),
                link = it.optString("link"),
                coverMedium = it.optString("cover_medium"),
                coverXl = it.optString("cover_xl"),
                explicitLyrics = it.optBoolean("explicit_lyrics"),
                position = it.optInt("position"),
                artist = DeezerPublicArtist.fromJson(it.optObject("artist")),
            )
        }
    }
}

data class DeezerPublicTrack(
    val id: String? = null,
    val title: String? = null,
    val link: String? = null,
    /** Raw numeric API value; units are not treated as verified seconds. */
    val durationValue: Int? = null,
    val explicitLyrics: Boolean? = null,
    val position: Int? = null,
    val artist: DeezerPublicArtist? = null,
    val album: DeezerPublicAlbum? = null,
) {
    companion object {
        fun fromJson(json: JsonObject?): DeezerPublicTrack? = json?.let {
            DeezerPublicTrack(
                id = it.optString("id"),
                title = it.optString("title"),
                link = it.optString("link"),
                durationValue = it.optInt("duration"),
                explicitLyrics = it.optBoolean("explicit_lyrics"),
                position = it.optInt("position"),
                artist = DeezerPublicArtist.fromJson(it.optObject("artist")),
                album = DeezerPublicAlbum.fromJson(it.optObject("album")),
            )
        }
    }
}

data class DeezerPublicPodcast(
    val id: String? = null,
    val title: String? = null,
    val link: String? = null,
    val available: Boolean? = null,
    val fans: Int? = null,
    val pictureMedium: String? = null,
    val pictureXl: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject?): DeezerPublicPodcast? = json?.let {
            DeezerPublicPodcast(
                id = it.optString("id"),
                title = it.optString("title"),
                link = it.optString("link"),
                available = it.optBoolean("available"),
                fans = it.optInt("fans"),
                pictureMedium = it.optString("picture_medium"),
                pictureXl = it.optString("picture_xl"),
            )
        }
    }
}

data class DeezerPublicGenre(
    val id: String? = null,
    val name: String? = null,
    val pictureMedium: String? = null,
    val pictureXl: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject?): DeezerPublicGenre? = json?.let {
            DeezerPublicGenre(
                id = it.optString("id"),
                name = it.optString("name"),
                pictureMedium = it.optString("picture_medium"),
                pictureXl = it.optString("picture_xl"),
            )
        }
    }
}

data class DeezerPublicExplore(
    val tracks: List<DeezerPublicTrack> = emptyList(),
    val albums: List<DeezerPublicAlbum> = emptyList(),
    val podcasts: List<DeezerPublicPodcast> = emptyList(),
    val genres: List<DeezerPublicGenre> = emptyList(),
) {
    companion object {
        fun fromResponses(
            tracks: JsonObject,
            albums: JsonObject,
            podcasts: JsonObject,
            genres: JsonObject,
        ) = DeezerPublicExplore(
            tracks = tracks.objects("data").mapNotNull { DeezerPublicTrack.fromJson(it) },
            albums = albums.objects("data").mapNotNull { DeezerPublicAlbum.fromJson(it) },
            podcasts = podcasts.objects("data").mapNotNull { DeezerPublicPodcast.fromJson(it) },
            genres = genres.objects("data").mapNotNull { DeezerPublicGenre.fromJson(it) },
        )
    }
}
