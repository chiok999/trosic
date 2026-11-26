package app.trosic.youtube

import android.content.Context

/**
 * The process-wide anonymous YouTube Music route: the object P6 never had.
 *
 * ## Why this type exists
 *
 * Every piece of this route has been built and tested - catalogue, resolver, minter - and
 * until now nothing in the app ever constructed any of it. A working component no code path
 * reaches is a library, not a feature. This is what the UI holds.
 *
 * ## Lifecycle is explicit, deliberately
 *
 * The minter owns a bound service and a WebView in a second process. A lazily-created global
 * that whoever asks first brings into being has no owner, and nothing releases it - which for
 * this route means a Chromium renderer stays resident for the life of the app. So [close] is a
 * real operation and this class is responsible for calling it, from a background scope rather
 * than a lifecycle callback that must return quickly.
 *
 * ## What it does not do
 *
 * No player, no session, no UI. It turns a video id into a [YtStreamSpec] and nothing else.
 * Keeping it that narrow is what makes it testable without a device, and what lets the
 * YouTube route live alongside the Deezer one without either knowing about the other.
 */
class YouTubeMusicRoute private constructor(
    private val music: YouTubeMusic,
) : AutoCloseable {

    /** True when a minter is wired in - the difference between playing and being refused. */
    val hasAttestation: Boolean
        get() = music.hasTokenProvider

    /** The resolver, for callers that walk a queue themselves. */
    val resolver: YtStreamResolver
        get() = music.streamResolver

    /**
     * The catalogue, for the browse screen.
     *
     * Exposed here rather than letting callers reach through to the underlying [YouTubeMusic],
     * because [music] is private for a reason: this class is the route's surface, and everything a
     * caller needs should be visible on it. Reaching through would also make the browse screen
     * depend on `YouTubeMusic`, which owns the minter's lifecycle.
     */
    val catalog: YtCatalog
        get() = music.catalog

    /**
     * Turns a video id into a playable stream: URL, headers, expiry, and how to fetch it.
     *
     * This is the whole server-side requirement for P6. Everything else is player plumbing.
     */
    suspend fun resolve(videoId: String): YtStreamSpec = music.streamResolver.resolve(videoId)

    /**
     * Warms the extractor's caches and starts the minter's process.
     *
     * Worth calling when the user opens a YouTube search rather than on a play tap: the first
     * mint starts a process, creates a WebView and fetches a BotGuard challenge, and that delay
     * is far less annoying before a tap than after one.
     */
    fun prewarm() = music.prewarm()

    override fun close() = music.close()

    companion object {
        /**
         * The real route.
         *
         * Returns null rather than throwing when the client cannot be built: a phone that
         * cannot host a WebView should lose the YouTube route and keep Deezer, not fail to
         * start. The Deezer path is the one that already works for existing users, and no new
         * route gets to break it by failing at construction.
         */
        fun create(context: Context): YouTubeMusicRoute? =
            runCatching { YouTubeMusicRoute(YouTubeMusic.create(context.applicationContext)) }
                .getOrNull()

        /**
         * A route with no minter.
         *
         * Not a production fallback - it is the configuration P4 measured, and it keeps
         * reporting the token-free baseline honestly. In this mode extraction is refused with
         * `PO-token provider unavailable`, which is what a JVM test should see.
         */
        fun createWithoutAttestation(): YouTubeMusicRoute =
            YouTubeMusicRoute(YouTubeMusic.createWithoutAttestation())
    }
}
