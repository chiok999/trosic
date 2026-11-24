package app.trosic.core.stream

/**
 * The URI a queue entry uses when the audio has to be fetched and decrypted by us.
 *
 * It replaces the `http://localhost:36958/?q=…&id=…` URL that `StreamServer` understands
 * today: same six values, no localhost socket in between, so there is no port to collide with,
 * no server lifecycle, and no 2048-byte HTTP proxy in the playback path.
 *
 * ```
 * trosic-stream://track?q=3&id=3135556&streamTrackId=3135556
 *        &trackToken=…&mv=…&md5origin=…
 * ```
 *
 * Values are percent-decoded on parse and percent-encoded by [toString]. `+` is kept literal
 * rather than decoded as a space: track tokens and md5 origins are opaque tokens, and a token
 * that happens to contain `+` must survive the round trip.
 */
data class DeezerStreamUri(
    /** Requested quality: 1 = 128 kbps MP3, 3 = 320 kbps MP3, 8 = "ask", 9 = FLAC. */
    val quality: Int,
    /** The id the UI knows the track by; only used for logs and stream info. */
    val trackId: String,
    /** The id whose bytes are actually fetched - differs when Deezer suggests a fallback. */
    val streamTrackId: String,
    val trackToken: String,
    val mediaVersion: String,
    val md5Origin: String,
) {

    fun toUriString(): String = "$SCHEME://track?${queryString()}"

    /**
     * The same stream, as the localhost URL ReFreezer's player used.
     *
     * The native rewrite's custom DataSource moved decryption onto a media3 thread and killed
     * the process when it failed. Going through the proxy keeps ExoPlayer on an ordinary HTTP
     * range request; the same tokens and fallback id travel in the query.
     */
    fun toProxyUrl(port: Int = PROXY_PORT): String =
        "http://127.0.0.1:$port/?${queryString()}"

    private fun queryString(): String = buildString {
        append("q=").append(quality)
        append("&id=").append(encode(trackId))
        append("&streamTrackId=").append(encode(streamTrackId))
        append("&trackToken=").append(encode(trackToken))
        append("&mv=").append(encode(mediaVersion))
        append("&md5origin=").append(encode(md5Origin))
    }

    override fun toString(): String = toUriString()

    companion object {
        const val SCHEME = "trosic-stream"

        /** Port the ReFreezer stream proxy binds on 127.0.0.1. */
        const val PROXY_PORT = 36958

        private val KEYS = listOf(
            "q", "id", "streamTrackId", "trackToken", "mv", "md5origin",
        )

        /** True when [uri] is one of ours and should go through the decrypting source. */
        fun isDeezerStream(uri: String): Boolean =
            uri.startsWith("$SCHEME://", ignoreCase = true)

        /**
         * Parses [uri], or returns null when it is not a `trosic-stream://` URI.
         *
         * @throws IllegalArgumentException when it is ours but incomplete. A playback URI with
         * a missing token is a bug in the caller, not a track that should silently not play.
         */
        fun parse(uri: String): DeezerStreamUri? {
            if (!isDeezerStream(uri)) return null

            val queryStart = uri.indexOf('?')
            require(queryStart >= 0) { "missing query in $uri" }

            val params = HashMap<String, String>(KEYS.size * 2)
            uri.substring(queryStart + 1).split('&').forEach { pair ->
                if (pair.isEmpty()) return@forEach
                val eq = pair.indexOf('=')
                require(eq > 0) { "malformed parameter '$pair'" }
                params[decode(pair.substring(0, eq))] = decode(pair.substring(eq + 1))
            }

            val missing = KEYS.filter { params[it].isNullOrEmpty() }
            require(missing.isEmpty()) { "missing ${missing.joinToString()} in $uri" }

            val quality = params.getValue("q").toIntOrNull()
            require(quality != null && quality in VALID_QUALITIES) {
                "unsupported quality '${params["q"]}'"
            }

            return DeezerStreamUri(
                quality = quality,
                trackId = params.getValue("id"),
                streamTrackId = params.getValue("streamTrackId"),
                trackToken = params.getValue("trackToken"),
                mediaVersion = params.getValue("mv"),
                md5Origin = params.getValue("md5origin"),
            )
        }

        /**
         * Legal qualities. 1/3/9 are what the quality setting offers, but `settings.getQualityInt`
         * sends **8** for "ask" (its default branch), `StreamServer` accepted that, and
         * `Deezer.QualityInfo` passes it through to the CDN - so rejecting anything but 1/3/9
         * would stop playback for anyone on the default setting.
         */
        private val VALID_QUALITIES = (1..9).toSet()

        private fun encode(value: String): String = buildString {
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt() and 0xFF
                val keep = c in 'a'.code..'z'.code ||
                    c in 'A'.code..'Z'.code ||
                    c in '0'.code..'9'.code ||
                    c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
                if (keep) {
                    append(c.toChar())
                } else {
                    append('%')
                    append(HEX[c ushr 4])
                    append(HEX[c and 0x0F])
                }
            }
        }

        private const val HEX = "0123456789ABCDEF"

        private fun decode(value: String): String {
            if (value.indexOf('%') < 0) return value
            val out = java.io.ByteArrayOutputStream(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '%') {
                    require(i + 2 < value.length) { "truncated escape in '$value'" }
                    val hi = Character.digit(value[i + 1], 16)
                    val lo = Character.digit(value[i + 2], 16)
                    require(hi >= 0 && lo >= 0) { "bad escape in '$value'" }
                    out.write((hi shl 4) or lo)
                    i += 3
                } else {
                    out.write(c.code)
                    i++
                }
            }
            return out.toByteArray().toString(Charsets.UTF_8)
        }
    }
}
