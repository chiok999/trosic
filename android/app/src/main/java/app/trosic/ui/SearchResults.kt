package app.trosic.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.trosic.downloads.DownloadRegistry
import androidx.compose.runtime.getValue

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
    val downloadedIds by DownloadRegistry.downloadedIds.collectAsStateWithLifecycle()
    val tracks = results.tracks.filter { explicitAllowed || it.explicit != true }
    val safeBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val top = SearchRanking.topResult(results, query)
    val listState = rememberLazyListState()
    LaunchedEffect(query, chip) { listState.scrollToItem(0) }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        // The shared inset, not a magic 40 dp. The overlay happens to draw above the mini player
        // today, so nothing is hidden yet - but the last row would be the first casualty of any
        // reordering, and a number written here cannot follow that.
        contentPadding = PaddingValues(
            start = Spacing.xl,
            end = Spacing.xl,
            top = Spacing.xs,
            bottom = LocalBottomInset.current + safeBottom,
        ),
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
                Column(Modifier.padding(bottom = Spacing.step6)) {
                    Text(
                        "Top result",
                        style = TrosicType.searchGroupTitle,
                        color = T.c.t1,
                        modifier = Modifier.padding(bottom = Spacing.step10),
                    )
                    SearchTopResult(
                        hit = top,
                        onTrack = onTrack,
                        onAlbum = onAlbum,
                        onArtist = onArtist,
                        onPlaylist = onPlaylist,
                        onTrackActions = onTrackActions,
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
            val songRows = if (chip == SearchSection.ALL) tracks.filterNot { it.id == topSongId }.take(PREVIEW_SONGS) else tracks
            val songEmpty = songRows.isEmpty()
            if (!songEmpty || SearchSection.SONGS in pending || SearchSection.SONGS in failed) {
                item(key = "head:Songs") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Songs", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.weight(1f))
                        if (chip != SearchSection.ALL && tracks.size > songRows.size) {
                            Text("${songRows.size} of ${tracks.size}", style = TrosicType.seeAll, color = T.c.t3)
                        }
                        if (chip == SearchSection.ALL && tracks.size > songRows.size) {
                            Box(Modifier.pressNow(scale = .96f, onClick = { onChip(SearchSection.SONGS) }).padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs)) {
                                Text("See all", style = TrosicType.seeAll, color = T.c.t2)
                            }
                        }
                    }
                }
                if (SearchSection.SONGS in failed) {
                    item(key = "fail:Songs") { SearchSectionFailure { onRetry(SearchSection.SONGS) } }
                } else if (SearchSection.SONGS in pending && songRows.isEmpty()) {
                    item(key = "load:Songs") { SearchSkeletonRows(count = PREVIEW_SONGS) }
                } else {
                    itemsIndexed(songRows, key = { index, track -> "song:${track.id.orEmpty()}:$index" }) { _, track ->
                        TrosicTrackRow(
                            title = track.title.orEmpty(),
                            artist = track.artistString.orEmpty(),
                            duration = track.durationString.orEmpty(),
                            explicit = track.explicit == true,
                            downloaded = track.id != null && track.id in downloadedIds,
                            coverUrl = track.albumArt?.full,
                            onArtist = track.artists.firstOrNull()?.id?.let { id -> { onArtist(id) } },
                            onClick = { onTrack(track) },
                            onMore = { onTrackActions(track) },
                        )
                    }
                    if (SearchSection.SONGS in pending) item(key = "more:Songs") { SearchSkeletonRows(count = PREVIEW_SONGS) }
                }
            }
        }

        if (showArtists) {
            val artistRows = if (chip == SearchSection.ALL) results.artists.take(PREVIEW_ARTISTS) else results.artists
            val artistEmpty = artistRows.isEmpty()
            if (!artistEmpty || SearchSection.ARTISTS in pending || SearchSection.ARTISTS in failed) {
                item(key = "head:Artists") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Artists", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.weight(1f))
                        if (chip != SearchSection.ALL && results.artists.size > artistRows.size) {
                            Text("${artistRows.size} of ${results.artists.size}", style = TrosicType.seeAll, color = T.c.t3)
                        }
                        if (chip == SearchSection.ALL && results.artists.size > artistRows.size) {
                            Box(Modifier.pressNow(scale = .96f, onClick = { onChip(SearchSection.ARTISTS) }).padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs)) {
                                Text("See all", style = TrosicType.seeAll, color = T.c.t2)
                            }
                        }
                    }
                }
                if (SearchSection.ARTISTS in failed) {
                    item(key = "fail:Artists") { SearchSectionFailure { onRetry(SearchSection.ARTISTS) } }
                } else if (SearchSection.ARTISTS in pending && artistRows.isEmpty()) {
                    item(key = "load:Artists") { SearchSkeletonRows(count = PREVIEW_ARTISTS, circles = true) }
                } else {
                    itemsIndexed(artistRows, key = { index, artist -> "artist:${artist.id ?: artist.name ?: index}:$index" }) { _, artist ->
                        SearchArtistRow(artist) { artist.id?.let(onArtist) }
                    }
                    if (SearchSection.ARTISTS in pending) item(key = "more:Artists") { SearchSkeletonRows(count = PREVIEW_ARTISTS, circles = true) }
                }
            }
        }

        if (showAlbums) {
            val albumRows = if (chip == SearchSection.ALL) results.albums.take(PREVIEW_ALBUMS) else results.albums
            val albumEmpty = albumRows.isEmpty()
            if (!albumEmpty || SearchSection.ALBUMS in pending || SearchSection.ALBUMS in failed) {
                item(key = "head:Albums") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Albums", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.weight(1f))
                        if (chip != SearchSection.ALL && results.albums.size > albumRows.size) {
                            Text("${albumRows.size} of ${results.albums.size}", style = TrosicType.seeAll, color = T.c.t3)
                        }
                        if (chip == SearchSection.ALL && results.albums.size > albumRows.size) {
                            Box(Modifier.pressNow(scale = .96f, onClick = { onChip(SearchSection.ALBUMS) }).padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs)) {
                                Text("See all", style = TrosicType.seeAll, color = T.c.t2)
                            }
                        }
                    }
                }
                if (SearchSection.ALBUMS in failed) {
                    item(key = "fail:Albums") { SearchSectionFailure { onRetry(SearchSection.ALBUMS) } }
                } else if (SearchSection.ALBUMS in pending && albumRows.isEmpty()) {
                    item(key = "load:Albums") { SearchSkeletonRows(count = PREVIEW_ALBUMS) }
                } else {
                    itemsIndexed(albumRows, key = { index, album -> "album:${album.id.orEmpty()}:$index" }) { _, album ->
                        SearchAlbumRow(album) { album.id?.let(onAlbum) }
                    }
                    if (SearchSection.ALBUMS in pending) item(key = "more:Albums") { SearchSkeletonRows(count = PREVIEW_ALBUMS) }
                }
            }
        }

        if (showPlaylists) {
            val playlistRows = if (chip == SearchSection.ALL) results.playlists.take(PREVIEW_PLAYLISTS) else results.playlists
            val playlistEmpty = playlistRows.isEmpty()
            if (!playlistEmpty || SearchSection.PLAYLISTS in pending || SearchSection.PLAYLISTS in failed) {
                item(key = "head:Playlists") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Playlists", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.weight(1f))
                        if (chip != SearchSection.ALL && results.playlists.size > playlistRows.size) {
                            Text("${playlistRows.size} of ${results.playlists.size}", style = TrosicType.seeAll, color = T.c.t3)
                        }
                        if (chip == SearchSection.ALL && results.playlists.size > playlistRows.size) {
                            Box(Modifier.pressNow(scale = .96f, onClick = { onChip(SearchSection.PLAYLISTS) }).padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs)) {
                                Text("See all", style = TrosicType.seeAll, color = T.c.t2)
                            }
                        }
                    }
                }
                if (SearchSection.PLAYLISTS in failed) {
                    item(key = "fail:Playlists") { SearchSectionFailure { onRetry(SearchSection.PLAYLISTS) } }
                } else if (SearchSection.PLAYLISTS in pending && playlistRows.isEmpty()) {
                    item(key = "load:Playlists") { SearchSkeletonRows(count = PREVIEW_PLAYLISTS) }
                } else {
                    itemsIndexed(playlistRows, key = { index, playlist -> "playlist:${playlist.id.orEmpty()}:$index" }) { _, playlist ->
                        SearchPlaylistRow(playlist) { playlist.id?.let(onPlaylist) }
                    }
                    if (SearchSection.PLAYLISTS in pending) item(key = "more:Playlists") { SearchSkeletonRows(count = PREVIEW_PLAYLISTS) }
                }
            }
        }

        // Podcasts and episodes are not one of the five chips: they come from the gateway rather
        // than the four public searches, so they arrive in one piece. They are still shown on All
        // and on their own, because dropping them would lose results that used to be reachable.
        if (chip == SearchSection.ALL && results.shows.isNotEmpty()) {
            item {
                Text("Podcasts", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.padding(top = Spacing.xl, bottom = Spacing.sm))
            }
            itemsIndexed(results.shows.take(PREVIEW_ALBUMS), key = { index, show -> "show:${show.id.orEmpty()}:$index" }) { _, show ->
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
                Text("Episodes", style = TrosicType.searchSubhead, color = T.c.t1, modifier = Modifier.padding(top = Spacing.xl, bottom = Spacing.sm))
            }
            itemsIndexed(results.episodes.take(PREVIEW_ALBUMS), key = { index, episode -> "episode:${episode.id.orEmpty()}:$index" }) { _, episode ->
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

/** The best match, drawn as the one card the page leads with. */
@Composable
private fun SearchTopResult(
    hit: SearchRanking.Hit,
    onTrack: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
    onPlaylist: (String) -> Unit,
    onTrackActions: (Track) -> Unit,
) {
    val card: TopCard = when (hit) {
        is SearchRanking.Hit.Song -> TopCard(
            title = hit.track.title.orEmpty(),
            subtitle = listOfNotNull("Song", hit.track.artistString?.takeIf(String::isNotBlank)).joinToString(" · "),
            image = hit.track.albumArt?.full,
            circle = false,
            open = { onTrack(hit.track) },
            more = { onTrackActions(hit.track) },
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
        onMore = card.more,
    )
}

private data class TopCard(
    val title: String,
    val subtitle: String,
    val image: String?,
    val circle: Boolean,
    val open: () -> Unit,
    val more: (() -> Unit)? = null,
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
    onMore: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressNow(.97f, onClick)
            .padding(vertical = 7.dp, horizontal = Spacing.base),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        val art = designArt(title)
        Box(Modifier.size(artSize).clip(if (circle) CircleShape else RoundedCornerShape(Radius.small)).background(art.color)) {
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
        onMore?.let { more ->
            Box(
                Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, more),
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon("more", size = 16.dp, tint = T.c.t3, contentDescription = "More actions")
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
        Modifier.fillMaxWidth().padding(top = Spacing.base, bottom = Spacing.step10),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        contentPadding = PaddingValues(end = Spacing.sm),
    ) {
        items(labels, key = { it.first.name }) { (section, label) ->
            val active = section == selected
            Row(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(CircleShape)
                    .background(if (active) T.c.t1 else T.c.s1)
                    .border(1.dp, if (active) T.c.t1 else T.c.line2, CircleShape)
                    .pressNow(scale = .95f, onClick = { onSelect(section) })
                    .padding(horizontal = Spacing.step14),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.step6),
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
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(T.c.s1)
            .padding(horizontal = Spacing.md, vertical = Spacing.step10),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Couldn't load this section.", style = TrosicType.settingSub, color = T.c.t2, modifier = Modifier.weight(1f))
        // The banner already has 12 dp horizontal and 10 dp vertical padding of its own, so the
        // press area can grow into it rather than making the banner taller. -12/-10 lands the target
        // on the banner's edge and no further.
        Box(
            Modifier.pressNow(.95f, onRetry)
                .padding(horizontal = Spacing.step18, vertical = Spacing.md),
        ) {
            Text("Retry", style = TrosicType.chip, color = T.c.t1)
        }
    }
}

/** The whole search failed: one message, one retry. */
@Composable
private fun SearchFailure(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.xl40, bottom = Spacing.step30),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Search didn't work", style = TrosicType.searchGroupTitle, color = T.c.t1)
        Text(
            message,
            style = TrosicType.settingSub,
            color = T.c.t3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Spacing.step6, start = Spacing.md, end = Spacing.md),
        )
        Box(
            Modifier.padding(top = Spacing.lg).clip(CircleShape).background(T.c.t1)
                .pressNow(.95f, onRetry).padding(horizontal = Spacing.step22, vertical = Spacing.step10),
        ) {
            Text("Retry", style = TrosicType.chip, color = T.c.bg)
        }
    }
}

/** Nothing matched. Says what was searched, so it is clear what found nothing. */
@Composable
private fun SearchEmpty(query: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.step48),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No results", style = TrosicType.searchGroupTitle, color = T.c.t1)
        Text(
            "Nothing matched \"$query\".",
            style = TrosicType.emptyText,
            color = T.c.t3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Spacing.step6),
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
    // One pulse for the whole group, so every block in the skeleton breathes in phase.
    val alpha = rememberSkeletonAlpha()
    Column(Modifier.fillMaxWidth()) {
        repeat(count) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                ShimmerBlock(48.dp, if (circles) CircleShape else RoundedCornerShape(Radius.small), alpha = alpha)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.step6)) {
                    ShimmerBlock(height = 12.dp, shape = RoundedCornerShape(Radius.micro), widthFraction = .62f, alpha = alpha)
                    ShimmerBlock(height = 10.dp, shape = RoundedCornerShape(Radius.micro), widthFraction = .38f, alpha = alpha)
                }
            }
        }
    }
}

@Composable
private fun SearchSkeleton(circles: Boolean) {
    val alpha = rememberSkeletonAlpha()
    Column(Modifier.fillMaxWidth().padding(top = Spacing.step6)) {
        ShimmerBlock(height = 14.dp, shape = RoundedCornerShape(Radius.micro), widthFraction = .3f, alpha = alpha)
        Box(Modifier.height(14.dp))
        SearchSkeletonRows(count = 3, circles = circles)
    }
}

/**
 * One grey block that breathes.
 *
 * DZ4: it pulses between 0.45 and 0.8 alpha on a 900 ms half-pulse (`rememberSkeletonAlpha`),
 * which is the shared skeleton rhythm G4's real skeletons build on. Reduce-motion holds the old
 * fixed 0.8. Still no shader: a plain alpha tween on the block itself, not a moving gradient.
 */
@Composable
private fun ShimmerBlock(
    size: androidx.compose.ui.unit.Dp = 0.dp,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(Radius.micro),
    height: androidx.compose.ui.unit.Dp = 0.dp,
    widthFraction: Float = 1f,
    alpha: Float = SKELETON_ALPHA_HIGH,
) {
    val base = Modifier
        .then(if (size > 0.dp) Modifier.size(size) else Modifier.fillMaxWidth(widthFraction).height(height))
        .clip(shape)
        .background(T.c.s2)
    Box(Modifier.graphicsLayer { this.alpha = alpha }.then(base))
}
