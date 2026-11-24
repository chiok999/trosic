package app.trosic.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.trosic.BuildConfig
import app.trosic.R
import app.trosic.SettingsPreferences
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.BrowseState
import app.trosic.core.deezer.BrowseTab
import app.trosic.core.deezer.DeezerApiException
import app.trosic.core.deezer.DeezerPublicAlbum
import app.trosic.core.deezer.DeezerPublicArtist
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.DeezerPublicPodcast
import app.trosic.core.deezer.DeezerPublicTrack
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.HomePageSectionLayout
import app.trosic.core.deezer.LibrarySection
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.Show
import app.trosic.core.deezer.ShowEpisode
import app.trosic.core.deezer.Track
import app.trosic.core.lyrics.LyricsLookup

/**
 * The native screens.
 *
 * Every one of these is a pure function of the state it is handed: [BrowseState] for what
 * Deezer says, [PlayerSnapshot] for what the session is doing. Nothing here decides anything —
 * the presenter and the session already did. That is what keeps the interesting logic in
 * `:core:deezer`, where it can be tested on a JVM instead of on a phone.
 */
@Composable
fun BrowseApp(
    presenter: BrowsePresenter,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    /** Null until the activity has one; the player's lyrics tab then says it has nothing. */
    lyrics: LyricsLookup? = null,
    settings: SettingsPreferences,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onTheme: (SettingsTheme) -> Unit,
) {
    val state by presenter.state.collectAsStateWithLifecycle()
    val searchState = state as? BrowseState.Search
    val miniPositionMs = rememberTickingPosition(actions?.controller, snapshot.hasItem && snapshot.playing)
    var playerOpen by remember { mutableStateOf(false) }
    var settingsPage by remember { mutableStateOf(SettingsPage.NONE) }
    val uriHandler = LocalUriHandler.current
    val uiScope = rememberCoroutineScope()
    var resolvingPublicTrack by remember { mutableStateOf<String?>(null) }
    var publicTrackError by remember { mutableStateOf<String?>(null) }

    fun playPublicTrack(publicTrack: DeezerPublicTrack) {
        val id = publicTrack.id?.takeIf { it.isNotBlank() } ?: return
        if (resolvingPublicTrack != null) return
        val playerActions = actions ?: run {
            publicTrackError = "Playback is unavailable right now."
            return
        }
        uiScope.launch {
            resolvingPublicTrack = id
            publicTrackError = null
            try {
                val resolved = presenter.resolvePublicTrack(id)
                val item = mediaItemFor(resolved) ?: throw DeezerApiException(
                    "Deezer did not provide playback credentials for this track.",
                )
                playerActions.playQueue(listOf(item), 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publicTrackError = e.message ?: e.javaClass.simpleName
            } finally {
                if (resolvingPublicTrack == id) resolvingPublicTrack = null
            }
        }
    }

    val openHomeItem: (HomePageItem) -> Unit = { item ->
        val target = (item.target?.takeIf { it.isNotBlank() } ?: item.channel?.target)
            ?.trim()
            .orEmpty()
        val external = target.startsWith("https://", ignoreCase = true) ||
            target.startsWith("http://", ignoreCase = true) ||
            target.startsWith("deezer://", ignoreCase = true)
        val usesGenericRoute = when (item.type) {
            HomePageItemType.CHANNEL, HomePageItemType.RADIO, HomePageItemType.USER,
            HomePageItemType.VIDEO_LINK, HomePageItemType.OTHER -> true
            else -> false
        }
        if (external && usesGenericRoute) {
            runCatching { uriHandler.openUri(target) }
        } else {
            when (item.type) {
                HomePageItemType.TRACK -> item.track?.let { toggleTrack(it, listOf(it), snapshot, actions) }
                HomePageItemType.VIDEO_LINK -> target.takeIf { it.isNotBlank() }?.let {
                    presenter.openChannel(it, item.title.orEmpty())
                }
                else -> presenter.open(item)
            }
        }
    }

    // The full player is an overlay, not a screen in the column: the mini player and the
    // content underneath stay composed, so closing it is instant and the queue is untouched.
    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.widthIn(max = 430.dp).fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                when (settingsPage) {
                    SettingsPage.ROOT -> SettingsScreen(
                        preferences = settings,
                        signedIn = state !is BrowseState.SignedOut,
                        appVersion = BuildConfig.VERSION_NAME,
                        onBack = { settingsPage = SettingsPage.NONE },
                        onOpenUpdates = { settingsPage = SettingsPage.UPDATES },
                        onSignOut = {
                            settingsPage = SettingsPage.NONE
                            presenter.signOut()
                        },
                        onWifiQuality = onWifiQuality,
                        onMobileQuality = onMobileQuality,
                        onTheme = onTheme,
                    )

                    SettingsPage.UPDATES -> AppUpdatesScreen(
                        onBack = { settingsPage = SettingsPage.ROOT },
                    )

                    SettingsPage.NONE -> when (val current = state) {
                        is BrowseState.Loading -> CenteredSpinner()

                        is BrowseState.SignedOut -> LoginScreen(
                            error = current.error,
                            onSignInWithArl = presenter::signInWithArl,
                        )

                        is BrowseState.Home -> HomeScreen(
                            state = current,
                            onOpen = openHomeItem,
                            onRefresh = presenter::refresh,
                            onSearch = presenter::showSearch,
                            onOpenChannel = presenter::openChannel,
                            onSettings = { settingsPage = SettingsPage.ROOT },
                        )

                        is BrowseState.Explore -> ExploreScreen(
                            state = current,
                            onOpen = openHomeItem,
                            onOpenChannel = presenter::openChannel,
                            onOpenPublicTrack = ::playPublicTrack,
                            playbackAvailable = actions != null && resolvingPublicTrack == null,
                            pendingTrackId = resolvingPublicTrack,
                            trackError = publicTrackError,
                            onOpenAlbum = presenter::openAlbum,
                            onOpenGenre = presenter::openPublicGenre,
                            onOpenPodcast = { link -> runCatching { uriHandler.openUri(link) } },
                            onSearch = presenter::showSearch,
                            onSettings = { settingsPage = SettingsPage.ROOT },
                        )

                        is BrowseState.Favourites -> FavouritesScreen(
                            state = current,
                            activeTrackId = snapshot.nowPlaying.trackId,
                            canPlayTrack = { track -> canPlayTrack(track, actions) },
                            onToggleTrack = { track -> toggleTrack(track, current.tracks, snapshot, actions) },
                            onRemoveTrack = presenter::removeFavouriteTrack,
                            onPlay = { shuffled -> playTrackCollection(current.tracks, actions, shuffled) },
                            onExplore = presenter::showExplore,
                            onSettings = { settingsPage = SettingsPage.ROOT },
                        )

                        is BrowseState.PublicGenrePage -> PublicGenreScreen(
                            state = current,
                            onBack = presenter::back,
                            onOpenArtist = presenter::openArtist,
                        )

                        is BrowseState.Channel -> ChannelScreen(
                            state = current,
                            onBack = presenter::back,
                            onOpen = openHomeItem,
                            onOpenChannel = presenter::openChannel,
                        )

                        is BrowseState.ShowPage -> ShowScreen(
                            state = current,
                            activeEpisodeId = snapshot.nowPlaying.trackId,
                            onBack = presenter::back,
                            canPlayEpisode = { episode -> canPlayEpisode(episode, actions) },
                            onToggleEpisode = { episode ->
                                toggleEpisode(episode, current.episodes, snapshot, actions)
                            },
                        )

                        is BrowseState.Detail -> DetailScreen(
                            state = current,
                            activeTrackId = snapshot.nowPlaying.trackId,
                            busy = current.busy,
                            onBack = presenter::back,
                            onOpenAlbum = presenter::openAlbum,
                            canPlayTrack = { track -> canPlayTrack(track, actions) },
                            onToggleTrack = { track -> toggleTrack(track, current.tracks, snapshot, actions) },
                        )

                        is BrowseState.Search -> Box(
                            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        )

                        is BrowseState.Library -> LibraryScreen(
                            state = current,
                            onSection = presenter::showLibrary,
                            onSettings = { settingsPage = SettingsPage.ROOT },
                            activeTrackId = snapshot.nowPlaying.trackId,
                            canPlayTrack = { track -> canPlayTrack(track, actions) },
                            onToggleTrack = { track ->
                                toggleTrack(track, current.tracks, snapshot, actions)
                            },
                            onOpenAlbum = { id -> presenter.openAlbum(id) },
                            onOpenArtist = { id -> presenter.openArtist(id) },
                            onOpenPlaylist = { id -> presenter.openPlaylist(id) },
                        )
                    }
                }
            }

            // The reference keeps its mini-player directly above the bottom navigation.
            // Settings remain above these browse controls; signing out still hides playback.
            if (snapshot.hasItem && state !is BrowseState.SignedOut) {
                val progress = if (snapshot.durationMs > 0L) {
                    miniPositionMs.toFloat() / snapshot.durationMs.toFloat()
                } else {
                    0f
                }
                MiniPlayer(
                    item = snapshot.nowPlaying,
                    playing = snapshot.playing,
                    progress = progress,
                    onExpand = { playerOpen = true },
                    onTogglePlay = { actions?.togglePlay() },
                    onNext = { actions?.next() },
                )
            }

            if (settingsPage == SettingsPage.NONE &&
                state !is BrowseState.SignedOut && state !is BrowseState.Loading
            ) {
                TabBar(
                    current = state,
                    onHome = presenter::showHome,
                    onExplore = presenter::showExplore,
                    onLibrary = { presenter.showLibrary(LibrarySection.TRACKS) },
                    onFavourites = presenter::showFavourites,
                )
            }
        }

        if (playerOpen) {
            NowPlayingScreen(
                snapshot = snapshot,
                actions = actions,
                lyrics = lyrics,
                onClose = { playerOpen = false },
            )
        }
        if (settingsPage == SettingsPage.NONE && searchState != null) {
            SearchScreen(
                state = searchState,
                onQuery = presenter::search,
                onDismiss = presenter::back,
                activeTrackId = snapshot.nowPlaying.trackId,
                canPlayTrack = { track -> canPlayTrack(track, actions) },
                onToggleTrack = { track -> toggleTrack(track, searchState.results.tracks, snapshot, actions) },
                onOpenAlbum = presenter::openAlbum,
                onOpenArtist = presenter::openArtist,
                onOpenPlaylist = presenter::openPlaylist,
                onOpenShow = presenter::openShow,
                canPlayEpisode = { episode -> canPlayEpisode(episode, actions) },
                onPlayEpisode = { episode ->
                    toggleEpisode(episode, searchState.results.episodes, snapshot, actions)
                },
            )
        }
        }
    }

    // Back closes overlays first, then the current detail/channel, without losing its parent.
    val canReturnFromBrowsePage = state is BrowseState.Search || state is BrowseState.PublicGenrePage ||
        state is BrowseState.Detail || state is BrowseState.Channel || state is BrowseState.ShowPage
    BackHandler(enabled = playerOpen || settingsPage != SettingsPage.NONE || canReturnFromBrowsePage) {
        when {
            playerOpen -> playerOpen = false
            settingsPage == SettingsPage.UPDATES -> settingsPage = SettingsPage.ROOT
            settingsPage != SettingsPage.NONE -> settingsPage = SettingsPage.NONE
            else -> presenter.back()
        }
    }
}

private enum class SettingsPage { NONE, ROOT, UPDATES }

/**
 * Tap a row: resume it if it is the current track, otherwise start the list from there.
 *
 * Queueing the whole list rather than the one track is what makes next/previous work at all —
 * a queue of one is why "skip" feels broken in a lot of music apps.
 */
private fun playTrackCollection(tracks: List<Track>, actions: PlayerActions?, shuffle: Boolean) {
    val player = actions ?: return
    val items = tracks.mapNotNull(::mediaItemFor)
    if (items.isEmpty()) return
    if (player.controller.shuffleModeEnabled != shuffle) player.toggleShuffle()
    player.playQueue(items, 0)
}

private fun toggleTrack(
    track: Track,
    list: List<Track>,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
) {
    if (actions == null) return
    val id = track.id ?: return
    if (id == snapshot.nowPlaying.trackId) {
        actions.togglePlay()
        return
    }
    val items = list.mapNotNull { mediaItemFor(it) }
    val index = items.indexOfFirst { it.mediaId == id }
    if (index >= 0) actions.playQueue(items, index)
}

private fun canPlayTrack(track: Track, actions: PlayerActions?): Boolean =
    actions != null && mediaItemFor(track) != null

private fun canPlayEpisode(episode: ShowEpisode, actions: PlayerActions?): Boolean =
    actions != null && episodeMediaItem(episode) != null

private fun toggleEpisode(
    episode: ShowEpisode,
    list: List<ShowEpisode>,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
) {
    if (actions == null) return
    val targetId = episodeMediaId(episode) ?: return
    if (targetId == snapshot.nowPlaying.trackId) {
        actions.togglePlay()
        return
    }
    val items = list.mapNotNull(::episodeMediaItem)
    val index = items.indexOfFirst { it.mediaId == targetId }
    if (index >= 0) actions.playQueue(items, index)
}

@Composable
private fun CenteredSpinner() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

// --------------------------------------------------------------------------- login

@Composable
private fun LoginScreen(
    error: String?,
    onSignInWithArl: (String) -> Unit,
) {
    var arl by remember { mutableStateOf("") }
    // The browser is the way in; the text field is the escape hatch beside it, the same split
    // the reference makes. Requiring a pasted cookie as the only route meant understanding what
    // an ARL is, opening devtools on a desktop, and copying a 192-character hex string - which
    // is a lot to ask before someone can hear a song.
    var showBrowser by remember { mutableStateOf(false) }
    var pasteManually by remember { mutableStateOf(false) }

    if (showBrowser) {
        DeezerBrowserSignIn(
            onArl = { captured ->
                showBrowser = false
                onSignInWithArl(captured)
            },
            onCancel = { showBrowser = false },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Trosic", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text("Connect your account to discover music and sync your library.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))

        PrimaryButton(
            label = "Connect account",
            enabled = true,
            onClick = { showBrowser = true },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Trosic opens your account provider’s secure sign-in page. The app keeps " +
                "only the session it needs for playback.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))

        if (pasteManually) {
            OutlinedTextField(
                value = arl,
                onValueChange = { arl = it },
                label = { Text("ARL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "The `arl` cookie from a browser that is already signed in. The bare " +
                    "value, an `arl=…` pair or the whole Cookie header all work.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton(
                label = "Use this ARL",
                enabled = arl.isNotBlank(),
                onClick = { onSignInWithArl(arl) },
            )
            TextButton(onClick = { pasteManually = false }) { Text("Back") }
        } else {
            TextButton(onClick = { pasteManually = true }) { Text("Paste cookies manually") }
        }

        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(text = error, style = MaterialTheme.typography.bodySmall, color = ErrorText)
        }
    }
}

private val ErrorText = Color(0xFFFF6B6B)

@Composable
private fun PrimaryButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

// --------------------------------------------------------------------------- home / explore

@Composable
private fun HomeScreen(
    state: BrowseState.Home,
    onOpen: (HomePageItem) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onSettings: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        HomeHeader(onRefresh = onRefresh, onSearch = onSearch, onSettings = onSettings)
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
        ) {
            state.error?.let { message -> item { ErrorBanner(message) } }
            items(state.sections) { section ->
                FeedSection(section = section, onOpen = onOpen, onOpenChannel = onOpenChannel)
            }
            if (state.busy) item { LoadingRow() }
            if (state.sections.isEmpty() && !state.busy && state.error == null) {
                item { EmptyFeed("Your music picks will show up here.") }
            }
        }
    }
}

@Composable
private fun HomeHeader(onRefresh: () -> Unit, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.trosic_mark),
            contentDescription = "Trosic",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = "Trosic",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        HeaderAction(IconSearch, "Search", onSearch)
        Spacer(Modifier.width(5.dp))
        HeaderAction(IconRefresh, "Refresh", onRefresh)
        Spacer(Modifier.width(5.dp))
        HeaderAction(IconSettings, "Settings", onSettings)
    }
}

@Composable
private fun HeaderAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val background = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val stroke = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .border(1.dp, stroke, CircleShape)
            .then(onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = foreground, maxLines = 1)
    }
}

private fun isCategoryItem(item: HomePageItem): Boolean = when (item.type) {
    HomePageItemType.CHANNEL, HomePageItemType.RADIO, HomePageItemType.USER,
    HomePageItemType.VIDEO_LINK, HomePageItemType.OTHER -> true
    else -> false
}

@Composable
private fun FeedSection(
    section: HomePageSection,
    onOpen: (HomePageItem) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    featuredCategories: Boolean = false,
) {
    val title = section.title.orEmpty()
    val pagePath = section.pagePath?.removePrefix("/")
    val categoryGrid = section.items.isNotEmpty() && section.items.all(::isCategoryItem)

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                section.subtitle?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (section.filterable) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text("Moods", style = MaterialTheme.typography.labelSmall)
                    Icon(IconChevronDown, contentDescription = null, modifier = Modifier.size(13.dp))
                }
                Spacer(Modifier.width(7.dp))
            }
            if (section.hasMore && !pagePath.isNullOrBlank()) {
                ViewAllChip(onClick = { onOpenChannel(pagePath, title) })
            }
        }

        when (section.layout) {
            HomePageSectionLayout.ROW -> LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(section.items) { item -> Tile(item = item, onClick = { onOpen(item) }) }
            }

            HomePageSectionLayout.HORIZONTAL_GRID -> LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(section.items.chunked(2)) { columnItems ->
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        columnItems.forEach { item ->
                            CompactFeedTile(item = item, onClick = { onOpen(item) })
                        }
                    }
                }
            }

            HomePageSectionLayout.GRID -> if (categoryGrid) {
                CategoryGrid(items = section.items, onOpen = onOpen, featured = featuredCategories)
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val tileWidth = ((maxWidth - 44.dp) / 2).coerceAtLeast(112.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                        section.items.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowItems.forEach { item ->
                                    Tile(item = item, onClick = { onOpen(item) }, width = tileWidth)
                                }
                                if (rowItems.size == 1) Spacer(Modifier.width(tileWidth))
                            }
                        }
                    }
                }
            }

            HomePageSectionLayout.LARGE_CARD, HomePageSectionLayout.HIGHLIGHT -> {
                val featured = section.items.firstOrNull()
                if (featured != null) {
                    FeaturedTile(
                        item = featured,
                        height = if (section.layout == HomePageSectionLayout.HIGHLIGHT) 184.dp else 206.dp,
                        onClick = { onOpen(featured) },
                    )
                }
                val remaining = section.items.drop(1)
                if (remaining.isNotEmpty()) {
                    Spacer(Modifier.height(13.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(remaining) { item -> Tile(item = item, onClick = { onOpen(item) }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewAllChip(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text("View all", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CategoryGrid(
    items: List<HomePageItem>,
    onOpen: (HomePageItem) -> Unit,
    featured: Boolean = false,
) {
    if (featured) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val tileSize = ((maxWidth - 52.dp) / 3).coerceAtLeast(72.dp)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items.forEach { item ->
                    FeaturedCategoryTile(item, tileSize) { onOpen(item) }
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEach { item ->
                        CategoryGridTile(item, Modifier.weight(1f)) { onOpen(item) }
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun FeaturedCategoryTile(
    item: HomePageItem,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val fallbackColor = item.channel?.backgroundColor?.let { Color(it) }
        ?: MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .width(size)
            .then(if (item.isOpenable) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(16.dp))
                .background(fallbackColor),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                CoverArt(
                    url = item.imageUrl,
                    size = null,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 16.dp,
                )
            } else {
                Icon(
                    IconMusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(34.dp),
                    tint = Color.White.copy(alpha = 0.9f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title?.takeIf { it.isNotBlank() } ?: "Music",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CategoryGridTile(item: HomePageItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val fallbackColor = item.channel?.backgroundColor?.let { Color(it) }
        ?: MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = modifier
            .height(66.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(fallbackColor)
            .then(if (item.isOpenable) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        item.imageUrl?.takeIf { it.isNotBlank() }?.let { image ->
            CoverArt(url = image, size = null, modifier = Modifier.fillMaxSize(), cornerRadius = 14.dp)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.18f)))),
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.title?.takeIf { it.isNotBlank() }
                    ?: item.rawType?.replace('-', ' ')?.replaceFirstChar { it.uppercase() }.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(IconNext, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color.White.copy(alpha = 0.88f))
        }
    }
}

@Composable
private fun FeaturedTile(item: HomePageItem, height: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val fallbackColor = item.channel?.backgroundColor?.let { Color(it) }
        ?: MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(height)
            .clip(RoundedCornerShape(22.dp))
            .background(fallbackColor)
            .then(if (item.isOpenable) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (!item.imageUrl.isNullOrBlank()) {
            CoverArt(
                url = item.imageUrl,
                size = null,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 22.dp,
            )
        } else {
            Icon(
                IconMusicNote,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).size(64.dp),
                tint = Color.White.copy(alpha = 0.68f),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.82f)
                .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 18.dp),
        ) {
            Text(
                text = item.title?.takeIf { it.isNotBlank() } ?: "Featured music",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.subtitle?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(4.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.isOpenable) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    IconPlay,
                    contentDescription = "Open ${item.title.orEmpty()}",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun ExploreScreen(
    state: BrowseState.Explore,
    onOpen: (HomePageItem) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onOpenPublicTrack: (DeezerPublicTrack) -> Unit,
    playbackAvailable: Boolean,
    pendingTrackId: String?,
    trackError: String?,
    onOpenAlbum: (String) -> Unit,
    onOpenGenre: (DeezerPublicGenre) -> Unit,
    onOpenPodcast: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    val featuredCategoryIndex = remember(state.sections) {
        state.sections.indexOfFirst { section ->
            section.layout == HomePageSectionLayout.GRID &&
                section.items.size == 3 &&
                section.items.all(::isCategoryItem)
        }
    }
    val public = state.publicBrowse
    val genres = public?.genres.orEmpty().filter { genre ->
        !genre.name.isNullOrBlank() && genre.id?.toLongOrNull()?.let { it > 0L } == true
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Explore", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onSearch) {
                Icon(IconSearch, contentDescription = "Search", tint = MaterialTheme.colorScheme.onBackground)
            }
            IconButton(onClick = onSettings) {
                Icon(IconSettings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            state.error?.let { message -> item { ErrorBanner(message) } }
            trackError?.let { message -> item { ErrorBanner(message) } }

            if (public != null) {
                item { PublicSectionHeader("Top charts") }
                itemsIndexed(public.tracks) { index, track ->
                    PublicChartTrackRow(
                        track = track,
                        rank = track.position ?: index + 1,
                        enabled = playbackAvailable,
                        loading = track.id != null && track.id == pendingTrackId,
                        onClick = { onOpenPublicTrack(track) },
                    )
                }

                if (public.albums.isNotEmpty()) {
                    item { PublicSectionHeader("Top albums") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(public.albums) { album ->
                                PublicAlbumCard(album = album, onClick = { album.id?.let(onOpenAlbum) })
                            }
                        }
                    }
                }

                if (genres.isNotEmpty()) {
                    item { PublicSectionHeader("Genres") }
                    item { PublicGenreGrid(genres = genres, onOpen = onOpenGenre) }
                }

                if (public.podcasts.isNotEmpty()) {
                    item { PublicSectionHeader("Podcasts") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(public.podcasts) { podcast ->
                                PublicPodcastCard(podcast = podcast, onOpen = onOpenPodcast)
                            }
                        }
                    }
                }
            }

            itemsIndexed(state.sections) { index, section ->
                FeedSection(
                    section = section,
                    onOpen = onOpen,
                    onOpenChannel = onOpenChannel,
                    featuredCategories = index == featuredCategoryIndex,
                )
            }
            if (state.busy) item { LoadingRow() }
            if (public == null && state.sections.isEmpty() && !state.busy && state.error == null) {
                item { EmptyFeed("More music is on the way.") }
            }
        }
    }
}

@Composable
private fun PublicSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp),
    )
}

@Composable
private fun PublicChartTrackRow(
    track: DeezerPublicTrack,
    rank: Int,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !track.id.isNullOrBlank(), onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(23.dp),
        )
        CoverArt(url = track.album?.coverMedium ?: track.artist?.pictureMedium, size = 46.dp, cornerRadius = 8.dp)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.title.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.explicitLyrics == true) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "E",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = track.artist?.name.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        when {
            loading -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            enabled && !track.id.isNullOrBlank() -> Icon(
                IconPlay,
                contentDescription = "Play ${track.title.orEmpty()}",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun PublicAlbumCard(album: DeezerPublicAlbum, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .then(if (album.id.isNullOrBlank()) Modifier else Modifier.clickable(onClick = onClick)),
    ) {
        CoverArt(url = album.coverXl ?: album.coverMedium, size = 148.dp, cornerRadius = 14.dp)
        Spacer(Modifier.height(7.dp))
        Text(
            text = album.title.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist?.name.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PublicGenreGrid(genres: List<DeezerPublicGenre>, onOpen: (DeezerPublicGenre) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        genres.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { genre ->
                    PublicGenreTile(genre, Modifier.weight(1f)) { onOpen(genre) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PublicGenreTile(genre: DeezerPublicGenre, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier.then(
            if (genre.id.isNullOrBlank()) Modifier else Modifier.clickable(onClick = onClick),
        ),
    ) {
        CoverArt(
            url = genre.pictureMedium ?: genre.pictureXl,
            size = null,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            cornerRadius = 14.dp,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = genre.name.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PublicPodcastCard(podcast: DeezerPublicPodcast, onOpen: (String) -> Unit) {
    val link = podcast.link?.takeIf { it.startsWith("https://", ignoreCase = true) }
    Column(
        modifier = Modifier
            .width(136.dp)
            .then(if (link != null && podcast.available != false) Modifier.clickable { onOpen(link) } else Modifier),
    ) {
        CoverArt(url = podcast.pictureXl ?: podcast.pictureMedium, size = 136.dp, cornerRadius = 14.dp)
        Spacer(Modifier.height(7.dp))
        Text(
            text = podcast.title.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        podcast.fans?.let { fans ->
            Text(
                text = "${NumberFormat.getIntegerInstance().format(fans)} fans",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PublicGenreScreen(
    state: BrowseState.PublicGenrePage,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(IconBack, contentDescription = "Back") }
            Text(
                text = state.genre.name.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                CoverArt(
                    url = state.genre.pictureXl ?: state.genre.pictureMedium,
                    size = 180.dp,
                    modifier = Modifier.padding(16.dp),
                    cornerRadius = 18.dp,
                )
            }
            item { PublicSectionHeader("Artists") }
            state.error?.let { message -> item { ErrorBanner(message) } }
            if (state.busy && state.artists.isEmpty()) item { LoadingRow() }
            items(state.artists) { artist ->
                ResultRow(
                    title = artist.name,
                    subtitle = null,
                    imageUrl = artist.pictureMedium,
                    circle = true,
                    enabled = !artist.id.isNullOrBlank(),
                    onClick = { artist.id?.let(onOpenArtist) },
                )
            }
            if (state.artists.isEmpty() && !state.busy && state.error == null) {
                item { EmptyFeed("No artists are available for this genre.") }
            }
        }
    }
}

@Composable
private fun FavouritesScreen(
    state: BrowseState.Favourites,
    activeTrackId: String,
    canPlayTrack: (Track) -> Boolean,
    onToggleTrack: (Track) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onPlay: (Boolean) -> Unit,
    onExplore: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Favourites", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onSettings) {
                Icon(IconSettings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(66.dp).clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(IconHeart, contentDescription = null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("YOUR COLLECTION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text("Favourites", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${state.totalTracks ?: state.tracks.size} ${if ((state.totalTracks ?: state.tracks.size) == 1) "track" else "tracks"} · songs you save",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextButton(
                        onClick = { onPlay(false) },
                        enabled = state.tracks.any(canPlayTrack),
                    ) {
                        Icon(IconPlay, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play")
                    }
                    TextButton(
                        onClick = { onPlay(true) },
                        enabled = state.tracks.any(canPlayTrack),
                    ) {
                        Icon(IconShuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle")
                    }
                }
            }
            state.error?.let { message -> item { ErrorBanner(message) } }
            if (state.busy && state.tracks.isEmpty()) item { LoadingRow() }
            items(state.tracks) { track ->
                FavouriteTrackRow(
                    track = track,
                    active = track.id != null && track.id == activeTrackId,
                    enabled = canPlayTrack(track),
                    removing = track.id != null && track.id in state.removingTrackIds,
                    onToggle = { onToggleTrack(track) },
                    onRemove = { track.id?.let(onRemoveTrack) },
                )
            }
            if (state.tracks.isEmpty() && !state.busy && state.error == null) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 36.dp, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(IconHeart, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No favourite tracks yet", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onExplore) { Text("Explore music") }
                    }
                }
            }
            if (state.busy && state.tracks.isNotEmpty()) item { LoadingRow() }
        }
    }
}

@Composable
private fun FavouriteTrackRow(
    track: Track,
    active: Boolean,
    enabled: Boolean,
    removing: Boolean,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).clickable(enabled = enabled, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(url = track.albumArt?.thumb, size = 46.dp, cornerRadius = 8.dp)
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        track.title.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (track.explicit == true) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "E",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 3.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    track.artistString.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(track.durationString.orEmpty(), style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onRemove, enabled = !removing && !track.id.isNullOrBlank()) {
            if (removing) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(IconHeart, contentDescription = "Remove ${track.title.orEmpty()} from Favourites", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ChannelScreen(
    state: BrowseState.Channel,
    onBack: () -> Unit,
    onOpen: (HomePageItem) -> Unit,
    onOpenChannel: (String, String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(IconBack, contentDescription = "Back") }
            Text(
                text = state.title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            state.error?.let { message -> item { ErrorBanner(message) } }
            items(state.sections) { section ->
                FeedSection(section = section, onOpen = onOpen, onOpenChannel = onOpenChannel)
            }
            if (state.busy) item { LoadingRow() }
            if (state.sections.isEmpty() && !state.busy && state.error == null) {
                item { EmptyFeed("Nothing to show in this category yet.") }
            }
        }
    }
}

@Composable
private fun ShowScreen(
    state: BrowseState.ShowPage,
    activeEpisodeId: String,
    canPlayEpisode: (ShowEpisode) -> Boolean,
    onBack: () -> Unit,
    onToggleEpisode: (ShowEpisode) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(IconBack, contentDescription = "Back") }
            Text(
                text = state.show.name.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CoverArt(url = state.show.art?.full, size = 180.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = state.show.name.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.show.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            state.error?.let { message -> item { ErrorBanner(message) } }
            if (state.busy && state.episodes.isEmpty()) item { LoadingRow() }
            items(state.episodes) { episode ->
                EpisodeRow(
                    episode = episode,
                    active = episodeMediaId(episode) == activeEpisodeId,
                    enabled = canPlayEpisode(episode),
                    onClick = { onToggleEpisode(episode) },
                )
            }
            if (state.episodes.isEmpty() && !state.busy && state.error == null) {
                item { EmptyFeed("No episodes are available right now.") }
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: ShowEpisode, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(url = episode.show?.art?.full, size = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.title.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = episode.show?.name.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(text = episode.durationString.orEmpty(), style = MaterialTheme.typography.bodySmall)
    }
}

private fun episodeMediaId(episode: ShowEpisode): String? =
    episode.id?.takeIf { it.isNotBlank() }?.let { "episode:$it" }

private fun episodeMediaItem(episode: ShowEpisode): MediaItem? {
    val id = episodeMediaId(episode) ?: return null
    val url = episode.url?.takeIf { it.isNotBlank() } ?: return null
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.parse(url))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(episode.title)
                .setArtist(episode.show?.name)
                .setAlbumTitle(episode.show?.name)
                .setArtworkUri(episode.show?.art?.full?.let(Uri::parse))
                .build(),
        )
        .build()
}

@Composable
private fun ErrorBanner(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = ErrorText,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun LoadingRow() {
    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun EmptyFeed(message: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
}

// --------------------------------------------------------------------------- detail

@Composable
private fun DetailScreen(
    state: BrowseState.Detail,
    activeTrackId: String,
    busy: Boolean,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    canPlayTrack: (Track) -> Boolean,
    onToggleTrack: (Track) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(IconBack, contentDescription = "Back") }
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val artist = state.artist
        if (artist != null) {
            ArtistProfile(
                artist = artist,
                tracks = state.tracks,
                activeTrackId = activeTrackId,
                busy = busy,
                error = state.error,
                canPlayTrack = canPlayTrack,
                onToggleTrack = onToggleTrack,
                onOpenAlbum = onOpenAlbum,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                if (busy && state.tracks.isEmpty()) {
                    item { LoadingRow() }
                } else {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CoverArt(url = state.image?.full, size = 200.dp)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = state.title,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            state.subtitle?.let { subtitle ->
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (state.tracks.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                TextButton(
                                    onClick = { state.tracks.firstOrNull(canPlayTrack)?.let(onToggleTrack) },
                                    enabled = state.tracks.any(canPlayTrack),
                                ) {
                                    Icon(IconPlay, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play")
                                }
                            }
                        }
                    }
                    state.error?.let { message -> item { ErrorBanner(message) } }
                    if (state.tracks.isEmpty() && !busy && state.error == null) {
                        item { EmptyFeed("No tracks are available right now.") }
                    }
                    items(state.tracks) { track ->
                        TrackRow(
                            track = track,
                            active = track.id != null && track.id == activeTrackId,
                            busy = busy && track.id != null && track.id == activeTrackId,
                            enabled = canPlayTrack(track),
                            onToggle = { onToggleTrack(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistProfile(
    artist: Artist,
    tracks: List<Track>,
    activeTrackId: String,
    busy: Boolean,
    error: String?,
    canPlayTrack: (Track) -> Boolean,
    onToggleTrack: (Track) -> Unit,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    CoverArt(url = artist.picture?.full, size = 132.dp)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    artist.name.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildList {
                        artist.fans?.let { add("${artist.fansString} fans") }
                        (artist.albumCount ?: artist.albums.size).takeIf { it > 0 }?.let { add("$it releases") }
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = { tracks.firstOrNull(canPlayTrack)?.let(onToggleTrack) },
                    enabled = tracks.any(canPlayTrack),
                ) {
                    Icon(IconPlay, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play top tracks")
                }
            }
        }

        error?.let { message -> item { ErrorBanner(message) } }
        if (busy && tracks.isEmpty()) item { LoadingRow() }

        if (artist.albums.isNotEmpty()) {
            item {
                Text("Albums", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 8.dp))
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(artist.albums) { album ->
                        Column(
                            modifier = Modifier
                                .width(150.dp)
                                .clickable(enabled = !album.id.isNullOrBlank()) {
                                    album.id?.let(onOpenAlbum)
                                },
                        ) {
                            CoverArt(url = album.art?.full, size = 150.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(album.title.orEmpty(), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(album.releaseDate.orEmpty().take(4), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
            }
        }

        if (tracks.isNotEmpty()) {
            item {
                Text("Top tracks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 6.dp))
            }
            items(tracks) { track ->
                TrackRow(
                    track = track,
                    active = track.id != null && track.id == activeTrackId,
                    busy = busy && track.id != null && track.id == activeTrackId,
                    enabled = canPlayTrack(track),
                    onToggle = { onToggleTrack(track) },
                )
            }
        }
        if (artist.albums.isEmpty() && tracks.isEmpty() && !busy && error == null) {
            item { EmptyFeed("No artist releases are available right now.") }
        }
    }
}

// --------------------------------------------------------------------------- search

@Composable
private fun SearchScreen(
    state: BrowseState.Search,
    onQuery: (String) -> Unit,
    onDismiss: () -> Unit,
    activeTrackId: String,
    canPlayTrack: (Track) -> Boolean,
    onToggleTrack: (Track) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenShow: (Show) -> Unit,
    canPlayEpisode: (ShowEpisode) -> Boolean,
    onPlayEpisode: (ShowEpisode) -> Unit,
) {
    // The box holds what the user typed, which is not always what is on screen: while a search
    // is in flight the results are still the previous ones, and the two diverge for the length
    // of a round trip. Binding the field to state.query would fight the keyboard over that.
    var query by remember(state.query) { mutableStateOf(state.query) }
    val results = state.results

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onQuery(it)
                },
                placeholder = { Text("What do you want to hear?") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onQuery(query) }),
                leadingIcon = { Icon(IconSearch, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(IconClose, contentDescription = "Close search")
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }

        val error = state.error
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = ErrorText,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        when {
            state.busy && results.isEmpty -> Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            results.isEmpty -> Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.query.isEmpty()) {
                        "Search for tracks, albums, artists, playlists or shows."
                    } else {
                        "Nothing found for “${state.query}”."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp),
                )
            }

            else -> LazyColumn(modifier = Modifier.weight(1f)) {
                items(results.tracks) { track ->
                    TrackRow(
                        track = track,
                        active = track.id != null && track.id == activeTrackId,
                        busy = false,
                        enabled = canPlayTrack(track),
                        onToggle = { onToggleTrack(track) },
                    )
                }
                items(results.albums) { album ->
                    ResultRow(
                        title = album.title,
                        subtitle = album.artistString,
                        imageUrl = album.art?.full,
                        enabled = !album.id.isNullOrBlank(),
                        onClick = { album.id?.let(onOpenAlbum) },
                    )
                }
                items(results.artists) { artist ->
                    ResultRow(
                        title = artist.name,
                        subtitle = null,
                        imageUrl = artist.picture?.full,
                        circle = true,
                        enabled = !artist.id.isNullOrBlank(),
                        onClick = { artist.id?.let(onOpenArtist) },
                    )
                }
                items(results.playlists) { playlist ->
                    ResultRow(
                        title = playlist.title,
                        subtitle = playlist.user?.name,
                        imageUrl = playlist.image?.full,
                        enabled = !playlist.id.isNullOrBlank(),
                        onClick = { playlist.id?.let(onOpenPlaylist) },
                    )
                }
                items(results.shows) { show ->
                    ResultRow(
                        title = show.name,
                        subtitle = show.description,
                        imageUrl = show.art?.full,
                        enabled = !show.id.isNullOrBlank(),
                        onClick = { onOpenShow(show) },
                    )
                }
                items(results.episodes) { episode ->
                    EpisodeRow(
                        episode = episode,
                        active = episodeMediaId(episode) == activeTrackId,
                        enabled = canPlayEpisode(episode),
                        onClick = { onPlayEpisode(episode) },
                    )
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- library

/** Tab names live here rather than on the enum, which stays free of anything to do with a UI. */
private val LibrarySection.label: String
    get() = when (this) {
        LibrarySection.TRACKS -> "Tracks"
        LibrarySection.ALBUMS -> "Albums"
        LibrarySection.ARTISTS -> "Artists"
        LibrarySection.PLAYLISTS -> "Playlists"
    }

@Composable
private fun LibraryScreen(
    state: BrowseState.Library,
    onSection: (LibrarySection) -> Unit,
    onSettings: () -> Unit,
    activeTrackId: String,
    canPlayTrack: (Track) -> Boolean,
    onToggleTrack: (Track) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
) {
    var query by remember(state.section) { mutableStateOf("") }
    val needle = query.trim()
    val tracks = state.tracks.filter { needle.isEmpty() || it.title.orEmpty().contains(needle, ignoreCase = true) || it.artistString.orEmpty().contains(needle, ignoreCase = true) }
    val albums = state.albums.filter { needle.isEmpty() || it.title.orEmpty().contains(needle, ignoreCase = true) || it.artistString.orEmpty().contains(needle, ignoreCase = true) }
    val artists = state.artists.filter { needle.isEmpty() || it.name.orEmpty().contains(needle, ignoreCase = true) }
    val playlists = state.playlists.filter { needle.isEmpty() || it.title.orEmpty().contains(needle, ignoreCase = true) }
    val empty = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Your Library", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onSettings) {
                Icon(IconSettings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(LibrarySection.entries) { section ->
                CategoryChip(
                    section.label,
                    selected = section == state.section,
                    onClick = { onSection(section) },
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search ${state.section.label.lowercase()}") },
            singleLine = true,
            trailingIcon = { Icon(IconSearch, contentDescription = null, modifier = Modifier.padding(end = 12.dp)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )

        state.error?.let { ErrorBanner(it) }
        when {
            empty && state.busy -> LoadingRow()
            empty -> EmptyFeed(if (needle.isEmpty()) "Nothing saved here yet." else "No matches in your library.")
            else -> LazyColumn(modifier = Modifier.weight(1f)) {
                items(tracks) { track ->
                    TrackRow(
                        track = track,
                        active = track.id != null && track.id == activeTrackId,
                        busy = false,
                        enabled = canPlayTrack(track),
                        onToggle = { onToggleTrack(track) },
                    )
                }
                items(albums) { album ->
                    ResultRow(
                        title = album.title,
                        subtitle = album.artistString,
                        imageUrl = album.art?.full,
                        enabled = !album.id.isNullOrBlank(),
                        onClick = { album.id?.let(onOpenAlbum) },
                    )
                }
                items(artists) { artist ->
                    ResultRow(
                        title = artist.name,
                        subtitle = null,
                        imageUrl = artist.picture?.full,
                        circle = true,
                        enabled = !artist.id.isNullOrBlank(),
                        onClick = { artist.id?.let(onOpenArtist) },
                    )
                }
                items(playlists) { playlist ->
                    ResultRow(
                        title = playlist.title,
                        subtitle = playlist.user?.name,
                        imageUrl = playlist.image?.full,
                        enabled = !playlist.id.isNullOrBlank(),
                        onClick = { playlist.id?.let(onOpenPlaylist) },
                    )
                }
                if (state.busy) item { LoadingRow() }
            }
        }
    }
}

// --------------------------------------------------------------------------- tab bar

private val BrowseTab.index: Int
    get() = when (this) {
        BrowseTab.HOME -> 0
        BrowseTab.EXPLORE -> 1
        BrowseTab.LIBRARY -> 2
        BrowseTab.FAVOURITES -> 3
    }

@Composable
private fun TabBar(
    current: BrowseState,
    onHome: () -> Unit,
    onExplore: () -> Unit,
    onLibrary: () -> Unit,
    onFavourites: () -> Unit,
) {
    val selected = when (current) {
        is BrowseState.Explore -> BrowseTab.EXPLORE.index
        is BrowseState.Library -> BrowseTab.LIBRARY.index
        is BrowseState.Favourites -> BrowseTab.FAVOURITES.index
        is BrowseState.Search -> current.originTab.index
        is BrowseState.PublicGenrePage -> current.originTab.index
        is BrowseState.Channel -> current.originTab.index
        is BrowseState.ShowPage -> current.originTab.index
        is BrowseState.Detail -> current.originTab.index
        else -> BrowseTab.HOME.index
    }
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(61.dp)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabItem("Home", IconHome, selected == 0, onHome, Modifier.weight(1f))
            TabItem("Explore", IconExplore, selected == 1, onExplore, Modifier.weight(1f))
            TabItem("Library", IconLibrary, selected == 2, onLibrary, Modifier.weight(1f))
            TabItem("Favourites", IconHeart, selected == 3, onFavourites, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = tint,
            maxLines = 1,
        )
    }
}

// --------------------------------------------------------------------------- queue

/**
 * "Up next", straight from the session's playlist.
 *
 * It reads the controller on every recomposition rather than keeping a copy: [PlayerSnapshot]
 * changes when the queue does, and that change is what brings this back, so a copy would only
 * be a second thing to keep in step.
 */
@Composable
internal fun QueueList(snapshot: PlayerSnapshot, actions: PlayerActions?) {
    val controller = actions?.controller ?: return
    val count = controller.mediaItemCount
    if (count == 0) {
        EmptyFeed("Nothing playing. Tap any track to start.")
        return
    }

    val upNextCount = (count - snapshot.currentIndex - 1).coerceAtLeast(0)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Up next · $upNextCount", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { actions.clearQueueKeepCurrent() }, enabled = count > 1) {
                Text("Clear")
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            items(count) { index ->
                val item = controller.getMediaItemAt(index)
                val metadata = item.mediaMetadata
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = { actions?.jumpTo(index) })
                        .padding(vertical = 6.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(url = metadata?.artworkUri?.toString(), size = 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = metadata?.title?.toString() ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (index == snapshot.currentIndex) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = metadata?.artist?.toString() ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { actions?.removeAt(index) }) {
                        Icon(IconClose, contentDescription = "Remove from queue")
                    }
                }
            }
        }
    }
}

/**
 * `3:45`, `1:02:03`.
 *
 * Written out rather than `String.format("%d:%02d")`, which is locale-sensitive and prints a
 * comma for the separator under a European locale.
 */
internal fun formatClock(totalSeconds: Long): String {
    if (totalSeconds < 0) return "0:00"
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    val mm = if (hours > 0) minutes.toString().padStart(2, '0') else minutes.toString()
    return if (hours > 0) "$hours:$mm:${seconds.toString().padStart(2, '0')}" else "$mm:${seconds.toString().padStart(2, '0')}"
}
