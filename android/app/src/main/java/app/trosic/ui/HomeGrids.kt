package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection

/**
 * The home screen's two-column grids: §12 favourite artists and §13 made-for-your-mood.
 *
 * The selection is a pure function on purpose. The one rule that matters here is the honesty rule
 * that has governed every release since the static catalogue was deleted: **a section appears only
 * because the feed contained it**. Nothing in this file knows the string "Your favourite artists";
 * the heading is always the section's own title, so if Deezer does not send such a row, the grid
 * is absent rather than empty or invented.
 *
 * Which section is which is decided by *what the items are*, not what the row is called - the same
 * decision the phase-3 plan settled on (`docs/home-phase3-plan.md` §2), for the same reason: a row
 * can be renamed server-side at any time, and title matching would silently collapse every grid
 * back to a plain rail the moment it was.
 */

/** The two grids the home screen has, exactly as the document draws them. */
internal enum class HomeGridKind { ARTISTS, MOODS }

/** How many tiles a home grid draws. §12/§13 draw two; the rest are behind `See all`. */
internal const val HOME_GRID_TILES = 2

/** Item types §12 draws as portraits: an artist, with a real id behind the tap. */
internal val HOME_ARTIST_TYPES: Set<HomePageItemType> = setOf(HomePageItemType.ARTIST)

/** Adapt Deezer's complete saved-artist profile tab for the shared circular Home rail. */
internal fun favoriteArtistHomeItems(artists: List<Artist>): List<HomePageItem> =
    artists.map { artist -> HomePageItem(type = HomePageItemType.ARTIST, artist = artist) }

/**
 * Item types §13 draws as mood tiles.
 *
 * Playlists and smart tracklists, which is what a "mood" row actually is on Deezer. Albums are
 * deliberately not here: an album is a release, and drawing one as a mood tile would be the app
 * asserting a category the feed never gave it.
 */
internal val HOME_MOOD_TYPES: Set<HomePageItemType> =
    setOf(HomePageItemType.PLAYLIST, HomePageItemType.SMARTTRACKLIST)

/** One card in a home grid: the live item, its caption, and the artwork behind it. */
internal data class HomeGridCard(
    val item: HomePageItem,
    val title: String,
    val imageUrl: String?,
)

/**
 * A row that qualified as a grid.
 *
 * [index] is the section's position in the home feed. It is carried so the generic rail list can
 * drop exactly this section - a data-class equality check would also drop an unrelated section
 * that happened to be identical, and an index survives a feed that repeats a row verbatim.
 */
internal data class HomeGrid(
    val index: Int,
    val section: HomePageSection,
    /** Which grid this is. Decides the artwork ratio and the caption, nothing else. */
    val kind: HomeGridKind,
    /** The section's own title. Never a constant from this file. */
    val title: String,
    val cards: List<HomeGridCard>,
)

/**
 * The first section that is dominantly [types], as a grid of at most [tiles] cards.
 *
 * "Dominantly" is the guard against a mixed row: a row of twelve albums with one featured artist
 * in it must not be redrawn as a portrait grid. A section qualifies when at least half of its
 * titled items are eligible *and* there are at least two of them - one card alone in a two-column
 * grid reads as a rendering fault, not as a section.
 */
internal fun homeGrid(
    sections: List<HomePageSection>,
    kind: HomeGridKind,
    types: Set<HomePageItemType>,
    tiles: Int = HOME_GRID_TILES,
    excluded: Set<Int> = emptySet(),
): HomeGrid? {
    for ((index, section) in sections.withIndex()) {
        if (index in excluded) continue
        val sectionTitle = section.title?.trim()?.takeIf { it.isNotBlank() } ?: continue
        val titled = section.items.count { it.title?.isNotBlank() == true }
        val eligible = section.items.filter {
            it.type in types && it.isOpenable && it.title?.isNotBlank() == true
        }
        if (eligible.size < HOME_GRID_TILES) continue
        if (eligible.size * 2 < titled) continue

        // A feed repeats the same artist across several cards. Two identical portraits side by
        // side is a duplicate, not a grid.
        val seen = mutableSetOf<String>()
        val cards = eligible.mapNotNull { item ->
            val name = item.title!!.trim()
            if (!seen.add(name.lowercase())) return@mapNotNull null
            HomeGridCard(item = item, title = name, imageUrl = item.imageUrl)
        }.take(tiles)
        // §12 draws two portraits. One card alone reads as a rendering fault rather than as a
        // section, and the data does not support a second - so the row is left to the plain rails
        // below instead of being promoted to a grid that cannot fill itself.
        if (cards.size < HOME_GRID_TILES) continue
        return HomeGrid(index = index, section = section, kind = kind, title = sectionTitle, cards = cards)
    }
    return null
}

/** §12's row: artists, drawn as two slightly landscape portraits. */
internal fun homeArtistGrid(sections: List<HomePageSection>): HomeGrid? =
    homeGrid(sections, HomeGridKind.ARTISTS, HOME_ARTIST_TYPES)

/** §13's row: mood mixes, drawn as two short tiles. Never the section the artists grid took. */
internal fun homeMoodGrid(sections: List<HomePageSection>, artistGrid: HomeGrid? = null): HomeGrid? =
    homeGrid(
        sections = sections,
        kind = HomeGridKind.MOODS,
        types = HOME_MOOD_TYPES,
        excluded = setOfNotNull(artistGrid?.index),
    )

/**
 * The feed's remaining sections, in their original order, without the rows a grid consumed.
 *
 * The grids sit where §7 puts them - above the feed's other rails - so the rows they were built
 * from must not also appear lower down, or every artist row would be drawn twice on one screen.
 */
internal fun homeRailSections(
    sections: List<HomePageSection>,
    grids: List<HomeGrid?>,
    favoriteArtists: List<Artist> = emptyList(),
): List<HomePageSection> {
    val consumed = grids.filterNotNull().map { it.index }.toSet()
    val favoriteIds = favoriteArtists.mapNotNull { it.id }.toSet()
    return sections.filterIndexed { index, section ->
        if (index in consumed) return@filterIndexed false

        // The saved-artist profile tab is rendered separately as the complete circular rail.
        // Deezer can also send a capped artist-only Home row containing those same saved artists;
        // drawing both duplicates the same set. Suppress only an all-artist row with at least two
        // real IDs, all of which are already represented by the saved-artist rail. Mixed rows and
        // rows containing any non-favourite artist remain editorial feed content.
        val titled = section.items.filter { it.title?.isNotBlank() == true }
        val duplicateSavedArtists = favoriteIds.isNotEmpty() &&
            titled.size >= HOME_GRID_TILES &&
            titled.all { item ->
                item.type == HomePageItemType.ARTIST &&
                    item.artist?.id?.let(favoriteIds::contains) == true
            }
        !duplicateSavedArtists
    }
}
// ----------------------------------------------------------------------------- geometry
//
// §12/§13 are specified at 390 ("each column is 173 pixels wide", "target around 173 x 152"), and
// §17 forbids scaling the page to fit. So the column is derived from the live width and the box
// height follows from the aspect ratio: a fixed 173 dp column is what puts a 320 dp phone into
// horizontal overflow, which §24 rejects explicitly.

/** §12: the portraits are slightly landscape, not square and not circles. */
internal fun homeArtistImageHeight(columnWidth: Float): Float = columnWidth / HOME_ARTIST_ASPECT

/** §13: two short tiles, roughly 1.84:1 - 173 x 94 at the reference width. */
internal fun homeMoodTileHeight(columnWidth: Float): Float = columnWidth / HOME_MOOD_ASPECT

// ----------------------------------------------------------------------------- composables

/**
 * A section heading with its `See all`, per §12: heading takes the flexible space, the action
 * never shrinks, and there is at least 8 dp between them.
 *
 * The 44 dp action target is the row's own height rather than something added to it, which is the
 * point §12 makes about not letting an invisible target inflate the section spacing. The heading
 * text is centred inside that height, so the artwork starts immediately under the row and the
 * optical gap from the text to it is the 10 dp of bottom slack - near enough to §6's 8 dp that
 * spending a whole extra spacer on the difference would be the mistake, not the fidelity.
 */
@Composable
internal fun HomeGridHeading(title: String, onSeeAll: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = TrosicType.sectionTitle,
            color = T.c.t1,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (onSeeAll != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(Radius.small))
                    .pressScale(.96f, onSeeAll),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "See all",
                    style = TrosicType.seeAllLink,
                    color = T.c.t3,
                    maxLines = 1,
                    // The text is wider than the 44 dp box at large font scales; the box keeps the
                    // target, the text keeps its natural width, and the row's `spacedBy` keeps the
                    // 8 dp separation from the heading.
                    modifier = Modifier.widthIn(min = 44.dp),
                )
            }
        }
    }
}

/** Number of cards shown in each visual line of a multi-row Home grid. */
internal const val HOME_GRID_ROW_SIZE = 3

/** Split feed order into display rows without reordering or dropping entries. */
internal fun homeGridRows(cards: List<HomeGridCard>): List<List<HomeGridCard>> =
    if (cards.size <= HOME_GRID_ROW_SIZE) listOf(cards).filter { it.isNotEmpty() }
    else cards.chunked((cards.size + 1) / 2)

/**
 * One separate LazyRow and remembered LazyListState per visual row. Distinct row keys and item
 * keys keep Compose state local to that row while the containing Home LazyColumn scrolls vertically.
 */
@Composable
private fun <T> IndependentGridRows(
    rows: List<List<T>>,
    rowKey: (T) -> String,
    content: @Composable (T, Modifier) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap)) {
        rows.forEachIndexed { rowIndex, rowItems ->
            key(rowIndex) {
                val state = rememberLazyListState()
                LazyRow(
                    state = state,
                    modifier = Modifier.testTag("home-grid-row-$rowIndex"),
                    horizontalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap),
                ) {
                    itemsIndexed(rowItems, key = { index, item -> "grid:$rowIndex:${rowKey(item)}:$index" }) { _, item ->
                        content(item, Modifier)
                    }
                }
            }
        }
    }
}

/** §12's artist rows. A single visual row retains the prior static layout. */
@Composable
internal fun HomeArtistGrid(
    cards: List<HomeGridCard>,
    cardWidth: Dp,
    onOpen: (HomeGridCard) -> Unit,
) {
    if (cards.size <= 2) {
        Row(horizontalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap)) {
            cards.forEach { card -> ArtistPortrait(card, Modifier.width(cardWidth)) { onOpen(card) } }
        }
    } else {
        IndependentGridRows(homeGridRows(cards), { it.item.artist?.id ?: it.title }) { card, _ ->
            ArtistPortrait(card, Modifier.width(cardWidth)) { onOpen(card) }
        }
    }
}

@Composable
private fun ArtistPortrait(card: HomeGridCard, modifier: Modifier, onClick: () -> Unit) {
    val art = designArt(card.title)
    Column(modifier.pressScale(.97f, onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(HOME_ARTIST_ASPECT)
                .clip(RoundedCornerShape(Radius.artwork))
                .background(art.color),
        ) {
            DesignCoverImage(card.imageUrl, Modifier.fillMaxSize()) {
                Text(
                    card.title.take(1).uppercase(),
                    style = TrosicType.chartArtInitial,
                    color = art.onColor(),
                    maxLines = 1,
                )
            }
        }
        Text(
            card.title,
            style = TrosicType.artistName,
            color = T.c.t1,
            // Two lines are reserved for every card so a long name does not make its own column
            // taller than its neighbour's and knock the next row's images out of line (§12).
            modifier = Modifier.padding(top = HomeSpacing.captionGap).heightIn(min = 36.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * §13's mood tiles: two per row at 1.84:1, title inset 14, 17/21 at weight 700 in white.
 *
 * The only gradient here is the local scrim inside the artwork, which §13 allows in as many words
 * ("a restrained local scrim within the artwork is acceptable when needed for legibility"). It is
 * not a page gradient: it is clipped to the tile, and it exists because a white title has to
 * survive a bright sunset. At 60 % black over pure white artwork the composite is ~#666, which is
 * 5.7:1 against white - so the title is legible over *any* picture, not just the reference's.
 */
@Composable
internal fun HomeMoodGrid(
    cards: List<HomeGridCard>,
    cardWidth: Dp,
    onOpen: (HomeGridCard) -> Unit,
) {
    if (cards.size <= 2) {
        Row(horizontalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap)) {
            cards.forEach { card -> MoodTile(card, Modifier.width(cardWidth)) { onOpen(card) } }
        }
    } else {
        IndependentGridRows(homeGridRows(cards), { it.item.playlist?.id ?: it.item.smartTrackList?.id ?: it.title }) { card, _ ->
            MoodTile(card, Modifier.width(cardWidth)) { onOpen(card) }
        }
    }
}

@Composable
private fun MoodTile(card: HomeGridCard, modifier: Modifier, onClick: () -> Unit) {
    val art = designArt(card.title)
    Box(
        modifier
            .aspectRatio(HOME_MOOD_ASPECT)
            .clip(RoundedCornerShape(Radius.artwork))
            .background(art.color)
            .pressScale(.97f, onClick),
    ) {
        DesignCoverImage(card.imageUrl, Modifier.fillMaxSize()) {}
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = MOOD_SCRIM_ALPHA),
                    0.72f to Color.Transparent,
                ),
            ),
        )
        Text(
            card.title,
            style = TrosicType.playlistTitle,
            color = Color.White,
            // §13: 14 from the left, about 14 from the top.
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = HomeSpacing.moodTitleInset, top = HomeSpacing.moodTitleInset, end = HomeSpacing.moodTitleInset),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One §12/§13 section: its heading, its `See all`, and its two-column grid - all inside one page
 * gutter, so the heading sits on exactly the artwork's left edge.
 *
 * [topPadding] is the caller's, because the first grid follows the filter row (§6: 24) and the
 * second follows the first (§6: 24). Both are the document's gap *minus* the heading row's own
 * slack, so the extra 44 dp touch target does not silently stretch the section break.
 */
@Composable
internal fun HomeGridSection(
    grid: HomeGrid,
    gutter: Dp,
    topPadding: Dp,
    maxContentWidth: Dp,
    onSeeAll: () -> Unit,
    onOpenItem: (HomePageItem) -> Unit,
) {
    Column(
        // Capped before it fills, for the reason in the search surface: `fillMaxWidth` first
        // pins the width to the parent and leaves a later `widthIn` nothing to cap.
        Modifier.widthIn(max = maxContentWidth).fillMaxWidth()
            .padding(top = topPadding, start = gutter, end = gutter),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = if (grid.cards.size <= HOME_GRID_ROW_SIZE) {
                (maxWidth - HomeSpacing.gridGap * (grid.cards.size - 1)).coerceAtLeast(0.dp) / grid.cards.size.coerceAtLeast(1)
            } else {
                (maxWidth - HomeSpacing.gridGap * (HOME_GRID_ROW_SIZE - 1)).coerceAtLeast(0.dp) / HOME_GRID_ROW_SIZE
            }
            HomeGridHeading(grid.title) { onSeeAll() }
            when (grid.kind) {
                HomeGridKind.ARTISTS -> HomeArtistGrid(grid.cards, cardWidth) { onOpenItem(it.item) }
                HomeGridKind.MOODS -> HomeMoodGrid(grid.cards, cardWidth) { onOpenItem(it.item) }
            }
        }
        // The heading and its section content share BoxWithConstraints so rail card widths use
        // the actual capped content width, not a guessed device width.
    }
}

/**
 * The scrim's peak opacity.
 *
 * 0.6 is the smallest value that keeps white text at 4.5:1 over a fully white photograph (5.7:1).
 * Anything lighter starts failing on exactly the bright sunsets the reference uses.
 */
internal const val MOOD_SCRIM_ALPHA = 0.6f
