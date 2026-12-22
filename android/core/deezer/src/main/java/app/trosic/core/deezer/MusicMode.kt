package app.trosic.core.deezer

/** The selected catalog policy. Authentication and Android connectivity are deliberately separate. */
enum class MusicMode {
    /** Deezer's online catalog and streams only. */
    ONLINE,

    /** Device files and pinned Deezer downloads; never resolve a Deezer stream over the network. */
    LOCAL_MUSIC,

    /** Both local sources and Deezer's online catalog are available. */
    HYBRID,

    ;

    val allowsDeezerMusicNetwork: Boolean
        get() = this != LOCAL_MUSIC

    /** Local Music presents only device-owned library surfaces, not the Deezer tab pages. */
    val isLocalOnly: Boolean
        get() = this == LOCAL_MUSIC

    val includesLocalMusic: Boolean
        get() = this != ONLINE

    val displayName: String
        get() = when (this) {
            ONLINE -> "Online · Deezer"
            LOCAL_MUSIC -> "Local Music"
            HYBRID -> "Hybrid"
        }

    companion object {
        /** Existing installs retain their current broad access until they choose a mode. */
        val DEFAULT: MusicMode = HYBRID
    }
}
