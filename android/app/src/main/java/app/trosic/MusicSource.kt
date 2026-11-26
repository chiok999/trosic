package app.trosic

import app.trosic.core.deezer.SettingsFile

/**
 * Which catalogue the app is browsing.
 *
 * ## Why this is not a `Boolean`
 *
 * A boolean would be called `useYouTube` and would make one route the default and the other a
 * modifier. That reads wrong in the code and, more importantly, it decides something the product
 * has not decided: neither route is the real one with an alternative attached. Two named values
 * make every call site say which route it means.
 *
 * ## Neither route knows about the other
 *
 * This enum is the only place both names appear. `PlaybackService` dispatches by URI scheme and
 * `BrowsePresenter` does not know YouTube exists, so a third source later is a new value here plus
 * a new screen - not an edit to either existing route. That is the property the whole integration
 * has been built around: adding a route must not be able to break the one that already plays.
 */
enum class MusicSource {
    /** The Deezer route: account-based, the one that has always worked. */
    DEEZER,

    /**
     * The anonymous YouTube Music route.
     *
     * Not always available. A build that cannot construct the InnerTube client, or a phone that
     * cannot host the minter's WebView, has no YouTube route - and in that case this value must
     * not be selectable, because selecting it would leave the user on a screen that cannot load
     * anything. [availableIn] is how the settings screen knows.
     */
    YOUTUBE,
    ;

    companion object {

        /**
         * Reads the stored choice, falling back to Deezer.
         *
         * An unrecognised or missing value is Deezer deliberately: it is the route that works on
         * every install, including every install upgraded from the Flutter build, which has no
         * value at all. A parse failure here must never leave the app on neither route.
         */
        fun from(json: String?): MusicSource {
            val stored = SettingsFile.musicSource(json)
            return entries.firstOrNull { it.name == stored } ?: DEEZER
        }

        /**
         * The routes this build can actually offer.
         *
         * [youTubeAvailable] is false when the InnerTube client could not be built. Returning only
         * what works means the settings screen cannot offer a choice that leads to an empty app,
         * which is a failure mode that looks like a bug in the other route.
         */
        fun availableIn(youTubeAvailable: Boolean): List<MusicSource> =
            if (youTubeAvailable) entries.toList() else listOf(DEEZER)
    }
}
