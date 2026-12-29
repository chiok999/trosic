package app.trosic.ui

import androidx.compose.ui.graphics.Color
import app.trosic.core.deezer.DeezerChannel
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import kotlin.math.abs

/**
 * Turns live Deezer answers into the design's own visual vocabulary.
 *
 * The prototype shipped a static catalogue of made-up genres, categories and mode labels. It is
 * deleted: every tile, chip and grid below is derived from something the account actually
 * returned. Nothing here invents a name, an id or a number - a blank field produces no tile, and
 * an empty answer produces an honest empty state instead of a plausible-looking fake.
 *
 * Kept as plain functions on purpose (no Compose, no Android types beyond [Color]) so the JVM
 * tests can prove the "never fabricate" rule that the deletion of the catalogue depends on.
 */

/** The design's own deterministic tile colour for a label: stable, and never account data. */
internal fun designGenreFor(name: String): DesignGenre {
    val art = designArt(name)
    return DesignGenre(name = name, color = art.color, light = art.light)
}

/** The design's own deterministic tile colour for a channel, preferring Deezer's if it sent one. */
internal fun designGenreFor(channel: DeezerChannel): DesignGenre? {
    val name = channel.title?.takeIf { it.isNotBlank() } ?: return null
    // Deezer sends RRGGBB as an ARGB int; the prototype's tiles decided ink from luminance.
    val argb = channel.backgroundColor
    return if (argb != null) {
        DesignGenre(name = name, color = Color(argb), light = luminance(argb) > 0.55f)
    } else {
        designGenreFor(name)
    }
}

/** Relative luminance of an opaque ARGB int; decides dark or light ink on a tile. */
private fun luminance(argb: Int): Float {
    fun channel(shift: Int): Float {
        val value = ((argb shr shift) and 0xFF) / 255f
        return if (value <= 0.03928f) value / 12.92f else Math.pow((value + 0.055) / 1.055, 2.4).toFloat()
    }
    return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
}

/**
 * The real genre list, from `api.deezer.com/genre`.
 *
 * Deezer's own order and names are kept; a genre without a name is dropped rather than
 * substituted, because a tile whose label is invented is exactly the bug this replaced.
 * Returns the list and the id map in one pass so a tap can open the genre by its real id instead
 * of searching for its title.
 */
internal fun liveGenres(genres: List<DeezerPublicGenre>): List<Pair<DesignGenre, DeezerPublicGenre>> =
    genres.mapNotNull { genre ->
        val name = genre.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        designGenreFor(name) to genre
    }

/**
 * The real category tree, from the `channels/explore` page.
 *
 * Every tile is a channel the server sent, so tapping one is a `page.get` on its own target. The
 * prototype's fixed 36 labels - including artists who may not be promoted in this region - are
 * gone. Titles without a usable target are dropped: a tile that cannot navigate is worse than a
 * shorter grid.
 */
internal fun liveCategories(sections: List<HomePageSection>): List<DesignCategoryTile> {
    val seen = mutableSetOf<String>()
    val out = mutableListOf<DesignCategoryTile>()
    for (section in sections) {
        for (item in section.items) {
            if (item.type != HomePageItemType.CHANNEL) continue
            val channel = item.channel ?: continue
            val target = channel.target?.takeIf { it.isNotBlank() } ?: item.target?.takeIf { it.isNotBlank() }
                ?: continue
            // Podcasts have a real page of their own and are reached from their own rail.
            if (target == "channels/podcasts") continue
            val title = item.title?.takeIf { it.isNotBlank() } ?: continue
            if (!seen.add(target)) continue
            // designGenreFor is nullable because a channel with no title has no tile; the title is
            // already known here, so the result cannot be null, but it still must be handled.
            val genre = designGenreFor(channel) ?: continue
            out += DesignCategoryTile(title = title, target = target, genre = genre)
        }
    }
    return out
}

/** One real category tile: the label to draw and the page it opens. */
internal data class DesignCategoryTile(
    val title: String,
    val target: String,
    val genre: DesignGenre,
)

/** Stable palette seed for a real item: derived from its title, never hand-written. */
internal fun seedFor(title: String, index: Int): Int =
    (abs(designHash(title)) % 97L + index).toInt()
