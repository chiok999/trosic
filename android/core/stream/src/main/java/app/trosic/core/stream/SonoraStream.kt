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
        "connection timed out", "connect timeout", "network is unreachable", "network is down",
        "host is unreachable", "no route to host", "dns error", "failed to lookup address",
        "name resolution", "no such host", "unable to resolve host", "enetunreach",
        "econnrefused", "econnreset", "econnaborted", "offline",
    )
    private val SLOW = listOf("timed out", "timeout", "deadline has elapsed")
    private val BUSY = listOf(
        "too many requests", "rate limit", "rate-limit", "ratelimit",
        "service unavailable", "gateway is busy",
    )
    private val URL_PATTERN = Regex("""https?://[^\s,;)"']+""")
}

enum class StreamFailure { EXPIRED, PASSING, FINAL }

data class ContentRange(val start: Long, val end: Long, val total: Long?)
