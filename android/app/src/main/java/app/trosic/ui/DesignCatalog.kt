package app.trosic.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * The design system's own primitives: deterministic tile art, and the small value types the
 * screens pass around.
 *
 * This file used to also hold a static catalogue of 30 tracks, 16 playlists, 10 "favourite"
 * artists, fake charts, fake new releases, fake podcasts, fake genres, 36 fake categories and a
 * set of invented hero statistics. None of it came from the signed-in account, three of those
 * lists were reachable in the UI, and the playlists carried a real person's name as their curator.
 * All of it is deleted: every surface is now built from data Deezer returned for the user's own
 * session (see `LiveBrowse.kt`), or from an honest empty state.
 *
 * What remains is genuinely part of the design language and belongs to no account: the palette,
 * the string hash, and the value types the components take.
 */
internal data class DesignArt(val color: Color, val light: Boolean)

internal fun DesignArt.onColor(): Color = if (light) Color(0xFF0E0D12) else Color.White
/**
 * An artist tile.
 *
 * [name], [fans] and [photoUrl] come from the item Deezer sent; [photoUrl] falls back to the
 * design's initials tile when there is none. [id] is the artist's own Deezer id, so a tap opens
 * that artist rather than searching for their name - a search is what the prototype did and it
 * lands on results, not on the person.
 */
internal data class DesignArtist(
    val name: String,
    val fans: String,
    val photoUrl: String? = null,
    val id: String? = null,
)
internal data class DesignGenre(val name: String, val color: Color, val light: Boolean)
/**
 * A row in the Library tab. Built from the account's own albums, artists and playlists by
 * `libraryItems()`; it is a *presentation* type, not a catalogue.
 */
internal data class DesignLibraryItem(
    val id: String,
    val title: String,
    val creator: String,
    val note: String,
    val category: String,
    val kind: Kind,
    val icon: String = "",
    /**
     * The real cover, when the account's own data carries one.
     *
     * This type had no image field at all, so every album, artist and playlist in the Library tab
     * was a generated colour block while Home, Explore and Search showed real artwork. The page
     * looked unfinished next to the others purely because the field was missing.
     */
    val imageUrl: String? = null,
) {
    enum class Kind { PEACH, FAVOURITE, ARTIST, EDITORIAL }
}

/** A live album, podcast or feed card: the design's shape over data Deezer actually sent. */
internal data class DesignCard(
    val title: String,
    val subtitle: String,
    val seed: Int,
    val explicit: Boolean = false,
    /**
     * The Deezer id this card stands for, when the screen knows it.
     *
     * A "See all" sheet used to rebuild its cards as `(title, subtitle, seed)` only, so every
     * tap could do nothing but run a text search for the title - opening a search for the album
     * the user had just tapped instead of the album. Null is honest for a card that genuinely
     * has no id; the sheet then falls back to search rather than pretending to open something.
     */
    val id: String? = null,
)

/** Source JS hash(), including its signed 32-bit overflow and Math.abs(Int.MIN_VALUE) behavior. */
internal fun designHash(value: String): Long {
    var hash = 7
    value.forEach { ch -> hash = (hash.toLong() * 31L + ch.code).toInt() }
    return abs(hash.toLong())
}

/**
 * A palette offset for [designArt] derived from a value the row already has.
 *
 * Non-negative by construction, so it reads as a colour choice rather than a number that has to
 * be reasoned about at each call site.
 */
internal fun designSeed(value: String?): Int =
    designHash(value.orEmpty()).mod(Int.MAX_VALUE.toLong()).toInt()

internal fun designArt(title: String, seed: Int = 0): DesignArt {
    // Kotlin's `%` keeps the sign of the dividend, so any negative seed indexed backwards out of
    // the palette and threw. [designSeed] never returns one, but the floor belongs here because
    // every palette lookup goes through this function, not at the call sites that have to
    // remember it.
    val size = DESIGN_PALETTE.size.toLong()
    val slot = (designHash(title) + seed.toLong()).mod(size)
    return DESIGN_PALETTE[slot.toInt()]
}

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

/**
 * The hero's copy for a mode, and the stats line above it.
 *
 * The prototype's version hardcoded "60 tracks · 3h 12m". Copy is now app-authored *description*
 * only, and the one factual line is supplied by the caller from real counts - or omitted.
 */
internal data class HomeModeCopy(val kicker: String, val title: String, val description: String, val stats: String?)
