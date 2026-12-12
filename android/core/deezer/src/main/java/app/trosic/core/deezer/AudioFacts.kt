package app.trosic.core.deezer

import com.google.gson.JsonObject
import kotlin.math.pow

/**
 * Two facts about a track that decide how it should sound, both taken from Deezer's own
 * `song.getData` record.
 *
 * `GAIN` is integrated loudness in LUFS, not a gain value. Deezer masters usually sit near
 * -14 LUFS; a track at -24 needs roughly 10 dB of boost. Boost is capped at 4x so a quiet
 * master cannot clip, and a missing or nonsensical value means "leave it alone".
 */
fun normalizationGain(lufs: Float?): Float {
    if (lufs == null || lufs !in -70f..0f) return 1f
    return (10f.pow((-14f - lufs) / 20f)).coerceIn(0.1f, 4f)
}

/**
 * The account's format ceiling from `USER.OPTIONS` in `deezer.getUserData`, as an index into
 * `DeezerFormat.LICENSED`: 0 is the top of the ladder (FLAC_24, and FLAC below it), 2 stops at
 * MP3 320, 3 at MP3 128.
 *
 * An absent flag counts as covered: the gateway omits those keys for some otherwise perfectly
 * good accounts, and an account that says nothing about its plan is asked for every format.
 * Deezer has no separate hi-res flag - a lossless plan is licensed for FLAC_24 too - which is
 * why 0 is "the top of the ladder" rather than a named format.
 */
fun planIndexFromOptions(options: JsonObject?): Int {
    fun covers(first: String, second: String): Boolean {
        val flags = listOfNotNull(
            options?.optBoolean(first),
            options?.optBoolean(second),
        )
        return flags.isEmpty() || flags.any { it }
    }
    return when {
        covers("web_lossless", "mobile_lossless") -> 0
        covers("web_hq", "mobile_hq") -> 2
        else -> 3
    }
}
