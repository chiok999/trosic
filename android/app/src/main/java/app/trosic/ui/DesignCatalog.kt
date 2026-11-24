package app.trosic.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * The static display catalogue in trosic.html. Keep it deliberately separate from Deezer models:
 * the prototype's labels and art seeds stay byte-for-byte stable while real result models still
 * drive playback, search, and account-backed pages.
 */
internal data class DesignArt(val color: Color, val light: Boolean)

internal fun DesignArt.onColor(): Color = if (light) Color(0xFF0E0D12) else Color.White
internal data class DesignArtist(val name: String, val fans: String)
internal data class DesignCard(val title: String, val subtitle: String, val seed: Int, val explicit: Boolean = false)
internal data class DesignGenre(val name: String, val color: Color, val light: Boolean)
internal data class DesignMix(val title: String, val artist: String, val playlistId: String, val seed: Int, val explicit: Boolean = false)
internal data class DesignPlaylist(
    val id: String,
    val title: String,
    val curator: String,
    val category: String,
    val trackIds: List<String>,
)
internal data class DesignTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val explicit: Boolean = false,
)
internal data class DesignLibraryItem(
    val id: String,
    val title: String,
    val creator: String,
    val note: String,
    val category: String,
    val kind: Kind,
    val icon: String = "",
) {
    enum class Kind { PEACH, FAVOURITE, EDITORIAL }
}

/** Source JS hash(), including its signed 32-bit overflow and Math.abs(Int.MIN_VALUE) behavior. */
internal fun designHash(value: String): Long {
    var hash = 7
    value.forEach { ch -> hash = (hash.toLong() * 31L + ch.code).toInt() }
    return abs(hash.toLong())
}

internal fun designArt(title: String, seed: Int = 0): DesignArt =
    DESIGN_PALETTE[((designHash(title) + seed.toLong()) % DESIGN_PALETTE.size).toInt()]

private val DESIGN_PALETTE = listOf(
    DesignArt(Color(0xFFA238FF), light = false),
    DesignArt(Color(0xFFFF6338), light = false),
    DesignArt(Color(0xFF2FD3C0), light = true),
    DesignArt(Color(0xFFFFC24B), light = true),
    DesignArt(Color(0xFF4E8BFF), light = false),
    DesignArt(Color(0xFFFF5C8A), light = false),
    DesignArt(Color(0xFF8BE04E), light = true),
    DesignArt(Color(0xFFC7C9D6), light = true),
)

internal val DESIGN_TRACKS = listOf(
    DesignTrack("t01", "Infinity", "Olamide, Omah Lay", 192),
    DesignTrack("t02", "Calm Down", "Rema, Selena Gomez", 227),
    DesignTrack("t03", "Last Last", "Burna Boy", 190),
    DesignTrack("t04", "Rush", "Ayra Starr", 201),
    DesignTrack("t05", "Essence", "Wizkid, Tems", 257, explicit = true),
    DesignTrack("t06", "Sability", "Ayra Starr", 146),
    DesignTrack("t07", "Bandana", "Fireboy DML, Asake", 214),
    DesignTrack("t08", "Unavailable", "Davido", 187),
    DesignTrack("t09", "Amapiano", "Asake, Olamide", 174, explicit = true),
    DesignTrack("t10", "Lonely At The Top", "Asake", 189),
    DesignTrack("t11", "Water", "Tyla", 199, explicit = true),
    DesignTrack("t12", "Money", "Tyla", 168),
    DesignTrack("t13", "Bloody Samaritan", "Ayra Starr", 156),
    DesignTrack("t14", "Kilometre", "Burna Boy", 193),
    DesignTrack("t15", "Sungba", "Asake", 178),
    DesignTrack("t16", "Jojo", "Olamide", 164),
    DesignTrack("t17", "Dangerous", "Wizkid", 203),
    DesignTrack("t18", "Free Mind", "Tems", 181),
    DesignTrack("t19", "Higher", "Tems", 172),
    DesignTrack("t20", "Starting Over", "Tems", 194, explicit = true),
    DesignTrack("t21", "Organise", "Asake", 171),
    DesignTrack("t22", "Common Person", "Burna Boy", 186),
    DesignTrack("t23", "Stamina", "Tems, Ayra Starr", 197),
    DesignTrack("t24", "Globe", "Tyla", 176),
    DesignTrack("t25", "Trance", "Sarz, Wizkid", 183),
    DesignTrack("t26", "Party No Dey Stop", "Adekunle Gold", 205),
    DesignTrack("t27", "Feelin", "Lojay, Sarz", 188),
    DesignTrack("t28", "Away", "Oxlade", 193),
    DesignTrack("t29", "Sowo", "Tems", 201),
    DesignTrack("t30", "City Boys", "Burna Boy", 182, explicit = true),
)

private fun designPick(seed: String, count: Int): List<String> {
    val start = designHash(seed)
    return List(count) { index -> DESIGN_TRACKS[((start + index * 7L) % DESIGN_TRACKS.size).toInt()].id }
}

internal val DESIGN_PLAYLISTS = listOf(
    DesignPlaylist("p01", "Afrobeats Now", "Trosic", "Playlists", designPick("afro", 18)),
    DesignPlaylist("p02", "Late Night Drive", "Trosic", "Playlists", designPick("night", 14)),
    DesignPlaylist("p03", "Women of Afropop", "Trosic", "Playlists", designPick("women", 16)),
    DesignPlaylist("p04", "Chill & Unwind", "Priam Zafar", "Playlists", designPick("chill", 12)),
    DesignPlaylist("p05", "Amapiano Rising", "Trosic", "Playlists", designPick("piano", 15)),
    DesignPlaylist("p06", "Gym Mode", "Priam Zafar", "Playlists", designPick("gym", 20)),
    DesignPlaylist("p07", "Essentials", "Trosic", "Albums", designPick("ess", 10)),
    DesignPlaylist("p08", "Rave & Roses", "Rema", "Albums", designPick("rave", 11)),
    DesignPlaylist("p09", "Playboy", "Fireboy DML", "Albums", designPick("play", 12)),
    DesignPlaylist("p10", "Born in the Wild", "Tems", "Albums", designPick("born", 13)),
    DesignPlaylist("p11", "Twice as Tall", "Burna Boy", "Albums", designPick("twice", 10)),
    DesignPlaylist("p12", "Good at Lie", "Olamide", "Followed", designPick("lie", 9)),
    DesignPlaylist("p13", "Daily Mix 1", "Trosic", "Followed", designPick("mix1", 18)),
    DesignPlaylist("p14", "Daily Mix 2", "Trosic", "Followed", designPick("mix2", 18)),
    DesignPlaylist("p15", "Roadtrip 2010s", "Priam Zafar", "Playlists", designPick("road", 22)),
    DesignPlaylist("p16", "Focus", "Trosic", "Playlists", designPick("focus", 14)),
)

internal val DESIGN_FAVOURITE_ARTISTS = listOf(
    DesignArtist("David Guetta", "20,191,630 fans"),
    DesignArtist("Charlie Puth", "2,314,992 fans"),
    DesignArtist("Rihanna", "18,190,213 fans"),
    DesignArtist("The Weeknd", "14,822,499 fans"),
    DesignArtist("Bad Bunny", "8,092,560 fans"),
    DesignArtist("JHAYCO", "249,853 fans"),
    DesignArtist("Katy Perry", "9,834,905 fans"),
    DesignArtist("Drake", "24,144,695 fans"),
    DesignArtist("Robin Schulz", "1,766,602 fans"),
    DesignArtist("Lauv", "419,499 fans"),
)

internal val DESIGN_HOME_MADE = listOf(
    DesignCard("Pop Hits", "Coldplay · Imagine Dragons", seed = 0),
    DesignCard("Afrobeats Vibes", "Burna Boy · Rema · Ayra Starr", seed = 1),
    DesignCard("R&B Slow Jams", "Tems · SZA · H.E.R.", seed = 2),
)

internal val DESIGN_MIXES = listOf(
    DesignMix("One Life Tonight", "Jennifer Lopez", "p01", seed = 3),
    DesignMix("Who", "Jimin", "p05", seed = 4),
    DesignMix("Prayer in C", "Lilly Wood", "p06", seed = 5),
    DesignMix("WYA", "J Abdiel", "p02", seed = 6),
    DesignMix("That's Pain", "DDG", "p07", seed = 7, explicit = true),
    DesignMix("Run Free", "Deep Chills", "p08", seed = 8),
    DesignMix("I Feel It Coming", "The Weeknd", "p09", seed = 9),
    DesignMix("Sungba", "Asake", "p10", seed = 10),
    DesignMix("Rush", "Ayra Starr", "p11", seed = 11),
    DesignMix("Essence", "Wizkid", "p12", seed = 12),
)

internal val DESIGN_FRESH_PICKS = listOf(
    DesignCard("Radar Weekly", "100 tracks · 186k fans", seed = 1),
    DesignCard("New Afro", "96 tracks · 76k fans", seed = 2),
    DesignCard("Fresh R&B", "90 tracks · 209k fans", seed = 3),
    DesignCard("Fresh Rap", "57 tracks · 308k fans", seed = 4),
    DesignCard("Fresh Pop", "80 tracks · 233k fans", seed = 5),
    DesignCard("New Dance", "50 tracks · 314k fans", seed = 6),
    DesignCard("New Latin", "84 tracks · 250k fans", seed = 7),
    DesignCard("Fresh Soul", "155 tracks · 17k fans", seed = 8),
    DesignCard("New Reggae", "120 tracks · 136k fans", seed = 9),
    DesignCard("New Funk", "86 tracks · 62k fans", seed = 10),
    DesignCard("New Reggaeton", "54 tracks · 14k fans", seed = 11),
    DesignCard("Y2K core", "120 tracks · 11k fans", seed = 12),
)

internal val DESIGN_NEW_RELEASES = listOf(
    DesignCard("Essentials", "Trosic", seed = 0),
    DesignCard("Rave & Roses", "Rema", seed = 1, explicit = true),
    DesignCard("Playboy", "Fireboy DML", seed = 2),
    DesignCard("Born in the Wild", "Tems", seed = 3),
    DesignCard("Twice as Tall", "Burna Boy", seed = 4),
)

internal val DESIGN_PODCASTS = listOf(
    DesignCard("The Breakfast Club", "iHeartPodcasts", seed = 2),
    DesignCard("Dissect", "Dissect Podcast", seed = 3),
    DesignCard("Song Exploder", "Radiotopia", seed = 4),
    DesignCard("Armchair Expert", "Armchair Expert", seed = 5),
)

internal val DESIGN_GENRES = listOf(
    DesignGenre("Afrobeats", Color(0xFFFF6338), light = false),
    DesignGenre("Pop", Color(0xFFFF5C8A), light = false),
    DesignGenre("Hip-Hop", Color(0xFF4E8BFF), light = false),
    DesignGenre("Amapiano", Color(0xFFA238FF), light = false),
    DesignGenre("R&B", Color(0xFFFF6338), light = false),
    DesignGenre("Dance", Color(0xFF2FD3C0), light = true),
    DesignGenre("Reggae", Color(0xFF8BE04E), light = true),
    DesignGenre("Chill", Color(0xFFFFC24B), light = true),
    DesignGenre("Jazz", Color(0xFFC7C9D6), light = true),
    DesignGenre("Podcasts", Color(0xFFA238FF), light = false),
)

internal val DESIGN_CATEGORIES = listOf(
    "Charts", "New releases", "Deezer Next", "Rap", "Animation", "Women's Voices", "2020s", "Piano",
    "Nature", "For you", "Classical", "House", "Focus", "Chill", "Pop", "Rock", "R&B", "Caribbean",
    "Love", "Jazz", "Soul & Funk", "Gaming", "Discovery", "Afro", "Indie & Alternative", "Latin music",
    "Céline Dion", "Dance & EDM", "Movies & Series", "Reggaeton", "Workout", "Acoustic", "Country",
    "Party", "Metal", "K-pop",
)

internal val DESIGN_EXPLORE_TILES = listOf(
    "Charts" to "chart",
    "New releases" to "disc",
    "Genres" to "layers",
    "All categories" to "spark",
)

internal val DESIGN_LIBRARY_ITEMS = listOf(
    DesignLibraryItem("history", "Listening history", "Priam Zafar", "", "Other", DesignLibraryItem.Kind.PEACH, "clock"),
    DesignLibraryItem("favourite-tracks", "Favourite tracks", "Priam Zafar", "", "Personal", DesignLibraryItem.Kind.FAVOURITE, "heart"),
    DesignLibraryItem("fresh-pop", "Fresh Pop", "Alexandre - Pop & Hits Editor", "80 tracks - 233,386 fans", "Added", DesignLibraryItem.Kind.EDITORIAL),
    DesignLibraryItem("fresh-rnb", "Fresh R&B", "Ayoub - Deezer R&B Editor", "90 tracks - 209,561 fans", "Added", DesignLibraryItem.Kind.EDITORIAL),
    DesignLibraryItem("fresh-rap", "Fresh Rap", "Ayoub - Deezer Rap Editor", "57 tracks - 308,902 fans", "Added", DesignLibraryItem.Kind.EDITORIAL),
    DesignLibraryItem("new-afro", "New Afro", "Ayoub - Deezer Afro Editor", "96 tracks - 76,027 fans", "Added", DesignLibraryItem.Kind.EDITORIAL),
    DesignLibraryItem("radar-weekly", "Radar Weekly", "Laeti - Deezer Pop Editor", "100 tracks - 186,258 fans", "Added", DesignLibraryItem.Kind.EDITORIAL),
    DesignLibraryItem("my-mp3s", "My MP3s", "Priam Zafar", "", "Personal", DesignLibraryItem.Kind.PEACH, "music"),
    DesignLibraryItem("top-tracks", "Top tracks", "Priam Zafar", "", "Other", DesignLibraryItem.Kind.PEACH, "arrow-up"),
)

internal data class HomeModeCopy(val kicker: String, val title: String, val description: String, val stats: String)
internal val DESIGN_HOME_MODES = linkedMapOf(
    "Flow" to HomeModeCopy("Your daily mix", "Flow", "Made for Priam. Updated every morning.", "60 tracks · 3h 12m"),
    "Favourites" to HomeModeCopy("Made from your likes", "Your favourites", "All the tracks you have saved.", "Your saved music"),
    "Recently played" to HomeModeCopy("Pick up where you left off", "Recently played", "Your latest listening, all in one place.", "Your recent tracks"),
    "Workout" to HomeModeCopy("Your energy mix", "Workout Flow", "High-energy tracks for your next session.", "20 tracks · 1h 8m"),
    "Chill" to HomeModeCopy("Take it slower", "Chill Flow", "Easy listening for a quieter moment.", "12 tracks · 42m"),
)

internal val DESIGN_MOODS = listOf(
    "Flow" to "heart", "Happy" to "smile", "Workout" to "bolt", "Party" to "spark",
    "Chill" to "umbrella", "Sad" to "drop", "Love" to "heart-pulse", "Focus" to "target",
)
