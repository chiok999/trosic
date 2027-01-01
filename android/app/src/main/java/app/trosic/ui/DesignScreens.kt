package app.trosic.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import androidx.media3.session.SessionResult
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import app.trosic.SettingsPreferences
import app.trosic.SleepTimer
import app.trosic.TrosicSession
import app.trosic.core.deezer.ARTIST_POPULAR_FIRST
import app.trosic.core.deezer.Album
import app.trosic.core.deezer.Artist
import app.trosic.core.deezer.ArtistDiscography
import app.trosic.core.deezer.ArtistRelease
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.BrowseState
import app.trosic.core.deezer.BrowseTab
import app.trosic.core.deezer.CreditRow
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.DeezerPublicPodcast
import app.trosic.core.deezer.DeezerPublicTrack
import app.trosic.core.deezer.DetailKind
import app.trosic.core.deezer.FamilyProfile
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.ImageDetails
import app.trosic.core.deezer.LibrarySection
import app.trosic.core.deezer.Playlist
import app.trosic.core.deezer.PlaylistFolder
import app.trosic.core.deezer.PlaylistOutline
import app.trosic.core.deezer.REMOVAL_UNDO_WINDOW_MS
import app.trosic.core.deezer.ReleaseFilter
import app.trosic.core.deezer.ReleaseKind
import app.trosic.core.deezer.SearchSection
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.Show
import app.trosic.core.deezer.ShowEpisode
import app.trosic.core.deezer.Track
import app.trosic.core.deezer.normalizationGain
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Brush
import kotlin.math.roundToInt
import app.trosic.downloads.DownloadHub
import app.trosic.downloads.DownloadRegistry
import app.trosic.downloads.DownloadState
import app.trosic.downloads.downloadSpecFor

/**
 * The Library grid from the account the presenter already loaded.
 *
 * The prototype's DESIGN_LIBRARY_ITEMS showed the same nine playlists to every user; none of
 * them were in this account. Loved tracks get their own card, and albums/artists/playlists carry
 * a typed id so tapping them opens the real detail screen instead of searching a title.
 */
private fun libraryItems(state: BrowseState.Library, downloadedCount: Int? = null): List<DesignLibraryItem> = buildList {
    add(
        // PEACH, so the tile draws its music icon in a ring instead of a colour block with the
        // title printed on the artwork and again underneath (L2). The note is the real
        // downloaded count from the downloads registry, not a standing promise: this tile is
        // the Library's Downloads entry (item 3), and downloads are local files, so it opens
        // the same device-music page the count describes.
        DesignLibraryItem(
            "local:all", "Downloads", "On this device",
            when {
                downloadedCount == null -> "Songs on this device"
                downloadedCount == 0 -> "No downloads yet"
                downloadedCount == 1 -> "1 downloaded track"
                else -> "$downloadedCount downloaded tracks"
            },
            "", DesignLibraryItem.Kind.PEACH, "music",
        ),
    )
    add(
        DesignLibraryItem(
            "favourite-tracks", "Favourite tracks", "", "${state.tracks.size} tracks",
            "", DesignLibraryItem.Kind.FAVOURITE, "heart",
        ),
    )
    state.albums.filter { !it.id.isNullOrEmpty() }.forEach { album: Album ->
        add(
            DesignLibraryItem(
                "album:${album.id}", album.title.orEmpty(), album.artistString.orEmpty(),
                // The year, not the raw "2019-03-29" the gateway hands over.
                album.releaseDate?.take(4)?.takeIf { year -> year.all(Char::isDigit) }.orEmpty(),
                "Albums", DesignLibraryItem.Kind.EDITORIAL,
                // A tile-sized cover, not the 140px thumbnail upscaled threefold.
                imageUrl = album.art?.customUrl("600", "600") ?: album.art?.full,
                favoriteDate = album.favoriteDate,
            ),
        )
    }
    addAll(libraryArtistItems(state.artists))
    state.playlists.filter { !it.id.isNullOrEmpty() }.forEach { playlist: Playlist ->
        add(
            DesignLibraryItem(
                "playlist:${playlist.id}", playlist.title.orEmpty(), playlist.user?.name.orEmpty(),
                playlist.trackCount?.let { if (it == 1) "1 track" else "$it tracks" }.orEmpty(),
                "Playlists", DesignLibraryItem.Kind.EDITORIAL,
                imageUrl = playlist.image?.customUrl("600", "600") ?: playlist.image?.full,
                favoriteDate = playlist.favoriteDate,
                ownerName = playlist.user?.name?.takeIf { it.isNotEmpty() },
            ),
        )
    }
}

/**
 * Preserve every artist returned by getArtists(). Entries with an id open the real detail route;
 * an id-less response remains visible and its tap falls back to searching its name.
 */
internal fun libraryArtistItems(artists: List<Artist>): List<DesignLibraryItem> =
    artists.mapIndexed { index, artist ->
        val itemId = artist.id?.takeIf(String::isNotBlank)?.let { "artist:$it" } ?: "artist-search:$index"
        DesignLibraryItem(
            itemId, artist.name.orEmpty(), "",
            artist.fans?.let { formatFans(it) }.orEmpty(), "Artists", DesignLibraryItem.Kind.ARTIST,
            imageUrl = artist.picture?.customUrl("600", "600") ?: artist.picture?.full,
            favoriteDate = artist.favoriteDate,
        )
    }

/**
 * Compose implementation of the complete Trosic v3 HTML prototype. The browser design's fixed
 * copy/art palette is kept in [DesignCatalog.kt]; authenticated Deezer data still owns real search,
 * playlist/detail navigation, favourites, playback, queue, lyrics and account actions.
 */
@Composable
internal fun TrosicDesignApp(
    presenter: BrowsePresenter,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lyrics: LyricsLookup?,
    settings: SettingsPreferences,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onMusicMode: (MusicMode) -> Unit,
    onTheme: (SettingsTheme) -> Unit,
    onDownloadQuality: (Int) -> Unit,
) {
    val state by presenter.state.collectAsStateWithLifecycle()
    val playlistOutline by presenter.playlistOutline.collectAsStateWithLifecycle()
    val downloadedIds by DownloadRegistry.downloadedIds.collectAsStateWithLifecycle()
    val activeDownloads by DownloadHub.active.collectAsStateWithLifecycle()
    // Mode playback fetches its own Flow config, so it needs a scope that outlives a tap.
    val modeScope = rememberCoroutineScope()
    val context = LocalContext.current
    val store = remember(context) { TrosicPreviewStore(context) }
    val playerPageStore = remember(context) { PlayerPageStore(context) }
    // Home's list state lives here, above the browse-state switch, as a plain remember:
    // switching tabs or opening a detail within the process keeps the scroll place, but a
    // cold open starts at the top. The LazyColumn's own default state is saveable, which
    // restored the previous session's offset after process death - and because the wallet
    // item is still empty while replay history loads, that offset landed past the
    // auto-scroll cards every time, hiding them until the listener scrolled up by hand.
    val homeListState = remember { LazyListState() }
    var playerPagePreferences by remember(playerPageStore) { mutableStateOf(playerPageStore.read()) }
    var previewSettings by remember(store) { mutableStateOf(store.readSettings()) }
    val lyricsPreferences = remember(
        previewSettings.lyricsEnabled,
        previewSettings.lyricsOnlineLookupEnabled,
        previewSettings.lyricsPreferWordSynced,
        previewSettings.lyricsEnabledSources,
        previewSettings.lyricsSourceOrder,
    ) {
        LyricsPreferences(
            enabled = previewSettings.lyricsEnabled,
            onlineLookupEnabled = previewSettings.lyricsOnlineLookupEnabled,
            enabledSources = previewSettings.lyricsEnabledSources,
            sourceOrder = previewSettings.lyricsSourceOrder,
            preferWordSynced = previewSettings.lyricsPreferWordSynced,
        )
    }
    var likedIds by remember(store) { mutableStateOf(store.readFavourites()) }
    var localFavouriteUris by remember(store) { mutableStateOf(store.readLocalFavourites()) }
    var recentHistory by remember(store) { mutableStateOf(store.readHistory()) }
    val replayScope = if (settings.musicMode.isLocalOnly) "local-device" else presenter.replayHistoryScope
    var replayHistory by remember(store, replayScope) { mutableStateOf(emptyList<ReplayListen>()) }
    LaunchedEffect(store, replayScope) {
        while (true) {
            replayHistory = withContext(Dispatchers.IO) { store.readReplayHistory(replayScope) }
            delay(15_000L)
        }
    }
    val replayYear = replayYearShown()
    var replayStory by remember { mutableStateOf<ReplayYearStory?>(null) }
    LaunchedEffect(replayHistory, replayYear, settings.musicMode.isLocalOnly) {
        replayStory = withContext(Dispatchers.Default) {
            replayYear?.let { year ->
                val eligible = if (settings.musicMode.isLocalOnly) {
                    replayHistory.filter { it.trackId.startsWith("content://") || it.trackId.startsWith("file://") }
                } else replayHistory
                replayYearStory(eligible, year)
            }
        }
    }
    var recentSearches by remember(store) { mutableStateOf(store.readRecentSearches()) }
    val knownTracks = remember { mutableStateMapOf<String, Track>() }
    var searchGenres by remember { mutableStateOf<List<DeezerPublicGenre>>(emptyList()) }
    LaunchedEffect(state is BrowseState.Search) {
        if (state is BrowseState.Search && searchGenres.isEmpty()) {
            try { searchGenres = presenter.searchGenres() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* The overlay displays the empty state on network failure. */ }
        }
    }
    var loadedLikedIds by remember { mutableStateOf(false) }
    var libraryQuery by remember { mutableStateOf("") }
    // The sort cycle itself lives at the Library call site below; orders are defined in
    // LibraryDesignScreen, where the data each one needs is visible. Phase D: the position
    // is remembered per section on disk (LibrarySortStore), so Albums keeps its order while
    // Playlists is cycled; the root search's pill cycles all three together again.
    val librarySortStore = remember(context) { LibrarySortStore(context) }
    var librarySorts by remember(librarySortStore) {
        mutableStateOf(LibrarySortStore.SECTIONS.associateWith(librarySortStore::sortFor))
    }
    fun cycleLibrarySort(current: String): String = when (current) {
        "A–Z" -> "Z–A"
        "Z–A" -> "Recently added"
        else -> "A–Z"
    }
    var playlistNamePrompt by remember { mutableStateOf(false) }
    // Playlist folders (Phase D): which folder's menu/dialogs are open. The Playlists page
    // reports folder ids; the dialogs themselves live here beside the playlist ones.
    var createFolderPrompt by remember { mutableStateOf(false) }
    var createFolderParentId by remember { mutableStateOf<String?>(null) }
    var folderMenuId by remember { mutableStateOf<String?>(null) }
    var renameFolderId by remember { mutableStateOf<String?>(null) }
    var deleteFolderId by remember { mutableStateOf<String?>(null) }
    var movePlaylistItem by remember { mutableStateOf<DesignLibraryItem?>(null) }
    var moveFolderId by remember { mutableStateOf<String?>(null) }
    var libraryMenuItem by remember { mutableStateOf<DesignLibraryItem?>(null) }
    var renamePlaylistItem by remember { mutableStateOf<DesignLibraryItem?>(null) }
    var deletePlaylistItem by remember { mutableStateOf<DesignLibraryItem?>(null) }
    var queueOpen by remember { mutableStateOf(false) }
    var playerOpen by remember { mutableStateOf(false) }
    var playerSettingsOpen by remember { mutableStateOf(false) }
    var amllLyricsOpen by remember { mutableStateOf(false) }
    var settingsPage by remember { mutableStateOf(false) }
    var requestedMusicMode by remember { mutableStateOf<MusicMode?>(null) }
    var offlineMode by remember { mutableStateOf(false) }
    var offlineAuthOpen by remember { mutableStateOf(false) }
    var offlineTab by remember { mutableIntStateOf(0) }
    var offlineLocalOpen by remember { mutableStateOf(false) }
    var replayStoryOpen by remember { mutableStateOf(false) }
    var replayStatsOpen by remember { mutableStateOf(false) }
    var replayLanding by remember { mutableStateOf<ReplayLanding?>(null) }
    var replayResumePlayback by remember { mutableStateOf(false) }
    var offlineReturnTab by remember { mutableIntStateOf(2) }
    var offlineLocalInitialTab by remember { mutableIntStateOf(0) }
    var returnToOnlineLibrary by remember { mutableStateOf(false) }
    var selectedSettingsDestination by remember { mutableStateOf<SettingsDestination?>(null) }
    var selectedSettingsSubpage by remember { mutableStateOf<SettingsSubpage?>(null) }
    var familyProfiles by remember { mutableStateOf<List<FamilyProfile>>(emptyList()) }
    var familyProfilesLoading by remember { mutableStateOf(false) }
    var familyProfilesError by remember { mutableStateOf<String?>(null) }
    var activeProfileId by remember { mutableStateOf(presenter.activeProfileId) }
    var activeSheet by remember { mutableStateOf<DesignSheet?>(null) }
    // Credits are fetched per opening, not cached: a track's contributors never change within a
    // session, but the list is one small document and a stale one would be a lie.
    var creditsRows by remember { mutableStateOf<List<CreditRow>?>(null) }
    var creditsError by remember { mutableStateOf<String?>(null) }
    val creditsTrack = (activeSheet as? DesignSheet.Credits)?.track
    LaunchedEffect(creditsTrack?.id) {
        creditsRows = null
        creditsError = null
        val track = creditsTrack ?: return@LaunchedEffect
        val id = track.id ?: run {
            creditsError = "This track has no id to look up."
            return@LaunchedEffect
        }
        // A failure here costs the sheet, never the app: the row simply says so.
        runCatching { presenter.credits(id) }
            .onSuccess { creditsRows = it }
            .onFailure { creditsError = "Credits could not be loaded." }
    }
    var toastText by remember { mutableStateOf("") }
    var toastSerial by remember { mutableIntStateOf(0) }
    var toastActionLabel by remember { mutableStateOf<String?>(null) }
    var toastAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var resolvingPublicTrack by remember { mutableStateOf<String?>(null) }
    var publicTrackError by remember { mutableStateOf<String?>(null) }
    var playlistSaved by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val haptics = LocalHapticFeedback.current
    // Declared once here rather than deep in the search overlay, because the sheet-opening paths
    // need it too: a bottom sheet opened while the keyboard is up lands behind the keyboard.
    val keyboard = LocalSoftwareKeyboardController.current

    fun toast(message: String) {
        toastText = message
        toastActionLabel = null
        toastAction = null
        toastSerial++
    }

    /** A toast whose Undo the presenter is still listening for (a delayed removal). */
    fun toastWithUndo(message: String, undo: () -> Unit) {
        toastText = message
        toastActionLabel = "Undo"
        toastAction = undo
        toastSerial++
    }

    fun closeReplayYearStory() {
        replayStoryOpen = false
        if (replayResumePlayback) actions?.controller?.play()
        replayResumePlayback = false
    }

    fun savePreview(next: PreviewSettings) {
        // Autoplay is the one preference in this group with a direct player equivalent, so it is
        // applied on the shared MediaController rather than stored and forgotten.
        //
        // The comparison is against the *player's* current mode, never the stored preference.
        // The switch displays the controller's live repeat mode, so the player's own Repeat button
        // moves what the user sees without touching storage. Comparing against storage made the
        // control dead in a reachable case: stored true -> press Repeat (ALL to OFF, switch now
        // reads off) -> tap the switch on; the requested value equals the stored one, nothing
        // reaches the player, and the switch could not be turned back on at all.
        val playerAutoplay = if (actions != null) snapshot.repeatMode == Player.REPEAT_MODE_ALL else null
        if (playerAutoplay != next.autoplay) actions?.setAutoplay(next.autoplay)
        previewSettings = next
        store.writeSettings(next)
        // Turning history off stops future recording; existing records remain available and are
        // never erased as a side effect of changing a preference.
    }

    fun scheduleSleepTimer(minutes: Int) {
        SleepTimer.schedule(minutes) {
            // The timer outlives this screen. Ignore a controller that was released before it fires.
            runCatching {
                actions?.controller?.pause()
                toast("Sleep timer ended")
            }.onFailure {
                android.util.Log.w("TrosicSleepTimer", "sleep timer expiry failed", it)
            }
        }
        toast(if (minutes == 0) "Sleep timer off" else "Sleep timer · $minutes min")
    }

    fun noteKnownTracks(items: List<Track>) {
        items.forEach { track ->
            track.id?.takeIf(String::isNotBlank)?.let { id ->
                if (mediaItemFor(track) != null || knownTracks[id]?.let(::mediaItemFor) == null) {
                    knownTracks[id] = track
                }
            }
        }
    }

    LaunchedEffect(state) {
        when (val current = state) {
            is BrowseState.Favourites -> noteKnownTracks(current.tracks)
            is BrowseState.Home -> noteKnownTracks(current.sections.flatMap { section -> section.items.flatMap(::itemTracks) })
            is BrowseState.Explore -> noteKnownTracks(current.sections.flatMap { section -> section.items.flatMap(::itemTracks) })
            is BrowseState.Detail -> noteKnownTracks(current.tracks)
            is BrowseState.Library -> noteKnownTracks(current.tracks)
            is BrowseState.Search -> noteKnownTracks(current.results.tracks)
            is BrowseState.Channel -> noteKnownTracks(current.sections.flatMap { section -> section.items.flatMap(::itemTracks) })
            else -> Unit
        }
    }

    val signedIn = state !is BrowseState.Loading && state !is BrowseState.SignedOut
    // The cold-start account lookup is asynchronous. Keep offline sign-in prompts hidden until it
    // resolves; otherwise a saved Deezer user sees a one-frame false sign-out card on launch.
    val offlineAccountUiSignedIn = signedIn || state is BrowseState.Loading
    LaunchedEffect(settings.musicMode, requestedMusicMode) {
        if (requestedMusicMode != null && requestedMusicMode == settings.musicMode) {
            // Close Account settings only after the new preference has actually been persisted.
            // The mode change itself is not a sign-out, and the landing surface is always Home.
            requestedMusicMode = null
            settingsPage = false
            selectedSettingsDestination = null
            selectedSettingsSubpage = null
            offlineLocalOpen = false
            returnToOnlineLibrary = false
            offlineTab = 0
        }
        if (settings.musicMode == MusicMode.LOCAL_MUSIC) {
            offlineMode = true
            offlineLocalOpen = false
            offlineTab = 0
        } else {
            offlineMode = false
        }
    }
    LaunchedEffect(signedIn, settings.musicMode) {
        if (signedIn) {
            offlineAuthOpen = false
            if (settings.musicMode != MusicMode.LOCAL_MUSIC) {
                offlineMode = false
                offlineLocalOpen = false
                returnToOnlineLibrary = false
            }
        }
    }
    LaunchedEffect(signedIn, loadedLikedIds, settings.musicMode) {
        if (signedIn && settings.musicMode.allowsDeezerMusicNetwork && !loadedLikedIds) {
            // A failed lookup is not an empty account. Writing the fallback over the local cache
            // would erase every heart after a network blip at sign-in time. Keep what we have and
            // try again on the next resume instead.
            val fromDeezer = runCatching { presenter.favouriteTrackIds() }.getOrNull()
            if (fromDeezer != null) {
                likedIds = fromDeezer
                store.writeFavourites(fromDeezer)
                loadedLikedIds = true
            }
        }
    }

    LaunchedEffect(settingsPage, selectedSettingsDestination, signedIn) {
        if (!settingsPage || selectedSettingsDestination != SettingsDestination.ACCOUNT ||
            !signedIn || !presenter.familyEnabled
        ) {
            familyProfilesLoading = false
            familyProfiles = emptyList()
            familyProfilesError = null
            activeProfileId = presenter.activeProfileId
            return@LaunchedEffect
        }

        familyProfilesLoading = true
        familyProfilesError = null
        activeProfileId = presenter.activeProfileId
        try {
            familyProfiles = presenter.familyProfiles()
            activeProfileId = presenter.activeProfileId
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            familyProfiles = emptyList()
            familyProfilesError = error.message ?: error.javaClass.simpleName
        } finally {
            familyProfilesLoading = false
        }
    }

    // Autoplay is deliberately NOT re-applied when the controller arrives. `actions` is
    // `remember(connected)`, so this effect re-runs on every reconnect and every app resume, and
    // setAutoplay *writes* the player's repeat mode: a user who had pressed Repeat to "repeat
    // one" came back from a phone call on Repeat All, or off. The player already holds the
    // repeat mode - the service persists it with the queue and restoreQueue puts it back - so
    // the switch reads the player and only the switch writes it. One owner for one piece of
    // state.

    LaunchedEffect(snapshot.nowPlaying.trackId, previewSettings.normalize) {
        // Deezer's GAIN is LUFS. Applying it here keeps the per-track correction reversible and
        // stops a quiet master from being followed by a blast on the next track.
        //
        // The switch now chooses between normalised and unity gain. Before, the correction ran
        // unconditionally while the Settings switch that claimed to control it was read by
        // nothing - so turning it off changed no sound, and turning it on changed no sound either.
        val id = snapshot.nowPlaying.trackId
        val track = knownTracks[id] ?: knownTracks.values.firstOrNull { it.id == id }
        actions?.controller?.volume = if (previewSettings.normalize) {
            normalizationGain(track?.let { it.fallback ?: it }?.gainLufs)
        } else {
            1f
        }
    }

    // Cold start / notification open / queue restore: knownTracks is empty until a screen
    // loads it. When the player's trackId changes and we don't have the Track object, resolve
    // it from Deezer so artist links on the player page are tappable.
    LaunchedEffect(snapshot.nowPlaying.trackId, settings.musicMode) {
        val id = snapshot.nowPlaying.trackId
        if (!settings.musicMode.allowsDeezerMusicNetwork || id.isBlank() || id in knownTracks || id.startsWith("content://") || id.startsWith("file://")) return@LaunchedEffect
        try {
            val track = presenter.track(id)
            noteKnownTracks(listOf(track))
        } catch (e: Exception) {
            // Track not resolvable (network, deleted, etc.): artist name stays plain text.
        }
    }

    // Warm the lyrics the moment a track starts playing, so opening the lyrics page finds the
    // fetch already done instead of starting it on the tap. Keyed on the playing state as well
    // as the track, so pressing play on a paused track warms its lyrics too; the lookup session
    // is app-owned, so pausing a second later does not cancel the warm-up.
    LaunchedEffect(
        snapshot.nowPlaying.trackId,
        snapshot.nowPlaying.title,
        snapshot.nowPlaying.subtitle,
        snapshot.durationMs,
        snapshot.playing,
        lyrics,
        lyricsPreferences,
    ) {
        if (!snapshot.playing) return@LaunchedEffect
        val current = snapshot.nowPlaying
        prefetchLyrics(
            lookup = lyrics,
            trackId = current.trackId,
            title = current.title,
            artist = current.subtitle.orEmpty(),
            durationMs = snapshot.durationMs,
            preferences = lyricsPreferences,
        )
    }

    LaunchedEffect(
        snapshot.nowPlaying.trackId,
        snapshot.playing,
        snapshot.hasItem,
        previewSettings.saveHistory,
    ) {
        val current = snapshot.nowPlaying
        if (!snapshot.hasItem || !snapshot.playing || !previewSettings.saveHistory ||
            current.trackId.isBlank() || current.title.isBlank()
        ) return@LaunchedEffect
        // A history entry means "listened", not "selected". Waiting half the track (capped at
        // 30 s) and cancelling on the next track or pause keeps skipped intros out of Recently
        // played without delaying the entry on a long song.
        val durationMs = snapshot.durationMs
        val listenFor = if (durationMs > 0L) minOf(30_000L, durationMs / 2L) else 30_000L
        delay(listenFor.coerceAtLeast(5_000L))
        val metadata = knownTracks[current.trackId]
        val duration = (if (durationMs > 0L) durationMs / 1000L else metadata?.durationSeconds?.toLong() ?: 0L)
            .toInt().coerceAtLeast(0)
        store.remember(
            RecentListen(current.trackId, current.title, current.subtitle.orEmpty(), current.coverUrl, duration),
        )
        recentHistory = store.readHistory()
    }

    LaunchedEffect(toastSerial) {
        if (toastText.isNotBlank()) {
            val serial = toastSerial
            // An Undo toast stays for the presenter's whole window: the tap has to be able to
            // beat the write, not race a shorter fade.
            delay(if (toastAction != null) REMOVAL_UNDO_WINDOW_MS else 2100)
            if (serial == toastSerial) {
                toastText = ""
                toastActionLabel = null
                toastAction = null
            }
        }
    }

    // Things the presenter finished off-screen (a delayed removal the gateway refused, whose
    // row has already come back) arrive here as plain toasts.
    LaunchedEffect(Unit) {
        presenter.notices.collect { toast(it) }
    }

    LaunchedEffect(snapshot.error) {
        snapshot.error?.let(::toast)
    }

    fun runHaptic() {
        if (previewSettings.haptics) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }

    fun switchTab(index: Int) {
        queueOpen = false
        playerOpen = false
        settingsPage = false
        selectedSettingsDestination = null
        selectedSettingsSubpage = null
        activeSheet = null
        runHaptic()
        when (index) {
            0 -> presenter.showHome()
            1 -> presenter.showExplore()
            2 -> presenter.loadLibraryAll()
            3 -> presenter.showFavourites()
        }
    }

    fun isTrackPlayable(track: Track): Boolean = actions != null && mediaItemFor(track) != null

    fun playTrackList(tracks: List<Track>, shuffle: Boolean = false) {
        val player = actions ?: return toast("Playback is unavailable right now.")
        val items = tracks.filter { previewSettings.explicit || it.explicit != true }.mapNotNull(::mediaItemFor)
        if (items.isEmpty()) return toast("No playable tracks in this selection")
        if (player.controller.shuffleModeEnabled != shuffle) player.toggleShuffle()
        player.playQueue(items, 0)
        playerOpen = true
        runHaptic()
        noteKnownTracks(tracks)
    }

    fun playTrack(track: Track, collection: List<Track> = listOf(track)) {
        val player = actions ?: return toast("Playback is unavailable right now.")
        val id = track.id ?: return
        if (id == snapshot.nowPlaying.trackId) {
            player.togglePlay()
            runHaptic()
            return
        }
        val visibleTracks = collection.filter { previewSettings.explicit || it.explicit != true }
        val tracks = if (visibleTracks.any { it.id == id }) visibleTracks else visibleTracks + track
        scope.launch {
            try {
                // List and artist rows often have display metadata but no stream token. Favorites
                // arrive playable already; resolve the rest of the selected collection too, or the
                // player gets only one entry and has nothing to advance to when it ends.
                // Resolve the tapped row first so the rest of the collection never makes the
                // listener wait for that selected track's credentials.
                val playable = if (mediaItemFor(track) != null) track else presenter.resolvePlaybackTrack(track)
                val queueTracks = tracks.map { candidate -> if (candidate.id == id) playable else candidate }
                val playableTracks = resolvePlaybackQueueTracks(
                    tracks = queueTracks,
                    selectedTrackId = id,
                    isPlayable = { mediaItemFor(it) != null },
                    resolve = { candidate -> presenter.resolvePlaybackTrack(candidate) },
                )
                val items = playableTracks.mapNotNull(::mediaItemFor)
                val index = items.indexOfFirst { it.mediaId == id }
                check(index >= 0) { "Resolved track $id did not produce a media item" }
                player.playQueue(items, index)
                playerOpen = true
                runHaptic()
                noteKnownTracks(playableTracks)
                noteKnownTracks(collection)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun setFavourite(trackId: String, favourite: Boolean, track: Track? = null) {
        val updated = if (favourite) likedIds + trackId else likedIds - trackId
        likedIds = updated
        store.writeFavourites(updated)
        if (favourite) {
            presenter.setFavouriteTrack(trackId, true, track)
        } else {
            // Unliking is undoable (the presenter's announced removal): the row goes now, the
            // gateway write waits out the toast, and Undo brings the row and the liked id back.
            val token = presenter.removeFavouriteTrackDelayed(trackId, track)
            if (token != null) {
                toastWithUndo("Removed from favourites") {
                    if (presenter.undoPendingRemoval(token)) {
                        likedIds = likedIds + trackId
                        store.writeFavourites(likedIds)
                    }
                }
            } else {
                presenter.setFavouriteTrack(trackId, false)
            }
        }
        runHaptic()
    }

    fun toggleFavourite(track: Track) {
        val id = track.id ?: return
        setFavourite(id, id !in likedIds, track)
    }

    fun toggleLocalFavourite(uri: String) {
        val updated = if (uri in localFavouriteUris) localFavouriteUris - uri else localFavouriteUris + uri
        localFavouriteUris = updated
        store.writeLocalFavourites(updated)
        runHaptic()
    }

    fun openHomeItem(item: HomePageItem) {
        when (item.type) {
            HomePageItemType.TRACK -> item.track?.let { track ->
                val sections = when (val current = state) {
                    is BrowseState.Home -> current.sections
                    is BrowseState.Explore -> current.sections
                    is BrowseState.SectionPage -> current.sections
                    is BrowseState.Channel -> current.sections
                    else -> emptyList()
                }
                // A track tapped in a feed rail starts that rail's full track run, not a
                // one-item queue. This is especially important for the track list under mixes.
                val collection = sections.firstOrNull { section -> section.items.any { it === item } }
                    ?.items.orEmpty().mapNotNull { it.track }
                playTrack(track, collection.ifEmpty { listOf(track) })
            }
            else -> presenter.open(item)
        }
    }

    LaunchedEffect((state as? BrowseState.Detail)?.id) {
        val detail = state as? BrowseState.Detail
        val id = detail?.id
        // Asked of the right collection: a playlist's membership is the account's playlist tab, an
        // album's is its album tab. One shared flag meant an album page could show a playlist's
        // answer, which is the state half of the same cross-collection bug the write had.
        // Cleared first: the flag below is remembered across pages, so without this an album page
        // opened straight after saving a playlist would draw a filled Save before the album's own
        // answer arrived - a control showing a state nobody has checked yet.
        playlistSaved = false
        playlistSaved = when (detail?.kind) {
            DetailKind.PLAYLIST -> id?.let { presenter.isPlaylistSaved(it) } ?: false
            DetailKind.ALBUM -> id?.let { presenter.isAlbumSaved(it) } ?: false
            else -> false
        }
    }

    /**
     * Runs a search as the user types.
     *
     * Deliberately does not record anything: this fires on every keystroke. Recording here would
     * store "d", "da", "daf", "daft" as four separate memories.
     */
    fun searchFor(query: String) {
        queueOpen = false
        playerOpen = false
        if (state !is BrowseState.Search) presenter.showSearch()
        presenter.search(query)
    }

    /** Records a query without re-running it, for the paths that navigate away from search. */
    fun rememberSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        store.rememberSearch(RecentSearch(RecentSearchType.QUERY, null, trimmed, null))
        recentSearches = store.readRecentSearches()
    }

    /** A search the user actually committed: a suggestion tapped, or the keyboard's Search key. */
    fun commitSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        store.rememberSearch(RecentSearch(RecentSearchType.QUERY, null, trimmed, null))
        recentSearches = store.readRecentSearches()
        searchFor(trimmed)
    }

    /**
     * Records the artist or album a search led to.
     *
     * Opening an artist out of a search *is* the result of that search, and the next visit should
     * be able to go straight back to it - which a row of text cannot do. The query is recorded
     * too, unless it was the artist's own name, in which case the artist entry already covers it
     * and two rows saying the same thing would spend half the five-entry list on one search.
     */
    fun rememberSearchOpen(type: RecentSearchType, id: String?, name: String?, image: String?, query: String) {
        if (id.isNullOrBlank() || name.isNullOrBlank()) {
            rememberSearchQuery(query)
            return
        }
        store.rememberSearch(RecentSearch(type, id, name, image))
        if (!query.trim().equals(name.trim(), ignoreCase = true)) rememberSearchQuery(query)
        recentSearches = store.readRecentSearches()
    }

    fun openPublicTrack(track: DeezerPublicTrack) {
        val id = track.id?.takeIf(String::isNotBlank) ?: return
        if (resolvingPublicTrack != null) return
        val player = actions ?: return toast("Playback is unavailable right now.")
        scope.launch {
            resolvingPublicTrack = id
            publicTrackError = null
            try {
                val catalogueTrack = presenter.resolvePublicTrack(id)
                val resolved = if (mediaItemFor(catalogueTrack) != null) catalogueTrack
                    else presenter.resolvePlaybackTrack(catalogueTrack)
                noteKnownTracks(listOf(resolved))
                val item = checkNotNull(mediaItemFor(resolved))
                player.playQueue(listOf(item), 0)
                playerOpen = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publicTrackError = e.message ?: e.javaClass.simpleName
                toast(publicTrackError.orEmpty())
            } finally {
                if (resolvingPublicTrack == id) resolvingPublicTrack = null
            }
        }
    }

    /**
     * Opens a podcast by its Deezer id, through the same guard the Explore rail uses.
     *
     * The rail and this sheet now open podcasts the same way, which is the point of the fix: the
     * sheet is showing the same podcasts the rail is. A podcast whose link is missing, unsafe or
     * marked unavailable still falls back to a search rather than opening nothing.
     */
    fun openPodcastById(id: String, title: String) {
        val actual = (state as? BrowseState.Explore)?.publicBrowse?.podcasts?.firstOrNull { it.id == id }
        val link = actual?.link?.takeIf { it.isNotBlank() }
        if (actual?.available != false && link != null && isSafePodcastUri(link)) {
            try {
                uriHandler.openUri(link)
            } catch (error: Exception) {
                toast(error.message ?: "Couldn't open this podcast.")
            }
        } else {
            searchFor(title)
        }
    }

    fun openTrackAction(track: Track, hideFavourite: Boolean = false) {
        // The sheet is anchored to the bottom of the window and had no IME inset, so opening it
        // from a search result with the keyboard up put the whole sheet behind the keyboard -
        // only the scrim showed. The sheet now carries imePadding too; hiding the keyboard first
        // is what makes the common case (tap a result's menu) land where the user is looking.
        keyboard?.hide()
        activeSheet = DesignSheet.TrackActions(track, hideFavourite = hideFavourite)
        runHaptic()
    }

    /** The player's ⋯: the shared sheet for the current track. The Favourites row is
     *  hidden because the player's own heart sits beside the button that opens it. */
    fun openPlayerTrackActions() {
        val track = knownTracks[snapshot.nowPlaying.trackId]
            ?: snapshot.queue.getOrNull(snapshot.currentIndex)?.queueFallbackTrack()
            ?: return
        openTrackAction(track, hideFavourite = true)
    }

    fun handleTrackAction(track: Track, action: TrackAction) {
        activeSheet = null
        when (action) {
            TrackAction.ToggleFavourite -> toggleFavourite(track)
            TrackAction.AddToQueue -> scope.launch {
                try {
                    val playable = if (mediaItemFor(track) != null) track
                        else presenter.resolvePlaybackTrack(track)
                    val item = checkNotNull(mediaItemFor(playable))
                    actions?.enqueue(item, playNext = true)
                    runHaptic()
                    toast("Added to queue")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: e.javaClass.simpleName)
                }
            }
            TrackAction.DownloadFile -> scope.launch {
                try {
                    val playable = if (mediaItemFor(track) != null) track
                        else presenter.resolvePlaybackTrack(track)
                    val spec = downloadSpecFor(playable, settings.downloadQuality)
                    if (spec == null) {
                        toast("This track cannot be downloaded")
                    } else {
                        DownloadHub.init(context)
                        val started = DownloadHub.enqueue(spec)
                        toast(if (started) "Downloading" else "Already downloaded or downloading")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: "Couldn't start this download")
                }
            }
            TrackAction.PlayDownloaded -> {
                val item = mediaItemFor(track)
                if (item != null && actions != null) {
                    actions.playQueue(listOf(item), 0)
                    playerOpen = true
                } else {
                    toast("This track cannot be played")
                }
            }
            TrackAction.Share -> shareTrack(context, track, ::toast)
            TrackAction.GoToArtist -> {
                val artistId = track.artists.firstOrNull()?.id
                if (!artistId.isNullOrBlank()) presenter.openArtist(artistId) else searchFor(track.artistString.orEmpty())
            }
            TrackAction.ViewCredits -> activeSheet = DesignSheet.Credits(track)
            TrackAction.MoveUp, TrackAction.MoveDown -> {
                val page = state as? BrowseState.Detail
                val from = page?.tracks?.indexOfFirst { it.id == track.id } ?: -1
                if (page == null || from < 0) return
                val to = if (action == TrackAction.MoveUp) from - 1 else from + 1
                if (to !in page.tracks.indices) return
                // The sheet was closed at the top of this function, before the list moves: a
                // sheet left open over a reordered list would point at a row no longer there.
                scope.launch {
                    if (!presenter.moveTrack(from, to)) {
                        toast("Could not save the new order")
                    }
                }
            }
        }
    }

    /**
     * A home feed row's "See all".
     *
     * The section carries its own `target`, which is Deezer's address for the rest of that row.
     * Opening it keeps the row's real contents - an album stays an album - instead of the sheet
     * this used to raise, which drew a title and a colour and could not open anything.
     */
    fun openSection(section: HomePageSection) {
        activeSheet = null
        presenter.openSection(section.title.orEmpty(), section.pagePath)
    }

    fun onSectionSeeAll(key: String) {
        // A real category channel tile: open that channel page, which is a `page.get` on its own
        // target. The prototype had no such route at all - a category tap ran a text search.
        if (key.startsWith("explore:")) {
            val target = key.removePrefix("explore:")
            if (target.isNotBlank()) presenter.openChannel(target, target.substringAfterLast('/'))
            return
        }
        if (key == "explore" || key == "charts") {
            // Explore already renders the live chart list. A fixed country label was a lie,
            // and the old sheet behind this key held a hardcoded mock chart.
            presenter.showExplore()
            return
        }
        // The sheet's title is the rail's own label, not a second name for the same key.
        //
        // Four of these used to be invented editorial titles - "Your favourite artists", "Made for
        // you", "Mixes inspired by…", "Fresh picks of the week" - for keys nothing produced. They
        // are deleted rather than mapped: a title is a claim about what the sheet holds, and a
        // sheet reached by any of those keys would have drawn `NothingYet` underneath a headline
        // promising a curated shelf. TrosicSectionSheetContent has no branch for them either, so
        // the pair would have been wrong together.
        //
        // What is left is the set that is actually reachable, and each one is named after the rail
        // whose See-all opened it.
        val title = when (key) {
            "releases" -> "New releases"
            "popular-genres" -> "Popular genres"
            "all-categories" -> "Categories"
            "podcasts" -> "Podcasts"
            "history" -> "Listening history"
            else -> "Explore"
        }
        activeSheet = DesignSheet.Section(key, title)
    }

    fun openLibraryItem(item: DesignLibraryItem) {
        when {
            item.id.startsWith("album:") -> presenter.openAlbum(item.id.removePrefix("album:"))
            item.id.startsWith("artist:") -> presenter.openArtist(item.id.removePrefix("artist:"))
            item.id.startsWith("playlist:") -> presenter.openPlaylist(item.id.removePrefix("playlist:"))
            else -> when (item.id) {
                // No item is ever built with a "history" or "top-tracks" id, so those branches
                // were unreachable and are gone (L6). The card's page is pushed, not a tab
                // switch, so Back returns to the Library (M13) - where Play/Shuffle already
                // live on the page it opens.
                "favourite-tracks" -> presenter.showFavourites(fromLibraryCard = true)
                "local:all" -> {
                    offlineMode = true
                    returnToOnlineLibrary = true
                    offlineTab = 2
                    offlineReturnTab = 2
                    offlineLocalInitialTab = 0
                    offlineLocalOpen = true
                }
                else -> searchFor(item.title)
            }
        }
    }

    fun removeLibraryGridItem(item: DesignLibraryItem) {
        val bareId = item.id.substringAfter(":", "")
        // Removal from the grid goes through the presenter's delayed write: the card leaves
        // now, the gateway is asked when the Undo toast expires, and Undo puts the card back.
        val token = when {
            item.id.startsWith("album:") -> presenter.unsaveAlbumDelayed(bareId)
            item.id.startsWith("artist:") -> presenter.unsaveArtistDelayed(bareId)
            item.id.startsWith("playlist:") -> presenter.removePlaylistFromLibraryDelayed(bareId)
            else -> null
        }
        if (token != null) {
            toastWithUndo("Removed from your library") { presenter.undoPendingRemoval(token) }
            return
        }
        // Not among the loaded lists (should not happen from this grid): the immediate path,
        // then a playlists-only reload rather than all four sections.
        val section = when {
            item.id.startsWith("album:") -> LibrarySection.ALBUMS
            item.id.startsWith("artist:") -> LibrarySection.ARTISTS
            else -> LibrarySection.PLAYLISTS
        }
        scope.launch {
            val removed = when {
                item.id.startsWith("album:") -> presenter.setAlbumSaved(bareId, false)
                item.id.startsWith("artist:") -> presenter.setArtistSaved(bareId, false)
                else -> presenter.setPlaylistSaved(bareId, false)
            }
            if (removed) {
                toast("Removed from your library")
                presenter.reloadLibrarySection(section)
            } else {
                toast("Could not remove it")
            }
        }
    }

    val selectedTab = when (val currentState = state) {
        is BrowseState.Explore -> 1
        is BrowseState.Library -> 2
        is BrowseState.Favourites -> currentState.originTab.index
        is BrowseState.Search -> currentState.originTab.index
        is BrowseState.PublicGenrePage -> currentState.originTab.index
        is BrowseState.Channel -> currentState.originTab.index
        is BrowseState.SectionPage -> currentState.originTab.index
        is BrowseState.ShowPage -> currentState.originTab.index
        is BrowseState.Detail -> currentState.originTab.index
        else -> 0
    }
    // Every page with its own back-button header. TrosicHeader is hidden for all of them, so the
    // page itself carries the status-bar inset. Detail was the only one here originally, which is
    // why Artist / PublicGenre / Section / Channel / Show were still drawn under TrosicHeader and
    // must NOT pad the status bar a second time.
    val detailPage = state is BrowseState.Detail || state is BrowseState.ArtistPage ||
        state is BrowseState.PublicGenrePage || state is BrowseState.SectionPage ||
        state is BrowseState.Channel || state is BrowseState.ShowPage
    val loading = state is BrowseState.Loading
    val signedOut = state is BrowseState.SignedOut
    val searchState = state as? BrowseState.Search
    val actualDark = when (settings.theme) {
        SettingsTheme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
        SettingsTheme.DARK -> true
        SettingsTheme.LIGHT -> false
    }
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val systemAnimationsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }

    // The offline shell has the same floating player and bottom navigation as the signed-in
    // browse pages, so local queues reserve the same content inset as Deezer queues.
    val chromeVisible = snapshot.hasItem && !settingsPage && !offlineAuthOpen
    val baseColors = T.c
    val currentAccent = accentPalette(
        if (actualDark) previewSettings.darkAccentId else previewSettings.lightAccentId,
        actualDark,
    )
    CompositionLocalProvider(
        LocalTrosicColors provides baseColors.copy(
            brand = currentAccent.brand,
            brandFill = currentAccent.brand,
            onBrand = currentAccent.onBrand,
            brandWash = currentAccent.brandWash,
            selectedFilter = currentAccent.selectedFilter,
            onSelectedFilter = currentAccent.onSelectedFilter,
        ),
        LocalReduceMotion provides (previewSettings.reduceMotion || !systemAnimationsEnabled),
        LocalBottomInset provides bottomInset(chromeVisible),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().background(T.c.bg)) {
            // One content measure, wider where there is room.
            //
            // Every screen used to be pinned to a 430 dp column centred in the window. On a phone
            // that is right - it is the design's width. On a tablet it left a third of the display
            // as margin on each side and then laid out a two-column grid 320 dp wide inside the
            // remaining strip, which looks like a phone screenshot pasted onto a big screen.
            //
            // Rather than introduce window size classes for one threshold, this follows the width
            // the layout is actually given. Below 600 dp nothing changes at all; the helper is
            // shared with the sheet and the player so those cannot drift from the screens.
            val contentWidth = designContentWidth(maxWidth)
            Box(
                Modifier.align(Alignment.TopCenter).widthIn(max = contentWidth).fillMaxSize(),
            ) {
                if ((offlineMode || signedOut || settings.musicMode.isLocalOnly) && !settingsPage && !(signedOut && offlineAuthOpen)) {
                    OfflineExperienceScreen(
                        localOnly = settings.musicMode.isLocalOnly,
                        localFavouriteUris = localFavouriteUris,
                        onToggleLocalFavourite = ::toggleLocalFavourite,
                        selectedTab = offlineTab,
                        localMusicOpen = offlineLocalOpen,
                        localInitialTab = offlineLocalInitialTab,
                        signedIn = offlineAccountUiSignedIn,
                        actions = actions,
                        recentHistory = recentHistory,
                        replayHistory = replayHistory,
                        replayStory = replayStory,
                        replayOpen = replayStoryOpen,
                        onOpenReplay = {
                            if (replayStory != null) {
                                replayResumePlayback = actions?.controller?.isPlaying == true
                                actions?.controller?.pause()
                                replayStoryOpen = true
                            }
                        },
                        onCloseReplay = ::closeReplayYearStory,
                        hapticsEnabled = previewSettings.haptics,
                        onTabSelect = { index ->
                            offlineLocalOpen = false
                            offlineTab = index
                            if (signedIn && !settings.musicMode.isLocalOnly) {
                                offlineMode = false
                                returnToOnlineLibrary = false
                                switchTab(index)
                            }
                        },
                        onOpenLocalMusic = {
                            offlineReturnTab = offlineTab
                            offlineLocalInitialTab = 0
                            offlineLocalOpen = true
                            offlineTab = 2
                        },
                        onOpenLocalPlaylists = {
                            offlineReturnTab = offlineTab
                            offlineLocalInitialTab = 3
                            offlineLocalOpen = true
                            offlineTab = 2
                        },
                        onConnectDeezer = { offlineAuthOpen = true },
                        onSettings = {
                            settingsPage = true
                            selectedSettingsDestination = null
                            selectedSettingsSubpage = null
                        },
                        onPlayLocal = { tracks, start ->
                            actions?.playLocalQueue(tracks, start)
                            playerOpen = true
                        },
                        onBackFromLocal = {
                            offlineLocalOpen = false
                            offlineTab = offlineReturnTab
                            if (returnToOnlineLibrary) {
                                offlineMode = false
                                returnToOnlineLibrary = false
                            }
                        },
                    )
                } else if (settingsPage) {
                    val destination = selectedSettingsDestination
                    val subpage = selectedSettingsSubpage
                    if (destination == null) {
                        TrosicSettingsPage(onBack = { settingsPage = false }, translucentBackground = true, backgroundContent = { SettingsBackdrop() }) {
                            TrosicSettingsIndexScreen {
                                selectedSettingsSubpage = null
                                selectedSettingsDestination = it
                            }
                        }
                    } else if (subpage != null) {
                        TrosicSettingsSubpagePage(
                            subpage = subpage,
                            onBack = { selectedSettingsSubpage = null },
                            preview = previewSettings,
                            onPreview = ::savePreview,
                        )
                    } else {
                        TrosicSettingsDestinationPage(
                            destination = destination,
                            onBack = { selectedSettingsDestination = null },
                            preview = previewSettings,
                            wifiQuality = settings.wifiQuality,
                            mobileQuality = settings.mobileQuality,
                            accountName = TrosicSession.api.userName,
                            signedIn = signedIn,
                            familyEnabled = presenter.familyEnabled,
                            familyProfiles = familyProfiles,
                            activeProfileId = activeProfileId,
                            familyProfilesLoading = familyProfilesLoading,
                            familyProfilesError = familyProfilesError,
                            theme = settings.theme,
                            musicMode = settings.musicMode,
                            autoplayEnabled = snapshot.repeatMode == Player.REPEAT_MODE_ALL,
                            playbackAvailable = actions != null,
                            onTheme = onTheme,
                            onSleepTimer = ::scheduleSleepTimer,
                            onOpenSubpage = { selectedSettingsSubpage = it },
                            onPreview = ::savePreview,
                            onWifiQuality = onWifiQuality,
                            onMobileQuality = onMobileQuality,
                            onMusicMode = { mode ->
                                requestedMusicMode = mode
                                onMusicMode(mode)
                            },
                            onSelectFamilyProfile = { id ->
                                scope.launch {
                                    familyProfilesLoading = true
                                    try {
                                        val error = presenter.selectFamilyProfile(id)
                                        activeProfileId = presenter.activeProfileId
                                        if (error == null) toast("Switched family profile")
                                        else toast(error)
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        toast(error.message ?: error.javaClass.simpleName)
                                    } finally {
                                        familyProfilesLoading = false
                                    }
                                }
                            },
                            replayHistory = replayHistory,
                            onResetReplayData = {
                                store.clearReplayHistory(replayScope)
                                replayHistory = emptyList()
                                toast("Replay data reset")
                            },
                            downloadQuality = settings.downloadQuality,
                            onDownloadQuality = onDownloadQuality,
                            onPlayDownloaded = { entry ->
                                val item = downloadedMediaItemFor(entry)
                                if (item != null && actions != null) {
                                    actions.playQueue(listOf(item), 0)
                                    settingsPage = false
                                    selectedSettingsDestination = null
                                    playerOpen = true
                                } else {
                                    toast("This track cannot be played")
                                }
                            },
                            onSignOut = {
                                settingsPage = false
                                selectedSettingsDestination = null
                                selectedSettingsSubpage = null
                                activeProfileId = null
                                familyProfiles = emptyList()
                                loadedLikedIds = false
                                likedIds = emptySet()
                                store.writeFavourites(emptySet())
                                // Listening history on disk is not account-scoped, so it goes
                                // with the sign-out too (M12) - Replay records already key off
                                // the account scope and need nothing here.
                                store.clearHistory()
                                recentHistory = emptyList()
                                presenter.signOut()
                            },
                        )
                    }
                } else if (loading) {
                    LoadingScreen()
                } else if (signedOut) {
                    TrosicLandingScreen(
                        error = (state as BrowseState.SignedOut).error,
                        dark = actualDark,
                        onSignIn = presenter::signInWithArl,
                        onContinueOffline = { offlineAuthOpen = false },
                    )
                } else {
                    Column(Modifier.fillMaxSize().background(T.c.bg)) {
                        if (!detailPage) {
                            TrosicHeader(
                                accountName = TrosicSession.api.userName,
                                themeIsDark = actualDark,
                                onSearch = { presenter.showSearch() },
                                onToggleTheme = {
                                    // This button is a light/dark convenience, but the setting
                                    // behind it has three values and pressing it silently
                                    // replaces "follow the system" with a fixed choice - after
                                    // which the app stops following the phone and the user never
                                    // asked for that. Say so, and say where the third option
                                    // lives, instead of reporting only the half that happened.
                                    val wasSystem = settings.theme == SettingsTheme.SYSTEM
                                    onTheme(if (actualDark) SettingsTheme.LIGHT else SettingsTheme.DARK)
                                    toast(
                                        when {
                                            wasSystem -> "Fixed theme set - System is in Settings"
                                            actualDark -> "Light mode"
                                            else -> "Dark mode"
                                        },
                                    )
                                },
                                onSettings = {
                                    activeSheet = null
                                    queueOpen = false
                                    playerOpen = false
                                    selectedSettingsDestination = null
                                    selectedSettingsSubpage = null
                                    settingsPage = true
                                },
                                replayYear = replayStory?.year?.takeIf { state is BrowseState.Home },
                                onReplay = {
                                    if (replayStory != null) {
                                        replayResumePlayback = actions?.controller?.isPlaying == true
                                        actions?.controller?.pause()
                                        replayStoryOpen = true
                                    }
                                },
                            )
                        }
                        Box(Modifier.fillMaxSize().weight(1f)) {
                            if (queueOpen) {
                                QueueScreen(
                                    snapshot = snapshot,
                                    actions = actions,
                                    knownTracks = knownTracks.toMap(),
                                    onClear = {
                                        val count = snapshot.queue.size - snapshot.currentIndex - 1
                                        if (count > 0) {
                                            actions?.clearQueueKeepCurrent()
                                            toast("Queue cleared")
                                        } else toast("Queue is already empty")
                                    },
                                    onMore = { track, item -> activeSheet = DesignSheet.TrackActions(track, item) },
                                )
                            } else when (val current = state) {
                                is BrowseState.Home -> HomeDesignScreen(
                                    listState = homeListState,
                                    sections = current.sections,
                                    favoriteArtists = current.favoriteArtists,
                                    onOpenFavoriteArtists = { presenter.showLibrary(LibrarySection.ARTISTS) },
                                    onSeeAll = ::onSectionSeeAll,
                                    onSearch = ::searchFor,
                                    onOpenItem = ::openHomeItem,
                                    onOpenSection = ::openSection,
                                    replayHistory = replayHistory,
                                    onOpenReplay = { landing ->
                                        replayLanding = landing
                                        replayStatsOpen = true
                                    },
                                    onTrackActions = ::openTrackAction,
                                )
                                is BrowseState.Explore -> ExploreDesignScreen(
                                    state = current,
                                    explicitAllowed = previewSettings.explicit,
                                    resolvingId = resolvingPublicTrack,
                                    trackError = publicTrackError,
                                    onPlayPublic = ::openPublicTrack,
                                    onOpenAlbum = presenter::openAlbum,
                                    onOpenGenre = { genre ->
                                        val actual = current.publicBrowse?.genres?.firstOrNull { it.name.equals(genre, true) }
                                        if (actual != null) presenter.openPublicGenre(actual) else searchFor(genre)
                                    },
                                    onOpenPodcast = { podcast ->
                                        val actual = current.publicBrowse?.podcasts?.firstOrNull { it.title.equals(podcast.title, true) }
                                        val link = actual?.link?.takeIf { it.isNotBlank() }
                                        // Only open https URLs to a Deezer host - a gateway-supplied URL
                                        // must not launch an arbitrary handler outside the app.
                                        if (actual?.available != false && link != null && isSafePodcastUri(link)) {
                                            try {
                                                uriHandler.openUri(link)
                                            } catch (error: Exception) {
                                                toast(error.message ?: "Couldn't open this podcast.")
                                            }
                                        } else {
                                            searchFor(podcast.title.orEmpty())
                                        }
                                    },
                                    onSearch = { presenter.showSearch() },
                                    onSeeAll = ::onSectionSeeAll,
                                    onTrackActions = ::openTrackAction,
                                )
                                is BrowseState.Favourites -> FavouritesDesignScreen(
                                    state = current,
                                    activeId = snapshot.nowPlaying.trackId,
                                    onPlay = { shuffle -> playTrackList(current.tracks.filter { previewSettings.explicit || it.explicit != true }, shuffle) },
                                    onToggle = { track -> playTrack(track, current.tracks) },
                                    onMore = ::openTrackAction,
                                    explicitAllowed = previewSettings.explicit,
                                    onExplore = { presenter.showExplore() },
                                    onArtist = presenter::openArtist,
                                )
                                is BrowseState.Library -> {
                                LibraryDesignScreen(
                                    // Every other screen renders `state.error`; this one used to
                                    // receive nothing, so a failed library load showed a single
                                    // "Favourite tracks - 0 tracks" card and no explanation.
                                    busy = current.busy,
                                    error = current.error,
                                    sectionErrors = current.sectionErrors,
                                    hasContent = current.tracks.isNotEmpty() || current.albums.isNotEmpty() ||
                                        current.artists.isNotEmpty() || current.playlists.isNotEmpty(),
                                    items = remember(current, downloadedIds.size) { libraryItems(current, downloadedIds.size) },
                                    query = libraryQuery,
                                    sorts = librarySorts,
                                    onQuery = { libraryQuery = it },
                                    onSortSection = { section ->
                                        val next = cycleLibrarySort(librarySorts[section] ?: "A–Z")
                                        librarySorts = librarySorts + (section to next)
                                        librarySortStore.save(section, next)
                                    },
                                    onSortAll = {
                                        val next = cycleLibrarySort(librarySorts["Albums"] ?: "A–Z")
                                        librarySorts = LibrarySortStore.SECTIONS.associateWith { next }
                                        LibrarySortStore.SECTIONS.forEach { librarySortStore.save(it, next) }
                                    },
                                    // The + asks for a name first (item 4): one tap used to write a
                                    // literal "New playlist" to the real account, and repeated taps
                                    // stacked duplicates. Confirming refetches just the playlists
                                    // section (a whole-library reload for one new row was the page
                                    // dumping every section again), so the new playlist is there
                                    // when the sheet closes.
                                    onCreatePlaylist = { playlistNamePrompt = true },
                                    onCreateFolder = { parentId ->
                                        createFolderParentId = parentId
                                        createFolderPrompt = true
                                    },
                                    outline = playlistOutline,
                                    onFolderLongPress = { folderMenuId = it },
                                    onItem = ::openLibraryItem,
                                    likedCount = likedIds.size,
                                    tracks = current.tracks,
                                    onPlayTrack = { track -> playTrackList(listOf(track), false) },
                                    onRefresh = { presenter.loadLibraryAll(current.section, force = true) },
                                    onRefreshSection = presenter::reloadLibrarySection,
                                    onItemLongPress = { libraryMenuItem = it },
                                )
                                    if (playlistNamePrompt) {
                                        AccountPlaylistNameDialog(
                                            onDismiss = { playlistNamePrompt = false },
                                            onCreate = { name ->
                                                playlistNamePrompt = false
                                                scope.launch {
                                                    val created = presenter.createPlaylist(name)
                                                    if (created != null) {
                                                        toast("Playlist created")
                                                        presenter.reloadLibrarySection(LibrarySection.PLAYLISTS)
                                                    } else {
                                                        toast("Could not create the playlist")
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    val menuTarget = libraryMenuItem
                                    if (menuTarget != null) {
                                        // Owned playlists can be renamed or deleted; anything else in the library can only
                                        // be removed from it. Ownership is the creator username the gateway hands back.
                                        val owned = menuTarget.id.startsWith("playlist:") &&
                                            !menuTarget.ownerName.isNullOrEmpty() &&
                                            menuTarget.ownerName == TrosicSession.api.userName
                                        TrosicBottomSheet(visible = true, title = menuTarget.title, onDismiss = { libraryMenuItem = null }) {
                                            if (owned) {
                                                SheetActionRow("list", "Rename playlist", "") {
                                                    libraryMenuItem = null
                                                    renamePlaylistItem = menuTarget
                                                }
                                                SheetActionRow("close", "Delete playlist", "") {
                                                    libraryMenuItem = null
                                                    deletePlaylistItem = menuTarget
                                                }
                                            } else {
                                                SheetActionRow("close", "Remove from library", "") {
                                                    libraryMenuItem = null
                                                    removeLibraryGridItem(menuTarget)
                                                }
                                            }
                                            if (menuTarget.id.startsWith("playlist:") && playlistOutline.isNotEmpty) {
                                                SheetActionRow("folder", "Move to folder…", "") {
                                                    libraryMenuItem = null
                                                    movePlaylistItem = menuTarget
                                                }
                                            }
                                        }
                                    }
                                    if (renamePlaylistItem != null) {
                                        val target = renamePlaylistItem!!
                                        AccountPlaylistRenameDialog(
                                            currentTitle = target.title,
                                            onDismiss = { renamePlaylistItem = null },
                                            onRename = { name ->
                                                renamePlaylistItem = null
                                                scope.launch {
                                                    val renamed = presenter.renamePlaylist(target.id.removePrefix("playlist:"), name)
                                                    if (renamed) {
                                                        toast("Playlist renamed")
                                                        presenter.reloadLibrarySection(LibrarySection.PLAYLISTS)
                                                    } else {
                                                        toast("Could not rename the playlist")
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    if (deletePlaylistItem != null) {
                                        val target = deletePlaylistItem!!
                                        AlertDialog(
                                            onDismissRequest = { deletePlaylistItem = null },
                                            title = { Text("Delete playlist?") },
                                            text = { Text("\"${target.title}\" will be deleted from your account. This cannot be undone.") },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    deletePlaylistItem = null
                                                    scope.launch {
                                                        val deleted = presenter.deleteOwnPlaylist(target.id.removePrefix("playlist:"))
                                                        if (deleted) {
                                                            toast("Playlist deleted")
                                                            presenter.reloadLibrarySection(LibrarySection.PLAYLISTS)
                                                        } else {
                                                            toast("Could not delete the playlist")
                                                        }
                                                    }
                                                }) { Text("Delete", color = T.c.danger) }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { deletePlaylistItem = null }) { Text("Cancel") }
                                            },
                                        )
                                    }
                                    // Playlist folders (Phase D): the folder long-press menu, its rename and
                                    // delete dialogs, the create-folder dialog and the filing picker. The
                                    // Playlists page only reports folder ids; the presenter owns the outline.
                                    val folderMenu = folderMenuId?.let { playlistOutline.folders[it] }
                                    if (folderMenu != null) {
                                        TrosicBottomSheet(visible = true, title = folderMenu.name, onDismiss = { folderMenuId = null }) {
                                            SheetActionRow("folder", "Rename folder", "") {
                                                folderMenuId = null
                                                renameFolderId = folderMenu.id
                                            }
                                            SheetActionRow("folder", "Move to folder…", "") {
                                                folderMenuId = null
                                                moveFolderId = folderMenu.id
                                            }
                                            SheetActionRow("close", "Delete folder", "") {
                                                folderMenuId = null
                                                deleteFolderId = folderMenu.id
                                            }
                                        }
                                    }
                                    val renamingFolderId = renameFolderId
                                    if (renamingFolderId != null) {
                                        playlistOutline.folders[renamingFolderId]?.let { folder ->
                                            AccountFolderRenameDialog(
                                                currentName = folder.name,
                                                onDismiss = { renameFolderId = null },
                                                onRename = { name ->
                                                    renameFolderId = null
                                                    presenter.renamePlaylistFolder(folder.id, name)
                                                },
                                            )
                                        }
                                    }
                                    val deletingFolderId = deleteFolderId
                                    if (deletingFolderId != null) {
                                        playlistOutline.folders[deletingFolderId]?.let { folder ->
                                            val parentName = folder.parentId?.let { playlistOutline.folders[it]?.name }
                                            AlertDialog(
                                                onDismissRequest = { deleteFolderId = null },
                                                title = { Text("Delete folder?") },
                                                text = {
                                                    Text(
                                                        if (parentName != null) {
                                                            "\"${folder.name}\" will be deleted. Its playlists and folders move into \"$parentName\"."
                                                        } else {
                                                            "\"${folder.name}\" will be deleted. Its playlists and folders move to the top level."
                                                        },
                                                    )
                                                },
                                                confirmButton = {
                                                    TextButton(onClick = {
                                                        deleteFolderId = null
                                                        presenter.dissolvePlaylistFolder(folder.id)
                                                        toast("Folder deleted")
                                                    }) { Text("Delete", color = T.c.danger) }
                                                },
                                                dismissButton = {
                                                    TextButton(onClick = { deleteFolderId = null }) { Text("Cancel") }
                                                },
                                            )
                                        }
                                    }
                                    if (createFolderPrompt) {
                                        AccountFolderCreateDialog(
                                            parentName = createFolderParentId?.let { playlistOutline.folders[it]?.name },
                                            onDismiss = { createFolderPrompt = false },
                                            onCreate = { name ->
                                                createFolderPrompt = false
                                                presenter.createPlaylistFolder(name, createFolderParentId)
                                                toast("Folder created")
                                            },
                                        )
                                    }
                                    val movePlaylist = movePlaylistItem
                                    if (movePlaylist != null) {
                                        val playlistId = movePlaylist.id.removePrefix("playlist:")
                                        FolderPickerDialog(
                                            title = "Move to folder",
                                            outline = playlistOutline,
                                            currentFolderId = playlistOutline.folderOfPlaylist(playlistId),
                                            onDismiss = { movePlaylistItem = null },
                                            onPick = { folderId ->
                                                presenter.filePlaylist(playlistId, folderId)
                                                movePlaylistItem = null
                                            },
                                        )
                                    }
                                    val movingFolder = moveFolderId?.let { playlistOutline.folders[it] }
                                    if (movingFolder != null) {
                                        FolderPickerDialog(
                                            title = "Move folder",
                                            outline = playlistOutline,
                                            currentFolderId = movingFolder.parentId,
                                            excludedFolderIds = playlistOutline.subtreeFolderIds(movingFolder.id),
                                            onDismiss = { moveFolderId = null },
                                            onPick = { parentId ->
                                                presenter.movePlaylistFolder(movingFolder.id, parentId)
                                                moveFolderId = null
                                            },
                                        )
                                    }
                                }
                                is BrowseState.Detail -> DetailDesignScreen(
                                    state = current,
                                    activeId = snapshot.nowPlaying.trackId,
                                    likedIds = likedIds,
                                    saved = playlistSaved,
                                    onBack = presenter::back,
                                    onMore = null,
                                    onPlay = { shuffle -> playTrackList(current.tracks, shuffle) },
                                    onSave = {
                                        val id = current.id
                                        val next = !playlistSaved
                                        when {
                                            id == null -> toast("This cannot be saved to your library")
                                            // The reference never crosses these: an album is saved
                                            // with album.addFavorite, a playlist through its own
                                            // tab. Sending an album id down the playlist path was
                                            // the bug this replaces.
                                            current.kind == DetailKind.ALBUM -> scope.launch {
                                                if (presenter.setAlbumSaved(id, next)) {
                                                    playlistSaved = next
                                                    toast(if (next) "Saved to Library" else "Removed from Library")
                                                } else toast("Could not update your Library")
                                            }
                                            current.kind == DetailKind.PLAYLIST -> scope.launch {
                                                if (presenter.setPlaylistSaved(id, next)) {
                                                    playlistSaved = next
                                                    toast(if (next) "Saved to Library" else "Removed from Library")
                                                } else toast("Could not update your Library")
                                            }
                                            // Artist, Flow and SmartTracklist have their own controls
                                            // elsewhere; a Save here would be a write with no
                                            // collection to write into.
                                        }
                                    },
                                    onTrack = { track -> playTrack(track, current.tracks) },
                                    onTrackActions = ::openTrackAction,
                                    explicitAllowed = previewSettings.explicit,
                                    onOpenAlbum = presenter::openAlbum,
                                    onArtist = presenter::openArtist,
                                )
                                is BrowseState.PublicGenrePage -> PublicGenreDesignScreen(
                                    state = current,
                                    onBack = presenter::back,
                                    onArtist = { id -> presenter.openArtist(id) },
                                    onSeeAll = presenter::toggleGenreArtists,
                                )
                                is BrowseState.SectionPage -> SectionDesignScreen(
                                    state = current,
                                    onBack = presenter::back,
                                    onOpen = ::openHomeItem,
                                    onKind = presenter::setSectionKind,
                                    onOrder = presenter::toggleSectionOrder,
                                )
                                is BrowseState.Channel -> ChannelDesignScreen(
                                    state = current,
                                    onBack = presenter::back,
                                    onOpen = ::openHomeItem,
                                    onOpenChannel = presenter::openChannel,
                                    onSearch = ::searchFor,
                                    onOpenArtist = presenter::openArtist,
                                )
                                is BrowseState.ShowPage -> ShowDesignScreen(
                                    state = current,
                                    activeId = snapshot.nowPlaying.trackId,
                                    actions = actions,
                                    snapshot = snapshot,
                                    onBack = presenter::back,
                                    explicitAllowed = previewSettings.explicit,
                                    onError = ::toast,
                                )
                                is BrowseState.ArtistPage -> ArtistDesignScreen(
                                    state = current,
                                    activeId = snapshot.nowPlaying.trackId,
                                    explicitAllowed = previewSettings.explicit,
                                    onBack = presenter::back,
                                    onPlay = { shuffle ->
                                        playTrackList(
                                            current.topTracks.filter { previewSettings.explicit || it.explicit != true },
                                            shuffle,
                                        )
                                    },
                                    onTrack = { track ->
                                        playTrack(
                                            track,
                                            current.topTracks.filter { previewSettings.explicit || it.explicit != true },
                                        )
                                    },
                                    onAlbum = { id -> presenter.openAlbum(id) },
                                    onTrackActions = ::openTrackAction,
                                    onPopularMore = presenter::togglePopular,
                                    onReleaseFilter = presenter::setReleaseFilter,
                                    onReleasesMore = presenter::loadMoreReleases,
                                    onFavourites = { switchTab(3) },
                                    onAppearance = { id -> presenter.openAlbum(id) },
                                )
                                is BrowseState.Search -> SearchPlaceholder(onClose = presenter::back)
                                else -> Box(Modifier.fillMaxSize().background(T.c.bg))
                            }
                        }
                    }
                    if (state !is BrowseState.SignedOut && state !is BrowseState.Loading && !settingsPage) {
                        Box(Modifier.align(Alignment.BottomCenter).widthIn(max = contentWidth).fillMaxWidth()) {
                            TrosicTabBar(selectedTab) { switchTab(it) }
                        }
                    }
                }

                if (searchState != null && !settingsPage && !signedOut) {
                    SearchDesignOverlay(
                        contentWidth = contentWidth,
                        state = searchState,
                        history = recentHistory,
                        explicitAllowed = previewSettings.explicit,
                        onQuery = presenter::search,
                        onDismiss = presenter::back,
                        onClearHistory = { store.clearHistory(); recentHistory = emptyList(); toast("Recently played cleared") },
                        searches = recentSearches,
                        onCommit = ::commitSearch,
                        onClearSearches = {
                            store.clearRecentSearches()
                            recentSearches = emptyList()
                            toast("Recent searches cleared")
                        },
                        // A history row is a track the user played: play it, do not search its
                        // title. Known tracks go straight to the player; anything else is
                        // resolved through the same public-track path the charts use.
                        onRecentTrack = { listen ->
                            scope.launch {
                                try {
                                    val cached = knownTracks[listen.id]?.takeIf { mediaItemFor(it) != null }
                                    val track = cached ?: presenter.resolvePublicTrack(listen.id)
                                    noteKnownTracks(listOf(track))
                                    playTrack(track, listOf(track))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    toast(e.message ?: "Couldn't play that track")
                                }
                            }
                        },
                        // Opening anything out of the results is the clearest sign the search was
                        // real, and it is also the last moment the query exists: the route changes
                        // and the overlay closes. Remembered here as well as on the Search key.
                        //
                        // Public search results carry no stream tokens (playbackDetails == null),
                        // so resolve the track through the private gateway before it can play -
                        // the same path openPublicTrack uses for public chart rows.
                        onTrack = { track ->
                            rememberSearchQuery(searchState.query)
                            scope.launch {
                                try {
                                    val id = track.id ?: return@launch
                                    val visible = searchState.results.tracks.filter { previewSettings.explicit || it.explicit != true }
                                    val resolved = try {
                                        presenter.resolvePublicTracks(visible.mapNotNull { it.id })
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        emptyList()
                                    }
                                    val byId = resolved.associateBy { it.id }
                                    val selected = byId[id] ?: if (mediaItemFor(track) != null) track else presenter.resolvePublicTrack(id)
                                    val collection = visible.mapNotNull { row ->
                                        if (row.id == id) selected else byId[row.id] ?: row.takeIf { mediaItemFor(it) != null }
                                    }
                                    playTrack(selected, collection.ifEmpty { listOf(selected) })
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    toast(e.message ?: "Couldn't play that track")
                                }
                            }
                        },
                        onTrackActions = ::openTrackAction,
                        // Opening one of these is the result of the search, so it is remembered as
                        // what it is - an artist row reopens the artist, a query row re-runs the
                        // search - instead of only as the text that led here.
                        onAlbum = { id ->
                            val album = searchState.results.albums.firstOrNull { it.id == id }
                            rememberSearchOpen(RecentSearchType.ALBUM, id, album?.title, album?.art?.full, searchState.query)
                            presenter.openAlbum(id)
                        },
                        onArtist = { id ->
                            val artist = searchState.results.artists.firstOrNull { it.id == id }
                            rememberSearchOpen(RecentSearchType.ARTIST, id, artist?.name, artist?.picture?.full, searchState.query)
                            presenter.openArtist(id)
                        },
                        onPlaylist = { id ->
                            val playlist = searchState.results.playlists.firstOrNull { it.id == id }
                            rememberSearchOpen(RecentSearchType.PLAYLIST, id, playlist?.title, playlist?.image?.full, searchState.query)
                            presenter.openPlaylist(id)
                        },
                        onShow = presenter::openShow,
                        onEpisode = { episode -> playEpisode(episode, searchState.results.episodes, snapshot, actions, ::toast) },
                        onCategory = { name -> searchGenres.firstOrNull { it.name == name }?.let(presenter::openPublicGenre) },
                        onRetry = presenter::retrySearchSection,
                        // Deleting one row deletes one row. The lists are read back rather than
                        // filtered in place so the screen shows exactly what was stored.
                        onRemoveSearch = { entry ->
                            store.removeRecentSearch(entry.key)
                            recentSearches = store.readRecentSearches()
                        },
                        onRemoveHistory = { listen ->
                            store.forget(listen)
                            recentHistory = store.readHistory()
                        },
                        genres = searchGenres,
                    )
                }

                // Keep the one shared mini player above Search's full-screen overlay as well as
                // the page beneath it. Sheets and the full player are composed later and stay on
                // top; this placement keeps the same mini-player behavior on every browse route.
                val miniPlayerVisible = snapshot.hasItem && !loading && !settingsPage && !offlineAuthOpen && !replayStoryOpen
                val miniPosition = rememberTickingPosition(
                    controller = actions?.controller,
                    active = miniPlayerVisible && snapshot.playing,
                    trackId = snapshot.nowPlaying.trackId,
                )
                TrosicFloatingMiniPlayer(
                    visible = miniPlayerVisible,
                    title = snapshot.nowPlaying.title,
                    artist = snapshot.nowPlaying.subtitle.orEmpty(),
                    coverUrl = playerPagePreferences.artworkFor(snapshot.nowPlaying.trackId, snapshot.nowPlaying.coverUrl),
                    progress = if (snapshot.durationMs > 0L) {
                        (if (snapshot.playing) miniPosition else snapshot.positionMs).toFloat() / snapshot.durationMs
                    } else 0f,
                    playing = snapshot.playing,
                    liked = snapshot.nowPlaying.trackId in likedIds,
                    onOpen = { playerOpen = true },
                    onLike = {
                        val id = snapshot.nowPlaying.trackId
                        if (isLocalMediaId(id)) toast("Device-local tracks are kept separate from Deezer favourites")
                        else id.takeIf(String::isNotBlank)?.let { setFavourite(it, it !in likedIds) }
                    },
                    onPlayPause = { actions?.togglePlay(); runHaptic() },
                    onNext = { actions?.next(); runHaptic() },
                    showLike = !signedOut && !offlineMode,
                )
                // App updates is a full-screen destination; do not leave the outgoing sheet's
                // animated scrim composed over it during the route transition.
                if (!settingsPage) TrosicBottomSheet(
                    visible = activeSheet != null,
                    title = when (val sheet = activeSheet) {
                        is DesignSheet.Section -> sheet.title
                        is DesignSheet.TrackActions -> null
                        is DesignSheet.Credits -> "Credits"
                        DesignSheet.SleepTimer -> "Sleep timer"
                        null -> null
                    },
                    onDismiss = { activeSheet = null },
                    playerBackdrop = if (activeSheet == DesignSheet.SleepTimer) {
                        {
                            PlayerBackdrop(
                                palette = rememberCoverPalette(
                                    playerPagePreferences.artworkFor(snapshot.nowPlaying.trackId, snapshot.nowPlaying.coverUrl),
                                ),
                                playing = snapshot.playing,
                                visible = true,
                                staticBackground = playerPagePreferences.staticBackground || LocalReduceMotion.current,
                                highContrast = playerPagePreferences.highContrast,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    } else null,
                ) {
                    when (val sheet = activeSheet) {

                        is DesignSheet.Section -> if (sheet.key == "history") {
                            HistorySheetContent(
                                history = recentHistory,
                                onMore = { listen -> openTrackAction(listen.toTrack()) },
                                onTrack = { id ->
                                    activeSheet = null
                                    scope.launch {
                                        try {
                                            val item = knownTracks[id]?.takeIf { mediaItemFor(it) != null }
                                                ?: presenter.resolvePublicTrack(id)
                                            noteKnownTracks(listOf(item))
                                            playTrack(item)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            toast(e.message ?: "Couldn't play that track")
                                        }
                                    }
                                },
                            )
                        } else TrosicSectionSheetContent(
                            key = sheet.key,
                            // Everything a sheet can draw comes from state the screens already
                            // hold. There is no catalogue to fall back to any more.
                            genres = (state as? BrowseState.Explore)?.publicBrowse?.genres.orEmpty(),
                            // Resolved explicitly rather than with `?.let`, so the value is a plain
                            // non-null list at the call site.
                            categories = (state as? BrowseState.Explore)
                                ?.let { liveCategories(it.sections) }
                                .orEmpty(),
                            // The id travels with the card. It was dropped here, which is why
                            // tapping an album in this sheet ran a text search for its title
                            // while the same album opened properly from the rail behind it.
                            releases = (state as? BrowseState.Explore)?.publicBrowse?.albums.orEmpty().mapIndexed { index, album ->
                                DesignCard(
                                    title = album.title.orEmpty(),
                                    subtitle = album.artist?.name.orEmpty(),
                                    seed = seedFor(album.title.orEmpty(), index),
                                    id = album.id,
                                )
                            }.filter { it.title.isNotBlank() },
                            podcasts = (state as? BrowseState.Explore)?.publicBrowse?.podcasts.orEmpty().mapIndexed { index, podcast ->
                                DesignCard(
                                    title = podcast.title.orEmpty(),
                                    subtitle = podcast.fans?.let(::formatFans).orEmpty(),
                                    seed = seedFor(podcast.title.orEmpty(), index),
                                    id = podcast.id,
                                )
                            }.filter { it.title.isNotBlank() },
                            onSearch = ::searchFor,
                            // The same routes the rails behind this sheet use, so a tap means
                            // the same thing in both places.
                            onOpenAlbum = { id -> activeSheet = null; presenter.openAlbum(id) },
                            onOpenPodcast = { card ->
                                activeSheet = null
                                card.id?.let { openPodcastById(it, card.title) } ?: searchFor(card.title)
                            },
                            // Reuses the same route the home category grid uses, so a channel is
                            // always opened by its real page target.
                            onOpenCategory = { target -> onSectionSeeAll("explore:$target") },
                            onOpenGenre = { name ->
                                val actual = (state as? BrowseState.Explore)?.publicBrowse?.genres
                                    ?.firstOrNull { it.name.equals(name, true) }
                                if (actual != null) presenter.openPublicGenre(actual) else searchFor(name)
                            },
                        )
                        is DesignSheet.TrackActions -> {
                            // Moves are offered only when the sheet was raised from a playlist
                            // page that can keep a new order. The verdict is the page's, so the
                            // rows and the write agree on whether a move is possible at all.
                            val page = state as? BrowseState.Detail
                            val pageTracks = page?.tracks.orEmpty()
                            val index = pageTracks.indexOfFirst { it.id == sheet.track.id }
                            TrosicTrackActionsContent(
                                track = sheet.track,
                                liked = sheet.track.id in likedIds,
                                downloaded = sheet.track.id != null && sheet.track.id in downloadedIds,
                                downloading = activeDownloads.any {
                                    it.trackId == sheet.track.id && it.state != DownloadState.FAILED
                                },
                                onAction = { handleTrackAction(sheet.track, it) },
                                hideFavourite = sheet.hideFavourite,
                                reorder = if (page != null && index >= 0) page.reorder else null,
                                atFirst = index <= 0,
                                atLast = index < 0 || index >= pageTracks.lastIndex,
                                onPlayNow = sheet.queueItem?.let { item ->
                                    { actions?.jumpTo(item); activeSheet = null }
                                },
                                onMoveEarlier = sheet.queueItem?.let { item ->
                                    { actions?.move(item, -1); activeSheet = null }
                                },
                                onMoveLater = sheet.queueItem?.let { item ->
                                    { actions?.move(item, 1); activeSheet = null }
                                },
                                onRemoveFromQueue = sheet.queueItem?.let { item ->
                                    { actions?.remove(item); activeSheet = null }
                                },
                            )
                        }
                        is DesignSheet.Credits -> TrosicCreditsContent(
                            rows = creditsRows,
                            error = creditsError,
                            onArtist = { id ->
                                activeSheet = null
                                presenter.openArtist(id)
                            },
                        )
                        DesignSheet.SleepTimer -> TrosicSleepTimerContent { minutes ->
                            scheduleSleepTimer(minutes)
                            activeSheet = null
                        }
                        null -> Unit
                    }
                }

                val currentTrack = knownTracks[snapshot.nowPlaying.trackId]
                val artistId = currentTrack?.artists?.firstOrNull { it.id != null }?.id
                val playerCoverUrl = playerPagePreferences.artworkFor(snapshot.nowPlaying.trackId, snapshot.nowPlaying.coverUrl)
                if (playerSettingsOpen) {
                    PlayerPageSettingsScreen(
                        coverUrl = playerCoverUrl,
                        playing = snapshot.playing,
                        preferences = playerPagePreferences,
                        hapticsEnabled = previewSettings.haptics,
                        onChange = { next ->
                            playerPagePreferences = next
                            playerPageStore.write(next)
                        },
                        onHaptics = { enabled -> savePreview(previewSettings.copy(haptics = enabled)) },
                        onBack = { playerSettingsOpen = false },
                    )
                } else {
                    TrosicPlayerPage(
                        visible = playerOpen && !settingsPage && !offlineAuthOpen && !amllLyricsOpen,
                        snapshot = snapshot,
                        actions = actions,
                        coverUrl = playerCoverUrl,
                        liked = snapshot.nowPlaying.trackId in likedIds,
                        preferences = playerPagePreferences,
                        hapticsEnabled = previewSettings.haptics,
                        onPreferences = { next ->
                            playerPagePreferences = next
                            playerPageStore.write(next)
                        },
                        onClose = { playerOpen = false; playerSettingsOpen = false; amllLyricsOpen = false },
                        onLyrics = { amllLyricsOpen = true },
                        onFavorite = {
                            val id = snapshot.nowPlaying.trackId
                            if (isLocalMediaId(id)) toast("Device-local tracks are kept separate from Deezer favourites")
                            else id.takeIf(String::isNotBlank)?.let { setFavourite(it, it !in likedIds) }
                        },
                        artistId = artistId,
                        onArtistTap = { id ->
                            playerOpen = false
                            presenter.openArtist(id)
                        },
                        onShare = { shareNowPlaying(context, snapshot, ::toast) },
                        onMore = ::openPlayerTrackActions,
                        onOpenPlayerSettings = { playerSettingsOpen = true },
                        onSleepTimer = { activeSheet = DesignSheet.SleepTimer },
                    )
                }
                if (amllLyricsOpen && !settingsPage && !offlineAuthOpen) {
                    AmllLyricsScreen(
                        snapshot = snapshot,
                        coverUrl = playerCoverUrl,
                        actions = actions,
                        lookup = lyrics,
                        preferences = lyricsPreferences,
                        preview = previewSettings,
                        onPreview = ::savePreview,
                        onBack = { amllLyricsOpen = false },
                    )
                }
                if (!settingsPage && !amllLyricsOpen) TrosicToast(
                    toastText,
                    safeBottom,
                    toastText.isNotBlank(),
                    actionLabel = toastActionLabel,
                    onAction = toastAction,
                )
            }
        }
        val replayStoryForScreen = replayStory
        if (replayStoryOpen && replayStoryForScreen != null) {
            ReplayYearStoryScreen(
                story = replayStoryForScreen,
                onClose = ::closeReplayYearStory,
                hapticsEnabled = previewSettings.haptics,
            )
        }
        if (replayStatsOpen) {
            TrosicReplaySettingsPage(
                onBack = { replayStatsOpen = false },
                history = replayHistory,
                onReset = {
                    store.clearReplayHistory(replayScope)
                    replayHistory = emptyList()
                    toast("Replay data reset")
                },
                initialRange = ReplayRange.ALL_TIME,
                landing = replayLanding,
            )
        }
    }

    val favouritesState = state as? BrowseState.Favourites
    val canNavigateBack = replayStoryOpen || replayStatsOpen || offlineMode || offlineLocalOpen || offlineAuthOpen ||
        amllLyricsOpen || playerSettingsOpen || playerOpen || queueOpen || activeSheet != null || settingsPage ||
        searchState != null || state is BrowseState.Detail || state is BrowseState.PublicGenrePage ||
        state is BrowseState.Channel || state is BrowseState.ShowPage || state is BrowseState.SectionPage ||
        state is BrowseState.ArtistPage ||
        // Favourites pushed from the Library card: Back pops to the Library. The Favourites
        // tab's own page stays a root, where Back exits as before.
        (favouritesState != null && favouritesState.originTab == BrowseTab.LIBRARY)
    BackHandler(enabled = canNavigateBack) {
        when {
            replayStoryOpen -> closeReplayYearStory()
            replayStatsOpen -> replayStatsOpen = false
            amllLyricsOpen -> amllLyricsOpen = false
            playerSettingsOpen -> playerSettingsOpen = false
            playerOpen -> { playerOpen = false; playerSettingsOpen = false }
            activeSheet != null -> activeSheet = null
            offlineLocalOpen -> {
                offlineLocalOpen = false
                offlineTab = offlineReturnTab
                if (returnToOnlineLibrary) {
                    offlineMode = false
                    returnToOnlineLibrary = false
                }
            }
            offlineAuthOpen -> offlineAuthOpen = false
            offlineMode -> offlineMode = false
            settingsPage && selectedSettingsSubpage != null -> selectedSettingsSubpage = null
            settingsPage && selectedSettingsDestination != null -> selectedSettingsDestination = null
            settingsPage -> settingsPage = false
            queueOpen -> queueOpen = false
            searchState != null -> presenter.back()
            else -> presenter.back()
        }
    }
}

private val BrowseTab.index: Int
    get() = when (this) {
        BrowseTab.HOME -> 0
        BrowseTab.EXPLORE -> 1
        BrowseTab.LIBRARY -> 2
        BrowseTab.FAVOURITES -> 3
    }

private fun itemTracks(item: HomePageItem): List<Track> = when (item.type) {
    HomePageItemType.TRACK -> listOfNotNull(item.track)
    HomePageItemType.SMARTTRACKLIST -> item.smartTrackList?.tracks.orEmpty()
    HomePageItemType.PLAYLIST -> item.playlist?.tracks.orEmpty()
    HomePageItemType.ALBUM -> item.album?.tracks.orEmpty()
    else -> emptyList()
}

private fun shareTrack(context: android.content.Context, track: Track, toast: (String) -> Unit) {
    // The id is not the link. See `deezerTrackShareUrl`: this used to paste whatever string was in
    // the id slot into `deezer.com/track/`, which produced a dead link for every item whose id is
    // not a Deezer track - and a dead link is worse than a refusal, because the person receiving
    // it has no way to tell it apart from a deleted track.
    val id = track.id
    val url = deezerTrackShareUrl(id)
        ?: return toast(
            if (id.isNullOrBlank()) "Track link is not available"
            else "This track has no public Deezer page to share",
        )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share track")) }
        .onFailure { toast("Could not open sharing") }
}

private fun shareNowPlaying(context: android.content.Context, snapshot: PlayerSnapshot, toast: (String) -> Unit) {
    val id = snapshot.nowPlaying.trackId
    if (id.isBlank()) return toast("Nothing to share yet")
    val url = deezerTrackShareUrl(id)
        ?: return toast("This has no public Deezer page to share")
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_TEXT,
            "${snapshot.nowPlaying.title} — ${snapshot.nowPlaying.subtitle.orEmpty()}\n$url",
        )
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share track")) }
        .onFailure { toast("Could not open sharing") }
}

private fun playEpisode(
    episode: ShowEpisode,
    list: List<ShowEpisode>,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    toast: (String) -> Unit,
) {
    val player = actions ?: return toast("Playback is unavailable right now.")
    val items = list.mapNotNull(::episodeMediaItem)
    val id = episodeMediaId(episode) ?: return
    if (id == snapshot.nowPlaying.trackId) player.togglePlay()
    else {
        val index = items.indexOfFirst { it.mediaId == id }
        if (index >= 0) player.playQueue(items, index)
    }
}

private fun episodeMediaId(episode: ShowEpisode): String? = episode.id?.takeIf(String::isNotBlank)?.let { "episode:$it" }

private fun episodeMediaItem(episode: ShowEpisode): MediaItem? {
    val id = episodeMediaId(episode) ?: return null
    val uri = episode.url?.takeIf(String::isNotBlank)?.let(Uri::parse) ?: return null
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(episode.title.orEmpty())
                .setArtist(episode.show?.name.orEmpty())
                .setArtworkUri(episode.show?.art?.full?.let(Uri::parse))
                .build(),
        )
        .build()
}

@Composable
internal fun LoadingScreen() {
    Box(Modifier.fillMaxSize().background(T.c.bg), contentAlignment = Alignment.Center) {
        TrosicLoadingLogo(size = 88.dp)
    }
}

// ----------------------------------------------------------------------------- Home

@Composable
private fun HomeDesignScreen(
    sections: List<HomePageSection>,
    favoriteArtists: List<Artist>,
    onOpenFavoriteArtists: () -> Unit,
    onSeeAll: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenItem: (HomePageItem) -> Unit,
    /** See all for one feed row: it carries its own target, so it opens that row's real list. */
    onOpenSection: (HomePageSection) -> Unit,
    /** Counted listens the Home wallet cards are dealt from (All time). */
    replayHistory: List<ReplayListen> = emptyList(),
    /** A wallet card was tapped: open Replay on that chart. */
    onOpenReplay: (ReplayLanding) -> Unit = {},
    onTrackActions: (Track) -> Unit,
    // Plain remember, deliberately not the saveable LazyColumn default: see homeListState
    // at the call site. A cold open must show the wallet cards at the top of the page.
    listState: LazyListState = remember { LazyListState() },
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Two cards plus a deliberate sliver of the third, derived from the window instead of fixed
    // at 168 dp. On a 360 dp phone that looked right by luck; on a 412 dp phone the fixed width
    // left the third card as a 20 dp edge, which reads as a rendering fault rather than as a
    // hint that the row scrolls.
    // LocalWindowInfo, not the Configuration dp: Configuration reports the window's
    // dp as declared at axis change, which is stale inside a multi-window or split-screen resize,
    // and lint flags it. The container size is the live one.
    val homeWindowWidth = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp()
    }
    // Derived from the content column, not the raw window: on a tablet the rails live inside the
    // 440 dp centred column, and a card sized from the window would overflow it.
    val homeContentWidth = minOf(homeWindowWidth, HOME_CONTENT_MAX_WIDTH)
    val homeCardWidth = ((homeContentWidth - 40.dp - 12.dp) / 2.15f).coerceIn(140.dp, 200.dp)
    // The wallet that replaced the hero: the four headline Replay facts as cards, dealt from
    // the whole counted history and auto-scrolling; a tap opens Replay on that chart. No
    // counted listens yet deals no cards, and Home simply starts at its feed.
    val replayCards = remember(replayHistory) { replayHeroCards(replayHistory) }

    // Favorite artists come from Deezer's saved-artist profile tab, not from the Home editorial
    // feed. This preserves the complete saved list rather than relying on an editorial shelf.
    val favoriteArtistItems = favoriteArtistHomeItems(favoriteArtists)
    // The dedicated favorite row owns the artist presentation; the feed may still include
    // unrelated artist-led editorial rails, but must not truncate favorites to the two-tile grid.
    val moodGrid = homeMoodGrid(sections)
    val grids = listOf(moodGrid)
    val railSections = homeRailSections(sections, grids, favoriteArtists)

    // §6/§17: one gutter for every section on this screen, 16 at <= 359 wide, and a content
    // column capped at 440 on tablets rather than stretched artwork.
    val gutter = if (homeWindowWidth <= 359.dp) HomeSpacing.gutterNarrow else HomeSpacing.gutter
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg))),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            // widthIn BEFORE fillMaxWidth, the order the search surface uses and for the reason
            // its comment gives: a fillMax modifier pins the width to the parent's, so a widthIn
            // after it has nothing left to cap. Written the other way round first - the cap did
            // nothing and a 900 dp window still drew a 900 dp Flow feature.
            Column(Modifier.widthIn(max = HOME_CONTENT_MAX_WIDTH).fillMaxWidth()) {
                if (replayCards.isNotEmpty()) {
                    ReplayCardCarousel(
                        cards = replayCards,
                        contentPadding = PaddingValues(horizontal = gutter),
                        onOpen = onOpenReplay,
                        modifier = Modifier.padding(top = HomeSpacing.headerToFeature),
                    )
                }
            }
        }
        // The complete saved-artist list is independent of Deezer's editorial Home sections.
        // Sonora's page shelves use circular artist cards in sideways rails; use the same shape
        // here, fed by getArtists(), and do not cap the saved list at the featured-grid's two cards.
        if (favoriteArtistItems.isNotEmpty()) {
            item(key = "home:favourite-artists") {
                Column(
                    Modifier
                        .widthIn(max = HOME_CONTENT_MAX_WIDTH)
                        .fillMaxWidth()
                        .padding(top = HomeSpacing.filtersToSection),
                ) {
                    RailHeader("Your favourite artists", null, onSeeAll = onOpenFavoriteArtists)
                    RailArtistCircles(favoriteArtistItems, onOpenItem, onSearch)
                }
            }
        }
        // §13 moods, then the feed's remaining rows - the document's order.
        grids.forEachIndexed { slot, grid ->
            if (grid == null) return@forEachIndexed
            item(key = "grid:$slot:${grid.title}") {
                HomeGridSection(
                    grid = grid,
                    gutter = gutter,
                    maxContentWidth = HOME_CONTENT_MAX_WIDTH,
                    // §6: 24 between sections. The heading row is 44 tall with 10 of slack at each
                    // end, so the padding is the gap minus that slack - otherwise the extra touch
                    // target silently adds 20 dp to every section break.
                    topPadding = (if (slot == 0) HomeSpacing.filtersToSection else HomeSpacing.betweenSections) - HomeSpacing.headingRowSlack,
                    onSeeAll = { onOpenSection(grid.section) },
                    onOpenItem = onOpenItem,
                )
            }
        }
        // The account's real home feed. The prototype rails that used to sit here showed the
        // same David Guetta/Rihanna/Drake tiles to every signed-in user, and the fetched feed was
        // thrown away. Deezer tells us which card layouts it sent, so every section is drawn from
        // that answer; tapping a card uses the same dispatcher as search and Explore.
        //
        // Phase D: the shape of each row comes from `railPresentation(section)` - layout +
        // dominant item type, never the section title - and a row with no titled item is dropped
        // by `railRowsFor` instead of drawing a header over an empty scroll row. D2 (1.10.40)
        // draws a GRID/HORIZONTAL_GRID row as the compact 2-row grid; the remaining shapes still
        // draw the card rail until their own release adds the composable. The `when` names each
        // value explicitly so a new shape is a compile error here, not a silent fall-through.
        // HomePageSection carries no id, so the title is the identity it has. The index suffix keeps
        // two differently-titled-but-blank sections from colliding.
        itemsIndexed(railRowsFor(railSections), key = { index, row -> "home:${row.section.title ?: ""}:$index" }) { _, row ->
            val section = row.section
            // Centred and capped at the same column as the grids above, so every section on this
            // screen shares one left edge - §6's "every main surface must share these edges".
            Column(
                Modifier
                    .widthIn(max = HOME_CONTENT_MAX_WIDTH)
                    .fillMaxWidth()
                    .padding(top = HomeSpacing.filtersToSection),
            ) {
                if (section.title?.isNotBlank() == true) {
                    RailHeader(
                        section.title ?: "",
                        section.subtitle,
                        // A row's "See all" used to run a text search for the row's own title, which
                        // could only ever approximate the list the user was looking at. The section
                        // carries the address of its full list, so that is what gets opened.
                        onSeeAll = { onOpenSection(section) },
                    )
                }
                val railItems = railTitledItems(section)
                when (row.presentation) {
                    RailPresentation.CARD -> RailCardRow(railItems, homeCardWidth, onOpenItem, onSearch)
                    // D2: one horizontal column of two cards per chunk, sized from the live window.
                    RailPresentation.COMPACT_GRID ->
                        RailCompactGrid(railItems, compactRailColumnWidth(homeWindowWidth), onOpenItem, onSearch)
                    // D3: artist-dominant rows the §12 grid did not take draw 112 dp circles.
                    RailPresentation.ARTIST_CIRCLES -> RailArtistCircles(railItems, onOpenItem, onSearch)
                    // D4: album-dominant rows draw 280x120 release cards.
                    RailPresentation.RELEASE_CARDS -> RailReleaseCards(railItems, onOpenItem, onSearch)
                    // D5: track-dominant rows draw numbered rows, not cards.
                    RailPresentation.NUMBERED_ROWS -> RailNumberedRows(railItems, onOpenItem, onSearch, onTrackActions)
                    // D6: show-dominant rows draw 140 dp podcast tiles.
                    RailPresentation.PODCAST_TILES -> RailPodcastTiles(railItems, onOpenItem, onSearch)
                }
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.step30, bottom = Spacing.sm)) {
                RailHeader("Explore by category", "Browse the full collection in Explore", seeAll = "Explore", onSeeAll = { onSeeAll("explore") })
                // The prototype's four static tiles ("Charts", "New releases", "Genres", "All
                // categories") are navigation, not content - but they were hardcoded, so the
                // fourth always landed on the same sheet. Here the first four real category
                // channels from the home feed's own channel cards are used instead.
                HomeCategoryGrid(
                    tiles = liveCategories(sections).take(4),
                    onOpenChannel = { target -> onSeeAll("explore:" + target) },
                )
            }
        }
    }
}

@Composable
private fun HomeCategoryGrid(
    tiles: List<DesignCategoryTile>,
    onOpenChannel: (String) -> Unit,
) {
    if (tiles.isEmpty()) {
        EmptyRail("No categories came back.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.step10)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                row.forEach { tile ->
                    HomeCategoryTile(tile.title, Modifier.weight(1f)) {
                        onOpenChannel(tile.target)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HomeCategoryTile(title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 72.dp).clip(RoundedCornerShape(Radius.card)).background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.card)).pressScale(.97f, onClick).padding(horizontal = Spacing.step14, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Text(title, style = TrosicType.tileTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ----------------------------------------------------------------------------- Explore

@Composable
private fun ExploreDesignScreen(
    state: BrowseState.Explore,
    explicitAllowed: Boolean,
    resolvingId: String?,
    trackError: String?,
    onPlayPublic: (DeezerPublicTrack) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenPodcast: (DeezerPublicPodcast) -> Unit,
    onSearch: () -> Unit,
    onSeeAll: (String) -> Unit,
    onTrackActions: (Track) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val public = state.publicBrowse
    LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg))), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.lg)) {
                Text("Explore", style = TrosicType.pageTitle, color = T.c.t1)
                FakeSearchButton(onSearch)
            }
        }
        state.error?.let { message -> item { DesignErrorBanner(message) } }
        trackError?.let { message -> item { DesignErrorBanner(message) } }
        item {
            Column(Modifier.padding(top = Spacing.step30)) {
                RailHeader("Top charts", seeAll = "See all", onSeeAll = { onSeeAll("charts") })
                val tracks = public?.tracks.orEmpty().filter { explicitAllowed || it.explicitLyrics != true }.take(6)
                if (tracks.isNotEmpty()) {
                    tracks.forEachIndexed { index, track ->
                        PublicChartRow(track, track.position ?: index + 1, loading = track.id == resolvingId, onTrackActions = onTrackActions) { onPlayPublic(track) }
                    }
                } else if (state.busy && public == null) {
                    // Nothing to show yet, and a fetch is in flight.
                } else {
                    // The prototype filled these six chart positions with invented Afrobeats rows,
                    // numbered as though they were the chart. A chart entry the account did not
                    // actually receive is the single most misleading thing this screen could draw.
                    EmptyRail("The charts didn't load.")
                }
                if (state.busy && public == null) LoadingInline()
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.step30)) {
                RailHeader("New releases", onSeeAll = { onSeeAll("releases") })
                val live = public?.albums.orEmpty().take(5)
                if (live.isNotEmpty()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        itemsIndexed(live, key = { index, album -> "new:${album.id ?: album.title ?: index}:$index" }) { _, album ->
                            // coverXl first: these tiles are 146 dp wide, and coverMedium is a
                            // 250 px square, which softens on a 3x display. The artwork was here
                            // all along - the rail simply never passed it, so every tile drew a
                            // generated colour instead of the album the gateway had described.
                            TrosicCard(
                                album.title.orEmpty(),
                                album.artist?.name.orEmpty(),
                                album.position ?: 0,
                                146.dp,
                                explicit = album.explicitLyrics == true,
                                coverUrl = album.coverXl ?: album.coverMedium,
                            ) {
                                album.id?.let(onOpenAlbum)
                            }
                        }
                    }
                } else if (state.busy && public == null) {
                    // Still fetching; the loading row below is the honest answer.
                } else {
                    EmptyRail("No new releases came back.")
                }
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.step30)) {
                RailHeader("Genres", onSeeAll = { onSeeAll("popular-genres") })
                // The real Deezer genre list, already fetched by publicExplore(). The prototype's
                // ten hardcoded tiles ignored it, so "Genres" was the same static grid for every
                // account and none of those tiles carried a Deezer id.
                val genres = liveGenres(public?.genres.orEmpty())
                if (genres.isNotEmpty()) {
                    GenreGridRows(genres.map { it.first }, small = false, onClick = onOpenGenre)
                } else if (!state.busy) {
                    EmptyRail("No genres came back.")
                }
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.step30)) {
                RailHeader("Podcasts", onSeeAll = { onSeeAll("podcasts") })
                val live = public?.podcasts.orEmpty().take(4)
                if (live.isNotEmpty()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        itemsIndexed(live, key = { index, podcast -> "pod:${podcast.id ?: podcast.title ?: index}:$index" }) { _, podcast ->
                            // Same omission as the releases rail, and the same consequence: the
                            // pictureMedium the gateway sent was never drawn.
                            TrosicCard(
                                podcast.title.orEmpty(),
                                podcast.fans?.let(::formatFans).orEmpty(),
                                // Was `2 + live.indexOf(podcast)` - the same O(n^2) scan, for a
                                // palette offset. The 2 is kept so today's colours do not change.
                                2 + designSeed(podcast.pictureXl ?: podcast.pictureMedium),
                                132.dp,
                                coverUrl = podcast.pictureXl ?: podcast.pictureMedium,
                            ) { onOpenPodcast(podcast) }
                        }
                    }
                } else if (state.busy && public == null) {
                    // Still fetching; see the loading row.
                } else {
                    EmptyRail("No podcasts came back.")
                }
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.step30, bottom = Spacing.sm)) {
                // This control opens a sheet of the category tiles, so it now says that. It used
                // to read "Explore all" while showing a sheet; the Explore tab's own entry point
                // is the "Explore by category" rail on Home, which really does switch tab.
                RailHeader("Categories", onSeeAll = { onSeeAll("all-categories") })
                // Categories are the channel cards of the `channels/explore` page the presenter
                // already loads. The prototype's 36 fixed labels are gone: several named artists
                // that are not promoted in every region, and a tap on one only ran a search.
                val categories = liveCategories(state.sections)
                if (categories.isNotEmpty()) {
                    // Each tile opens the channel page its own target names - not a text search.
                    val targetByLabel = categories.associate { it.title to "explore:${it.target}" }
                    GenreGridRows(categories.map { it.genre }, small = true, onClick = { label ->
                        targetByLabel[label]?.let(onSeeAll)
                    })
                } else if (!state.busy) {
                    EmptyRail("No categories came back.")
                }
            }
        }
    }
}

@Composable
private fun FakeSearchButton(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.step14).heightIn(min = 38.dp).clip(RoundedCornerShape(Radius.full))
            .background(T.c.glassFill).border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.full)).pressScale(.97f, onClick)
            .padding(horizontal = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        TrosicIcon("search", size = 16.dp, tint = T.c.t3)
        Text("Artists, tracks, playlists", style = TrosicType.searchHint, color = T.c.t3, maxLines = 1)
    }
}

@Composable
private fun GenreGridRows(genres: List<DesignGenre>, small: Boolean, onClick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.step10)) {
        genres.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                row.forEach { genre -> Box(Modifier.weight(1f)) { TrosicGenreTile(genre, small) { onClick(genre.name) } } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The signed-out chart model carries ids, names and art - enough for the shared track sheet. */
private fun DeezerPublicTrack.toDesignTrack(): Track = Track(
    id = id,
    title = title,
    album = album?.let {
        Album(id = it.id, title = it.title, art = ImageDetails(fullUrl = it.coverXl, thumbUrl = it.coverMedium))
    },
    artists = listOfNotNull(artist?.let { Artist(id = it.id, name = it.name) }),
    durationSeconds = durationValue?.takeIf { it > 0 },
    explicit = explicitLyrics,
    albumArt = album?.let { ImageDetails(fullUrl = it.coverXl, thumbUrl = it.coverMedium) },
)

@Composable
private fun PublicChartRow(track: DeezerPublicTrack, rank: Int, loading: Boolean, onTrackActions: (Track) -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TrosicTrackRow(
                title = track.title.orEmpty(),
                artist = track.artist?.name.orEmpty(),
                duration = track.durationValue?.takeIf { it > 0 }?.toLong()?.let(::formatClock).orEmpty(),
                explicit = track.explicitLyrics == true,
                numbered = rank,
                coverUrl = track.album?.coverXl ?: track.album?.coverMedium,
                onClick = onClick,
                onMore = { onTrackActions(track.toDesignTrack()) },
            )
        }
        if (loading) CircularProgressIndicator(Modifier.padding(end = Spacing.xl).size(16.dp), color = T.c.brand, strokeWidth = 2.dp)
    }
}

@Composable
private fun LoadingInline() {
    Box(Modifier.fillMaxWidth().padding(Spacing.step18), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(20.dp), color = T.c.brand, strokeWidth = 2.dp)
    }
}

/**
 * An honest gap where a rail had nothing to show.
 *
 * This replaces the prototype's habit of substituting invented content when a fetch came back
 * empty: six fake chart rows, five fake albums, four fake podcasts. A short line that says so is
 * less pretty and considerably more truthful - the user can tell the difference between "Deezer
 * sent nothing" and "here is music", and the old fallback destroyed that distinction.
 */
@Composable
private fun EmptyRail(message: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.step10)) {
        Text(message, style = TrosicType.settingSub, color = T.c.t3)
    }
}

@Composable
private fun DesignErrorBanner(message: String, onRetry: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.sm).clip(RoundedCornerShape(Radius.control)).background(T.c.glassFill).padding(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        Text(message, style = TrosicType.settingSub, color = T.c.danger, modifier = Modifier.weight(1f))
        if (onRetry != null) {
            Box(Modifier.clip(CircleShape).pressScale(.92f, onRetry).padding(horizontal = Spacing.sm, vertical = Spacing.xs), contentAlignment = Alignment.Center) {
                Text("Retry", style = TrosicType.sortButton, color = T.c.brand)
            }
        }
    }
}

private fun formatFans(fans: Int): String =
    if (fans == 1) "1 fan" else java.text.NumberFormat.getIntegerInstance().format(fans) + " fans"

// ----------------------------------------------------------------------------- Library

@Composable
private fun LibraryDesignScreen(
    busy: Boolean,
    error: String?,
    sectionErrors: Map<LibrarySection, String> = emptyMap(),
    hasContent: Boolean = true,
    items: List<DesignLibraryItem>,
    query: String,
    sorts: Map<String, String>,
    onQuery: (String) -> Unit,
    onSortSection: (String) -> Unit,
    onSortAll: () -> Unit,
    onCreatePlaylist: (() -> Unit)?,
    onCreateFolder: ((String?) -> Unit)? = null,
    onItem: (DesignLibraryItem) -> Unit,
    likedCount: Int,
    tracks: List<Track> = emptyList(),
    onPlayTrack: (Track) -> Unit = {},
    onRefresh: () -> Unit = {},
    onRefreshSection: (LibrarySection) -> Unit = {},
    onItemLongPress: (DesignLibraryItem) -> Unit = {},
    outline: PlaylistOutline = PlaylistOutline.EMPTY,
    onFolderLongPress: (String) -> Unit = {},
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The Library is a sections page, not one mixed grid (Sonora's sidebar outline): the root
    // lists the categories with their counts, each category opens its own page, and the root
    // search answers grouped by section. Dumping every kind into the root grid behind filter
    // chips was the old shape; the chips are gone because the sections say it instead.
    // Search matches title and creator only: the note carries fan counts and release years, so
    // searching "fans" or "20" used to match metadata nobody typed. Sorting goes through a
    // Collator so accented titles file under their base letter ("Édith" with the E's, not after
    // Zaz). "Recently added" sorts on DATE_FAVORITE, which saved albums, artists and playlists
    // all carry now; entries without a date keep their library order at the end of it.
    var openSection by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionQuery by remember { mutableStateOf("") }
    var sectionRefreshing by remember { mutableStateOf(false) }
    // Playlist folders (Phase D): the subfolder path inside the Playlists page, outermost
    // first; empty is the Playlists top level. Leaving the section resets it, so coming
    // back to Playlists lands at its top rather than three folders deep.
    var folderStack by remember { mutableStateOf<List<String>>(emptyList()) }
    fun goBack() {
        if (openSection == "Playlists" && folderStack.isNotEmpty()) {
            folderStack = folderStack.dropLast(1)
        } else {
            openSection = null
            folderStack = emptyList()
        }
        sectionQuery = ""
    }
    BackHandler(enabled = openSection != null) { goBack() }
    LaunchedEffect(items) { sectionRefreshing = false }

    val categories = listOf("Albums", "Artists", "Playlists")
    fun sectionIcon(category: String): String = when (category) {
        "Albums" -> "disc"
        "Artists" -> "mic"
        else -> "list"
    }
    fun sectionCountLabel(category: String, count: Int): String = when (category) {
        "Albums" -> if (count == 1) "1 album" else "$count albums"
        "Artists" -> if (count == 1) "1 artist" else "$count artists"
        else -> if (count == 1) "1 playlist" else "$count playlists"
    }
    val collator = remember { java.text.Collator.getInstance(java.util.Locale.getDefault()) }
    fun sortedLibraryItems(content: List<DesignLibraryItem>, sortValue: String): List<DesignLibraryItem> = when (sortValue) {
        "A–Z" -> content.sortedWith { left, right -> collator.compare(left.title, right.title) }
        "Z–A" -> content.sortedWith { left, right -> collator.compare(right.title, left.title) }
        "Recently added" -> content.sortedByDescending { it.favoriteDate ?: "" }
        else -> content
    }
    // The header count is the library's own size: category content only, never the shortcut
    // doors (Downloads, Favourite tracks) that share the page.
    val contentCount = items.count {
        it.kind != DesignLibraryItem.Kind.PEACH && it.kind != DesignLibraryItem.Kind.FAVOURITE
    }
    val downloadsItem = items.firstOrNull { it.kind == DesignLibraryItem.Kind.PEACH }
    val favouriteItem = items.firstOrNull { it.kind == DesignLibraryItem.Kind.FAVOURITE }
    val sectionLibrarySection = when (openSection) {
        "Albums" -> LibrarySection.ALBUMS
        "Artists" -> LibrarySection.ARTISTS
        else -> LibrarySection.PLAYLISTS
    }
    val categoryTotal = items.count { it.category == openSection }
    // Phase D: the sort is remembered per section (the caller owns the map and the disk
    // copy beside it); a category page reads its own section's, the root search sorts each
    // group by its own.
    val activeSort = sorts[openSection.orEmpty()] ?: "A–Z"
    // The folder the Playlists page is inside, or null at its top level. A stack entry whose
    // folder no longer exists reads as the top level rather than a dead page.
    val currentFolderId = if (openSection == "Playlists") {
        folderStack.lastOrNull()?.takeIf { outline.folders.containsKey(it) }
    } else {
        null
    }
    fun folderSubtitle(folder: PlaylistFolder): String {
        val playlistCount = items.count {
            it.category == "Playlists" && outline.folderOfPlaylist(it.id.removePrefix("playlist:")) == folder.id
        }
        val subCount = outline.childFolders(folder.id).size
        val parts = mutableListOf(sectionCountLabel("Playlists", playlistCount))
        if (subCount > 0) parts += if (subCount == 1) "1 folder" else "$subCount folders"
        return parts.joinToString(" · ")
    }
    val categoryItems = remember(items, openSection, sectionQuery, activeSort, outline, currentFolderId) {
        val category = openSection ?: return@remember emptyList()
        val needle = sectionQuery.trim()
        // With folders filed, an unsearched Playlists page shows only what sits directly in
        // the current folder (subfolders get their own rows above the grid), while a search
        // reaches the whole subtree - hiding filed playlists from the top level's own search
        // would make them unfindable from the page that lists everything.
        val foldersActive = category == "Playlists" && outline.isNotEmpty
        val subtreeIds = if (foldersActive) currentFolderId?.let { outline.playlistIdsIn(it) } else null
        sortedLibraryItems(
            items.filter { item ->
                if (item.category != category) {
                    false
                } else if (!foldersActive) {
                    needle.isEmpty() || item.title.contains(needle, ignoreCase = true) || item.creator.contains(needle, ignoreCase = true)
                } else {
                    val playlistId = item.id.removePrefix("playlist:")
                    val inScope = if (needle.isEmpty()) {
                        outline.folderOfPlaylist(playlistId) == currentFolderId
                    } else {
                        subtreeIds == null || playlistId in subtreeIds
                    }
                    inScope &&
                        (needle.isEmpty() || item.title.contains(needle, ignoreCase = true) || item.creator.contains(needle, ignoreCase = true))
                }
            },
            activeSort,
        )
    }
    val searchGroups = remember(items, query, sorts) {
        if (query.isBlank()) {
            emptyList()
        } else {
            val needle = query.trim()
            categories.map { category ->
                category to sortedLibraryItems(
                    items.filter { item ->
                        item.category == category &&
                            (item.title.contains(needle, ignoreCase = true) || item.creator.contains(needle, ignoreCase = true))
                    },
                    sorts[category] ?: "A–Z",
                )
            }.filter { it.second.isNotEmpty() }
        }
    }
    // Songs the query matches, from the favourites list the tab already loads. The box says
    // "Search your library"; until now favourite tracks were loaded only to be counted, so a
    // song could not be searched at all.
    val matchingTracks = remember(tracks, query) {
        val needle = query.trim()
        if (needle.isEmpty()) emptyList()
        else tracks.filter { track ->
            track.title?.contains(needle, ignoreCase = true) == true ||
                track.artists.any { it.name?.contains(needle, ignoreCase = true) == true }
        }
    }
    // Keyed by the view inputs: opening a detail saves the scroll under these keys, Back
    // restores it, and changing section/query/sort starts a fresh list at the top instead of
    // landing halfway down a different result set.
    val listState = rememberSaveable(openSection, query, sectionQuery, activeSort, currentFolderId ?: "", saver = LazyListState.Saver) { LazyListState() }

    // The header count on a folder page is what sits directly inside it (the Playlists top
    // level with folders filed counts only the unfiled, which is what its grid shows);
    // everywhere else it stays the section total it always was.
    val headerCount = if (openSection == "Playlists" && outline.isNotEmpty) {
        items.count { it.category == "Playlists" && outline.folderOfPlaylist(it.id.removePrefix("playlist:")) == currentFolderId }
    } else {
        categoryTotal
    }
    // Subfolder doors on the Playlists page, hidden while searching (results are flat).
    val folderRows = if (openSection == "Playlists" && sectionQuery.isBlank() && outline.isNotEmpty) {
        outline.childFolders(currentFolderId)
    } else {
        emptyList()
    }

    // The two-column card grid, shared by a category page and by each group of a root search.
    fun LazyListScope.libraryGrid(list: List<DesignLibraryItem>) {
        itemsIndexed(list.chunked(2), key = { _, row -> row.joinToString(",") { it.id } }) { rowIndex, row ->
            Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.step14), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                // The second argument is a palette *seed*, not a position: TrosicCard adds it
                // to the title's own hash to pick a colour. It used to be `items.indexOf(item)`,
                // which is an O(n) scan per card - O(n^2) per frame - and it shifted every
                // card's colour whenever the search above filtered an earlier one out. The row
                // the card is already in gives a stable value for free.
                row.forEachIndexed { column, item ->
                    LibraryCard(
                        item,
                        rowIndex * 2 + column,
                        likedCount,
                        Modifier.weight(1f),
                        // Long-press opens the item's menu; the two shortcut tiles have
                        // nothing to rename or remove, so they long-press to nothing.
                        onLongPress = if (
                            item.id.startsWith("album:") || item.id.startsWith("artist:") || item.id.startsWith("playlist:")
                        ) ({ onItemLongPress(item) }) else null,
                    ) { onItem(item) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }

    // The + asks what is being created (Phase D): with both doors wired it offers the
    // choice instead of silently writing a playlist; with one, it is that door directly.
    var createChooserOpen by remember { mutableStateOf(false) }
    val createButton: @Composable () -> Unit = {
        if (onCreatePlaylist != null || onCreateFolder != null) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, {
                    if (onCreatePlaylist != null && onCreateFolder != null) {
                        createChooserOpen = true
                    } else if (onCreatePlaylist != null) {
                        onCreatePlaylist()
                    } else {
                        onCreateFolder?.invoke(currentFolderId)
                    }
                }),
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon("plus", size = 20.dp, tint = T.c.t1, contentDescription = "New playlist or folder")
            }
        }
    }

    // Pull to refresh at the root forces a reload of all four sections; inside a category it
    // refetches only that section. A cold load with nothing cached shows LoadingInline
    // instead, so the indicator only counts as "refreshing" once there is content worth it.
    PullToRefreshBox(
        isRefreshing = if (openSection == null) busy && hasContent else sectionRefreshing,
        onRefresh = {
            if (openSection == null) {
                onRefresh()
            } else {
                sectionRefreshing = true
                onRefreshSection(sectionLibrarySection)
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg))), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        if (openSection == null) {
            // The built-in shortcut cards are in `items` from the first frame, so "no items"
            // never happened and a cold load looked exactly like an empty library. Key the
            // indicator on real content instead: cached sections rendering mid-refresh stay
            // indicator-free.
            if (busy && !hasContent) item { LoadingInline() }
            item {
                Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        // The tab loads LibrarySection.TRACKS; its content is the favourites
                        // list, so calling the page "Playlists" described something it has
                        // never shown.
                        Text("Library", style = TrosicType.pageTitle, color = T.c.t1)
                        Text(contentCount.toString(), style = TrosicType.libraryCount, color = T.c.t3, modifier = Modifier.padding(start = Spacing.sm))
                    }
                    createButton()
                }
            }
            error?.let { message -> item { DesignErrorBanner(message, onRetry = onRefresh) } }
            if (error == null && sectionErrors.isNotEmpty()) {
                val labels = sectionErrors.keys.map { failedSection ->
                    when (failedSection) {
                        LibrarySection.TRACKS -> "favourite tracks"
                        LibrarySection.ALBUMS -> "albums"
                        LibrarySection.ARTISTS -> "artists"
                        LibrarySection.PLAYLISTS -> "playlists"
                    }
                }
                item { DesignErrorBanner("Couldn't load your ${labels.joinToString(", ")} right now.", onRetry = onRefresh) }
            }
            if (query.isBlank()) {
                item {
                    LibrarySearchField(
                        query,
                        onQuery,
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                    )
                }
                // Songs is the favourite-tracks door, kept first like Sonora's outline; it
                // opens the Favourites page the old card opened.
                favouriteItem?.let { fav ->
                    item {
                        LibrarySectionRow("heart", "Songs", fav.note) { onItem(fav) }
                    }
                }
                categories.forEach { category ->
                    item {
                        LibrarySectionRow(
                            sectionIcon(category),
                            category,
                            sectionCountLabel(category, items.count { it.category == category }),
                        ) {
                            openSection = category
                            sectionQuery = ""
                            folderStack = emptyList()
                        }
                    }
                }
                downloadsItem?.let { downloads ->
                    item {
                        LibrarySectionRow("music", downloads.title, downloads.note) { onItem(downloads) }
                    }
                }
                item { Spacer(Modifier.height(Spacing.md)) }
            } else {
                item { LibrarySortSearchRow(sorts["Albums"] ?: "A–Z", query, onQuery, onSortAll) }
                if (matchingTracks.isNotEmpty()) {
                    item {
                        Text(
                            "Songs",
                            Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg, bottom = Spacing.sm),
                            style = TrosicType.sectionTitle,
                            color = T.c.t1,
                        )
                    }
                    itemsIndexed(matchingTracks, key = { index, track -> track.id ?: "track-$index" }) { _, track ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPlayTrack(track) }.padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(track.title.orEmpty(), style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artists.mapNotNull { it.name }.joinToString(", "), style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TrosicIcon("play", size = 18.dp, tint = T.c.t3)
                        }
                    }
                }
                searchGroups.forEach { (category, group) ->
                    item {
                        Text(
                            category,
                            Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg, bottom = Spacing.sm),
                            style = TrosicType.sectionTitle,
                            color = T.c.t1,
                        )
                    }
                    libraryGrid(group)
                }
                if (matchingTracks.isEmpty() && searchGroups.isEmpty()) {
                    item { Text("Nothing here yet.", style = TrosicType.emptyText, color = T.c.t3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.step48)) }
                }
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .pressScale(.92f, { goBack() })
                            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        contentAlignment = Alignment.Center,
                    ) {
                        TrosicIcon("back", size = 20.dp, tint = T.c.t1, contentDescription = "Back to Library sections")
                    }
                    Row(Modifier.weight(1f).padding(start = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (currentFolderId != null) outline.folders[currentFolderId]?.name ?: "Playlists" else openSection.orEmpty(),
                            style = TrosicType.pageTitle,
                            color = T.c.t1,
                        )
                        Text(headerCount.toString(), style = TrosicType.libraryCount, color = T.c.t3, modifier = Modifier.padding(start = Spacing.sm))
                    }
                    if (openSection == "Playlists") createButton()
                }
            }
            sectionErrors[sectionLibrarySection]?.let { message ->
                item { DesignErrorBanner(message, onRetry = { onRefreshSection(sectionLibrarySection) }) }
            }
            item { LibrarySortSearchRow(activeSort, sectionQuery, { sectionQuery = it }, { onSortSection(openSection.orEmpty()) }) }
            folderRows.forEach { folder ->
                item(key = "folder:${folder.id}") {
                    LibrarySectionRow("folder", folder.name, folderSubtitle(folder), onLongPress = { onFolderLongPress(folder.id) }) {
                        folderStack = folderStack + folder.id
                    }
                }
            }
            if (categoryItems.isEmpty()) {
                if (busy && categoryTotal == 0) {
                    item { LoadingInline() }
                } else if (folderRows.isEmpty()) {
                    item { Text("Nothing here yet.", style = TrosicType.emptyText, color = T.c.t3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.step48)) }
                }
            } else {
                libraryGrid(categoryItems)
            }
        }
    }
    }
    if (createChooserOpen) {
        AlertDialog(
            onDismissRequest = { createChooserOpen = false },
            title = { Text("Create") },
            text = {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressScale(.98f, {
                            createChooserOpen = false
                            onCreatePlaylist?.invoke()
                        }).padding(horizontal = Spacing.sm, vertical = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrosicIcon("list", size = 20.dp, tint = T.c.t1)
                        Text("New playlist", Modifier.padding(start = Spacing.md), style = TrosicType.rowTitle, color = T.c.t1)
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressScale(.98f, {
                            createChooserOpen = false
                            onCreateFolder?.invoke(currentFolderId)
                        }).padding(horizontal = Spacing.sm, vertical = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrosicIcon("folder", size = 20.dp, tint = T.c.t1)
                        Text("New folder", Modifier.padding(start = Spacing.md), style = TrosicType.rowTitle, color = T.c.t1)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { createChooserOpen = false }) { Text("Cancel") } },
        )
    }

}

/** One clean category door on the Library sections page: icon tile, name, count, chevron. */
@Composable
private fun LibrarySectionRow(icon: String, title: String, subtitle: String, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xl, vertical = Spacing.xs)
            .clip(RoundedCornerShape(Radius.control))
            .pressScale(.98f, onClick, onLongClick = onLongPress)
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(Radius.control))
                .background(T.c.glassFill),
            contentAlignment = Alignment.Center,
        ) {
            TrosicIcon(icon, size = 20.dp, tint = T.c.t1)
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TrosicIcon("right", size = 16.dp, tint = T.c.t3)
    }
}

/** The sort pill beside the search field, as it was in the old mixed grid's toolbar. */
@Composable
private fun LibrarySortSearchRow(sort: String, query: String, onQuery: (String) -> Unit, onSort: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step14, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.glassFill).border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.full)).semantics { contentDescription = "Sort order: $sort" }.pressScale(.96f, onSort).padding(horizontal = Spacing.step10, vertical = Spacing.step6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.step6),
        ) {
            TrosicIcon(when (sort) { "Z–A" -> "down"; "Recently added" -> "clock"; else -> "arrow-up" }, size = 13.dp, tint = T.c.t2)
            Text(sort, style = TrosicType.sortButton, color = T.c.t2, maxLines = 1)
        }
        LibrarySearchField(query, onQuery, Modifier.weight(1f))
    }
}

@Composable
private fun LibrarySearchField(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier) {
    // The field is seeded once from `value`, the caller's current filter, so coming back to this
    // screen shows the query that is actually filtering. After that the field owns the text and
    // only reports outward; the comparison reads the caller's latest copy through
    // `rememberUpdatedState`, and the effect is keyed on the field state alone, so an edit
    // echoing back through `value` never re-triggers it. The clear button edits the field the
    // way typing would - through its own state - which the collector then reports as "".
    val state = rememberTextFieldState(initialText = value)
    val currentValue by rememberUpdatedState(value)
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { if (it != currentValue) onValue(it) }
    }
    Row(
        modifier.heightIn(min = 38.dp).widthIn(max = 220.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.full)).padding(horizontal = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        TrosicIcon("search", size = 16.dp, tint = T.c.t3)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search your library", style = TrosicType.searchHint, color = T.c.t3, maxLines = 1)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TrosicType.searchHint.copy(color = T.c.t1),
                // The default cursor is black, invisible on this field in dark theme (L4).
                cursorBrush = SolidColor(T.c.brand),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { keyboard?.hide() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.text.isNotEmpty()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).clickable { state.edit { replace(0, length, "") } },
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon("close", size = 13.dp, tint = T.c.t3, contentDescription = "Clear search")
            }
        }
    }
}

@Composable
private fun AccountPlaylistNameDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    val name = rememberTextFieldState()
    val canCreate = name.text.toString().isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = {
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.step10)) {
                if (name.text.isEmpty()) Text("Playlist name", color = T.c.t3, style = TrosicType.searchHint)
                BasicTextField(
                    state = name,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TrosicType.searchBody.copy(color = T.c.t1),
                    cursorBrush = SolidColor(T.c.brand),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.text.toString()) }, enabled = canCreate) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AccountPlaylistRenameDialog(currentTitle: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    // Seeded once, at creation, from the title it was opened with - the same sanctioned shape
    // as the two search fields (TextFieldOwnershipTest). It is never written again.
    val name = rememberTextFieldState(initialText = currentTitle)
    val trimmed = name.text.toString().trim()
    val canRename = trimmed.isNotEmpty() && trimmed != currentTitle.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename playlist") },
        text = {
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.step10)) {
                BasicTextField(
                    state = name,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TrosicType.searchBody.copy(color = T.c.t1),
                    cursorBrush = SolidColor(T.c.brand),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.text.toString()) }, enabled = canRename) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@Composable
private fun AccountFolderCreateDialog(parentName: String?, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    // Mirrors the playlist-name dialog (Step 5): the field starts empty and Create enables
    // once there is a name, so an accidental tap can never file an unnamed folder.
    val name = rememberTextFieldState()
    val canCreate = name.text.toString().isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New folder") },
        text = {
            Column {
                if (parentName != null) {
                    Text("Inside \"$parentName\"", color = T.c.t3, style = TrosicType.rowSub, modifier = Modifier.padding(bottom = Spacing.step10))
                }
                Box(Modifier.fillMaxWidth().padding(vertical = Spacing.step10)) {
                    if (name.text.isEmpty()) Text("Folder name", color = T.c.t3, style = TrosicType.searchHint)
                    BasicTextField(
                        state = name,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = TrosicType.searchBody.copy(color = T.c.t1),
                        cursorBrush = SolidColor(T.c.brand),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.text.toString()) }, enabled = canCreate) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AccountFolderRenameDialog(currentName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    // Seeded once, at creation, from the name it was opened with - the same sanctioned shape
    // as the playlist rename editor (TextFieldOwnershipTest allows it as the fourth).
    val name = rememberTextFieldState(initialText = currentName)
    val trimmed = name.text.toString().trim()
    val canRename = trimmed.isNotEmpty() && trimmed != currentName.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename folder") },
        text = {
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.step10)) {
                BasicTextField(
                    state = name,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TrosicType.searchBody.copy(color = T.c.t1),
                    cursorBrush = SolidColor(T.c.brand),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.text.toString()) }, enabled = canRename) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FolderPickerDialog(
    title: String,
    outline: PlaylistOutline,
    currentFolderId: String?,
    excludedFolderIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    // The filing picker (Phase D): the top level first, then every folder that can take the
    // target, labelled by its path so a nested folder does not read as a second top-level
    // one. Moving a folder excludes its own subtree - those rows would file it inside itself.
    val rows = remember(outline, excludedFolderIds) {
        val listed = mutableListOf<Pair<String?, String>>()
        listed += null to "Top level"
        for (folder in outline.orderedFolders()) {
            if (folder.id !in excludedFolderIds) {
                listed += folder.id to outline.path(folder.id).joinToString(" / ") { it.name }
            }
        }
        listed
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                items(rows, key = { row -> row.first ?: "top-level" }) { row ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressScale(.98f, { onPick(row.first) }).padding(horizontal = Spacing.sm, vertical = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(row.second, Modifier.weight(1f), style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (row.first == currentFolderId) {
                            TrosicIcon("check", size = 18.dp, tint = T.c.t1)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LibraryCard(item: DesignLibraryItem, seed: Int, likedCount: Int, modifier: Modifier = Modifier, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    BoxWithConstraints(modifier) {
        val cardWidth = maxWidth
        // A single click owner per card: the whole Column gets pressScale for non-editorial
        // cards. EDITORIAL cards are handled by TrosicCard's own onClick. No outer clickable
        // plus inner pressScale - that made tapping the artwork fire onItem twice.
        Column(
            Modifier.fillMaxWidth()
                .then(if (item.kind == DesignLibraryItem.Kind.EDITORIAL) Modifier else Modifier.pressScale(.97f, onClick, onLongClick = onLongPress))
        ) {
            when (item.kind) {
                DesignLibraryItem.Kind.PEACH -> {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Radius.card)).background(T.c.systemPeach), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(62.dp).clip(CircleShape).border(4.dp, T.c.systemAccent, CircleShape), contentAlignment = Alignment.Center) {
                            TrosicIcon(item.icon, size = 27.dp, tint = T.c.systemAccent)
                        }
                    }
                }
                DesignLibraryItem.Kind.FAVOURITE -> {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Radius.card)).background(lerp(T.c.brand, T.c.s2, .85f)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) { TrosicIcon("heart", size = 43.dp, tint = T.c.brand, filled = true) }
                    }
                }
                DesignLibraryItem.Kind.ARTIST -> {
                    val avatarSize = cardWidth
                    val art = designArt(item.title, seed)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(avatarSize).clip(CircleShape).background(art.color),
                            contentAlignment = Alignment.Center,
                        ) {
                            DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {
                                Text(
                                    artistInitials(item.title),
                                    style = TrosicType.artistInitials,
                                    color = art.onColor(),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                DesignLibraryItem.Kind.EDITORIAL -> TrosicCard(
                    title = item.title,
                    subtitle = item.creator,
                    seed = seed,
                    width = cardWidth,
                    note = item.note,
                    // Without this every library tile was a generated colour block even when the
                    // account's own album, artist or playlist had a real cover on the gateway.
                    coverUrl = item.imageUrl,
                    // Tapping opens the page; nothing plays. No play badge promising otherwise.
                    showPressPlay = false,
                    onLongClick = onLongPress,
                    onClick = onClick,
                )
            }
            if (item.kind != DesignLibraryItem.Kind.EDITORIAL) {
                // Artists are centred under their full-width circle; the square-art cards keep
                // the left-aligned text their artwork uses. An empty creator renders nothing
                // at all - it used to leave a blank line pushing the note down.
                val centered = item.kind == DesignLibraryItem.Kind.ARTIST
                val textAlign = if (centered) TextAlign.Center else TextAlign.Start
                val textModifier = if (centered) Modifier.fillMaxWidth() else Modifier
                Column(Modifier.fillMaxWidth().padding(top = 9.dp)) {
                    Text(item.title, style = TrosicType.libraryTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = textModifier, textAlign = textAlign)
                    if (item.creator.isNotEmpty()) {
                        Text(item.creator, style = TrosicType.librarySub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = textModifier, textAlign = textAlign)
                    }
                    val note = when (item.id) {
                        "favourite-tracks" -> "$likedCount ${if (likedCount == 1) "track" else "tracks"}"
                        else -> item.note
                    }
                    if (note.isNotEmpty()) Text(note, style = TrosicType.libraryNote, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = textModifier.padding(top = Spacing.base), textAlign = textAlign)
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------- Favourites

@Composable
private fun FavouritesDesignScreen(
    state: BrowseState.Favourites,
    activeId: String,
    onPlay: (Boolean) -> Unit,
    onToggle: (Track) -> Unit,
    onMore: (Track) -> Unit,
    explicitAllowed: Boolean,
    onExplore: () -> Unit,
    onArtist: (String) -> Unit,
) {
    val downloadedIds by DownloadRegistry.downloadedIds.collectAsStateWithLifecycle()
    val tracks = state.tracks.filter { explicitAllowed || it.explicit != true }
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg))), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step18).clip(RoundedCornerShape(Radius.hero)).background(T.c.glassFill)
                    .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.hero)).padding(Spacing.step18),
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(66.dp).clip(RoundedCornerShape(Radius.hero)).background(lerp(T.c.brand, T.c.s2, .86f)), contentAlignment = Alignment.Center) {
                    // A saved-collection badge is a filled heart. An outline in the brand colour
                    // reads as a half-selected control - the state a heart uses to mean "not
                    // saved yet" - so the badge contradicted the thing it was labelling.
                    TrosicIcon("heart", size = 26.dp, tint = T.c.brand, filled = true)
                }
                Column(Modifier.weight(1f)) {
                    Text("YOUR COLLECTION", style = TrosicType.detailKicker, color = T.c.t3, maxLines = 1)
                    Text("Favourites", style = TrosicType.fullTitle, color = T.c.t1, modifier = Modifier.padding(top = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} · songs you save", style = TrosicType.detailMeta, color = T.c.t3, modifier = Modifier.padding(top = Spacing.xs), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step14, bottom = Spacing.step6), horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                TrosicButton("Play", icon = "play", solid = true) { if (tracks.isNotEmpty()) onPlay(false) }
                TrosicButton("Shuffle", icon = "shuffle", solid = false) { if (tracks.isNotEmpty()) onPlay(true) }
            }
        }
        state.error?.let { error -> item { DesignErrorBanner(error) } }
        if (state.busy && tracks.isEmpty()) item { LoadingInline() }
        if (tracks.isEmpty() && !state.busy) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = Spacing.step52), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                    // The empty state for "no favourites" must not draw a saved-looking
                    // heart: brand-tinted and filled are the two things that mean "saved".
                    TrosicIcon("heart", size = 38.dp, tint = T.c.t3)
                    Text("No favourite tracks yet", style = TrosicType.emptyTitle, color = T.c.t1)
                    Text("Tap the heart on a song to save it here.", style = TrosicType.emptyText, color = T.c.t3, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 230.dp))
                    TrosicButton("Explore music", solid = false, modifier = Modifier.padding(top = Spacing.sm), onClick = onExplore)
                }
            }
        } else {
            itemsIndexed(tracks, key = { index, track -> "${track.id.orEmpty()}:$index" }) { _, track ->
                TrosicTrackRow(
                    title = track.title.orEmpty(),
                    artist = track.artistString.orEmpty(),
                    duration = track.durationString.orEmpty(),
                    explicit = track.explicit == true,
                    downloaded = track.id != null && track.id in downloadedIds,
                    active = track.id == activeId,
                    coverUrl = track.albumArt?.full,
                    onArtist = track.artists.firstOrNull()?.id?.let { id -> { onArtist(id) } },
                    onClick = { onToggle(track) },
                    onMore = { onMore(track) },
                )
            }
        }
    }
}

// ----------------------------------------------------------------------------- Playlist / album / artist detail

@Composable
private fun DetailDesignScreen(
    state: BrowseState.Detail,
    activeId: String,
    likedIds: Set<String>,
    saved: Boolean,
    onBack: () -> Unit,
    onMore: (() -> Unit)?,
    onPlay: (Boolean) -> Unit,
    onSave: () -> Unit,
    onTrack: (Track) -> Unit,
    onTrackActions: (Track) -> Unit,
    explicitAllowed: Boolean,
    onOpenAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val downloadedIds by DownloadRegistry.downloadedIds.collectAsStateWithLifecycle()
    val tracks = state.tracks.filter { explicitAllowed || it.explicit != true }

    // Brief :55: "Album, playlist and artist page headers: a gradient behind the cover that fades
    // into the page as you scroll."
    //
    // Drawn as a layer behind the list rather than as a background on the list, because the LazyColumn
    // itself has to stay transparent for the wash to be visible through it - the column's parent
    // already paints `bg` at :834, and painting it twice would hide the gradient entirely.
    //
    // It fades to `bg` over 40% of the viewport, so the title block and the action row sit on colour
    // and the track list sits on the page. `washColour` is the same colour the full player uses, so
    // the album looks the same colour whether you are looking at it or playing it.
    val coverAccent = rememberCoverTint(state.image?.full)
    val baseRgb = with(T.c.bg) {
        Rgb((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())
    }
    // `remember`/`derivedStateOf` are not needed: these are three arithmetic ops on values that only
    // change when the cover does, and the gradient colour below is animated so the recomposition
    // that follows is the one that reads it.
    val headerTop = coverAccent?.let { accent ->
        val dominant = with(accent) {
            Rgb((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())
        }
        val wash = washColour(dominant, baseRgb)
        Color(wash.r, wash.g, wash.b)
    }
    val headerColour by animateColorAsState(
        targetValue = headerTop ?: T.c.bg,
        animationSpec = tween(designMotionDuration(600), easing = LinearEasing),
        label = "detailHeaderWash",
    )
    // Ink for text drawn on the wash is the same mechanism the player uses: OnColourSurface
    // remaps t2/t3/brand to ink that survives a coloured background, so the header needs no local
    // token of its own. This replaced an `onHeader = T.c.t1` that only fixed the three lines above
    // the fold and left anything added later to discover the problem for itself.

    // Hoisted out of the Canvas.
    //
    // `T.c` is a @Composable property, so reading it inside `Canvas`'s draw lambda is a composable
    // call from a non-composable context - which is exactly what the compiler reported the first
    // time this was written. The value does not change during a draw, so reading it here costs
    // nothing and the lambda only closes over a plain Color.
    val sheet = T.c.bg
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to headerColour,
                    0.4f to sheet,
                    1f to sheet,
                ),
                size = size,
            )
        }

        // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        // The colour band.
        //
        // Each of the three header items is wrapped separately. A LazyColumn `item` is one
        // composable slot, so a single wrapper cannot span them - and OnColourSurface only affects
        // its own subtree, which is exactly what is wanted: the track list below keeps the ordinary
        // theme tokens.
        item {
            OnColourSurface {
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.md, bottom = Spacing.step18),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CircleIconButton("back", "Back", onBack)
                Text(state.kind.displayTitle.uppercase(), style = TrosicType.fullLabel, color = T.c.t3, maxLines = 1)
                if (onMore != null) CircleIconButton("more", "More options", onMore) else Spacer(Modifier.size(40.dp))
            }
            }
        }
        item {
            OnColourSurface {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.Bottom) {
                DetailCover(state.title, state.image?.full)
                Column(Modifier.weight(1f).padding(bottom = Spacing.xs)) {
                    Text(state.kind.displayTitle.uppercase(), style = TrosicType.detailKicker, color = T.c.t3, maxLines = 1)
                    Text(state.title, style = TrosicType.detailTitle, color = T.c.t1, modifier = Modifier.padding(top = 5.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(state.subtitle.orEmpty().ifBlank { "${state.tracks.size} tracks" }, style = TrosicType.detailMeta, color = T.c.t3, modifier = Modifier.padding(top = Spacing.step6), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            }
        }
        item {
            OnColourSurface {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step18, bottom = Spacing.step6), horizontalArrangement = Arrangement.spacedBy(Spacing.step10), verticalAlignment = Alignment.CenterVertically) {
                TrosicButton("Play", icon = "play", solid = true, modifier = Modifier.weight(1f)) { onPlay(false) }
                TrosicButton("Shuffle", icon = "shuffle", solid = false, modifier = Modifier.weight(1f)) { onPlay(true) }
                TrosicButton("Save", icon = if (saved) "check" else "plus", solid = false, selected = saved, modifier = Modifier.weight(1f), onClick = onSave)
            }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.xs), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${tracks.size} tracks", style = TrosicType.detailBar, color = T.c.t3)
                Text(totalDuration(tracks), style = TrosicType.detailBar, color = T.c.t3)
            }
        }
        state.error?.let { error -> item { DesignErrorBanner(error) } }
        if (state.busy && tracks.isEmpty()) item { LoadingInline() }
        itemsIndexed(tracks, key = { index, track -> "${track.id.orEmpty()}:$index" }) { _, track ->
            TrosicTrackRow(
                title = track.title.orEmpty(),
                artist = track.artistString.orEmpty(),
                duration = track.durationString.orEmpty(),
                explicit = track.explicit == true,
                downloaded = track.id != null && track.id in downloadedIds,
                active = track.id == activeId,
                coverUrl = track.albumArt?.full,
                onArtist = track.artists.firstOrNull()?.id?.let { id -> { onArtist(id) } },
                onClick = { onTrack(track) },
                onMore = { onTrackActions(track) },
            )
        }
        if (tracks.isEmpty() && !state.busy) item { Text("Nothing here yet.", style = TrosicType.emptyText, color = T.c.t3, modifier = Modifier.fillMaxWidth().padding(Spacing.xxl), textAlign = TextAlign.Center) }
    }
    }
}

@Composable
private fun ArtistDesignScreen(
    state: BrowseState.ArtistPage,
    activeId: String,
    explicitAllowed: Boolean,
    onBack: () -> Unit,
    onPlay: (Boolean) -> Unit,
    onTrack: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onTrackActions: (Track) -> Unit,
    onPopularMore: () -> Unit,
    onReleaseFilter: (ReleaseFilter) -> Unit,
    onReleasesMore: () -> Unit,
    onFavourites: () -> Unit,
    onAppearance: (String) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val artist = state.artist
    val tracks = state.topTracks.filter { explicitAllowed || it.explicit != true }
    val visibleTracks = tracks.take(state.popularShown)
    val releases = state.paging.of(state.releaseFilter)
    // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    // The cover wash, as on album and playlist pages: the artist's own colour behind the
    // header, settling into the page colour by 40% of the viewport. The header items are
    // wrapped in OnColourSurface below so their ink survives light covers; the track list
    // keeps the ordinary theme tokens.
    val coverAccent = rememberCoverTint(artist?.picture?.full)
    val baseRgb = with(T.c.bg) {
        Rgb((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())
    }
    val headerTop = coverAccent?.let { accent ->
        val dominant = with(accent) {
            Rgb((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())
        }
        val wash = washColour(dominant, baseRgb)
        Color(wash.r, wash.g, wash.b)
    }
    val headerColour by animateColorAsState(
        targetValue = headerTop ?: T.c.bg,
        animationSpec = tween(designMotionDuration(600), easing = LinearEasing),
        label = "artistHeaderWash",
    )
    val sheet = T.c.bg
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to headerColour,
                    0.4f to sheet,
                    1f to sheet,
                ),
                size = size,
            )
        }

    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            OnColourSurface {
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.md, bottom = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CircleIconButton("back", "Back", onBack)
                Text(state.artist?.name?.uppercase() ?: "ARTIST", style = TrosicType.fullLabel, color = T.c.t3, maxLines = 1)
                Spacer(Modifier.size(40.dp))
            }
            }
        }
        item {
            OnColourSurface {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl),
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A circle, because an artist is not an album: the shape is what the design uses
                // everywhere else for a person.
                // The fallback is now the same mark every other cover uses - the deterministic
                // colour AND the initial on it. It was colour alone, which drew an empty disc
                // whenever the picture was missing or still loading. DesignCoverImage centres its
                // fallback, so the initial lands in the middle of the circle.
                Box(Modifier.size(104.dp).clip(CircleShape)) {
                    DesignCoverImage(artist?.picture?.full, Modifier.fillMaxSize()) {
                        val art = designArt(artist?.name.orEmpty())
                        Box(Modifier.fillMaxSize().background(art.color), contentAlignment = Alignment.Center) {
                            Text(
                                artist?.name.orEmpty().take(1).uppercase(),
                                style = TrosicType.artistInitials,
                                color = art.onColor(),
                                maxLines = 1,
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        artist?.name.orEmpty().ifBlank { "Artist" },
                        style = TrosicType.detailTitle,
                        color = T.c.t1,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // "fans", never "monthly listeners": Deezer reports NB_FAN and nothing that
                    // means monthly listeners, and labelling one as the other is a guess printed
                    // as a fact.
                    artist?.fans?.let { fans ->
                        Text(
                            formatFans(fans),
                            style = TrosicType.detailMeta,
                            color = T.c.t3,
                            modifier = Modifier.padding(top = Spacing.step6),
                            maxLines = 1,
                        )
                    }
                }
            }
            }
        }
        state.error?.let { error -> item { DesignErrorBanner(error) } }
        if (state.busy && artist == null) item { LoadingInline() }
        if (artist != null) {
            item {
                OnColourSurface {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.lg, bottom = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrosicButton("Play", icon = "play", solid = true, modifier = Modifier.weight(1f)) { onPlay(false) }
                    TrosicButton("Shuffle", icon = "shuffle", solid = false, modifier = Modifier.weight(1f)) { onPlay(true) }
                }
                }
            }

            // The row is drawn only once the count is known, and only when it is non-zero. A
            // zero here would claim the artist is not in the favorites at all, which the page
            // cannot know until the list has been read.
            val favourited = state.favouritedCount
            if (favourited != null && favourited > 0) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step10)
                            .clip(RoundedCornerShape(Radius.control)).background(T.c.glassFill)
                            .pressScale(.98f, onFavourites).padding(horizontal = Spacing.step14, vertical = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
                    ) {
                        TrosicIcon("heart", size = 16.dp, tint = T.c.brand, filled = true)
                        Text(
                            "$favourited ${if (favourited == 1) "song" else "songs"} in your Favourites",
                            style = TrosicType.rowTitle,
                            color = T.c.t1,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TrosicIcon("right", size = 16.dp, tint = T.c.t3)
                    }
                }
            }

            if (tracks.isNotEmpty()) {
                item {
                    DesignSectionLabel(
                        "Popular",
                        Modifier.padding(start = Spacing.xl, end = Spacing.xl).padding(top = Spacing.step22),
                    )
                }
                itemsIndexed(visibleTracks) { index, track ->
                    ArtistPopularRow(
                        index = index + 1,
                        track = track,
                        active = track.id == activeId,
                        onClick = { onTrack(track) },
                        onMore = { onTrackActions(track) },
                    )
                }
                // Two states, and the button exists in both only when it can do something.
                //
                // Collapsed: rows are being held back, so "Show all" reveals them. The label is
                // Sonora's, and "Show all" rather than "Show more" matters: the page has already
                // fetched every track it will ever show, so "more" would promise a next page
                // that does not exist.
                //
                // Expanded: the user has revealed the rest, so the button collapses the table
                // back to its first page instead of vanishing.
                val expanded = state.popularShown > ARTIST_POPULAR_FIRST
                if (expanded || tracks.size > ARTIST_POPULAR_FIRST) {
                    item {
                        ShowMoreRow(
                            label = if (expanded) "Show less" else "Show all",
                            expanded = expanded,
                            onClick = onPopularMore,
                        )
                    }
                }
            }

            // Section 3: chips, grid, and a button that loads until Deezer has nothing left.
            item {
                Column(Modifier.fillMaxWidth().padding(top = Spacing.xxl)) {
                    DesignSectionLabel("Releases", Modifier.padding(horizontal = Spacing.xl))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = Spacing.xl),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        for (filter in ReleaseFilter.entries) {
                            ReleaseChip(
                                label = filter.label,
                                count = state.paging.countOf(filter),
                                selected = state.releaseFilter == filter,
                                onClick = { onReleaseFilter(filter) },
                            )
                        }
                    }
                }
            }
            if (releases.isEmpty() && !state.busy) {
                item {
                    Text(
                        if (state.paging.isEmpty) "No releases listed on Deezer." else "Nothing in this filter.",
                        style = TrosicType.emptyText,
                        color = T.c.t3,
                        modifier = Modifier.fillMaxWidth().padding(Spacing.xxl),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                // A grid, not a row: the design shows square covers three across and the whole
                // discography is meant to be reachable from here.
                //
                // One `item { }` per lazy-list entry, not one item holding every row: an artist
                // with forty releases was a single item forty rows tall, so the list could not
                // virtualise any of it and everything was composed up front.
                // contentPadding below is per-list, so the 14 dp that the old wrapping Column
                // carried has to come with the row itself.
                items(releases.chunked(3)) { row ->
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.step14, bottom = Spacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        row.forEach { release ->
                            ArtistReleaseTile(
                                release = release,
                                artistName = artist.name.orEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = { if (release.id.isNotBlank()) onAlbum(release.id) },
                            )
                        }
                        // Keeps the last row left-aligned instead of stretching one tile.
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            // The button exists exactly while there is more to load, and disappears when the
            // last page added nothing - which is the requirement, not an arbitrary page count.
            if (state.paging.canLoadMore) {
                item {
                    ShowMoreRow(
                        label = if (state.loadingMore) "Loading…" else "Show more",
                        expanded = true,
                        enabled = !state.loadingMore,
                        onClick = onReleasesMore,
                    )
                }
            }
            // Only drawn once Deezer has named something: a heading over an empty row reads as
            // a bug, and "no appearances" is the normal answer for an artist nobody features.
            if (state.appearsOn.isNotEmpty()) {
                item {
                    Text(
                        "APPEARS ON",
                        style = TrosicType.fullLabel,
                        color = T.c.t3,
                        modifier = Modifier.padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.step6, bottom = Spacing.step10),
                    )
                }
                // One lazy entry per row, for the same reason as the discography above.
                items(state.appearsOn.chunked(3)) { row ->
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        row.forEach { album ->
                            ArtistReleaseTile(
                                release = ArtistRelease(
                                    album = album,
                                    kind = ReleaseKind.ALBUM,
                                    year = ArtistDiscography.yearOf(album.releaseDate),
                                ),
                                artistName = album.artistString.orEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = { album.id?.takeIf(String::isNotBlank)?.let(onAppearance) },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    }
}

/** Popular artist track row: rank, cover, title and artist, duration, and the shared more-actions target. */
@Composable
internal fun ArtistPopularRow(
    index: Int,
    track: Track,
    active: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (active) T.c.glassFill else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            "$index",
            style = TrosicType.settingSub,
            color = if (active) T.c.brand else T.c.t3,
            modifier = Modifier.width(18.dp),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(Radius.small))) {
            DesignCoverImage(track.albumArt?.full, Modifier.fillMaxSize()) {
                val art = designArt(track.title.orEmpty())
                Box(Modifier.fillMaxSize().background(art.color))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title.orEmpty(),
                style = TrosicType.rowTitle,
                color = if (active) T.c.brand else T.c.t1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.artistString.orEmpty(),
                style = TrosicType.rowSub,
                color = T.c.t3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(track.durationString.orEmpty(), style = TrosicType.duration, color = T.c.t3, maxLines = 1)
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .pressScale(.92f, onMore),
            contentAlignment = Alignment.Center,
        ) {
            TrosicIcon("more", size = 16.dp, tint = T.c.t3, contentDescription = "More actions")
        }
    }
}

/**
 * A chip with the number of releases it would show.
 *
 * The count is over every release loaded so far, not only the last page, so a chip describes the
 * grid it filters. It is deliberately not a catalogue total: `album.getDiscography` returns no
 * total for the artist, and Sonora reads a `total` only from an album's own song list. Where no
 * total exists, none is shown - an invented one would be the lie.
 */
@Composable
private fun ReleaseChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(Radius.full))
            .background(if (selected) T.c.t1 else T.c.glassFill)
            .pressScale(.95f, onClick)
            .padding(horizontal = Spacing.step14),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 0) "$label $count" else label,
            style = TrosicType.seeAll,
            color = if (selected) T.c.bg else T.c.t2,
            maxLines = 1,
        )
    }
}

/** One square release tile: cover, title, "year · artist". */
@Composable
private fun ArtistReleaseTile(
    release: ArtistRelease,
    artistName: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(modifier.pressScale(.97f, onClick = onClick, enabled = release.id.isNotBlank())) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Radius.small))) {
            DesignCoverImage(release.album.art?.full, Modifier.fillMaxSize()) {
                val art = designArt(release.title)
                Box(Modifier.fillMaxSize().background(art.color))
            }
        }
        Text(
            release.title,
            style = TrosicType.rowTitle,
            color = T.c.t1,
            modifier = Modifier.padding(top = Spacing.sm),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            // "year · artist", and the year is dropped rather than replaced with a placeholder
            // when Deezer did not send one.
            listOfNotNull(release.year?.toString(), artistName.takeIf { it.isNotBlank() })
                .joinToString(" · "),
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.padding(top = Spacing.base),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Show more" / "Show less" / "Loading…", with the chevron the design puts on it. */
@Composable
private fun ShowMoreRow(
    label: String,
    expanded: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .pressScale(.98f, onClick, enabled = enabled)
            .padding(horizontal = Spacing.xl, vertical = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(label, style = TrosicType.seeAll, color = if (enabled) T.c.t1 else T.c.t3, maxLines = 1)
        // There is no chevron-up in the icon set; `arrow_up` is the one that means "collapse".
        TrosicIcon(
            if (expanded) "arrow_up" else "down",
            size = 16.dp,
            tint = if (enabled) T.c.t1 else T.c.t3,
        )
    }
}

@Composable
private fun DetailCover(title: String, imageUrl: String? = null) {
    val art = designArt(title)
    val tile: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxSize().background(art.color)
                .drawBehind {
                    val diameter = size.width * .8f
                    drawCircle(if (art.light) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .14f), diameter / 2f, Offset(size.width * .84f, size.height * .20f))
                }.padding(Spacing.md),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(title.uppercase(), style = TrosicType.coverName, color = art.onColor(), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    Box(Modifier.size(132.dp).clip(RoundedCornerShape(Radius.hero))) {
        DesignCoverImage(imageUrl, Modifier.fillMaxSize(), fallback = tile)
    }
}

private val DetailKind.displayTitle: String
    get() = when (this) {
        DetailKind.ALBUM -> "Album"
        DetailKind.PLAYLIST -> "Playlist"
        DetailKind.ARTIST -> "Artist"
        DetailKind.FLOW -> "Flow"
        DetailKind.SMARTTRACKLIST -> "Mix"
    }

private fun totalDuration(tracks: List<Track>): String {
    val seconds = tracks.sumOf { it.durationSeconds ?: 0 }
    return if (seconds <= 0) "" else {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        if (hours > 0) "$hours h ${minutes} min" else "$minutes min"
    }
}

@Composable
private fun CircleIconButton(icon: String, description: String, onClick: () -> Unit) {
    // A real 48 dp target; the icon inside it stays 20 dp, so the press area is the size it
    // looks like rather than something borrowed from the row's own padding.
    Box(Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, onClick), contentAlignment = Alignment.Center) {
        TrosicIcon(icon, size = 20.dp, tint = T.c.t1, contentDescription = description)
    }
}

// ----------------------------------------------------------------------------- Queue

/**
 * A queued entry the UI never catalogued (restored after a cold start, say): the sheet
 * still needs a [Track] to show, and the metadata carries title, artist name and art.
 * The catalogue id is the mediaId for Deezer items; device files keep their content URI,
 * which the sheet's catalogue actions refuse rather than mistarget.
 */
private fun MediaItem.queueFallbackTrack(): Track {
    val metadata = mediaMetadata
    return Track(
        id = mediaId.takeIf { it.isNotBlank() },
        title = metadata.title?.toString(),
        artists = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?.let { listOf(Artist(name = it)) } ?: emptyList(),
        albumArt = metadata.artworkUri?.toString()?.let { ImageDetails(fullUrl = it, thumbUrl = it) },
    )
}

@Composable
private fun QueueScreen(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    knownTracks: Map<String, Track>,
    onClear: () -> Unit,
    onMore: (Track, MediaItem?) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val upNext = (snapshot.queue.size - snapshot.currentIndex - 1).coerceAtLeast(0)
    val nextItems = snapshot.queue.drop(snapshot.currentIndex + 1)
    // Stable keys from the item itself; an index key made every row below a removal point act
    // on the wrong entry when the user tapped it.
    val seen = mutableMapOf<String, Int>()
    val nextKeys = nextItems.map { item ->
        val base = "${item.mediaId}|${item.requestMetadata.mediaUri}"
        val occurrence = seen.getOrDefault(base, 0)
        seen[base] = occurrence + 1
        "$base#$occurrence"
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                Text("Queue", style = TrosicType.pageTitle, color = T.c.t1, modifier = Modifier.weight(1f))
                Box(Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, onClear), contentAlignment = Alignment.Center) {
                    TrosicIcon("x", size = 20.dp, tint = T.c.t1, contentDescription = "Clear queue")
                }
            }
        }
        item {
            Column(Modifier.padding(top = Spacing.md)) {
                Text("NOW PLAYING", style = TrosicType.queueTitle, color = T.c.t3, modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.step10))
                if (snapshot.hasItem) {
                    val currentItem = snapshot.queue.getOrNull(snapshot.currentIndex)
                    val currentTrack = currentItem?.let { knownTracks[it.mediaId] ?: it.queueFallbackTrack() }
                    TrosicTrackRow(
                        snapshot.nowPlaying.title,
                        snapshot.nowPlaying.subtitle.orEmpty(),
                        if (snapshot.durationMs > 0) formatClock(snapshot.durationMs / 1000L) else "",
                        active = true,
                        coverUrl = snapshot.nowPlaying.coverUrl,
                        onClick = { actions?.togglePlay() },
                        onMore = currentTrack?.let { song -> { onMore(song, null) } },
                    )
                } else {
                    Text("Nothing playing. Tap any track to start.", style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(horizontal = Spacing.step22, vertical = Spacing.md))
                }
            }
        }
        item {
            // 48 dp minimum so "Clear" is a real target; the label keeps its place through the
            // box's bottom alignment, so the heading row looks unchanged.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.xs).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("UP NEXT · $upNext", style = TrosicType.queueTitle, color = T.c.t3, modifier = Modifier.weight(1f))
                Box(
                    Modifier.height(48.dp).pressScale(.96f, onClear).padding(horizontal = Spacing.md, vertical = Spacing.step6),
                    contentAlignment = Alignment.CenterEnd,
                ) { Text("Clear", style = TrosicType.seeAll, color = T.c.t3) }
            }
        }
        if (nextItems.isNotEmpty() && actions != null) {
            itemsIndexed(nextItems, key = { index, _ -> nextKeys[index] }) { _, item ->
                val metadata = item.mediaMetadata
                val track = knownTracks[item.mediaId]
                TrosicTrackRow(
                    title = metadata.title?.toString().orEmpty(),
                    artist = metadata.artist?.toString().orEmpty(),
                    duration = track?.durationString.orEmpty(),
                    explicit = track?.explicit == true,
                    coverUrl = metadata.artworkUri?.toString(),
                    onClick = { actions.jumpTo(item) },
                    onMore = { onMore(track ?: item.queueFallbackTrack(), item) },
                )
            }
        }
        if (nextItems.isEmpty()) item { Text("Queue is empty.", style = TrosicType.emptyText, color = T.c.t3, modifier = Modifier.fillMaxWidth().padding(Spacing.step22), textAlign = TextAlign.Center) }
    }
}

@Composable
private fun SearchPlaceholder(onClose: () -> Unit) {
    // Search normally draws over this. If the sheet stack hides the overlay (Settings, for
    // example), showing a blank page with a tab bar looked like a crash - say where you are and
    // offer the same back action the overlay's close button uses.
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg))).padding(horizontal = Spacing.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TrosicIcon("search", size = 34.dp, tint = T.c.t3)
        Text("Search", style = TrosicType.pageTitle, color = T.c.t1, modifier = Modifier.padding(top = Spacing.md))
        Text(
            "Search opens over this screen. Close the panel covering it to continue.",
            style = TrosicType.settingSub,
            color = T.c.t3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Spacing.step6),
        )
        Box(
            Modifier.padding(top = Spacing.step18).clip(RoundedCornerShape(Radius.full)).background(T.c.glassFill)
                .pressScale(.96f, onClose).padding(horizontal = Spacing.xl, vertical = Spacing.step10),
        ) {
            Text("Close search", style = TrosicType.chip, color = T.c.t1)
        }
    }
}

// ----------------------------------------------------------------------------- Search overlay

@Composable
private fun SearchDesignOverlay(
    /** The same content measure the screens underneath use, so the overlay cannot be a
     * different width from what it is covering. */
    contentWidth: Dp,
    state: BrowseState.Search,
    history: List<RecentListen>,
    explicitAllowed: Boolean,
    onQuery: (String) -> Unit,
    onDismiss: () -> Unit,
    onClearHistory: () -> Unit,
    /** Queries this listener actually searched, newest first. */
    searches: List<RecentSearch> = emptyList(),
    /** A committed search: the suggestion was tapped or the keyboard's Search key was pressed. */
    onCommit: (String) -> Unit = {},
    onClearSearches: () -> Unit = {},
    /** A played track tapped from history; this is a play, not a search for its title. */
    onRecentTrack: (RecentListen) -> Unit = {},
    onTrack: (Track) -> Unit,
    onTrackActions: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
    onPlaylist: (String) -> Unit,
    onShow: (Show) -> Unit,
    onEpisode: (ShowEpisode) -> Unit,
    onCategory: (String) -> Unit,
    /** The live genre list, so "Browse all" is real. */
    genres: List<DeezerPublicGenre> = emptyList(),
    /** Retries one failed section, or all of them when the search itself failed. */
    onRetry: (SearchSection) -> Unit = {},
    /** A saved search or a played track was removed: exactly one row, not the whole list. */
    onRemoveSearch: (RecentSearch) -> Unit = {},
    onRemoveHistory: (RecentListen) -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val query = state.query
    // The field's own TextFieldState owns the text (the value/onValueChange overload is
    // deprecated, and the new one owns the selection as well). It is seeded once from
    // `state.query` so reopening search shows the active query; after that it only reports
    // outward, compared against the latest query through `rememberUpdatedState`.
    val searchField = rememberTextFieldState(initialText = query)
    val currentQuery by rememberUpdatedState(query)
    LaunchedEffect(searchField) {
        snapshotFlow { searchField.text.toString() }.collect { if (it != currentQuery) onQuery(it) }
    }
    var chip by remember { mutableStateOf(SearchSection.ALL) }
    val results = state.results
    LaunchedEffect(Unit) {
        delay(150)
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // The search sheet may already have been dismissed before its delayed focus request.
        }
    }
    // Same content measure as the screens underneath: on a tablet this is a full-screen surface
    // and pinning it to 430 dp left the results in a narrow strip over a wide empty background.
    Column(
        // widthIn before fillMaxSize, the order the root content column uses: a fillMax modifier
        // pins the width to the parent's, so a widthIn after it has nothing left to cap.
        Modifier.widthIn(max = contentWidth).fillMaxSize().background(Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg)))
            // safeDrawing, not statusBars: this is a full-screen surface, so it also has to clear a
            // display cutout - which is on a side in landscape, where status bars are zero.
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = Spacing.step10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
            Row(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.glassFill)
                    .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.full)).padding(horizontal = Spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
            ) {
                TrosicIcon("search", size = 16.dp, tint = T.c.t3)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("What do you want to hear?", style = TrosicType.searchBody, color = T.c.t3, maxLines = 1)
                    BasicTextField(
                        state = searchField,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                            .semantics { contentDescription = "Search music" },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = TrosicType.searchBody.copy(color = T.c.t1),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = { onCommit(query); keyboard?.hide() },
                    )
                }
                if (query.isNotEmpty()) {
                    // A real 48 dp target inside the search field; the glyph stays small and the
                    // field's own size does not change.
                    Box(Modifier.size(48.dp).pressScale(.92f, {
                        // Clear the editor and the query together: the placeholder is driven by
                        // `query`, and the cursor belongs at the start of an empty field.
                        searchField.edit { replace(0, length, "") }
                        onQuery("")
                    }), contentAlignment = Alignment.Center) {
                        TrosicIcon("x", size = 16.dp, tint = T.c.t2, contentDescription = "Clear search")
                    }
                }
            }
            Box(Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, { keyboard?.hide(); onDismiss() }), contentAlignment = Alignment.Center) {
                TrosicIcon("x", size = 16.dp, tint = T.c.t1, contentDescription = "Close search")
            }
        }
        state.error?.let { error -> Text(error, style = TrosicType.settingSub, color = T.c.danger, modifier = Modifier.padding(horizontal = Spacing.xl)) }
        if (query.isBlank()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Spacing.xl, end = Spacing.xl, top = Spacing.xs, bottom = Spacing.xl40)) {
                // What the listener actually searched. Shown first, because these are the only
                // entries that reproduce a search - the list below reproduces a play.
                if (searches.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(bottom = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent searches", style = TrosicType.searchGroupTitle, color = T.c.t1, modifier = Modifier.weight(1f))
                            // Clears these five and nothing else: "Recently played" below has its
                            // own Clear, and one button emptying both was a surprise.
                            // 4 dp of vertical padding around an 11 dp label was a ~20 dp target on
                            // a label with no other affordance. -15 dp a side lifts it to 48 dp
                            // without claiming height: the group title beside it stays put and the
                            // list below does not move down.
                            Box(
                                Modifier
                                    .height(48.dp)
                                    .pressNow(.96f, onClearSearches)
                                    .padding(horizontal = Spacing.md),
                            ) {
                                Text("Clear", style = TrosicType.seeAll, color = T.c.t3)
                            }
                        }
                    }
                    itemsIndexed(searches, key = { index, entry -> "search:${entry.key}:$index" }) { _, entry ->
                        // The whole row is the target and it fires on the press, not the release:
                        // see `pressNow`. The X on the right is its own target, and it stops the
                        // press there, so deleting one entry cannot also run the search.
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                                .pressNow(.97f, {
                                    when (entry.type) {
                                        // A name that can be reopened is reopened, not re-typed:
                                        // tapping "Juice WRLD" opens the artist, which is what the
                                        // row shows.
                                        RecentSearchType.ARTIST -> entry.id?.let(onArtist)
                                        RecentSearchType.ALBUM -> entry.id?.let(onAlbum)
                                        RecentSearchType.PLAYLIST -> entry.id?.let(onPlaylist)
                                        RecentSearchType.QUERY -> onCommit(entry.name)
                                    }
                                })
                                .padding(vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.step14),
                        ) {
                            val isArtist = entry.type == RecentSearchType.ARTIST
                            if (entry.image != null) {
                                val art = designArt(entry.name)
                                Box(
                                    Modifier.size(36.dp)
                                        .clip(if (isArtist) CircleShape else RoundedCornerShape(Radius.small))
                                        .background(art.color),
                                ) {
                                    DesignCoverImage(url = entry.image, modifier = Modifier.fillMaxSize()) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text(entry.name.take(1).uppercase(), style = TrosicType.rowArtInitial, color = art.onColor())
                                        }
                                    }
                                }
                            } else {
                                TrosicIcon(if (entry.type == RecentSearchType.QUERY) "search" else "clock", size = 18.dp, tint = T.c.t2)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.name,
                                    style = TrosicType.rowTitle,
                                    color = T.c.t1,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // Saying what kind it is, because a name alone is ambiguous:
                                // "Juice WRLD" is an artist, and tapping it opens one.
                                if (entry.type != RecentSearchType.QUERY) {
                                    Text(
                                        when (entry.type) {
                                            RecentSearchType.ARTIST -> "Artist"
                                            RecentSearchType.ALBUM -> "Album"
                                            else -> "Playlist"
                                        },
                                        style = TrosicType.rowSub,
                                        color = T.c.t3,
                                        maxLines = 1,
                                    )
                                }
                            }
                            // Its own press target. `pressNow` consumes the press, so the row's
                            // gesture underneath never sees it and the search is not run.
                            Box(
                                // A 30 dp target is below the 48 dp floor; this box is a real
                                // 48 dp, so the target is honest instead of borrowing reach from
                                // a negative inset.
                                Modifier.size(48.dp).clip(CircleShape)
                                    .pressNow(.9f, { onRemoveSearch(entry) }),
                                contentAlignment = Alignment.Center,
                            ) {
                                TrosicIcon("x", size = 14.dp, tint = T.c.t3, contentDescription = "Remove ${entry.name}")
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = if (searches.isEmpty()) 0.dp else Spacing.step18, bottom = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Recently played",
                            style = TrosicType.searchGroupTitle,
                            color = T.c.t1,
                            modifier = Modifier.weight(1f),
                        )
                        // Same as the Clear above it in Recent searches: a real 48 dp target,
                        // sized, not inset out of its own bounds.
                        if (history.isNotEmpty()) Box(Modifier.height(48.dp).pressNow(.96f, onClearHistory).padding(horizontal = Spacing.md)) { Text("Clear", style = TrosicType.seeAll, color = T.c.t3) }
                    }
                }
                if (history.isEmpty()) item { Text("Your recent listening will show here.", style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(vertical = Spacing.md)) }
                // Tapping one of these plays that track. It used to run a search for the track's
                // title, which finds songs *named* that - not the one the user tapped.
                itemsIndexed(history, key = { index, listen -> "listen:${listen.id}:$index" }) { _, listen ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressNow(.97f, { onRecentTrack(listen) }).padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.step14),
                    ) {
                        if (listen.artworkUrl != null) {
                            DesignCoverImage(listen.artworkUrl, Modifier.size(36.dp).clip(RoundedCornerShape(Radius.small))) {
                                TrosicIcon("clock", size = 20.dp, tint = T.c.t2)
                            }
                        } else {
                            TrosicIcon("clock", size = 20.dp, tint = T.c.t2)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(listen.title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listen.artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                item {
                    Column(Modifier.padding(top = Spacing.step22)) {
                        Text("Browse all", style = TrosicType.searchGroupTitle, color = T.c.t1, modifier = Modifier.padding(bottom = Spacing.sm))
                        val tiles = liveGenres(genres)
                        if (tiles.isEmpty()) {
                            Text("No genres came back.", style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(vertical = Spacing.sm))
                        } else {
                            GenreGridRows(tiles.map { it.first }, small = true, onClick = onCategory)
                        }
                    }
                }
            }
        } else {
            SearchResultsContent(
                query = query,
                results = results,
                busy = state.busy,
                pending = state.pending,
                failed = state.failed,
                error = state.error,
                chip = chip,
                explicitAllowed = explicitAllowed,
                onChip = { chip = it },
                onRetry = onRetry,
                onTrack = onTrack,
                onTrackActions = onTrackActions,
                onAlbum = onAlbum,
                onArtist = onArtist,
                onPlaylist = onPlaylist,
                onShow = onShow,
                onEpisode = onEpisode,
            )
        }
    }
}

@Composable
private fun SearchResultRow(title: String, subtitle: String, image: String?, circle: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).pressScale(.97f, onClick).padding(vertical = Spacing.step6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        // The caller has been passing the artist's picture since this row was written, and it was
        // never drawn - the genre page's artist rows showed generated initials while the gateway
        // had sent a photo. DesignCoverImage keeps the initial as its fallback, so a missing or
        // failed URL still looks the same as before.
        val art = designArt(title)
        Box(Modifier.size(46.dp).clip(if (circle) CircleShape else RoundedCornerShape(Radius.small)).background(art.color)) {
            DesignCoverImage(image, Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(title.take(1).uppercase(), style = TrosicType.rowArtInitial, color = art.onColor())
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (circle) TrosicIcon("right", size = 16.dp, tint = T.c.t3)
    }
}

// ----------------------------------------------------------------------------- Public genre, channel, podcasts

@Composable
private fun PublicGenreDesignScreen(
    state: BrowseState.PublicGenrePage,
    onBack: () -> Unit,
    onArtist: (String) -> Unit,
    onSeeAll: () -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The preview the Explore rail links from is three, and "See all" is the door out of it.
    // A page that showed three artists and offered no way to the rest was the bug: the number is
    // fine, the missing hand-off was not.
    val visible = state.artists.take(state.shown)
    // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.step18), verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton("back", "Back", onBack)
                Text(state.genre.name.orEmpty(), style = TrosicType.pageTitle, color = T.c.t1, modifier = Modifier.weight(1f).padding(start = Spacing.step10), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        state.error?.let { item { DesignErrorBanner(it) } }
        item { Text("Artists", style = TrosicType.railTitle, color = T.c.t1, modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.md)) }
        if (state.busy && state.artists.isEmpty()) item { LoadingInline() }
        itemsIndexed(visible, key = { index, artist -> "${artist.id.orEmpty()}:$index" }) { _, artist ->
            SearchResultRow(artist.name.orEmpty(), "Artist", artist.pictureMedium, circle = true) { artist.id?.let(onArtist) }
        }
        // Shown when rows are held back, and when more rows can be asked for. It disappears only
        // once every artist Deezer has for this genre is on screen.
        if (state.shown < state.artists.size || state.canLoadMore) {
            item {
                ShowMoreRow(
                    label = when {
                        state.loadingMore -> "Loading…"
                        state.shown < state.artists.size -> "Show all"
                        else -> "Load more"
                    },
                    expanded = false,
                    enabled = !state.loadingMore,
                    onClick = onSeeAll,
                )
            }
        }
        if (state.artists.isEmpty() && !state.busy) item { Text("No artists are available for this genre.", style = TrosicType.emptyText, color = T.c.t3, modifier = Modifier.fillMaxWidth().padding(Spacing.step22), textAlign = TextAlign.Center) }
    }
}

/**
 * The full list behind one section's "See all".
 *
 * Two things this screen deliberately does not do. It does not invent a chip set: the chips are
 * the kinds actually present in the items that came back, so a rail of albums gets no "Artists"
 * chip that would filter to nothing. And it does not invent an order: sorting is by the release
 * date Deezer sent, and an item with no date sorts last in either direction rather than being
 * placed by a guess.
 */
@Composable
private fun SectionDesignScreen(
    state: BrowseState.SectionPage,
    onBack: () -> Unit,
    onOpen: (HomePageItem) -> Unit,
    onKind: (HomePageItemType?) -> Unit,
    onOrder: () -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // One flat list of every item the page came back with. A section page answers in sections,
    // exactly like a channel, so they are pooled here and drawn as one grid.
    val all = state.sections.flatMap { it.items }
    val kinds = HomePageItemType.entries.filter { kind -> all.any { it.type == kind } }
    val filtered = all.filter { state.kind == null || it.type == state.kind }
    // Undated items go last in *both* directions. Reversing a sorted list would have pushed them
    // to the front when the order flipped, which would put the items the app knows least about at
    // the top of the screen.
    val ordered = filtered.sortedWith { a, b ->
        val ya = releaseYear(a)
        val yb = releaseYear(b)
        when {
            ya == null && yb == null -> 0
            ya == null -> 1
            yb == null -> -1
            state.newestFirst -> yb.compareTo(ya)
            else -> ya.compareTo(yb)
        }
    }

    // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.step6),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleIconButton("back", "Back", onBack)
                Text(
                    state.title,
                    style = TrosicType.pageTitle,
                    color = T.c.t1,
                    modifier = Modifier.weight(1f).padding(start = Spacing.step10),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        state.error?.let { item { DesignErrorBanner(it) } }
        if (state.busy) item { LoadingInline() }
        if (kinds.size > 1) {
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    // "All" first, then one chip per kind that is genuinely present.
                    SectionChip("All", state.kind == null, count = all.size) { onKind(null) }
                    for (kind in kinds) {
                        SectionChip(
                            kindLabel(kind),
                            state.kind == kind,
                            count = all.count { it.type == kind },
                        ) { onKind(kind) }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.step6),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Row(
                        Modifier.pressScale(.95f, { onOrder() })
                            .clip(RoundedCornerShape(Radius.full)).background(T.c.glassFill)
                            .padding(horizontal = Spacing.md, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            if (state.newestFirst) "Newest" else "Oldest",
                            style = TrosicType.seeAll,
                            color = T.c.t2,
                            maxLines = 1,
                        )
                        TrosicIcon("down", size = 13.dp, tint = T.c.t2)
                    }
                }
            }
        }
        if (ordered.isEmpty() && !state.busy) {
            item {
                Text(
                    "Nothing came back for this section.",
                    style = TrosicType.emptyText,
                    color = T.c.t3,
                    modifier = Modifier.fillMaxWidth().padding(Spacing.xxl),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // One lazy entry per row. A section page is exactly the list that gets long enough for
            // this to matter, and holding every row in a single item meant none of it virtualised.
            items(ordered.chunked(2)) { row ->
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.step10, bottom = Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    row.forEach { item ->
                        SectionTile(
                            item = item,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(item) },
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** A numbered chip, so the count is the number of items actually behind it. */
@Composable
private fun SectionChip(label: String, selected: Boolean, count: Int, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(Radius.full))
            .background(if (selected) T.c.t1 else T.c.glassFill)
            .pressScale(.95f, onClick)
            .padding(horizontal = Spacing.step14),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$label $count",
            style = TrosicType.seeAll,
            color = if (selected) T.c.bg else T.c.t2,
            maxLines = 1,
        )
    }
}

/** One square result: the item's own artwork, its title and its subtitle. */
@Composable
private fun SectionTile(item: HomePageItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.pressScale(.97f, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Radius.small))) {
            DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) {
                val art = designArt(item.title.orEmpty())
                Box(Modifier.fillMaxSize().background(art.color))
            }
        }
        Text(
            item.title.orEmpty(),
            style = TrosicType.rowTitle,
            color = T.c.t1,
            modifier = Modifier.padding(top = Spacing.sm),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        item.subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.padding(top = Spacing.base),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A kind's own name, not a sentence describing it. */
private fun kindLabel(kind: HomePageItemType): String = when (kind) {
    HomePageItemType.ALBUM -> "Albums"
    HomePageItemType.ARTIST -> "Artists"
    HomePageItemType.PLAYLIST -> "Playlists"
    HomePageItemType.TRACK -> "Tracks"
    HomePageItemType.SHOW -> "Shows"
    HomePageItemType.FLOW -> "Flow"
    HomePageItemType.SMARTTRACKLIST -> "Mixes"
    HomePageItemType.CHANNEL -> "Channels"
    HomePageItemType.RADIO -> "Radio"
    HomePageItemType.USER -> "People"
    HomePageItemType.VIDEO_LINK -> "Videos"
    HomePageItemType.OTHER -> "Other"
}

/** The year an item carries, or null when it carries none. No date is invented. */
private fun releaseYear(item: HomePageItem): Int? =
    ArtistDiscography.yearOf(item.album?.releaseDate)

/** Only https URLs to deezer.com or a subdomain are safe to hand to an external handler. */
private fun isSafePodcastUri(url: String): Boolean {
    return url.toUri().let { uri ->
        uri.scheme == "https" && (uri.host == "deezer.com" || uri.host?.endsWith(".deezer.com") == true)
    } == true
}

@Composable
private fun ChannelDesignScreen(
    state: BrowseState.Channel,
    onBack: () -> Unit,
    onOpen: (HomePageItem) -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.step18),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleIconButton("back", "Back", onBack)
                Text(state.title, style = TrosicType.pageTitle, color = T.c.t1, modifier = Modifier.weight(1f).padding(start = Spacing.step10), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        state.error?.let { item { DesignErrorBanner(it) } }
        itemsIndexed(state.sections, key = { index, section -> "explore:${section.title ?: ""}:$index" }) { _, section ->
            if (section.title?.isNotBlank() == true) {
                Column(Modifier.padding(top = Spacing.step30)) {
                    RailHeader(
                        section.title ?: "",
                        section.subtitle,
                        seeAll = "See all",
                        onSeeAll = if (section.hasMore) ({ section.pagePath?.let { onOpenChannel(it, section.title ?: "") } }) else null,
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.xl, vertical = Spacing.base), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        itemsIndexed(
                            section.items.filter { it.title?.isNotBlank() == true },
                            key = { index, item -> "card:${item.title ?: index}:$index" },
                        ) { _, item ->
                            when (item.type) {
                                HomePageItemType.ARTIST -> ArtistItem(
                                    // The real portrait, fan count and id from the item itself, so the
                                    // tile is the artist rather than a coloured guess at their name.
                                    DesignArtist(
                                        name = item.title.orEmpty(),
                                        fans = item.subtitle.orEmpty(),
                                        photoUrl = item.artist?.picture?.full ?: item.imageUrl,
                                        id = item.artist?.id,
                                    ),
                                    // The same palette offset as above, without the scan: the
                                    // portrait it seeds from is the same url ArtistItem draws.
                                    index = designSeed(item.artist?.picture?.full ?: item.imageUrl),
                                    onOpenArtist = onOpenArtist,
                                    onSearch = onSearch,
                                )
                                else -> TrosicCard(item.title.orEmpty(), item.subtitle.orEmpty(), 0, 146.dp) { onOpen(item) }
                            }
                        }
                    }
                }
            }
        }
        if (state.busy) item { LoadingInline() }
    }
}

@Composable
private fun ShowDesignScreen(
    state: BrowseState.ShowPage,
    activeId: String,
    actions: PlayerActions?,
    snapshot: PlayerSnapshot,
    onBack: () -> Unit,
    explicitAllowed: Boolean,
    onError: (String) -> Unit,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The status-bar inset goes on the LIST, not on its first item.
    //
    // As a modifier on the first item it did two things wrong at once: the header (back button and
    // title) scrolled away with the first row, and every row after it slid under the transparent
    // status bar with no scrim - white text under a white clock in light theme. Padding the list's
    // own top edge means the content starts below the bar and every row keeps clear of it as it
    // scrolls, which is the same thing TrosicHeader does for Home with a permanent header.
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.md, bottom = Spacing.step18), verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton("back", "Back", onBack)
                Text("PODCAST", style = TrosicType.fullLabel, color = T.c.t3, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Spacer(Modifier.size(40.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl), horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.Bottom) {
                DetailCover(state.show.name.orEmpty(), state.show.art?.full)
                Column(Modifier.weight(1f).padding(bottom = Spacing.xs)) {
                    Text("PODCAST", style = TrosicType.detailKicker, color = T.c.t3)
                    Text(state.show.name.orEmpty(), style = TrosicType.detailTitle, color = T.c.t1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(state.show.description.orEmpty(), style = TrosicType.detailMeta, color = T.c.t3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item { Text("Episodes", style = TrosicType.railTitle, color = T.c.t1, modifier = Modifier.padding(horizontal = Spacing.xl).padding(top = Spacing.xxl, bottom = Spacing.sm)) }
        if (state.busy && state.episodes.isEmpty()) item { LoadingInline() }
        itemsIndexed(state.episodes, key = { index, episode -> "${episode.id.orEmpty()}:$index" }) { _, episode ->
            TrosicTrackRow(
                episode.title.orEmpty(),
                episode.show?.name.orEmpty(),
                episode.durationSeconds?.toLong()?.let(::formatClock).orEmpty(),
                active = episodeMediaId(episode) == activeId,
                onClick = { playEpisode(episode, state.episodes, snapshot, actions, onError) },
            )
        }
        if (state.episodes.isEmpty() && !state.busy) item { Text("No episodes are available.", style = TrosicType.emptyText, color = T.c.t3, modifier = Modifier.fillMaxWidth().padding(Spacing.step22), textAlign = TextAlign.Center) }
    }
}

// ----------------------------------------------------------------------------- History sheet

/** A history entry is a name, a duration and art; that is enough for the shared track sheet. */
private fun RecentListen.toTrack(): Track = Track(
    id = id,
    title = title,
    artists = listOf(Artist(name = artist)),
    durationSeconds = durationSeconds,
    albumArt = artworkUrl?.let { ImageDetails(fullUrl = it, thumbUrl = it) },
)

@Composable
private fun HistorySheetContent(history: List<RecentListen>, onTrack: (String) -> Unit, onMore: (RecentListen) -> Unit) {
    if (history.isEmpty()) {
        Text("Your listening history will appear here.", style = TrosicType.emptyText, color = T.c.t3, modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.step22), textAlign = TextAlign.Center)
    } else {
        history.forEach { listen ->
            Row(Modifier.fillMaxWidth().pressScale(.97f, { onTrack(listen.id) }).padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                TrosicIcon("clock", size = 20.dp, tint = T.c.t3)
                Column(Modifier.weight(1f)) {
                    Text(listen.title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listen.artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, { onMore(listen) }),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon("more", size = 16.dp, tint = T.c.t3, contentDescription = "More actions")
                }
            }
        }
    }
}
