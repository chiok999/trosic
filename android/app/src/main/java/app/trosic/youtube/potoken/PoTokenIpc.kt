package app.trosic.youtube.potoken

/**
 * The wire contract between the app process and the token process.
 *
 * The names are plain strings because that is what crosses a [android.os.Bundle] between
 * processes; keeping them in one object means the two sides cannot drift apart silently.
 *
 * ## Why a separate process at all
 *
 * Chromium cannot be unloaded from a process once it is initialised - the WebView's renderer
 * keeps roughly 130 MB resident even after the view is destroyed. For an app whose whole point
 * is playing music for an hour, that is a real cost on a low-end phone. So the minter lives in
 * a bound-only `:potoken` process and kills that process when the binding goes away, which is
 * the only reliable way to give the memory back.
 */
internal object PoTokenIpc {
    const val MINT = 1
    const val VIDEO_ID = "videoId"
    const val VISITOR_DATA = "visitorData"
    const val COOKIE = "cookie"
    const val PLAYER_TOKEN = "playerRequestToken"
    const val VIDEO_TOKEN = "streamingDataToken"
    const val EXPIRES_AT = "expiresAtMs"
}
