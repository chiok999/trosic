package app.trosic.youtube

/**
 * The headers a YouTube media request must carry, and the one it must not.
 *
 * ## Why this type exists
 *
 * A resolved stream URL is not enough to fetch a stream. Metrolist, which has been observed
 * playing anonymously for a day on a device, does not hand its URL to a generic HTTP client.
 * Its direct-media path builds the request explicitly:
 *
 * ```kotlin
 * requestHeaders.forEach { (name, value) -> header(name, value) }  // the extractor's own
 * .header("Accept-Encoding", "identity")
 * .header("Range", "bytes=$start-$end")
 * ```
 *
 * (plus a wildcard `Accept`, written here as prose because the literal would end this
 * comment - the sequence that closes a block comment is the same sequence a wildcard media
 * type contains. That has now bitten this project in generated docs twice.)
 *
 * Each of those three matters:
 *
 * - **The extractor's headers** are the set that matches the client profile which produced
 *   the URL. A `WEB_REMIX` URL and a `TVHTML5` URL do not accept the same user agent, and the
 *   deep-dive records that the CDN rejects requests carrying headers from a different client.
 * - **`Accept-Encoding: identity`** is not a hint. Without it the CDN may answer with a gzip
 *   body, and a media demuxer cannot seek inside a compressed stream it is reading randomly.
 * - **`Range`** — the extractor sets `requireBoundedRange` when a stream demands a bounded
 *   request, and always asks for chunked ranged reads on the direct path.
 *
 * ## The failure this prevents
 *
 * Trosic's player installs one `DefaultHttpDataSource.Factory` whose default request
 * properties include **Deezer's** user agent. That is correct for `trosic-stream://` and
 * wrong for `googlevideo.com`: it would send a Deezer user agent to YouTube's CDN, which is
 * one of the classes of request the CDN refuses. The symptom would be a 403 at playback time
 * on a perfectly valid URL, which reads as a token or extraction failure and is neither.
 *
 * Keeping the header decision in one testable function is deliberate. This is the layer where
 * a mistake is invisible until a real device plays a real track, and it is purely mechanical
 * logic that can be checked in a JVM test against a real socket.
 */
data class YtMediaRequest(
    /** The extractor's own headers. Ordering is not significant; casing is preserved. */
    val headers: Map<String, String>,
    /** Whether the extractor asked for a bounded range. Recorded for the caller to honour. */
    val requireBoundedRange: Boolean = false,
    /** Repeated ranged reads rather than one long fetch. */
    val useRangeChunks: Boolean = false,
    /** Total size, when the extractor knows it. `null` means unbounded. */
    val contentLengthBytes: Long? = null,
    /** Chunk size the extractor suggests, when it has an opinion. */
    val rangeChunkSizeBytes: Long? = null,
) {

    /**
     * The header block to send, as a map.
     *
     * Case-insensitive de-duplication matters here: the extractor's set may already carry an
     * `Accept-Encoding` or `Accept`, and a request with two `Accept-Encoding` values is not
     * the same request as one with the value we intended. Ours wins for the three headers we
     * are opinionated about, and everything else is passed through untouched.
     */
    fun resolvedHeaders(): Map<String, String> {
        val overridden = setOf("accept", "accept-encoding", "range")
        val out = LinkedHashMap<String, String>(headers.size + 3)
        headers.forEach { (name, value) ->
            if (name.lowercase() !in overridden) out[name] = value
        }
        out["Accept"] = "*/*"
        // Without this a CDN is entitled to answer with a gzip body, and a demuxer seeking
        // inside it reads noise. This single header is the difference between a stream that
        // plays and one that fails halfway through with a container error.
        out["Accept-Encoding"] = "identity"
        return out
    }

    /**
     * Whether the reader should bound its reads instead of streaming straight through.
     *
     * The extractor decides this; the port only has to stop discarding the decision. Chunked
     * reads exist because the CDN throttles long single reads, and because a bounded request
     * is what `requireBoundedRange` is asking for.
     */
    val shouldReadInChunks: Boolean
        get() = requireBoundedRange || useRangeChunks

    /**
     * The chunk size to use, defaulting when the extractor had no opinion.
     *
     * 2 MiB is roughly ten seconds of Opus audio at 160 kbps, which is large enough that the
     * per-request overhead is negligible and small enough that a seek does not discard much
     * buffered work.
     */
    fun chunkSizeBytes(): Long = rangeChunkSizeBytes?.takeIf { it > 0 } ?: DEFAULT_CHUNK_BYTES

    companion object {
        const val DEFAULT_CHUNK_BYTES: Long = 2L * 1024 * 1024

        /** Builds from an extractor result, keeping every field rather than dropping four. */
        fun from(
            headers: Map<String, String>,
            requireBoundedRange: Boolean,
            useRangeChunks: Boolean,
            contentLengthBytes: Long?,
            rangeChunkSizeBytes: Long?,
        ): YtMediaRequest =
            YtMediaRequest(
                headers = headers,
                requireBoundedRange = requireBoundedRange,
                useRangeChunks = useRangeChunks,
                contentLengthBytes = contentLengthBytes,
                rangeChunkSizeBytes = rangeChunkSizeBytes,
            )
    }
}
