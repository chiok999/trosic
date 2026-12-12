package app.trosic.ui

import androidx.compose.ui.graphics.Color
import app.trosic.core.deezer.DeezerChannel
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.HomePageItem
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
        return if (value <= 0.03928f) value / 12.92f else Math.pow(((value + 0.055) / 1.055).toDouble(), 2.4).toFloat()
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

/**
 * The Flow configs the home feed actually offered.
 *
 * The prototype hardcoded "Flow / Favourites / Recently played / Workout / Chill" and then played
 * the *same* home feed for all three Flow-ish modes. Here each chip is a `flow` card Deezer sent,
 * carrying its own `config_id`, so "Chill Flow" is the chill radio and not a relabel. The two
 * account chips are added only because their sources are real too (liked ids, recorded listens).
 */
internal fun homeModeLabels(sections: List<HomePageSection>): List<String> {
    val flows = mutableListOf<String>()
    val seenIds = mutableSetOf<String>()
    // The label is what [flowItemFor] resolves a tap back to, so it has to be unique as well as
    // the config id. Two cards titled "Flow" would render two identical chips that both had to
    // open the first one, and the second would be a chip that cannot play its own mix.
    val seenLabels = mutableSetOf<String>()
    for (section in sections) {
        for (item in section.items) {
            if (item.type != HomePageItemType.FLOW) continue
            val flow = item.flow ?: continue
            val id = flow.id?.takeIf { it.isNotBlank() } ?: continue
            if (!seenIds.add(id)) continue
            // Same function the lookup uses, so a chip and the card it names cannot drift apart.
            if (seenLabels.add(flowTitleOf(item))) flows += flowTitleOf(item)
        }
    }
    return buildList {
        addAll(flows)
        add(FAVOURITES_MODE)
        add(RECENT_MODE)
    }
}

internal const val FAVOURITES_MODE = "Favourites"
internal const val RECENT_MODE = "Recently played"

/**
 * "N tracks · 1h 8m" from the tracks that were actually loaded, or `null` when there are none.
 *
 * The prototype printed "60 tracks · 3h 12m" for every account. A number the app cannot compute
 * must be absent from the screen, not estimated: Flow is an endless radio, so the only honest
 * figure is the size of the batch currently held.
 */
internal fun trackStats(count: Int, totalSeconds: Int): String? {
    if (count <= 0 || totalSeconds <= 0) return null
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val length = when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        else -> "${minutes}m"
    }
    return "$count ${if (count == 1) "track" else "tracks"} · $length"
}

/**
 * The label a Flow card contributes to the chip row.
 *
 * Must be the same string [homeModeLabels] produced, or a chip would not be able to find the card
 * it was built from. Both sides go through this function, so they cannot drift.
 */
internal fun flowTitleOf(item: HomePageItem): String =
    item.flow?.title?.takeIf { it.isNotBlank() } ?: "Flow"

/**
 * The Flow card a mode chip was built from, found by the label it was labelled with.
 *
 * This is the one lookup both the hero and the play button must use. Matching on the label
 * (rather than taking the first Flow item on the page) is what stops an unknown chip from
 * quietly playing a different mix - the bug where "Workout", "Chill" and "Flow" all resolved to
 * the same feed. A label that matches nothing returns null, and the caller refuses to play.
 */
internal fun flowItemFor(sections: List<HomePageSection>, label: String): HomePageItem? {
    if (label.isBlank()) return null
    return sections.asSequence()
        .flatMap { it.items.asSequence() }
        .firstOrNull { it.type == HomePageItemType.FLOW && it.flow != null && flowTitleOf(it) == label }
}

/** The `config_id` of a Flow item, or null when Deezer did not send one. */
internal fun flowConfigId(item: HomePageItem): String? =
    item.flow?.id?.takeIf { it.isNotBlank() }

/**
 * The hero's copy for a mode.
 *
 * Only the *labels and descriptions* are app-authored, and deliberately generic: they describe
 * what the mode is, not how much music it holds. [stats] is the one line that claims a fact, and
 * it is null until a real batch has been loaded - which is what removes "60 tracks · 3h 12m" from
 * every account's home screen.
 */
internal fun homeModeCopy(
    mode: String,
    stats: String? = null,
    flowTitle: String? = null,
): HomeModeCopy = when (mode) {
    FAVOURITES_MODE -> HomeModeCopy(
        // The eyebrow is the approved handoff's `MADE FOR YOU` (\u00a710) on every mode: it labels
        // the *slot*, which is always a mix built for this account. The mode's own name is the
        // title underneath it, so the two lines never say the same thing twice.
        kicker = "Made for you",
        title = "Your favourites",
        description = "All the tracks you have saved.",
        stats = stats,
    )
    RECENT_MODE -> HomeModeCopy(
        kicker = "Made for you",
        title = "Recently played",
        description = "Your latest listening, all in one place.",
        stats = stats,
    )
    // A Flow config the server offered: use its own name rather than inventing a mood the app
    // cannot verify.
    else -> HomeModeCopy(
        kicker = "Made for you",
        title = flowTitle?.takeIf { it.isNotBlank() } ?: mode.ifBlank { "Flow" },
        // The approved copy, and the two lines the feature is laid out for (\u00a710). Kept here
        // rather than in the composable so it stays with the rest of the mode copy.
        description = FLOW_SUPPORT_LINES.joinToString(" "),
        stats = stats,
    )
}

/** Stable palette seed for a real item: derived from its title, never hand-written. */
internal fun seedFor(title: String, index: Int): Int =
    (abs(designHash(title)) % 97L + index).toInt()
