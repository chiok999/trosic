package app.trosic.core.stream

/**
 * The media-transport constants scraped from Sonora's `ranged.rs`, `client.rs` and `trouble.rs`.
 *
 * These are not guesses. They are the reason one dropped CDN range or one expired signed URL is
 * invisible in Sonora instead of becoming a skip. Kept here, in a pure JVM module, so both the
 * localhost proxy and media3's loader use exactly the same numbers and they are covered by
 * unit tests.
 */
object SonoraStream {
    /** How long one stream keeps being asked for, measured from its *first* failure. */
    const val RETRY_WINDOW_MS = 45_000L

    /** First retry wait; it doubles up to [LONGEST_WAIT_MS]. */
    const val FIRST_WAIT_MS = 500L

    /** Cap on one retry wait. */
    const val LONGEST_WAIT_MS = 8_000L

    /** Fresh signed URLs asked for when the CDN refuses the one held. */
    const val RENEWALS = 3

    /** Media connect and stall timeouts, deliberately shorter than the API client's. */
    const val MEDIA_CONNECT_MS = 5_000
    const val MEDIA_STALL_MS = 8_000

    /** Deezer's striped encryption: 2048-byte blocks, every third one encrypted. */
    const val BLOCK_BYTES = 2048
    const val STRIPE = 3

    /** Public API pacing and busy backoff, from Sonora's `client.rs`. */
    const val PUBLIC_API_PACE_MS = 110L
    const val PUBLIC_API_RETRIES = 3
    const val PUBLIC_API_BACKOFF_MS = 1_000L

    @JvmStatic
    fun retryDelayMs(errorIndex: Int): Long {
        val shift = errorIndex.coerceIn(0, 30)
        return minOf(FIRST_WAIT_MS shl shift, LONGEST_WAIT_MS)
    }

    @JvmStatic
    fun windowExpired(startNanos: Long, nowNanos: Long): Boolean =
        nowNanos - startNanos >= RETRY_WINDOW_MS * 1_000_000L

    /**
     * Sonora's `Failure::check`. A refused URL is renewable, a busy or broken wire is passing,
     * everything else is final - asking again cannot change the answer.
     */
    @JvmStatic
    fun classifyStatus(status: Int): StreamFailure =
        when (status) {
            403, 410 -> StreamFailure.EXPIRED
            408, 429 -> StreamFailure.PASSING
            in 500..599 -> StreamFailure.PASSING
            else -> StreamFailure.FINAL
        }

    /**
     * Sonora's `trouble.rs`, flattened to one lowercased line like the Rust classifier receives.
     * Network loss and "busy" are worth retrying; a final refusal is not.
     */
    @JvmStatic
    fun classifyMessage(message: String?): StreamFailure {
        val text = message.orEmpty().lowercase()
        if (LOST.any { text.contains(it) } ||
            SLOW.any { text.contains(it) } || BUSY.any { text.contains(it) }) {
            return StreamFailure.PASSING
        }
        return StreamFailure.FINAL
    }

    /**
     * The same list, answering the question the *queue* asks rather than the one the retry loop
     * asks: is this failure about the track, or about the connection?
     *
     * [classifyMessage] collapses everything retryable into `PASSING`, which is all the byte
     * ladder needs. The queue needs more: a track that will not decode must eventually be
     * skipped, while a phone in a tunnel must never be. Sonora splits those in `trouble.rs`
     * (`offline()` / `timed_out()` / `busy()`) and holds the queue for all of them.
     *
     * The `LOST`/`SLOW`/`BUSY` order matters and follows Sonora: a reset is offline even when the
     * same message also says "timed out".
     */
    @JvmStatic
    fun trouble(message: String?): StreamTrouble = trouble(message, responseCode = null)

    /**
     * Classifies a failure using the HTTP status when there is one, because a 403 or 429 says
     * more than any exception text does.
     */
    @JvmStatic
    fun trouble(message: String?, responseCode: Int?): StreamTrouble {
        val text = message.orEmpty().lowercase()
        // 403/410 is a dead signature and 429/5xx is load shedding: both are the provider talking,
        // not the recording. A 404 or a 416 is the track itself and stays [StreamTrouble.TRACK].
        //
        // Written as comparisons rather than `when (responseCode) { in 500..599 -> }` because the
        // subject is nullable and an `in` branch needs a non-null `Int`.
        val code = responseCode ?: 0
        if (code in 500..599 || code == 408 || code == 429) return StreamTrouble.BUSY
        if (code == 403 || code == 410) return StreamTrouble.EXPIRED
        if (LOST.any { text.contains(it) }) return StreamTrouble.OFFLINE
        if (SLOW.any { text.contains(it) }) return StreamTrouble.SLOW
        if (BUSY.any { text.contains(it) }) return StreamTrouble.BUSY
        if (BLOCKED.any { text.contains(it) }) return StreamTrouble.BLOCKED
        // The provider is refusing this URL, not failing to serve a file: "cdn refused the stream
        // with 403" arrives here *without* a response code whenever the exception chain loses it,
        // and without this line that read as a dead track and skipped the song.
        if (REFUSED.any { text.contains(it) }) return StreamTrouble.EXPIRED
        // A stalled fetch has no timeout text at all - the bytes simply stop arriving - because
        // the data source aborts on its own idle counter. Reading that as a track fault is what
        // made a wifi/data handover skip the current song while the recording was perfectly fine.
        if (STALLED.any { text.contains(it) }) return StreamTrouble.SLOW
        return StreamTrouble.TRACK
    }

    /**
     * Signed CDN URLs are credentials. Sonora strips them from errors before logging; so do we.
     * This keeps a token out of logcat, crash reports and notification text.
     */
    @JvmStatic
    fun withoutUrl(message: String?): String {
        if (message.isNullOrEmpty()) return "unknown error"
        return URL_PATTERN.replace(message, "<url>")
    }

    /** Parses a byte range with either a known total or an unknown one. */
    @JvmStatic
    fun contentRange(header: String?): ContentRange? {
        val value = header?.trim()?.takeIf { it.startsWith("bytes ", ignoreCase = true) }
            ?: return null
        val spec = value.substring(6).trim()
        val slash = spec.indexOf('/')
        if (slash < 0) return null
        val bounds = spec.substring(0, slash).split('-')
        if (bounds.size != 2) return null
        val start = bounds[0].trim().toLongOrNull() ?: return null
        val end = bounds[1].trim().toLongOrNull() ?: return null
        if (start < 0 || end < start) return null
        val sizeText = spec.substring(slash + 1).trim()
        val total = if (sizeText == "*") null else sizeText.toLongOrNull() ?: return null
        return ContentRange(start, end, total)
    }

    private val LOST = listOf(
        "connection refused", "connection reset", "connection closed", "connection aborted",
        // Android and the Linux socket layer phrase a dead connection as "abort" and "broken
        // pipe", not "aborted" and "closed". Without these, a dropped mobile connection read as
        // a track fault and the queue skipped - which is exactly the bug this list prevents.
        "connection abort", "broken pipe", "socket closed", "software caused connection abort",
        "connection timed out", "connect timeout", "network is unreachable", "network is down",
        "network unreachable", "host is unreachable", "no route to host", "dns error",
        "failed to lookup address", "name resolution", "no such host", "unable to resolve host",
        "no address associated with hostname", "enetunreach", "ehostunreach",
        "econnrefused", "econnreset", "econnaborted", "offline",
    )
    private val SLOW = listOf("timed out", "timeout", "deadline has elapsed", "etimedout")
    private val BUSY = listOf(
        "too many requests", "rate limit", "rate-limit", "ratelimit",
        "service unavailable", "gateway is busy", "bad gateway", "gateway timeout",
        "temporarily unavailable", "internal server error",
    )
    private val BLOCKED = listOf("refuses requests from this network")

    /**
     * The provider declining to honour a signed URL. [EXPIRED] is the right verdict even when the
     * refusal is a 403 the exception chain forgot: the URL is renewable, the recording is not
     * broken, and only the queue policy decides how often to renew.
     */
    private val REFUSED = listOf(
        "cdn refused the stream", "keeps refusing the signed url", "refusing the signed url",
    )

    /**
     * No bytes arriving and no OS timeout to name it. Deliberately *not* in [LOST]: there is no
     * evidence the connection died, only that this transfer stopped, so the track is re-opened
     * rather than the queue held - and either way it is never a skip.
     */
    private val STALLED = listOf("stream stalled", "stalled")
    private val URL_PATTERN = Regex("""https?://[^\s,;)"']+""")
}

enum class StreamFailure { EXPIRED, PASSING, FINAL }

/**
 * What a failure says about the *track*, as opposed to the connection. Sonora's `trouble.rs`
 * exists to make exactly this distinction: only [TRACK] is a reason to leave a song behind.
 */
enum class StreamTrouble {
    /** The network is gone: no route, DNS, connection reset, offline. Hold the queue. */
    OFFLINE,

    /** The provider or the wire was slow. Hold and re-attempt; it is not the recording's fault. */
    SLOW,

    /** Load shedding, quota or a very busy CDN (408/429/5xx). Hold and re-attempt. */
    BUSY,

    /** The provider refuses this network entirely. Holding is the only honest option. */
    BLOCKED,

    /** A dead signed URL. Renewable, so never a reason to skip. */
    EXPIRED,

    /** The track itself: a 404, an undecodable stream, a final refusal. This one may be skipped. */
    TRACK,
}

data class ContentRange(val start: Long, val end: Long, val total: Long?)
