package app.trosic.core.deezer

/**
 * The stream formats Deezer's `get_url` broker knows, best first.
 *
 * This mirrors Sonora's `FORMATS` (`crates/deezer/src/client.rs:55`):
 *
 *     const FORMATS: [&str; 4] = ["FLAC_24", "FLAC", "MP3_320", "MP3_128"];
 *
 * It exists so that "which formats may this request try" has exactly one answer. Before it,
 * the answer was spread across a `{9, 3, 1}` integer triplet in the Java client, a `when`
 * block that turned a quality number back into a string, and a comment claiming a 24-bit
 * token that no code ever produced.
 *
 * [label] is deliberately the exact string the stream vault and the quality chip already
 * used for each format, so introducing this type re-keys no existing cache entry:
 *
 *   FLAC     -> "FLAC"          (unchanged)
 *   MP3_320  -> "MP3 320 kbps"  (unchanged)
 *   MP3_128  -> "MP3 128 kbps"  (unchanged)
 *   FLAC_24  -> "FLAC 24"       (new: no 24-bit entry could exist before)
 *   MP3_MISC -> "Upload"        (new: uploads could not be resolved before)
 */
enum class DeezerFormat(val wire: String, val label: String) {
    FLAC_24("FLAC_24", "FLAC 24"),
    FLAC("FLAC", "FLAC"),
    MP3_320("MP3_320", "MP3 320 kbps"),
    MP3_128("MP3_128", "MP3 128 kbps"),

    /**
     * What Deezer serves for a listener's own upload. Its track id is negative, and the
     * broker refuses every other format for it (`open_stream`, `client.rs:1094`).
     */
    MP3_MISC("MP3_MISC", "Upload"),
    ;

    companion object {
        /**
         * Every format a licensed track may be offered, best first. `MP3_MISC` is absent on
         * purpose: it belongs to uploads alone, and offering it for a catalogue track wastes
         * a round trip on a refusal.
         */
        val LICENSED: List<DeezerFormat> = listOf(FLAC_24, FLAC, MP3_320, MP3_128)

        /** The wire name back to its format, for a value that came out of storage or a log. */
        fun fromWire(wire: String?): DeezerFormat? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * Where in [DeezerFormat.LICENSED] a requested quality number starts.
 *
 * Mirrors `formats_from` (`client.rs:2094`), where HiRes starts at the top, Lossless one
 * below it, High at MP3 320 and everything else at MP3 128. The settings screen's numbers
 * lose their meaning here exactly once, which is the point of keeping it in one place.
 *
 * `QUALITY_ASK` (8) means "whatever the account covers", so it starts at the top and lets
 * the plan ceiling decide — see [formatsFor].
 */
fun formatStart(requestedQuality: Int): Int = when (requestedQuality) {
    SettingsFile.QUALITY_FLAC, SettingsFile.QUALITY_ASK -> 0
    SettingsFile.QUALITY_MP3_320 -> 2
    else -> 3
}

/**
 * The formats to try for a request, best first.
 *
 * Two ceilings apply and the lower one wins:
 *
 *  * what the listener asked for, through [formatStart];
 *  * what the account's plan covers, through [planIndex] (0 = lossless incl. 24-bit,
 *    2 = MP3 320, 3 = MP3 128), which comes from `USER.OPTIONS`.
 *
 * Capping by the plan is a deliberate departure from Sonora, which asks for the requested
 * format regardless and lets the broker refuse it. A refusal costs a `get_url` round trip on
 * every open, so asking only for what is licensed is cheaper. The walk is identical from
 * there on: the first format the broker licenses wins, and each later one is one step lower.
 *
 * The result is never empty: the worst case is `[MP3_128]`.
 */
fun formatsFor(planIndex: Int, requestedQuality: Int): List<DeezerFormat> {
    val ceiling = planIndex.coerceIn(0, DeezerFormat.LICENSED.lastIndex)
    val start = maxOf(formatStart(requestedQuality), ceiling)
    return DeezerFormat.LICENSED.subList(start, DeezerFormat.LICENSED.size)
}

/** The formats to offer an upload: one, because the broker refuses the rest. */
val UPLOAD_FORMATS: List<DeezerFormat> = listOf(DeezerFormat.MP3_MISC)

/**
 * Whether a track id names one of the listener's own uploads, which Deezer signs negative.
 *
 * A bare "-" is not an id: `all {}` is true of an empty sequence, so the digits have to be
 * required explicitly rather than merely unchecked.
 */
fun isUploadTrackId(trackId: String?): Boolean =
    trackId != null &&
        trackId.length > 1 &&
        trackId[0] == '-' &&
        trackId.drop(1).all(Char::isDigit)
