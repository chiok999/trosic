package app.trosic.core.deezer

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Deezer's home and channel pages are a server-authored feed: the response chooses both the
 * section layout and the item type. Keep the item payloads that the API advertises instead of
 * silently dropping whole rows when Deezer adds a layout or card type.
 */

enum class HomePageItemType {
    FLOW,
    SMARTTRACKLIST,
    PLAYLIST,
    ARTIST,
    CHANNEL,
    ALBUM,
    SHOW,
    RADIO,
    TRACK,
    USER,
    VIDEO_LINK,
    OTHER,
}

enum class HomePageSectionLayout { ROW, GRID, HORIZONTAL_GRID, LARGE_CARD, HIGHLIGHT }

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
        fun fromPrivateJson(json: JsonObject?, data: JsonObject? = null): DeezerFlow = DeezerFlow(
            id = firstNonBlank(
                json?.optString("id"), data?.optString("id"),
                json?.optString("config_id"), data?.optString("config_id"),
                json?.optString("FLOW_ID"), data?.optString("FLOW_ID"),
            ),
            title = firstNonBlank(json?.optString("title"), data?.optString("title"), data?.optString("TITLE")),
            cover = ImageDetails.fromPrivateJson(json?.firstObject("pictures") ?: data?.firstObject("pictures")),
            target = firstNonBlank(json?.optString("target"), data?.optString("target"))?.removePrefix("/"),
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

/** One item in a home or channel feed. Known types get typed data; unfamiliar cards retain display metadata. */
data class HomePageItem(
    val type: HomePageItemType,
    val flow: DeezerFlow? = null,
    val smartTrackList: SmartTrackList? = null,
    val playlist: Playlist? = null,
    val artist: Artist? = null,
    val channel: DeezerChannel? = null,
    val album: Album? = null,
    val show: Show? = null,
    val track: Track? = null,
    val rawTitle: String? = null,
    val rawSubtitle: String? = null,
    val rawImageUrl: String? = null,
    val target: String? = null,
    val rawType: String? = null,
) {
    /** The title to show, whichever kind of item this is. */
    val title: String?
        get() = firstNonBlank(
            flow?.title, smartTrackList?.title, playlist?.title, artist?.name,
            channel?.title, album?.title, show?.name, track?.title, rawTitle,
        )

    val subtitle: String?
        get() = firstNonBlank(
            smartTrackList?.subtitle, smartTrackList?.description,
            playlist?.description, album?.artistString, track?.artistString,
            rawSubtitle, playlist?.user?.name, show?.description,
            artist?.fansString?.takeIf { it.isNotBlank() }?.let { "$it fans" },
        )

    val imageUrl: String?
        get() = firstNonBlank(
            flow?.cover?.full, smartTrackList?.cover?.full, playlist?.image?.full,
            artist?.picture?.full, channel?.backgroundImage?.full, album?.art?.full,
            show?.art?.full, track?.albumArt?.full, rawImageUrl,
        )

    /** Cards without a route or a playable item stay visible but are not presented as tappable. */
    val isOpenable: Boolean
        get() = when (type) {
            HomePageItemType.FLOW -> flow != null
            HomePageItemType.SMARTTRACKLIST -> smartTrackList?.let {
                !it.id.isNullOrBlank() || it.tracks.isNotEmpty()
            } == true
            HomePageItemType.PLAYLIST -> !playlist?.id.isNullOrBlank()
            HomePageItemType.ARTIST -> !artist?.id.isNullOrBlank()
            HomePageItemType.CHANNEL -> !channel?.target.isNullOrBlank() || !target.isNullOrBlank()
            HomePageItemType.ALBUM -> !album?.id.isNullOrBlank()
            HomePageItemType.SHOW -> !show?.id.isNullOrBlank()
            HomePageItemType.TRACK -> !track?.id.isNullOrBlank()
            HomePageItemType.RADIO, HomePageItemType.USER, HomePageItemType.VIDEO_LINK,
            HomePageItemType.OTHER -> !target.isNullOrBlank()
        }

    companion object {
        /**
         * Decode every item type requested in [DeezerApi.page]. Keep a generic display card for
         * future types too, provided Deezer gave it something useful to show.
         */
        fun fromPrivateJson(json: JsonObject?): HomePageItem? {
            if (json == null) return null
            val data = json.optObject("data")
            val rawType = json.optString("type")?.lowercase().orEmpty()
            val title = firstNonBlank(
                json.optString("title"), data?.optString("title"),
                json.optString("TITLE"), data?.optString("TITLE"),
                data?.optString("name"), data?.optString("BLOG_NAME"),
            )
            val subtitle = firstNonBlank(
                json.optString("subtitle"), data?.optString("subtitle"),
                json.optString("SUBTITLE"), data?.optString("SUBTITLE"),
                data?.optString("description"), data?.optString("DESCRIPTION"),
                data?.optString("ART_NAME")?.takeUnless { rawType == "artist" },
            )
            val target = firstNonBlank(
                json.optString("target"), data?.optString("target"),
                json.optString("url"), data?.optString("url"),
                json.optString("link"), data?.optString("link"),
            )?.removePrefix("/")
            val imageUrl = itemImageUrl(json, data, rawType)

            return when (rawType) {
                "flow" -> HomePageItem(
                    HomePageItemType.FLOW,
                    flow = DeezerFlow.fromPrivateJson(json, data),
                    rawTitle = title,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                "smarttracklist" -> HomePageItem(
                    HomePageItemType.SMARTTRACKLIST,
                    smartTrackList = SmartTrackList.fromPrivateJson(data ?: json),
                    rawTitle = title,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                "playlist" -> (data ?: json).let {
                    HomePageItem(
                        HomePageItemType.PLAYLIST,
                        playlist = Playlist.fromPrivateJson(it),
                        rawTitle = title,
                        rawSubtitle = subtitle,
                        rawImageUrl = imageUrl,
                        target = target,
                        rawType = rawType,
                    )
                }
                "artist" -> (data ?: json).let {
                    HomePageItem(
                        HomePageItemType.ARTIST,
                        artist = Artist.fromPrivateJson(it),
                        rawTitle = title,
                        rawSubtitle = subtitle,
                        rawImageUrl = imageUrl,
                        target = target,
                        rawType = rawType,
                    )
                }
                "channel" -> HomePageItem(
                    HomePageItemType.CHANNEL,
                    channel = DeezerChannel.fromPrivateJson(json),
                    rawTitle = title,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                "album" -> (data ?: json).let {
                    HomePageItem(
                        HomePageItemType.ALBUM,
                        album = Album.fromPrivateJson(it),
                        rawTitle = title,
                        rawSubtitle = subtitle,
                        rawImageUrl = imageUrl,
                        target = target,
                        rawType = rawType,
                    )
                }
                "show" -> (data ?: json).let {
                    HomePageItem(
                        HomePageItemType.SHOW,
                        show = Show.fromPrivateJson(it),
                        rawTitle = title,
                        rawSubtitle = subtitle,
                        rawImageUrl = imageUrl,
                        target = target,
                        rawType = rawType,
                    )
                }
                "track" -> (data ?: json).let {
                    HomePageItem(
                        HomePageItemType.TRACK,
                        track = Track.fromPrivateJson(it),
                        rawTitle = title,
                        rawSubtitle = subtitle,
                        rawImageUrl = imageUrl,
                        target = target,
                        rawType = rawType,
                    )
                }
                "radio" -> HomePageItem(
                    HomePageItemType.RADIO,
                    rawTitle = title,
                    rawSubtitle = subtitle,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                "user" -> HomePageItem(
                    HomePageItemType.USER,
                    rawTitle = title,
                    rawSubtitle = subtitle,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                "video-link", "videolink" -> HomePageItem(
                    HomePageItemType.VIDEO_LINK,
                    rawTitle = title,
                    rawSubtitle = subtitle,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType,
                )
                else -> HomePageItem(
                    HomePageItemType.OTHER,
                    rawTitle = title,
                    rawSubtitle = subtitle,
                    rawImageUrl = imageUrl,
                    target = target,
                    rawType = rawType.takeIf { it.isNotBlank() },
                ).takeIf { !title.isNullOrBlank() || !imageUrl.isNullOrBlank() }
            }
        }
    }
}

private fun itemImageUrl(json: JsonObject, data: JsonObject?, type: String): String? {
    val imageObject = json.optObject("image") ?: data?.optObject("image")
        ?: json.optObject("picture") ?: data?.optObject("picture")
    val picture = json.firstObject("pictures") ?: data?.firstObject("pictures")
    val fromObject = ImageDetails.fromPrivateJson(imageObject ?: picture, type = type.ifBlank { "misc" })?.full
    if (!fromObject.isNullOrBlank()) return fromObject

    val candidate = firstNonBlank(
        json.optString("image_url"), data?.optString("image_url"),
        json.optString("IMAGE_URL"), data?.optString("IMAGE_URL"),
        json.optString("picture_url"), data?.optString("picture_url"),
        json.optString("image"), data?.optString("image"),
        json.optString("picture"), data?.optString("picture"),
        json.optString("PICTURE_MD5"), data?.optString("PICTURE_MD5"),
        json.optString("USER_PICTURE"), data?.optString("USER_PICTURE"),
        json.optString("RADIO_PICTURE"), data?.optString("RADIO_PICTURE"),
    ) ?: return null

    if (candidate.startsWith("https://", ignoreCase = true) || candidate.startsWith("http://", ignoreCase = true)) {
        return candidate
    }
    if (candidate.startsWith("{") || candidate.startsWith("[")) return null
    return ImageDetails.fromPrivateHash(candidate, type = type.ifBlank { "misc" }).full
}

private fun firstNonBlank(vararg values: String?): String? = values.firstOrNull { !it.isNullOrBlank() }

data class HomePageSection(
    val title: String? = null,
    val layout: HomePageSectionLayout,
    val subtitle: String? = null,
    /** Where to fetch the rest of this row; paired with [hasMore]. */
    val pagePath: String? = null,
    val hasMore: Boolean = false,
    val items: List<HomePageItem> = emptyList(),
    /** Deezer can filter a Flow grid by mood; its options are represented by the flow items. */
    val filterable: Boolean = false,
) {
    companion object {
        /** Ads are intentionally skipped; every content layout is mapped to a native presentation. */
        fun fromPrivateJson(json: JsonObject?): HomePageSection? {
            if (json == null) return null
            val sourceLayout = json.optString("layout")?.lowercase().orEmpty()
            if (sourceLayout == "ads") return null
            val layout = when (sourceLayout) {
                "grid" -> HomePageSectionLayout.GRID
                "horizontal-grid" -> HomePageSectionLayout.HORIZONTAL_GRID
                "large-card" -> HomePageSectionLayout.LARGE_CARD
                "item-highlight" -> HomePageSectionLayout.HIGHLIGHT
                else -> HomePageSectionLayout.ROW
            }
            return HomePageSection(
                title = json.optString("title") ?: "",
                layout = layout,
                subtitle = firstNonBlank(json.optString("subtitle"), json.optString("description")),
                pagePath = json.optString("target"),
                hasMore = json.optBoolean("hasMoreItems") ?: false,
                items = json.objects("items").mapNotNull { HomePageItem.fromPrivateJson(it) },
                filterable = sourceLayout == "filterable-grid",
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
