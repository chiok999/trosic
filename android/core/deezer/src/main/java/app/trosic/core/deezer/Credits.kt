package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * Who did what on a track, read from the `SNG_CONTRIBUTORS` object Deezer ships on a
 * `song.getData` answer.
 *
 * Mirrors Sonora's `wire::credits` (`crates/deezer/src/wire.rs:277`): role keys are DDEX codes
 * in lowercase, a few of Deezer's own keys override them, and the track's own artists are
 * added at the front, labelled by whether Deezer lists them as main artists or as guests.
 *
 * Deezer's `artist` key repeats the track's artists - once by name, once as the joined line -
 * so a credit that merely restates an existing artist is dropped. Without that rule a song by
 * one artist lists that artist three times under "Performer".
 */
data class Credit(
    val name: String,
    val role: String,
    /** The credited artist's Deezer id, when the credit belongs to a real artist. */
    val artistId: String? = null,
)

/** Deezer keys that are not DDEX codes but mean something specific. */
private val ROLE_OVERRIDES: Map<String, String> = mapOf(
    "author" to "Lyricist",
    "artist" to "Performer",
    "featuring" to "Featured artist",
    "featured_artist" to "Featured artist",
)

// Keys that describe the track's own artists rather than an additional contributor.
private val MAIN_ARTIST_KEYS = listOf("main_artist", "mainartist")

/**
 * The credits for [json], given the artists already parsed from the same record.
 *
 * Returns an empty list when Deezer names nobody beyond the main artists: the song screen then
 * keeps crediting the artists by itself rather than showing a credits section that repeats
 * what is already on the row above it.
 */
fun creditsOf(json: JsonObject, artists: List<Artist>): List<Credit> {
    val contributors = json.optObject("SNG_CONTRIBUTORS") ?: return emptyList()

    val others = mutableListOf<Credit>()
    val main = mutableListOf<String>()
    for (entry in contributors.entrySet()) {
        val key = entry.key
        val list = (entry.value as? com.google.gson.JsonArray)?.mapNotNull { element ->
            (element as? com.google.gson.JsonPrimitive)?.asString
        }.orEmpty()
        if (key in MAIN_ARTIST_KEYS) {
            main += list.mapNotNull { decodeEntities(it.trim())?.takeIf(String::isNotEmpty) }
            continue
        }
        val role = ROLE_OVERRIDES[key]
            ?: DdexRoles.words(key)
            ?: key.replace('_', ' ').let { it.replaceFirstChar(Char::uppercase) }
        for (raw in list) {
            val name = decodeEntities(raw.trim()) ?: continue
            if (name.isEmpty()) continue
            // `artist` repeats the record's own artists; keep only performers it does not name.
            if (key == "artist" && namesTrackArtists(name, artists)) continue
            others += Credit(name = name, role = role)
        }
    }

    if (others.isEmpty()) return emptyList()

    // The track's artists lead, keeping their ids. One Deezer lists as a main artist is the
    // lead; the rest are guests, whom the contributors name as featured.
    val leads = artists.map { artist ->
        val isMain = main.isEmpty() || main.any { it.equals(artist.name, ignoreCase = true) }
        Credit(
            name = artist.name.orEmpty(),
            role = if (isMain) "Main artist" else "Featured artist",
            artistId = artist.id,
        )
    }
    return leads + others
}

/**
 * Whether [name] is one of [artists], or several of them joined into one line by commas or
 * ampersands.
 *
 * The longest artist name is removed first so `Earth, Wind & Fire` is consumed whole rather
 * than leaving `Earth` behind after a shorter name is stripped. Whatever survives must be
 * nothing but separators for this to count as a restatement.
 */
/**
 * Whether [line] is nothing but the names of [artists] joined by separators.
 *
 * The longest name is stripped first, so an artist whose own name contains a comma -
 * `Earth, Wind & Fire` - is consumed whole instead of leaving `Earth` behind. Whatever
 * survives must be nothing but separators for this to count as a restatement, which is what
 * lets `Daft Punk, Pharrell Williams` be recognised as the track's own two artists.
 */
fun namesTrackArtists(line: String, artists: List<Artist>): Boolean {
    val names = artists.mapNotNull { it.name }.filter { it.isNotEmpty() }
        .sortedByDescending { it.length }
    if (names.isEmpty()) return false
    var rest = line.lowercase()
    for (artist in names) rest = rest.replace(artist.lowercase(), "")
    return rest.all { it == ',' || it == '&' || it.isWhitespace() }
}
