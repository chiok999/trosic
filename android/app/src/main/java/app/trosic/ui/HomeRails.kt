package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.ArtistDiscography
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import app.trosic.core.deezer.Track
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.trosic.downloads.DownloadRegistry
import androidx.compose.runtime.getValue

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
 * D1 (1.10.39) wired the classifier only, with every shape drawing the card rail. D2 (1.10.40)
 * adds the compact 2-row grid; D3–D6 replace one more branch each as their composables land, so
 * the classification was proven before any drawing code existed. `LARGE_SQUARE_MIX` from the
 * phase-3 plan is deliberately absent until a size for it exists — an enum value nothing draws
 * would be a dead branch.
 */

/** The rail shapes Home knows. `CARD` is the fallback and the shape every row has drawn until now. */
internal enum class RailPresentation {
    /** Today's `TrosicCard` rail at `homeCardWidth`. The default for anything unrecognised. */
    CARD,

    /** D2: a two-row `GRID` / `HORIZONTAL_GRID`, each visual row independently scrollable. */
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

// ----------------------------------------------------------------------------- geometry

/**
 * How many compact-grid columns fit across the content column before the rail scrolls.
 *
 * Three, the same count as the visible card rail's `2.15-ish` stops: a 2-row grid column holds
 * two cards, so three columns show six cards at once without shrinking a card below the row's
 * own `homeCardWidth` floor at the narrow end (see the test's arithmetic at 320-440 dp).
 * `docs/phase-d-plan.md` D2: the reference names the shape and gives no size, so this is derived
 * with a live-width method rather than a fixed 390 dp guess.
 */
internal const val COMPACT_GRID_COLUMNS_VISIBLE = 3

/** How many cards one compact-grid column holds. The shape's name is the rule: a 2-row grid. */
internal const val COMPACT_GRID_ROWS = 2

/**
 * One compact-grid column's width: the content column minus the rail's own 20 dp gutter either
 * side and the 12 dp gaps between the visible columns, divided by the columns that show.
 *
 * Derived from the live window width (capped at [HOME_CONTENT_MAX_WIDTH]) rather than a fixed
 * 390 dp number, so a 320 dp phone or an unfolded 900 dp window is still arithmetic rather than
 * overflow. `coerceAtLeast(0.dp)`: a nonsense width yields no column rather than a negative one.
 */
internal fun compactRailColumnWidth(windowWidth: Dp): Dp {
    val content = minOf(windowWidth, HOME_CONTENT_MAX_WIDTH)
    val gaps = Spacing.md * (COMPACT_GRID_COLUMNS_VISIBLE - 1)
    return ((content - 40.dp - gaps) / COMPACT_GRID_COLUMNS_VISIBLE).coerceAtLeast(0.dp)
}

/**
 * Two independent scroll rows for a compact grid, preserving the feed's column-major ordering.
 *
 * The feed serializes cards in pairs: A(top), B(bottom), C(top), D(bottom). Deinterleave into
 * [A, C] and [B, D] so each visual row can own a separate horizontal LazyRow. No item is capped
 * or discarded; an odd final card remains in the top row.
 */
internal fun railGridRows(items: List<HomePageItem>): List<List<HomePageItem>> {
    if (items.isEmpty()) return emptyList()
    val rows = List(COMPACT_GRID_ROWS) { row ->
        items.filterIndexed { index, _ -> index % COMPACT_GRID_ROWS == row }
    }
    return rows.filter { it.isNotEmpty() }
}

/** D3: the artist circle's diameter, from the phase-3 plan §3.3 ("112 dp artist circle"). */
internal val ArtistCircleSize = 112.dp

/**
 * The two-letter monogram a portrait falls back to when its photo has not loaded.
 *
 * The `ArtistItem` rule (`DesignOverlays.kt`), as a pure function: the first letter of the first
 * two words, uppercased. "Noah Kahan" -> "NK"; a one-word name gives its one letter; blank gives
 * an empty string, which draws nothing.
 */
internal fun artistInitials(name: String): String =
    name.trim().split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .map { it.first().uppercaseChar().toString() }
        .joinToString("")

/** D4: the release card's size, from the phase-3 plan §3.3 ("280×120 release card"). */
internal val ReleaseCardWidth = 280.dp
internal val ReleaseCardHeight = 120.dp

/** D4: the square artwork at the release card's leading edge - the card's own height. */
internal val ReleaseCardArtSize = 120.dp

/**
 * The release year a release card can honestly print, or `null` when the album carries no usable
 * date. Named `railReleaseYear` because `DesignScreens.kt` already has a file-private
 * `releaseYear` with the same signature in this package.
 *
 * Wraps `ArtistDiscography.yearOf`, which already rejects `0000-00-00` and anything outside
 * 1900–2200 (`ArtistDiscography.kt:129-135`). The card prints the year only when this returns
 * one; the plan is explicit that a card never invents a date (`docs/phase-d-plan.md` D4).
 */
internal fun railReleaseYear(item: HomePageItem): Int? =
    ArtistDiscography.yearOf(item.album?.releaseDate)

/**
 * D5: the number a row prints for the item at [index] in the built (titled) list.
 *
 * The number is **feed order** - one-based, contiguous, no gaps - not a chart rank. The home
 * feed carries no rank (its `RANK` field on a chart row is Deezer popularity, not a position),
 * so printing a rank would be a claim the feed never made (`pipeline.md:903`,
 * `docs/phase-d-plan.md` §2 and O2). Untitled items are filtered out before numbering, so they
 * never consume a number.
 */
internal fun chartRowNumber(index: Int): Int = index + 1

/** D5: the items a numbered rail actually prints - titled only, in feed order. */
internal fun numberedRailItems(section: HomePageSection): List<HomePageItem> =
    railTitledItems(section)

/** D6: the podcast tile's side, from the phase-3 plan §3.3 ("140 dp podcast tiles"). */
internal val PodcastTileSize = 140.dp

// ----------------------------------------------------------------------------- composables

/**
 * One rail card: the shared body of every shape that draws cards.
 *
 * This is the `TrosicCard` call the inline rail always made - title, subtitle, the item's own
 * artwork-url seed, `large = true`, the explicit flag, the cover url and the click rule - lifted
 * out so the card rail and the compact grid cannot drift apart. Behaviour is unchanged.
 */
@Composable
private fun RailCardTile(
    item: HomePageItem,
    width: Dp,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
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

/**
 * The card rail: the one shape Home has always had, and the fallback for anything unrecognised.
 *
 * Kept byte-for-byte in behaviour from the inline rail D1 replaced: the same 20 dp / 12 dp row
 * geometry, the same keying, the same `TrosicCard` arguments through [RailCardTile] and the same
 * click rule.
 */
@Composable
internal fun RailCardRow(
    items: List<HomePageItem>,
    width: Dp,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        itemsIndexed(
            items,
            key = { index, item -> "card:${item.title ?: index}:$index" },
        ) { _, item ->
            RailCardTile(item, width, onOpen, onSearch)
        }
    }
}

/**
 * D2: the compact two-row grid, with one independent LazyRow per visual row.
 *
 * A single LazyRow of two-card columns made a swipe move both lines together. The feed still
 * arrives in column-major pairs; [railGridRows] deinterleaves it, and each keyed LazyRow owns its
 * own horizontal scroll state. Card width stays bounded and every item is drawn.
 */
@Composable
internal fun RailCompactGrid(
    items: List<HomePageItem>,
    columnWidth: Dp,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    val rows = railGridRows(items)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        rows.forEachIndexed { rowIndex, rowItems ->
            key(rowIndex) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    itemsIndexed(
                        rowItems,
                        key = { index, item -> "grid:$rowIndex:${item.title ?: index}:$index" },
                    ) { _, item ->
                        Box(Modifier.width(columnWidth)) {
                            RailCardTile(item, columnWidth, onOpen, onSearch)
                        }
                    }
                }
            }
        }
    }
}

/**
 * D3: an artist-dominant row as 112 dp circular portraits.
 *
 * The shape §12's portrait grid takes is a rectangle; a second artist row that the grid did not
 * claim is drawn as circles, the artist-tile shape the app already uses in search and on the
 * channel screen (`ArtistItem`, 78 dp there) at the phase plan's 112 dp. The monogram sits
 * *behind* the photo as the fallback, never as an alternative to it, so a portrait that fails to
 * load is still the artist's tile rather than a blank disc. The subtitle is the item's own - for
 * an artist that is `"N fans"` when Deezer sent a fan count - and the line is omitted when there
 * is none rather than filled in.
 */
@Composable
internal fun RailArtistCircles(
    items: List<HomePageItem>,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        itemsIndexed(
            items,
            key = { index, item -> "artist:${item.title ?: index}:$index" },
        ) { _, item ->
            RailArtistCircle(item, onOpen, onSearch)
        }
    }
}

@Composable
private fun RailArtistCircle(
    item: HomePageItem,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    val title = item.title.orEmpty()
    val art = designArt(title)
    val fans = item.subtitle?.takeIf { it.isNotBlank() }
    val opens: () -> Unit = { if (railOpens(item)) onOpen(item) else onSearch(title) }
    Column(
        modifier = Modifier.width(ArtistCircleSize).pressScale(.94f, opens),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(ArtistCircleSize).clip(CircleShape).background(art.color),
            contentAlignment = Alignment.Center,
        ) {
            DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {
                Text(
                    artistInitials(title),
                    style = TrosicType.artistInitials,
                    color = art.onColor(),
                    maxLines = 1,
                )
            }
        }
        Text(
            title,
            style = TrosicType.artistName,
            color = T.c.t1,
            modifier = Modifier.padding(top = Spacing.sm),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (fans != null) {
            Text(
                fans,
                style = TrosicType.artistFans,
                color = T.c.t3,
                modifier = Modifier.padding(top = Spacing.xs),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * D4: an album-dominant row as 280×120 release cards.
 *
 * A wide card with the 120 dp square artwork at its leading edge and a 12/16 padded text column:
 * the album title (two lines, ellipsised), the artist line from the item's own subtitle
 * (`album.artistString`) and - only when the album actually carries a usable date - the release
 * year. No explicit badge: the home feed's album item has no explicit flag, so drawing one would
 * be a guess. The click is the shared `railOpens` rule, like every other shape.
 */
@Composable
internal fun RailReleaseCards(
    items: List<HomePageItem>,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        itemsIndexed(
            items,
            key = { index, item -> "release:${item.title ?: index}:$index" },
        ) { _, item ->
            RailReleaseCard(item, onOpen, onSearch)
        }
    }
}

@Composable
private fun RailReleaseCard(
    item: HomePageItem,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    val title = item.title.orEmpty()
    val artist = item.subtitle?.takeIf { it.isNotBlank() }
    val year = railReleaseYear(item)
    val art = designArt(title)
    val shape = RoundedCornerShape(Radius.card)
    val opens: () -> Unit = { if (railOpens(item)) onOpen(item) else onSearch(title) }
    Row(
        modifier = Modifier
            .width(ReleaseCardWidth)
            .height(ReleaseCardHeight)
            .clip(shape)
            .background(T.c.s1)
            .border(1.dp, T.c.line, shape)
            .pressScale(.97f, opens),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(ReleaseCardArtSize).background(art.color),
            contentAlignment = Alignment.Center,
        ) {
            DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {
                Text(
                    title.take(1).uppercase(),
                    style = TrosicType.chartArtInitial,
                    color = art.onColor(),
                    maxLines = 1,
                )
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            Text(
                title,
                style = TrosicType.cardTitle,
                color = T.c.t1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (artist != null) {
                Text(
                    artist,
                    style = TrosicType.cardSub,
                    color = T.c.t3,
                    modifier = Modifier.padding(top = Spacing.xs),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (year != null) {
                Text(
                    year.toString(),
                    style = TrosicType.libraryNote,
                    color = T.c.t3,
                    modifier = Modifier.padding(top = Spacing.xs),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * D5: a track-dominant row as a vertical run of numbered rows.
 *
 * One `Column` inside the existing `LazyColumn` item - not a nested `LazyRow` - reusing
 * `TrosicTrackRow(numbered = …)`, the same component Explore's Top charts uses via
 * `PublicChartRow`, so the two chart surfaces agree visually. The number is feed order
 * (`chartRowNumber`), never a chart rank: the feed carries none and the label is not ours to
 * invent. Untitled items are skipped before numbering, so they never consume a number.
 *
 * No `onArtist` target: the home feed's track item does not guarantee an artist id, and a
 * target that cannot open is a dead tap. The click is the shared `railOpens` rule. No cap on
 * the row count (O2): draw every titled item the section sent.
 */
@Composable
internal fun RailNumberedRows(
    items: List<HomePageItem>,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
    onTrackActions: (Track) -> Unit,
) {
    val titled = items.filter { it.title?.isNotBlank() == true }
    val downloadedIds by DownloadRegistry.downloadedIds.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        titled.forEachIndexed { index, item ->
            val title = item.title.orEmpty()
            val track = item.track
            TrosicTrackRow(
                title = title,
                artist = track?.artistString.orEmpty(),
                duration = track?.durationString.orEmpty(),
                explicit = track?.explicit == true,
                downloaded = track?.id != null && track.id in downloadedIds,
                numbered = chartRowNumber(index),
                coverUrl = item.imageUrl,
                onClick = { if (railOpens(item)) onOpen(item) else onSearch(title) },
                onMore = track?.let { song -> { onTrackActions(song) } },
            )
        }
    }
}

/**
 * D6: a show-dominant row as 140 dp podcast tiles.
 *
 * A 140 dp square art tile with the show name below in `cardTitle` (two lines, ellipsised). No
 * subtitle line: `Show` has no fans or episode-count field (`Models.kt:433-438`) and
 * `SHOW_DESCRIPTION` is free prose - the item's subtitle for a show *is* that description, so
 * printing it here would put a paragraph under a square tile and printing a number would be
 * invented. The monogram behind the photo is the only fallback, as on every other rail shape.
 */
@Composable
internal fun RailPodcastTiles(
    items: List<HomePageItem>,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        itemsIndexed(
            items,
            key = { index, item -> "podcast:${item.title ?: index}:$index" },
        ) { _, item ->
            RailPodcastTile(item, onOpen, onSearch)
        }
    }
}

@Composable
private fun RailPodcastTile(
    item: HomePageItem,
    onOpen: (HomePageItem) -> Unit,
    onSearch: (String) -> Unit,
) {
    val title = item.title.orEmpty()
    val art = designArt(title)
    val opens: () -> Unit = { if (railOpens(item)) onOpen(item) else onSearch(title) }
    Column(
        modifier = Modifier.width(PodcastTileSize).pressScale(.97f, opens),
    ) {
        Box(
            Modifier.size(PodcastTileSize).clip(RoundedCornerShape(Radius.card)).background(art.color),
            contentAlignment = Alignment.Center,
        ) {
            DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {
                Text(
                    title.take(1).uppercase(),
                    style = TrosicType.chartArtInitial,
                    color = art.onColor(),
                    maxLines = 1,
                )
            }
        }
        Text(
            title,
            style = TrosicType.cardTitle,
            color = T.c.t1,
            modifier = Modifier.padding(top = Spacing.sm),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
