package app.trosic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout

/**
 * Phase D — the home rails' vocabulary (`docs/phase-d-plan.md`).
 *
 * Every rail that §12/§13's grids did not claim used to be the same `TrosicCard` row. This file is
 * the one place that decides what shape a row draws, and it decides it from **what the row is** —
 * `HomePageSection.layout` and the dominant `HomePageItemType` — never from what the row is
 * *called*. A section can be renamed server-side at any time; a title match would silently
 * collapse every rail back to the plain card the day it was.
 *
 * The classifier is a pure function so it can be table-tested on the JVM with no Compose. Two
 * rules outrank everything else:
 *
 *  - **Nothing titled, nothing drawn.** A row with no item that has a title has no presentation
 *    (`null`), so the screen draws neither its header nor an empty scroll row.
 *  - **Unknown is not blank.** A card type Deezer adds later arrives as `OTHER` (or as a dominant
 *    type with no shape of its own) and falls back to [RailPresentation.CARD] — the rail the
 *    screen has always drawn. A new server type can therefore never blank a rail.
 *
 * D1 (1.10.39) wires the classifier only: every shape still draws the card rail. D2–D6 replace
 * one branch each as the shape composables land, so the classification is proven before any
 * drawing code exists. `LARGE_SQUARE_MIX` from the phase-3 plan is deliberately absent until a
 * size for it exists — an enum value nothing draws would be a dead branch.
 */

/** The rail shapes Home knows. `CARD` is the fallback and the shape every row has drawn until now. */
internal enum class RailPresentation {
    /** Today's `TrosicCard` rail at `homeCardWidth`. The default for anything unrecognised. */
    CARD,

    /** D2: a horizontal rail of two-row columns for `GRID` / `HORIZONTAL_GRID` rows. */
    COMPACT_GRID,

    /** D3: 112 dp circular portraits for rows whose items are artists and §12's grid did not take them. */
    ARTIST_CIRCLES,

    /** D4: 280×120 wide cards for album rows. */
    RELEASE_CARDS,

    /** D5: numbered rows for track rows, numbered by feed order — the feed carries no chart rank. */
    NUMBERED_ROWS,

    /** D6: 140 dp tiles for show rows. */
    PODCAST_TILES,
}

/** One rail row as the screen draws it: the section from the feed and the shape it was given. */
internal data class RailRow(
    val section: HomePageSection,
    val presentation: RailPresentation,
)

/** A grid row needs at least two cards before it is a grid; a one-tile grid reads as a fault. */
internal const val COMPACT_GRID_MIN_ITEMS = 2

/** The section's items that can be drawn at all: the screen has only ever shown titled cards. */
internal fun railTitledItems(section: HomePageSection): List<HomePageItem> =
    section.items.filter { it.title?.isNotBlank() == true }

/**
 * The single most common item type in [items], or `null` when there is no clear answer.
 *
 * "Dominant" means two things, both needed:
 *
 *  - **Strictly the most common.** A tie (one album and one artist) has no dominant type, so the
 *    row keeps the card rail rather than the app guessing which half of the row it is.
 *  - **At least half of the titled items.** One artist among five albums is a feed artefact, not
 *    an artists row — the same threshold `homeGrid` applies before §12 draws a portrait grid
 *    (`HomeGrids.kt`, `eligible * 2 < titled`).
 */
internal fun dominantItemType(items: List<HomePageItem>): HomePageItemType? {
    if (items.isEmpty()) return null
    val counts = items.groupingBy { it.type }.eachCount()
    val top = counts.values.max()
    val leaders = counts.filterValues { it == top }.keys
    if (leaders.size != 1) return null
    if (top * 2 < items.size) return null
    return leaders.single()
}

/**
 * The shape for one feed row, or `null` when the row must not be drawn at all.
 *
 * Order of the rules is the decision (`docs/phase-d-plan.md` §3):
 *
 *  1. No titled items → `null`.
 *  2. A `GRID`/`HORIZONTAL_GRID` row with at least [COMPACT_GRID_MIN_ITEMS] titled items → the
 *     compact grid, whatever the items are: the server said "grid", so it is drawn as a grid.
 *  3. Otherwise the dominant type's shape: artists → circles, albums → release cards, tracks →
 *     numbered rows, shows → podcast tiles.
 *  4. Everything else — flow, smart tracklist, playlist, channel, radio, user, video link,
 *     `OTHER`, a tie, or no dominant type — keeps [RailPresentation.CARD].
 *
 * `filterable` is not read here and not in any rule: a filterable row is a Flow row and the
 * feature and chip row already represent it.
 */
internal fun railPresentation(section: HomePageSection): RailPresentation? {
    val items = railTitledItems(section)
    if (items.isEmpty()) return null
    if (section.layout == HomePageSectionLayout.GRID || section.layout == HomePageSectionLayout.HORIZONTAL_GRID) {
        if (items.size >= COMPACT_GRID_MIN_ITEMS) return RailPresentation.COMPACT_GRID
    }
    return when (dominantItemType(items)) {
        HomePageItemType.ARTIST -> RailPresentation.ARTIST_CIRCLES
        HomePageItemType.ALBUM -> RailPresentation.RELEASE_CARDS
        HomePageItemType.TRACK -> RailPresentation.NUMBERED_ROWS
        HomePageItemType.SHOW -> RailPresentation.PODCAST_TILES
        // FLOW, SMARTTRACKLIST, PLAYLIST, CHANNEL, RADIO, USER, VIDEO_LINK and OTHER — including
        // any card type a future Deezer release adds — keep the card rail, and so does a row with
        // no dominant type. The fallback is deliberate: an unknown type still draws something.
        HomePageItemType.FLOW,
        HomePageItemType.SMARTTRACKLIST,
        HomePageItemType.PLAYLIST,
        HomePageItemType.CHANNEL,
        HomePageItemType.RADIO,
        HomePageItemType.USER,
        HomePageItemType.VIDEO_LINK,
        HomePageItemType.OTHER,
        null -> RailPresentation.CARD
    }
}

/**
 * The feed's rows as the screen draws them: sections with a presentation, in feed order.
 *
 * A row with no titled item is dropped here rather than by the screen, which is what makes
 * "no items → no rail" a property of this file and testable without Compose.
 */
internal fun railRowsFor(sections: List<HomePageSection>): List<RailRow> =
    sections.mapNotNull { section -> railPresentation(section)?.let { RailRow(section, it) } }

/**
 * Whether tapping this rail's tile opens the item or falls back to a text search for its title.
 *
 * The rule has not changed since the live feed replaced the prototype catalogue: a card is only
 * tappable when [HomePageItem.isOpenable] — an item with no id or target would be a dead tap, so
 * it runs a search instead (`openHomeItem` is the dispatcher). Named so every shape shares one
 * rule and a test can hold it to a table over every item type.
 */
internal fun railOpens(item: HomePageItem): Boolean = item.isOpenable

// ----------------------------------------------------------------------------- composables

/**
 * The card rail: the one shape Home has always had, and the shape D1 uses for every row.
 *
 * Kept byte-for-byte in behaviour from the inline rail it replaces: the same 20 dp / 12 dp row
 * geometry, the same keying, the same `TrosicCard` arguments and the same click rule. Later
 * releases add one sibling composable per shape; none of them edits this one.
 */
@Composable
internal fun RailCardRow(
    items: List<HomePageItem>,
    width: Dp,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(
            items,
            key = { index, item -> "card:${item.title ?: index}:$index" },
        ) { _, item ->
            val title = item.title.orEmpty()
            TrosicCard(
                title = title,
                subtitle = item.subtitle.orEmpty(),
                // The seed only offsets the palette choice on TrosicCard (designArt adds it to the
                // title's own hash). The item's own artwork url is stable and costs nothing.
                seed = designSeed(item.imageUrl),
                width = width,
                large = true,
                explicit = item.track?.explicit == true,
                coverUrl = item.imageUrl,
            ) {
                if (railOpens(item)) onOpen(item) else onSearch(title)
            }
        }
    }
}
