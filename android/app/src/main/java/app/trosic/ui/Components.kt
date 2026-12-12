package app.trosic.ui

/**
 * What the player and the mini player show, read from the media item so it survives a reload.
 *
 * This file used to also hold CoverArt, Tile, CompactFeedTile, TrackRow, ResultRow and MiniPlayer,
 * the first generation of native composables. Every one of them was unreferenced: the design
 * screens draw through TrosicCard, TrosicTrackRow, DesignCoverImage and TrosicMiniPlayer instead.
 * They are deleted rather than left as a second, drifting copy of the same widgets - the whole
 * reason the screens were rewritten is that a parallel set of components disagreed with them.
 * The model stays because PlayerState and the screens do use it.
 */
data class NowPlaying(
    val trackId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val coverUrl: String? = null,
)
