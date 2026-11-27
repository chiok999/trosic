package app.trosic.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.Album
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.Playlist
import app.trosic.core.deezer.SearchRanking
import app.trosic.core.deezer.SearchResults
import app.trosic.core.deezer.SearchSection
import app.trosic.core.deezer.Track

/**
 * The results half of the search overlay.
 *
 * Everything here is driven by [SearchRanking], not by the order Deezer answered in. The reason is
 * the "Top result" card: Deezer's first track for "juice wrld" is a song, and a page that leads
 * with a song when the listener typed an artist's name has got the answer wrong. The ranking puts
 * the artist there because the artist's name matches the query exactly and the song's does not.
 *
 * The page has five states, and they are deliberately distinct:
 *
 *  * still fetching a section -> that section's skeleton, and nothing else about it on screen;
 *  * a section with no rows -> the section is not drawn at all, because an empty heading is noise;
 *  * a section that failed -> its own line with a Retry, and the other three keep their rows;
 *  * nothing found anywhere -> one message, not four empty headings;
 *  * the whole thing failed before any row arrived -> the error, and a Retry for everything.
 *
 * The "All" chip is a preview, never a truncation: every section it shows carries a "See all"
 * that switches to that chip, which is the only reason a short list here is honest.
 */
@Composable
internal fun SearchResultsContent(
    query: String,
    results: SearchResults,
    busy: Boolean,
    pending: Set<SearchSection>,
    failed: Set<SearchSection>,
    error: String?,
    chip: SearchSection,
    explicitAllowed: Boolean,
    onChip: (SearchSection) -> Unit,
    onRetry: (SearchSection) -> Unit,
    onTrack: (Track) -> Unit,
    onTrackActions: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
    onPlaylist: (String) -> Unit,
    onShow: (app.trosic.core.deezer.Show) -> Unit,
    onEpisode: (app.trosic.core.deezer.ShowEpisode) -> Unit,
) {
    val tracks = results.tracks.filter { explicitAllowed || it.explicit != true }
    val safeBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val top = SearchRanking.topResult(results, query)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 40.dp + safeBottom),
    ) {
        item {
            SearchChips(selected = chip, onSelect = onChip, failed = failed)
        }

        // A search that failed before anything arrived has no sections to draw, only the error.
        if (error != null && results.isEmpty) {
            item { SearchFailure(error) { failed.firstOrNull()?.let(onRetry) ?: onRetry(SearchSection.SONGS) } }
            return@LazyColumn
        }

        val nothingYet = busy && results.isEmpty && pending.isNotEmpty()
        if (nothingYet) {
            item { SearchSkeleton(circles = chip == SearchSection.ARTISTS || chip == SearchSection.ALL) }
            return@LazyColumn
        }

        // The best match heads the page on All only. On a single chip the section itself is the
        // answer, and repeating its first row above it would show the same thing twice.
        if (chip == SearchSection.ALL && top != null) {
            item {
                Column(Modifier.padding(bottom = 6.dp)) {
                    Text(
                        "Top result",
                        style = TrosicType.searchGroupTitle,
                        color = T.c.t1,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                    SearchTopResult(
                        hit = top,
                        onTrack = onTrack,
                        onAlbum = onAlbum,
                        onArtist = onArtist,
                        onPlaylist = onPlaylist,
                    )
                }
            }
        }

        val showSongs = chip == SearchSection.ALL || chip == SearchSection.SONGS
        val showArtists = chip == SearchSection.ALL || chip == SearchSection.ARTISTS
        val showAlbums = chip == SearchSection.ALL || chip == SearchSection.ALBUMS
        val showPlaylists = chip == SearchSection.ALL || chip == SearchSection.PLAYLISTS

        // Songs. The row that is already the top result is not repeated underneath it.
        if (showSongs) {
            val topSongId = (top as? SearchRanking.Hit.Song)?.track?.id
            val rows = if (chip == SearchSection.ALL) tracks.filterNot { it.id == topSongId }.take(PREVIEW_SONGS) else tracks.filterNot { it.id == topSongId }
            SearchSectionBlock(
                title = "Songs",
                total = tracks.size,
                shown = rows.size,
                loading = SearchSection.SONGS in pending,
                failed = SearchSection.SONGS in failed,
                onRetry = { onRetry(SearchSection.SONGS) },
                onSeeAll = { onChip(SearchSection.SONGS) },
                preview = chip == SearchSection.ALL,
            ) {
                items(rows, key = { "song:${it.id}" }) { track ->
                    TrosicTrackRow(
                        title = track.title.orEmpty(),
                        artist = track.artistString.orEmpty(),
                        duration = track.durationString.orEmpty(),
                        explicit = track.explicit == true,
                        coverUrl = track.albumArt?.full,
                        // The artist's name in a search row opens that artist: a listener who
                        // reads "Robbery / Juice WRLD" and taps the name is asking for the
                        // artist, not for the song again.
                        onArtist = track.artists.firstOrNull()?.id?.let { id -> { onArtist(id) } },
                        onClick = { onTrack(track) },
                        onMore = { onTrackActions(track) },
                    )
                }
            }
        }

        if (showArtists) {
            val rows = if (chip == SearchSection.ALL) results.artists.take(PREVIEW_ARTISTS) else results.artists
            SearchSectionBlock(
                title = "Artists",
                total = results.artists.size,
                shown = rows.size,
                loading = SearchSection.ARTISTS in pending,
                failed = SearchSection.ARTISTS in failed,
                onRetry = { onRetry(SearchSection.ARTISTS) },
                onSeeAll = { onChip(SearchSection.ARTISTS) },
                preview = chip == SearchSection.ALL,
                skeleton = { SearchSkeletonRows(count = PREVIEW_ARTISTS, circles = true) },
            ) {
                items(rows, key = { "artist:${it.id ?: it.name}" }) { artist ->
                    SearchArtistRow(artist) { artist.id?.let(onArtist) }
                }
            }
        }

        if (showAlbums) {
            val rows = if (chip == SearchSection.ALL) results.albums.take(PREVIEW_ALBUMS) else results.albums
            SearchSectionBlock(
                title = "Albums",
                total = results.albums.size,
                shown = rows.size,
                loading = SearchSection.ALBUMS in pending,
                failed = SearchSection.ALBUMS in failed,
                onRetry = { onRetry(SearchSection.ALBUMS) },
                onSeeAll = { onChip(SearchSection.ALBUMS) },
                preview = chip == SearchSection.ALL,
                skeleton = { SearchSkeletonRows(count = PREVIEW_ALBUMS) },
            ) {
                items(rows, key = { "album:${it.id}" }) { album ->
                    SearchAlbumRow(album) { album.id?.let(onAlbum) }
                }
            }
        }

        if (showPlaylists) {
            val rows = if (chip == SearchSection.ALL) results.playlists.take(PREVIEW_PLAYLISTS) else results.playlists
            SearchSectionBlock(
                title = "Playlists",
                total = results.playlists.size,
                shown = rows.size,
                loading = SearchSection.PLAYLISTS in pending,
                failed = SearchSection.PLAYLISTS in failed,
                onRetry = { onRetry(SearchSection.PLAYLISTS) },
                onSeeAll = { onChip(SearchSection.PLAYLISTS) },
                preview = chip == SearchSection.ALL,
                skeleton = { SearchSkeletonRows(count = PREVIEW_PLAYLISTS) },
            ) {
                items(rows, key = { "playlist:${it.id}" }) { playlist ->
                    SearchPlaylistRow(playlist) { playlist.id?.let(onPlaylist) }
                }
            }
        }

        // Podcasts and episodes are not one of the five chips: they come from the gateway rather
        // than the four public searches, so they arrive in one piece. They are still shown on All
        // and on their own, because dropping them would lose results that used to be reachable.
        if (chip == SearchSection.ALL && results.shows.isNotEmpty()) {
            item {
                Text("Podcasts", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            }
            items(results.shows.take(PREVIEW_ALBUMS), key = { "show:${it.id}" }) { show ->
                SearchArtRow(
                    title = show.name.orEmpty(),
                    subtitle = show.description.orEmpty(),
                    imageUrl = show.art?.full,
                    circle = false,
                    onClick = { onShow(show) },
                )
            }
        }
        if (chip == SearchSection.ALL && results.episodes.isNotEmpty()) {
            item {
                Text("Episodes", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            }
            items(results.episodes.take(PREVIEW_ALBUMS), key = { "episode:${it.id}" }) { episode ->
                SearchArtRow(
                    title = episode.title.orEmpty(),
                    subtitle = episode.show?.name.orEmpty(),
                    imageUrl = episode.show?.art?.full,
                    circle = false,
                    onClick = { onEpisode(episode) },
                )
            }
        }

        // "Nothing found" is one statement about the search, not four headings with no rows.
        val foundNothing = !busy && pending.isEmpty() && results.isEmpty && error == null
        if (foundNothing) {
            item { SearchEmpty(query) }
        }
        // Some sections still loading with nothing drawn yet for them: the skeletons above cover
        // that. Here, a section that failed while others worked gets its own retry, inline.
        if (error != null && !results.isEmpty) {
            item { SearchFailure(error) { onRetry(failed.firstOrNull() ?: SearchSection.SONGS) } }
        }
    }
}

/** How many rows the All chip previews before "See all". */
private const val PREVIEW_SONGS = 5
private const val PREVIEW_ARTISTS = 4
private const val PREVIEW_ALBUMS = 4
private const val PREVIEW_PLAYLISTS = 4

/**
 * One section: its heading, its rows, and the two ways out of a short list.
 *
 * A section with no rows says nothing at all - no heading, no "See all" - unless it is still
 * loading or has failed, in which case it says exactly that and offers the retry. That asymmetry
 * is the point: absence is not news, but a failure is.
 */
@Composable
private fun androidx.compose.foundation.lazy.LazyListScope.SearchSectionBlock(
    title: String,
    total: Int,
    shown: Int,
    loading: Boolean,
    failed: Boolean,
    onRetry: () -> Unit,
    onSeeAll: () -> Unit,
    preview: Boolean,
    skeleton: @Composable () -> Unit = { SearchSkeletonRows(count = 3) },
    rows: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val empty = total == 0
    if (empty && !loading && !failed) return
    item(key = "head:$title") {
        Row(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.weight(1f))
            // Shown whenever the preview is not the whole list, and on a chip whenever there is
            // more than is on screen. A shortened list always offers the way to the rest.
            if (!preview && total > shown) {
                Text("$shown of $total", style = TrosicType.seeAll, color = T.c.t3)
            }
            if (preview && total > shown) {
                Box(Modifier.pressNow(.96f, onSeeAll).padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                    Text("See all", style = TrosicType.seeAll, color = T.c.t2)
                }
            }
        }
    }
    if (failed) {
        item(key = "fail:$title") { SearchSectionFailure(onRetry) }
        return
    }
    if (loading && total == 0) {
        item(key = "load:$title") { skeleton() }
        return
    }
    rows()
    // A section on its own chip that has rows still arriving appends the skeleton below them.
    if (loading) item(key = "more:$title") { skeleton() }
}

/** The best match, drawn as the one card the page leads with. */
@Composable
private fun SearchTopResult(
    hit: SearchRanking.Hit,
    onTrack: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
    onPlaylist: (String) -> Unit,
) {
    val card: TopCard = when (hit) {
        is SearchRanking.Hit.Song -> TopCard(
            title = hit.track.title.orEmpty(),
            subtitle = listOfNotNull("Song", hit.track.artistString?.takeIf(String::isNotBlank)).joinToString(" · "),
            image = hit.track.albumArt?.full,
            circle = false,
            open = { onTrack(hit.track) },
        )

        is SearchRanking.Hit.Performer -> TopCard(
            title = hit.artist.name.orEmpty(),
            subtitle = "Artist",
            image = hit.artist.picture?.full,
            circle = true,
            open = { hit.artist.id?.let(onArtist) },
        )

        is SearchRanking.Hit.Release -> TopCard(
            title = hit.album.title.orEmpty(),
            subtitle = listOfNotNull("Album", hit.album.artistString?.takeIf(String::isNotBlank)).joinToString(" · "),
            image = hit.album.art?.full,
            circle = false,
            open = { hit.album.id?.let(onAlbum) },
        )

        is SearchRanking.Hit.Mix -> TopCard(
            title = hit.playlist.title.orEmpty(),
            subtitle = listOfNotNull("Playlist", hit.playlist.user?.name?.takeIf(String::isNotBlank)).joinToString(" · "),
            image = hit.playlist.image?.full,
            circle = false,
            open = { hit.playlist.id?.let(onPlaylist) },
        )
    }
    SearchArtRow(
        title = card.title,
        subtitle = card.subtitle,
        imageUrl = card.image,
        circle = card.circle,
        artSize = 64.dp,
        titleStyle = TrosicType.cardTitle,
        onClick = card.open,
    )
}

private data class TopCard(
    val title: String,
    val subtitle: String,
    val image: String?,
    val circle: Boolean,
    val open: () -> Unit,
)

@Composable
private fun SearchArtistRow(artist: Artist, onClick: () -> Unit) {
    SearchArtRow(
        title = artist.name.orEmpty(),
        subtitle = "Artist",
        imageUrl = artist.picture?.full,
        circle = true,
        onClick = onClick,
    )
}

@Composable
private fun SearchAlbumRow(album: Album, onClick: () -> Unit) {
    SearchArtRow(
        title = album.title.orEmpty(),
        subtitle = listOfNotNull("Album", album.artistString?.takeIf(String::isNotBlank)).joinToString(" · "),
        imageUrl = album.art?.full,
        circle = false,
        onClick = onClick,
    )
}

@Composable
private fun SearchPlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    SearchArtRow(
        title = playlist.title.orEmpty(),
        subtitle = listOfNotNull("Playlist", playlist.user?.name?.takeIf(String::isNotBlank)).joinToString(" · "),
        imageUrl = playlist.image?.full,
        circle = false,
        onClick = onClick,
    )
}

/**
 * Cover, title and subtitle.
 *
 * The artist name in the subtitle is not a link of its own here: the whole row is the link, and
 * nesting a second press target inside a row that already opens something is how one of them ends
 * up firing on the other's touch.
 */
@Composable
private fun SearchArtRow(
    title: String,
    subtitle: String,
    imageUrl: String?,
    circle: Boolean,
    artSize: androidx.compose.ui.unit.Dp = 48.dp,
    titleStyle: androidx.compose.ui.text.TextStyle = TrosicType.rowTitle,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).pressNow(.97f, onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val art = designArt(title)
        Box(Modifier.size(artSize).clip(if (circle) CircleShape else RoundedCornerShape(8.dp)).background(art.color)) {
            // The existing cover helper: the design tile underneath, the real cover over it when
            // there is one and it is https. A letter is the fallback, not the default.
            DesignCoverImage(url = imageUrl, modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(title.take(1).uppercase(), style = TrosicType.rowArtInitial, color = art.onColor())
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = titleStyle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}


/** The five chips. Their order is the order of the page's sections. */
@Composable
private fun SearchChips(selected: SearchSection, onSelect: (SearchSection) -> Unit, failed: Set<SearchSection>) {
    val labels = listOf(
        SearchSection.ALL to "All",
        SearchSection.SONGS to "Songs",
        SearchSection.ARTISTS to "Artists",
        SearchSection.ALBUMS to "Albums",
        SearchSection.PLAYLISTS to "Playlists",
    )
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(end = 8.dp),
    ) {
        items(labels, key = { it.first.name }) { (section, label) ->
            val active = section == selected
            Row(
                Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(if (active) T.c.t1 else T.c.s1)
                    .border(1.dp, if (active) T.c.t1 else T.c.line2, CircleShape)
                    .pressNow(.95f) { onSelect(section) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(label, style = TrosicType.chip, color = if (active) T.c.bg else T.c.t1)
                // A section that failed says so on its own chip, so the way to it is obvious.
                if (section in failed) Box(Modifier.size(6.dp).clip(CircleShape).background(T.c.danger))
            }
        }
    }
}

/** One section's failure, with the retry that fixes only that section. */
@Composable
private fun SearchSectionFailure(onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(T.c.s1)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Couldn't load this section.", style = TrosicType.settingSub, color = T.c.t2, modifier = Modifier.weight(1f))
        Box(Modifier.pressNow(.95f, onRetry).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text("Retry", style = TrosicType.chip, color = T.c.t1)
        }
    }
}

/** The whole search failed: one message, one retry. */
@Composable
private fun SearchFailure(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Search didn't work", style = TrosicType.searchGroupTitle, color = T.c.t1)
        Text(
            message,
            style = TrosicType.settingSub,
            color = T.c.t3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
        )
        Box(
            Modifier.padding(top = 16.dp).clip(CircleShape).background(T.c.t1)
                .pressNow(.95f, onRetry).padding(horizontal = 22.dp, vertical = 10.dp),
        ) {
            Text("Retry", style = TrosicType.chip, color = T.c.bg)
        }
    }
}

/** Nothing matched. Says what was searched, so it is clear what found nothing. */
@Composable
private fun SearchEmpty(query: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No results", style = TrosicType.searchGroupTitle, color = T.c.t1)
        Text(
            "Nothing matched \"$query\".",
            style = TrosicType.emptyText,
            color = T.c.t3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * A section still on its way.
 *
 * A real skeleton - the shapes the rows will be - rather than a spinner, because the page is
 * already half-full by the time this shows and a spinner would read as "the page is broken"
 * instead of "this part is coming".
 */
@Composable
private fun SearchSkeletonRows(count: Int, circles: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        repeat(count) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ShimmerBlock(48.dp, if (circles) CircleShape else RoundedCornerShape(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShimmerBlock(height = 12.dp, shape = RoundedCornerShape(4.dp), widthFraction = .62f)
                    ShimmerBlock(height = 10.dp, shape = RoundedCornerShape(4.dp), widthFraction = .38f)
                }
            }
        }
    }
}

@Composable
private fun SearchSkeleton(circles: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        ShimmerBlock(height = 14.dp, shape = RoundedCornerShape(4.dp), widthFraction = .3f)
        Box(Modifier.height(14.dp))
        SearchSkeletonRows(count = 3, circles = circles)
    }
}

/**
 * One grey block that breathes.
 *
 * The alpha is animated rather than a gradient swept across it: the sweep needs a shader and a
 * measuring pass per block, and at this scale the pulse reads the same.
 */
@Composable
private fun ShimmerBlock(
    size: androidx.compose.ui.unit.Dp = 0.dp,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(4.dp),
    height: androidx.compose.ui.unit.Dp = 0.dp,
    widthFraction: Float = 1f,
) {
    val reduce = LocalReduceMotion.current
    val shimmer = rememberInfiniteTransition(label = "searchShimmer")
    val pulse by shimmer.animateFloat(
        initialValue = .45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (reduce) 0 else 900, easing = CubicBezierEasing(.4f, 0f, .6f, 1f)),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "searchShimmerAlpha",
    )
    val base = Modifier
        .then(if (size > 0.dp) Modifier.size(size) else Modifier.fillMaxWidth(widthFraction).height(height))
        .clip(shape)
        .background(T.c.s2)
    Box(Modifier.graphicsLayer { alpha = pulse }.then(base))
}
