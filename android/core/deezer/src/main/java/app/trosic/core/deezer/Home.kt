package app.trosic.core.deezer

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * The home screen and the channel pages, ported from `lib/api/definitions.dart`.
 *
 * `page.get` returns a list of sections, each a layout hint plus a list of typed items, and it
 * is the only endpoint in the app whose shape is chosen by what the client says it supports -
 * see the `SUPPORT` map in [DeezerApi.homePage]. Ask for a layout the app cannot draw and
 * Deezer still sends it, so unknown layouts and unknown item types are dropped here, which is
 * what makes the screen safe to render without a `default:` branch per widget.
 */

enum class HomePageItemType { FLOW, SMARTTRACKLIST, PLAYLIST, ARTIST, CHANNEL, ALBUM, SHOW }

enum class HomePageSectionLayout { ROW, GRID }

data class SmartTrackList(
    val id: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val trackCount: Int? = null,
    val tracks: List<Track> = emptyList(),
    val cover: ImageDetails? = null,
    val flowType: String? = null,
) {
    companion object {
        fun fromPrivateJson(json: JsonObject?, songsJson: JsonObject? = null): SmartTrackList = SmartTrackList(
            id = json?.optString("SMARTTRACKLIST_ID"),
            title = json?.optString("TITLE"),
            subtitle = json?.optString("SUBTITLE"),
            description = json?.optString("DESCRIPTION"),
            trackCount = json?.optInt("NB_SONG") ?: songsJson?.optInt("total"),
            tracks = songsJson?.objects("data")?.map { Track.fromPrivateJson(it) } ?: emptyList(),
            cover = ImageDetails.fromPrivateJson(json?.optObject("COVER")),
        )
    }
}

data class DeezerFlow(
    val id: String? = null,
    val title: String? = null,
    val target: String? = null,
    val cover: ImageDetails? = null,
) {
    companion object {
        fun fromPrivateJson(json: JsonObject?): DeezerFlow = DeezerFlow(
            id = json?.optString("id"),
            title = json?.optString("title"),
            cover = ImageDetails.fromPrivateJson(json?.firstObject("pictures")),
            target = json?.optString("target")?.removePrefix("/"),
        )
    }
}

data class DeezerChannel(
    val id: String? = null,
    val title: String? = null,
    val target: String? = null,
    val logo: String? = null,
    /** ARGB, as Flutter's `Color.value` stored it. Null only if the hex was not parseable. */
    val backgroundColor: Int? = null,
    val backgroundImage: ImageDetails? = null,
    val logoImage: LogoDetails? = null,
) {
    companion object {
        fun fromPrivateJson(json: JsonObject?): DeezerChannel = DeezerChannel(
            id = json?.optString("id"),
            title = json?.optString("title"),
            logo = json?.optString("data", "logo"),
            // "#1a2b3c" -> 0xFF1A2B3C: Deezer sends RRGGBB, Flutter wanted AARRGGBB.
            backgroundColor = argbFromHex(json?.optString("background_color") ?: "#000000"),
            target = json?.optString("target")?.removePrefix("/"),
            backgroundImage = ImageDetails.fromPrivateJson(json?.firstObject("pictures")),
            logoImage = LogoDetails.fromPrivateJson(json?.optObject("logo_image")),
        )

        private fun argbFromHex(value: String): Int? {
            val hex = value.removePrefix("#")
            val withAlpha = if (hex.length == 6) "FF$hex" else hex
            return withAlpha.toLongOrNull(16)?.toInt()
        }
    }
}

/** One tile on the home screen. Exactly one of the fields is non-null, per [type]. */
data class HomePageItem(
    val type: HomePageItemType,
    val flow: DeezerFlow? = null,
    val smartTrackList: SmartTrackList? = null,
    val playlist: Playlist? = null,
    val artist: Artist? = null,
    val channel: DeezerChannel? = null,
    val album: Album? = null,
    val show: Show? = null,
) {
    /** The title to show, whichever kind of item this is. */
    val title: String?
        get() = flow?.title ?: smartTrackList?.title ?: playlist?.title ?: artist?.name ?:
            channel?.title ?: album?.title ?: show?.name

    val subtitle: String?
        get() = smartTrackList?.subtitle ?: playlist?.description ?: album?.artistString ?: channel?.target

    val imageUrl: String?
        get() = flow?.cover?.full ?: smartTrackList?.cover?.full ?: playlist?.image?.full ?:
            artist?.picture?.full ?: channel?.backgroundImage?.full ?: album?.art?.full ?: show?.art?.full

    companion object {
        /** Null for a type this app does not draw (`track`, `user`, `radio`, `video-link`). */
        fun fromPrivateJson(json: JsonObject?): HomePageItem? {
            if (json == null) return null
            val data = json.optObject("data")
            return when (json.optString("type")) {
                "flow" -> HomePageItem(HomePageItemType.FLOW, flow = DeezerFlow.fromPrivateJson(json))
                "smarttracklist" -> HomePageItem(HomePageItemType.SMARTTRACKLIST, smartTrackList = SmartTrackList.fromPrivateJson(data))
                "playlist" -> data?.let { HomePageItem(HomePageItemType.PLAYLIST, playlist = Playlist.fromPrivateJson(it)) }
                "artist" -> data?.let { HomePageItem(HomePageItemType.ARTIST, artist = Artist.fromPrivateJson(it)) }
                "channel" -> HomePageItem(HomePageItemType.CHANNEL, channel = DeezerChannel.fromPrivateJson(json))
                "album" -> data?.let { HomePageItem(HomePageItemType.ALBUM, album = Album.fromPrivateJson(it)) }
                "show" -> data?.let { HomePageItem(HomePageItemType.SHOW, show = Show.fromPrivateJson(it)) }
                else -> null
            }
        }
    }
}

data class HomePageSection(
    val title: String? = null,
    val layout: HomePageSectionLayout,
    /** Where to fetch the rest of this row; paired with [hasMore]. */
    val pagePath: String? = null,
    val hasMore: Boolean = false,
    val items: List<HomePageItem> = emptyList(),
) {
    companion object {
        /** Null for a layout this app does not draw, including `ads`. */
        fun fromPrivateJson(json: JsonObject?): HomePageSection? {
            if (json == null) return null
            val layout = when (json.optString("layout")) {
                "horizontal-grid", "filterable-grid" -> HomePageSectionLayout.ROW
                "grid" -> HomePageSectionLayout.GRID
                else -> return null
            }
            return HomePageSection(
                title = json.optString("title") ?: "",
                layout = layout,
                pagePath = json.optString("target"),
                hasMore = json.optBoolean("hasMoreItems") ?: false,
                items = json.objects("items").mapNotNull { HomePageItem.fromPrivateJson(it) },
            )
        }
    }
}

data class HomePage(val sections: List<HomePageSection> = emptyList()) {
    companion object {
        fun fromPrivateJson(json: JsonElement?): HomePage = HomePage(
            sections = json.objects("sections").mapNotNull { HomePageSection.fromPrivateJson(it) },
        )
    }
}
