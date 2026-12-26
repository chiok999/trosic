package app.trosic.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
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
import androidx.media3.common.AudioAttributes as MediaAudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import app.trosic.R
import app.trosic.SealedStreamCache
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
import app.trosic.core.deezer.DeezerApiException
import app.trosic.core.deezer.DeezerPublicGenre
import app.trosic.core.deezer.DeezerPublicPodcast
import app.trosic.core.deezer.DeezerPublicTrack
import app.trosic.core.deezer.DetailKind
import app.trosic.core.deezer.FamilyProfile
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.HomePageSection
import app.trosic.core.deezer.LibrarySection
import app.trosic.core.deezer.Playlist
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
import java.io.File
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
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt


/**
 * The Library grid from the account the presenter already loaded.
 *
 * The prototype's DESIGN_LIBRARY_ITEMS showed the same nine playlists to every user; none of
 * them were in this account. Loved tracks get their own card, and albums/artists/playlists carry
 * a typed id so tapping them opens the real detail screen instead of searching a title.
 */
private fun libraryItems(state: BrowseState.Library): List<DesignLibraryItem> = buildList {
    add(
        DesignLibraryItem(
            "local:all", "On this device", "Local music", "Available offline",
            "On device", DesignLibraryItem.Kind.EDITORIAL, "music",
        ),
    )
    add(
        DesignLibraryItem(
            "favourite-tracks", "Favourite tracks", "", "${state.tracks.size} tracks",
            "Personal", DesignLibraryItem.Kind.FAVOURITE, "heart",
        ),
    )
    state.albums.filter { !it.id.isNullOrEmpty() }.forEach { album: Album ->
        add(
            DesignLibraryItem(
                "album:${album.id}", album.title.orEmpty(), album.artistString.orEmpty(),
                album.releaseDate.orEmpty(), "Added", DesignLibraryItem.Kind.EDITORIAL,
                imageUrl = album.art?.thumb ?: album.art?.full,
            ),
        )
    }
    addAll(libraryArtistItems(state.artists))
    state.playlists.filter { !it.id.isNullOrEmpty() }.forEach { playlist: Playlist ->
        add(
            DesignLibraryItem(
                "playlist:${playlist.id}", playlist.title.orEmpty(), playlist.user?.name.orEmpty(),
                playlist.trackCount?.let { "$it tracks" }.orEmpty(),
                // A playlist in *this* account's library is the user's own, not something the
                // editorial surface suggested. Filing it under "Added" showed the same chip for
                // a saved album and a playlist the user built, so the filter split the account's
                // own content across two categories that mean the same thing to the user.
                "Personal", DesignLibraryItem.Kind.EDITORIAL,
                imageUrl = playlist.image?.thumb ?: playlist.image?.full,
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
            artist.fans?.let { "$it fans" }.orEmpty(), "Other", DesignLibraryItem.Kind.ARTIST,
            imageUrl = artist.picture?.thumb ?: artist.picture?.full,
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
    onCacheSizeMb: (Long) -> Unit,
) {
    val state by presenter.state.collectAsStateWithLifecycle()
    // Mode playback fetches its own Flow config, so it needs a scope that outlives a tap.
    val modeScope = rememberCoroutineScope()
    val context = LocalContext.current
    val store = remember(context) { TrosicPreviewStore(context) }
    val playerPageStore = remember(context) { PlayerPageStore(context) }
    var playerPagePreferences by remember(playerPageStore) { mutableStateOf(playerPageStore.read()) }
    val replayAudioPlayer = remember(context, settings.musicMode) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DeezerDataSource.Factory(
                    context,
                    { DeezerStreaming.resolver },
                    allowNetwork = { settings.musicMode.allowsDeezerMusicNetwork },
                ).mediaSourceFactory(),
            )
            .setAudioAttributes(
                MediaAudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .build()
    }
    androidx.compose.runtime.DisposableEffect(replayAudioPlayer) {
        onDispose { replayAudioPlayer.release() }
    }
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
    var replayHistory by remember(store, replayScope) { mutableStateOf(store.readReplayHistory(replayScope)) }
    LaunchedEffect(replayScope) {
        replayHistory = store.readReplayHistory(replayScope)
    }
    val replayYear = replayYearShown()
    val replayStory = remember(replayHistory, replayYear, settings.musicMode.isLocalOnly) {
        replayYear?.let { year ->
            val eligible = if (settings.musicMode.isLocalOnly) {
                replayHistory.filter { it.trackId.startsWith("content://") || it.trackId.startsWith("file://") }
            } else replayHistory
            replayYearStory(eligible, year)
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
    // Empty until the feed names a real mode. The old default was the literal "Flow", so an
    // account whose Flow card is titled otherwise opened on a chip that did not exist in its own
    // row, above a hero describing a mix that was never offered.
    var homeMode by remember { mutableStateOf("") }
    var libraryFilter by remember { mutableStateOf("All") }
    var libraryQuery by remember { mutableStateOf("") }
    // "A–Z" is the one order this grid can actually produce; see LibraryDesignScreen.
    var librarySort by remember { mutableStateOf("A–Z") }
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
    var offlineDownloadsOpen by remember { mutableStateOf(false) }
    var replayStoryOpen by remember { mutableStateOf(false) }
    var replayResumePlayback by remember { mutableStateOf(false) }
    var replayAudioRequest by remember { mutableIntStateOf(0) }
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
        toastSerial++
    }

    fun closeReplayYearStory() {
        replayStoryOpen = false
        replayAudioRequest++
        replayAudioPlayer.pause()
        replayAudioPlayer.clearMediaItems()
        if (replayResumePlayback) actions?.controller?.play()
        replayResumePlayback = false
    }

    fun pauseReplayRecord() {
        replayAudioPlayer.pause()
    }

    fun resumeReplayRecord() {
        if (replayAudioPlayer.mediaItemCount > 0 && replayStoryOpen) replayAudioPlayer.play()
    }

    fun playReplayRecord(listen: ReplayListen?) {
        val request = ++replayAudioRequest
        if (listen == null) {
            replayAudioPlayer.pause()
            replayAudioPlayer.clearMediaItems()
        } else if (listen.trackId.startsWith("content://") || listen.trackId.startsWith("file://")) {
            if (settings.musicMode.includesLocalMusic) {
                val item = MediaItem.Builder().setMediaId(listen.trackId).setUri(listen.trackId)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(listen.title).setArtist(listen.artistNames.joinToString(", ")).build())
                    .build()
                replayAudioPlayer.setMediaItem(item)
                replayAudioPlayer.prepare()
                replayAudioPlayer.play()
            }
        } else if (state !is BrowseState.SignedOut && settings.musicMode.allowsDeezerMusicNetwork) {
            scope.launch {
                val item = try {
                    val track = withContext(Dispatchers.IO) { presenter.track(listen.trackId) }
                    mediaItemFor(track)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (request == replayAudioRequest && replayStoryOpen && item != null) {
                    replayAudioPlayer.setMediaItem(item)
                    replayAudioPlayer.prepare()
                    replayAudioPlayer.play()
                }
            }
        }
    }

    fun startReplayShare(story: ReplayYearStory, card: ReplayYearSlide, onComplete: (Boolean) -> Unit) {
        scope.launch {
            try {
                shareReplayCard(context, story, card)
                onComplete(true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onComplete(false)
            }
        }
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
        // Switching "Save listening history" off must not leave the previous account's entries
        // on screen for the next account to see.
        if (!next.saveHistory) {
            recentHistory = emptyList()
            replayHistory = emptyList()
            store.clearHistory()
            store.clearReplayHistory(replayScope)
        }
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
            offlineDownloadsOpen = false
            returnToOnlineLibrary = false
            offlineTab = 0
        }
        if (settings.musicMode == MusicMode.LOCAL_MUSIC) {
            offlineMode = true
            offlineLocalOpen = false
            offlineDownloadsOpen = false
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
                offlineDownloadsOpen = false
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
        val artistNames = metadata?.artists.orEmpty()
            .mapNotNull { it.name?.trim()?.takeIf(String::isNotBlank) }
            .ifEmpty { current.subtitle?.trim()?.takeIf(String::isNotBlank)?.let(::listOf).orEmpty() }
        store.recordReplayListen(
            replayScope,
            ReplayListen(
                trackId = current.trackId,
                title = current.title,
                artistNames = artistNames,
                albumId = metadata?.album?.id,
                albumTitle = metadata?.album?.title,
                genreId = metadata?.album?.genreId,
                artworkUrl = current.coverUrl,
                durationSeconds = (listenFor / 1_000L).toInt().coerceAtLeast(0),
                playedAtEpochMs = System.currentTimeMillis(),
            ),
        )
        replayHistory = store.readReplayHistory(replayScope)
    }

    LaunchedEffect(toastSerial) {
        if (toastText.isNotBlank()) {
            val serial = toastSerial
            delay(2100)
            if (serial == toastSerial) toastText = ""
        }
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

    fun setFavourite(trackId: String, favourite: Boolean) {
        val updated = if (favourite) likedIds + trackId else likedIds - trackId
        likedIds = updated
        store.writeFavourites(updated)
        presenter.setFavouriteTrack(trackId, favourite)
        runHaptic()
    }

    fun toggleFavourite(track: Track) {
        val id = track.id ?: return
        setFavourite(id, id !in likedIds)
    }

    fun toggleLocalFavourite(uri: String) {
        val updated = if (uri in localFavouriteUris) localFavouriteUris - uri else localFavouriteUris + uri
        localFavouriteUris = updated
        store.writeLocalFavourites(updated)
        runHaptic()
    }

    /**
     * Plays the mode that is selected, from that mode's own source.
     *
     * The prototype mapped "Workout", "Chill" and "Flow" to the *same* home-feed tracks while the
     * hero promised three different mixes - so a mode label was a lie about what was playing.
     * There are only three honest kinds of mode: a Flow config the server offered (fetch that
     * config from `radio.getUserRadio`), the likes list, and the recorded listens.
     */
    fun playHomeMode() {
        val home = state as? BrowseState.Home
        // Same fallback the hero uses, so the button always plays what the title describes.
        val mode = homeMode.takeIf { it.isNotBlank() }
            ?: homeModeLabels(home?.sections.orEmpty()).firstOrNull().orEmpty()
        when (mode) {
            FAVOURITES_MODE -> {
                val missing = likedIds.filter { it !in knownTracks }
                if (missing.isNotEmpty()) {
                    // On a cold start knownTracks is empty: the likes list only stores IDs, not
                    // full Track objects. Resolve the missing ones the same way queue restore
                    // does (api.track(id)), cache them, then play. The hero never falls back to
                    // a different mix - if nothing resolves, say so honestly.
                    toast("Loading your library…")
                    // withContext(IO), not a bare launch: DeezerApi is a blocking
                    // HttpURLConnection client and modeScope is Dispatchers.Main, so these calls
                    // threw NetworkOnMainThreadException and `runCatching` turned that into
                    // "You have not liked anything yet" - a feature that silently never worked.
                    modeScope.launch(Dispatchers.IO) {
                        val loaded = missing.mapNotNull { id ->
                            runCatching { TrosicSession.api.track(id) }.getOrNull()
                        }
                        loaded.forEach { track ->
                            track.id?.let { knownTracks[it] = track }
                        }
                        val tracks = likedIds.mapNotNull(knownTracks::get)
                        withContext(Dispatchers.Main) {
                            if (tracks.isNotEmpty()) playTrackList(tracks)
                            else toast("You have not liked anything yet")
                        }
                    }
                } else {
                    val tracks = likedIds.mapNotNull(knownTracks::get)
                    if (tracks.isNotEmpty()) playTrackList(tracks) else toast("You have not liked anything yet")
                }
            }
            RECENT_MODE -> {
                val missing = recentHistory.filter { it.id !in knownTracks }.map { it.id }
                if (missing.isNotEmpty()) {
                    toast("Loading your library…")
                    modeScope.launch(Dispatchers.IO) {
                        val loaded = missing.mapNotNull { id ->
                            runCatching { TrosicSession.api.track(id) }.getOrNull()
                        }
                        loaded.forEach { track ->
                            track.id?.let { knownTracks[it] = track }
                        }
                        val tracks = recentHistory.mapNotNull { knownTracks[it.id] }
                        withContext(Dispatchers.Main) {
                            if (tracks.isNotEmpty()) playTrackList(tracks)
                            else toast("Nothing listened to yet")
                        }
                    }
                } else {
                    val tracks = recentHistory.mapNotNull { knownTracks[it.id] }
                    if (tracks.isNotEmpty()) playTrackList(tracks) else toast("Nothing listened to yet")
                }
            }
            else -> {
                // A chip carries the config id of the Flow card it came from. Ask Deezer for that
                // config instead of replaying whatever the home screen happens to hold. No match
                // means no config: the chip never falls back to a different mix.
                val config = flowItemFor(home?.sections.orEmpty(), mode)?.let(::flowConfigId)
                if (config != null) {
                    modeScope.launch(Dispatchers.IO) {
                        try {
                            val loaded = TrosicSession.api.flow(config)
                            withContext(Dispatchers.Main) {
                                if (loaded.isNotEmpty()) playTrackList(loaded)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                toast(e.message ?: e.javaClass.simpleName)
                            }
                        }
                    }
                } else {
                    // The chip names a Flow card that is no longer in the feed (it refreshed under
                    // the row). Playing *some other* Flow card here is the original bug: a button
                    // labelled "Chill" starting a different mix. Say so and let the user pick
                    // again, once the row has caught up with the feed.
                    toast("That mix has changed - pick a mode again")
                }
            }
        }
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

    fun openTrackAction(track: Track) {
        // The sheet is anchored to the bottom of the window and had no IME inset, so opening it
        // from a search result with the keyboard up put the whole sheet behind the keyboard -
        // only the scrim showed. The sheet now carries imePadding too; hiding the keyboard first
        // is what makes the common case (tap a result's menu) land where the user is looking.
        keyboard?.hide()
        activeSheet = DesignSheet.TrackActions(track)
        runHaptic()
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
            TrackAction.DownloadForOffline -> scope.launch {
                try {
                    val playable = if (mediaItemFor(track) != null) track
                        else presenter.resolvePlaybackTrack(track)
                    val future = actions?.saveForOffline(playable)
                    if (future == null) {
                        toast("This track cannot be saved for offline playback")
                    } else {
                        future.addListener({
                            val result = runCatching { future.get() }.getOrNull()
                            val message = result?.extras?.getString(KEY_OFFLINE_MESSAGE)
                            if (result?.resultCode == SessionResult.RESULT_SUCCESS) {
                                toast(message ?: "Saved for offline")
                            } else {
                                toast(message ?: "Couldn't save this track for offline playback")
                            }
                        }, ContextCompat.getMainExecutor(context))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    toast(e.message ?: "Couldn't prepare this track for offline playback")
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
                "history" -> onSectionSeeAll("history")
                "favourite-tracks" -> presenter.showFavourites()
                "top-tracks" -> onSectionSeeAll("charts")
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

    val selectedTab = when (val currentState = state) {
        is BrowseState.Explore -> 1
        is BrowseState.Library -> 2
        is BrowseState.Favourites -> 3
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
                        downloadsOpen = offlineDownloadsOpen,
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
                        onShareReplayCard = { story, card, complete -> startReplayShare(story, card, complete) },
                        onPlayReplayRecord = ::playReplayRecord,
                        onPauseReplayRecord = ::pauseReplayRecord,
                        onResumeReplayRecord = ::resumeReplayRecord,
                        hapticsEnabled = previewSettings.haptics,
                        onTabSelect = { index ->
                            offlineLocalOpen = false
                            offlineDownloadsOpen = false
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
                            offlineDownloadsOpen = false
                            offlineTab = 2
                        },
                        onOpenLocalPlaylists = {
                            offlineReturnTab = offlineTab
                            offlineLocalInitialTab = 3
                            offlineLocalOpen = true
                            offlineDownloadsOpen = false
                            offlineTab = 2
                        },
                        onOpenDownloads = {
                            offlineReturnTab = offlineTab
                            offlineDownloadsOpen = true
                            offlineLocalOpen = false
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
                        onPlayDeezerOffline = { track ->
                            actions?.playOffline(track)
                            playerOpen = true
                        },
                        onBackFromLocal = {
                            offlineLocalOpen = false
                            offlineDownloadsOpen = false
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
                        TrosicSettingsPage(onBack = { settingsPage = false }) {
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
                            cacheSizeMb = settings.cacheSizeMb,
                            onCacheSizeMb = onCacheSizeMb,
                            onPlayOffline = { track ->
                                if (actions == null) {
                                    toast("Playback service is unavailable")
                                } else {
                                    actions.playOffline(track)
                                    settingsPage = false
                                    selectedSettingsDestination = null
                                    playerOpen = true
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
                                    onMore = { activeSheet = DesignSheet.QueueActions(it) },
                                )
                            } else when (val current = state) {
                                is BrowseState.Home -> HomeDesignScreen(
                                    mode = homeMode,
                                    sections = current.sections,
                                    favoriteArtists = current.favoriteArtists,
                                    onOpenFavoriteArtists = { presenter.showLibrary(LibrarySection.ARTISTS) },
                                    onMode = { homeMode = it },
                                    onPlay = ::playHomeMode,
                                    onSeeAll = ::onSectionSeeAll,
                                    onSearch = ::searchFor,
                                    onOpenItem = ::openHomeItem,
                                    onOpenSection = ::openSection,
                                    // Both figures come from the *same* set. The old pair counted every
                                    // saved id but timed only the ones whose Track object happened to be
                                    // known, and `knownTracks` fills in only when a screen carrying
                                    // tracks has loaded - so a fresh session read "120 tracks · 0m",
                                    // then rewrote itself after visiting Favourites. Rather than print
                                    // a figure the app cannot vouch for, it prints neither until the
                                    // durations are actually in hand.
                                    likedTracks = likedIds.mapNotNull(knownTracks::get),
                                    recentHistory = recentHistory,
                                    playing = snapshot.playing && snapshot.hasItem,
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
                                )
                                is BrowseState.Favourites -> FavouritesDesignScreen(
                                    state = current,
                                    activeId = snapshot.nowPlaying.trackId,
                                    onPlay = { shuffle -> playTrackList(current.tracks.filter { previewSettings.explicit || it.explicit != true }, shuffle) },
                                    onToggle = { track -> playTrack(track, current.tracks) },
                                    onRemove = { track -> activeSheet = DesignSheet.TrackActions(track) },
                                    explicitAllowed = previewSettings.explicit,
                                    onExplore = { presenter.showExplore() },
                                    onArtist = presenter::openArtist,
                                )
                                is BrowseState.Library -> LibraryDesignScreen(
                                    // Every other screen renders `state.error`; this one used to
                                    // receive nothing, so a failed library load showed a single
                                    // "Favourite tracks - 0 tracks" card and no explanation.
                                    busy = current.busy,
                                    error = current.error,
                                    items = libraryItems(current),
                                    filter = libraryFilter,
                                    query = libraryQuery,
                                    sort = librarySort,
                                    onFilter = { libraryFilter = it },
                                    onQuery = { libraryQuery = it },
                                    onSort = {
                                        librarySort = when (librarySort) {
                                            "A–Z" -> "Z–A"
                                            else -> "A–Z"
                                        }
                                    },
                                    // The gateway call existed and was tested; only the door was
                                    // missing, and it said "coming soon". Creating one reopens the
                                    // Playlists section, which is the app's own reload: the library
                                    // state is rebuilt from the gateway, so the new playlist is
                                    // there when the sheet closes.
                                    onCreate = {
                                        scope.launch {
                                            val created = presenter.createPlaylist("New playlist")
                                            if (created != null) {
                                                toast("Playlist created")
                                                presenter.showLibrary(LibrarySection.PLAYLISTS)
                                            } else {
                                                toast("Could not create the playlist")
                                            }
                                        }
                                    },
                                    onItem = ::openLibraryItem,
                                    likedCount = likedIds.size,
                                )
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
                                    likedIds = likedIds,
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
                                    onFavourite = { track ->
                                        track.id?.takeIf(String::isNotBlank)?.let { id ->
                                            setFavourite(id, id !in likedIds)
                                        }
                                    },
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
                    coverUrl = snapshot.nowPlaying.coverUrl,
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
                        is DesignSheet.QueueActions -> "Queue actions"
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
                                onAction = { handleTrackAction(sheet.track, it) },
                                reorder = if (page != null && index >= 0) page.reorder else null,
                                atFirst = index <= 0,
                                atLast = index < 0 || index >= pageTracks.lastIndex,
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
                        is DesignSheet.QueueActions -> TrosicQueueActionsContent(
                            onPlayNext = { actions?.jumpTo(sheet.item); activeSheet = null },
                            onMoveEarlier = { actions?.move(sheet.item, -1); activeSheet = null },
                            onMoveLater = { actions?.move(sheet.item, 1); activeSheet = null },
                            onRemove = { actions?.remove(sheet.item); activeSheet = null },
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
                        onOpenPlayerSettings = { playerSettingsOpen = true },
                        onSleepTimer = { activeSheet = DesignSheet.SleepTimer },
                    )
                }
                if (amllLyricsOpen && !settingsPage && !offlineAuthOpen) {
                    AmllLyricsScreen(
                        snapshot = snapshot,
                        actions = actions,
                        lookup = lyrics,
                        preferences = lyricsPreferences,
                        preview = previewSettings,
                        onPreview = ::savePreview,
                        onBack = { amllLyricsOpen = false },
                    )
                }
                if (!settingsPage && !amllLyricsOpen) TrosicToast(toastText, safeBottom, toastText.isNotBlank())
            }
        }
        if (replayStoryOpen && replayStory != null && !offlineMode && !signedOut && !settings.musicMode.isLocalOnly) {
            ReplayYearStoryScreen(
                story = replayStory,
                onClose = ::closeReplayYearStory,
                onShare = { story, card, complete -> startReplayShare(story, card, complete) },
                onPlayRecord = ::playReplayRecord,
                onPauseRecord = ::pauseReplayRecord,
                onResumeRecord = ::resumeReplayRecord,
                hapticsEnabled = previewSettings.haptics,
            )
        }
    }

    val canNavigateBack = replayStoryOpen || offlineMode || offlineLocalOpen || offlineDownloadsOpen || offlineAuthOpen ||
        amllLyricsOpen || playerSettingsOpen || playerOpen || queueOpen || activeSheet != null || settingsPage ||
        searchState != null || state is BrowseState.Detail || state is BrowseState.PublicGenrePage ||
        state is BrowseState.Channel || state is BrowseState.ShowPage || state is BrowseState.SectionPage
    BackHandler(enabled = canNavigateBack) {
        when {
            replayStoryOpen -> closeReplayYearStory()
            amllLyricsOpen -> amllLyricsOpen = false
            playerSettingsOpen -> playerSettingsOpen = false
            playerOpen -> { playerOpen = false; playerSettingsOpen = false }
            activeSheet != null -> activeSheet = null
            offlineLocalOpen || offlineDownloadsOpen -> {
                offlineLocalOpen = false
                offlineDownloadsOpen = false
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

/**
 * The equal-width chip width for the home filter row, §11.
 *
 * The row reads as one selector regardless of how many modes the server sent: each track is
 * (available − (n−1)·8) / n wide, where available is the content column (the window capped at
 * 440 dp) minus the page gutter on both sides. The chip's 5 dp target slack is vertical only
 * (TrosicChip pads top and bottom, never sideways), so it never enters this width. The 34/44
 * geometry is TrosicChip's own.
 *
 * This is a pure function so the layout claim can be asserted on the JVM: at the reference's
 * 390 dp window the content column is 354 dp, so four chips are (354 − 3·8) / 4 = 82.5 dp —
 * §11's own number. At 320 dp with four chips each is 66 dp.
 */
internal fun chipWidthFor(windowWidth: Dp, modesCount: Int): Dp {
    val homeContentWidth = minOf(windowWidth, HOME_CONTENT_MAX_WIDTH)
    val gutter = if (windowWidth <= 359.dp) HomeSpacing.gutterNarrow else HomeSpacing.gutter
    val availableWidth = homeContentWidth - gutter * 2
    val width = if (modesCount > 1) {
        (availableWidth - HomeSpacing.gridGap * (modesCount - 1)) / modesCount
    } else {
        availableWidth
    }
    return width.coerceAtLeast(0.dp)
}

/**
 * Whether a complete label fits inside one §11 equal-width track.
 *
 * The equal tracks are the reference's selector look, drawn for four short labels. The row's
 * real labels come from the server (Flow titles) plus the two account chips, and "Recently
 * played" is about 100 dp of Manrope at the chip's own style plus the pill's 32 dp of horizontal
 * padding - it cannot fit an 82.5 dp track. Forcing it in truncates the chip to "Recently
 * play…", which is a bug rather than a selector. So the row draws equal tracks only when every
 * label fits its share and falls back to content-width chips otherwise; the LazyRow still
 * scrolls if those ever exceed the column. The label width is measured with a TextMeasurer at
 * TrosicType.moodLabel and the current density and font scale, so the decision is the one a
 * device would make.
 */
internal fun chipLabelFits(trackWidth: Dp, labelWidth: Dp, horizontalPadding: Dp = Spacing.lg): Boolean =
    labelWidth + horizontalPadding * 2 <= trackWidth



@Composable
private fun HomeDesignScreen(
    mode: String,
    sections: List<HomePageSection>,
    favoriteArtists: List<Artist>,
    onOpenFavoriteArtists: () -> Unit,
    onMode: (String) -> Unit,
    onPlay: () -> Unit,
    onSeeAll: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenItem: (HomePageItem) -> Unit,
    /** See all for one feed row: it carries its own target, so it opens that row's real list. */
    onOpenSection: (HomePageSection) -> Unit,
    /**
     * The two account lists, as the objects the hero's figure is computed from.
     *
     * Count and duration are both derived from these in one place, so a figure can never pair a
     * count from one source with a duration from another.
     */
    likedTracks: List<Track> = emptyList(),
    recentHistory: List<RecentListen> = emptyList(),
    /** DZ4: the hero's DAILY MIX equaliser beats while music is playing. */
    playing: Boolean = false,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The chip row is the Flow configs Deezer actually offered, plus the two account lists that
    // really exist. "Workout" and "Chill" used to be invented labels on this row and played the
    // ordinary home feed; a chip now exists only if there is a config or a list behind it.
    val modes = homeModeLabels(sections)
    // One derived mode drives the chip highlight, the title, the stats line and the play button.
    // Resolving the fallback in four separate places is how the hero came to describe a different
    // mix than the one the Play button started.
    val activeMode = mode.takeIf { it.isNotBlank() } ?: modes.firstOrNull().orEmpty()
    // Counted from the lists themselves. A Flow batch is not loaded on this screen, so a Flow chip
    // shows no figure at all rather than the prototype's invented "60 tracks · 3h 12m".
    // Count and duration therefore always describe the same set - one object, one figure.
    val heroStats = when (activeMode) {
        FAVOURITES_MODE -> trackStats(likedTracks.size, likedTracks.sumOf { it.durationSeconds ?: 0 })
        RECENT_MODE -> trackStats(recentHistory.size, recentHistory.sumOf { it.durationSeconds })
        else -> null
    }
    // The same lookup the play button uses, so the title above the button and the audio under it
    // always describe the same Flow card.
    val heroFlowTitle = flowItemFor(sections, activeMode)?.let(::flowTitleOf)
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
    // The hero's fan, from the active mode's own items - the most personal covers on the screen.
    // A Flow chip usually has no loaded batch (it is fetched when played), so the Flow card's own
    // cover is added as the fallback; it is the one real cover that mix has. Nothing invented, and
    // if there is still nothing the hero draws its flat brand version.
    val heroItemCovers = when (activeMode) {
        FAVOURITES_MODE -> likedTracks.map { it.albumArt?.full }
        RECENT_MODE -> recentHistory.map { it.artworkUrl }
        else -> sections.asSequence()
            .flatMap { it.items.asSequence() }
            .filter { it.type == HomePageItemType.SMARTTRACKLIST || it.type == HomePageItemType.PLAYLIST }
            .map { it.imageUrl }
            .toList()
    }
    val heroFlowCover = if (activeMode != FAVOURITES_MODE && activeMode != RECENT_MODE) {
        flowItemFor(sections, activeMode)?.imageUrl
    } else {
        null
    }
    val heroCoverArt = heroCovers(heroItemCovers + listOfNotNull(heroFlowCover))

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
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
            // widthIn BEFORE fillMaxWidth, the order the search surface uses and for the reason
            // its comment gives: a fillMax modifier pins the width to the parent's, so a widthIn
            // after it has nothing left to cap. Written the other way round first - the cap did
            // nothing and a 900 dp window still drew a 900 dp Flow feature.
            Column(Modifier.widthIn(max = HOME_CONTENT_MAX_WIDTH).fillMaxWidth()) {
                HomeHero(activeMode, onPlay, stats = heroStats, flowTitle = heroFlowTitle, covers = heroCoverArt, playing = playing)
                // §6: the filter row follows the feature by 10 dp, measured to the *visible pill*.
                // The chip's 5 dp target slack is vertical only (TrosicChip pads top and bottom),
                // so the row's top padding is the gap minus that slack while its horizontal
                // padding is the plain gutter: the first pill's left edge sits on the page gutter
                // like every other section, which is the edge §6 insists on. Subtracting the
                // slack from the horizontal padding too was the first cut's bug: it started the
                // row 5 dp left of every other section and made the width 85 dp at 390 instead of
                // §11's 82.5.
                // §11: four equal-width tracks. Width per chip is the honest remainder after the
                // gaps — (content − (n−1)·8) / n — so the row reads as one selector regardless of
                // how many modes the server sent. TrosicChip fills its bounded slot, so the track
                // is the pill and the 34/44 geometry is TrosicChip's own (shipped in 1.10.34):
                // 34 dp visible pill, 44 dp target from the 5 dp vertical slack.
                //
                // The tracks are only equal-width when the real labels actually fit them. §11's
                // four tracks are drawn for short names; this row carries the server's Flow
                // titles plus "Favourites" and "Recently played", and the latter measures about
                // 100 dp in the chip's own type before its 32 dp of pill padding - two and a half
                // times an 82.5 dp track. Forcing it in truncates the chip the user needs to read,
                // so the row falls back to content-width chips when any label would not fit; the
                // LazyRow scrolls inherently then. Measured with the same TextStyle the chip
                // draws with, at the current density and font scale, so a large-font user gets
                // the scroll the C3 spec asks for rather than clipped text.
                //
                // C3: the row is a LazyRow, which already owns a horizontal scroll state — a
                // second Modifier.horizontalScroll() on it is not applicable (it takes its own
                // ScrollState and would fight the list's). With the equal-width formula the tracks
                // fill the column exactly when they fit, so at normal widths the row does not need
                // to scroll; it does so inherently if content ever exceeds the viewport.
                val textMeasurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val chipWidth = chipWidthFor(homeWindowWidth, modes.size)
                val equalTracks = remember(modes, chipWidth, density, textMeasurer) {
                    modes.all { label ->
                        val labelWidth = with(density) {
                            textMeasurer.measure(
                                label,
                                style = TrosicType.moodLabel,
                                maxLines = 1,
                                softWrap = false,
                            ).size.width.toDp()
                        }
                        chipLabelFits(chipWidth, labelWidth)
                    }
                }
                LazyRow(
                    modifier = Modifier.padding(top = HomeSpacing.featureToFilters - HomeSpacing.chipTargetPad),
                    contentPadding = PaddingValues(horizontal = gutter),
                    horizontalArrangement = Arrangement.spacedBy(HomeSpacing.gridGap),
                ) {
                    // Keyed by the label, not the slot. The modes come from the server, so when the
                    // set changes a positional key lets the selection flash on the wrong chip for a
                    // frame while Compose reuses the slot.
                    items(modes, key = { it }) { label ->
                        if (equalTracks) {
                            Box(modifier = Modifier.width(chipWidth)) {
                                TrosicChip(label, selected = label == activeMode) { onMode(label) }
                            }
                        } else {
                            TrosicChip(label, selected = label == activeMode) { onMode(label) }
                        }
                    }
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
                    RailPresentation.NUMBERED_ROWS -> RailNumberedRows(railItems, onOpenItem, onSearch)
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

/**
 * The Flow feature, per the approved handoff \u00a710.
 *
 * Replaces the earlier cover-wash hero. Three things changed and all three are the document's:
 *
 *  - the surface is a **flat charcoal** (`feature`), not a wash derived from the artwork. \u00a74
 *    forbids gradients on the page and says not to make text contrast depend on the artwork; a
 *    wash from the cover did exactly that, which is why the previous version needed
 *    `OnColourSurface` to rescue its ink.
 *  - the artwork is a **bounded stack of three covers** on the right, with the sizes \u00a710 gives,
 *    rather than a symmetric fan behind the text.
 *  - the text column is **reserved** at 138 dp and the copy breaks on two intentional lines, so no
 *    artwork can ever sit under a word.
 *
 * The section is still driven by real data: the covers are the active mode's own, and the title is
 * the mode's own name. Nothing here is hardcoded to match the reference's placeholder content.
 */
@Composable
private fun HomeHero(
    mode: String,
    onPlay: () -> Unit,
    stats: String? = null,
    flowTitle: String? = null,
    /** Real covers for the stack, most personal first. Empty means no artwork zone. */
    covers: List<String> = emptyList(),
    /** DZ4: whether the shared equaliser glyph next to DAILY MIX beats. */
    playing: Boolean = false,
) {
    // [mode] is already resolved to a real chip by the caller, so the feature never describes a
    // mode that is not in the row below it.
    val copy = homeModeCopy(mode = mode, stats = stats, flowTitle = flowTitle)
    val stack = flowCoversFor(heroCovers(covers).size)
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val gutter = if (windowWidth <= 359.dp) HomeSpacing.gutterNarrow else HomeSpacing.gutter

    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = HomeSpacing.headerToFeature),
    ) {
        // Captured here, at BoxWithConstraints scope. Reading `maxWidth` from inside the nested
        // `if (stack.isNotEmpty())` below is a different implicit receiver, and the compiler
        // rejects it - which is what CI reported the first time this was written.
        val featureWidth = maxWidth.value
        val sideBySide = flowFitsSideBySide(featureWidth)
        val featureHeight = if (sideBySide) FLOW_FEATURE_HEIGHT_DP.dp else 268.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(featureHeight)
                .clip(RoundedCornerShape(Radius.feature))
                .background(T.c.feature)
                .border(1.dp, T.c.featureLine, RoundedCornerShape(Radius.feature)),
        ) {
            Column(
                Modifier.fillMaxSize()
                    .padding(horizontal = HomeSpacing.featureHorizontal)
                    .padding(top = HomeSpacing.featureTop, bottom = HomeSpacing.featureBottom),
            ) {
                // The text band. A fixed width in the side-by-side arrangement so the artwork zone
                // next to it is guaranteed the space the stack needs; full width when stacked.
                Column(
                    Modifier.then(if (sideBySide) Modifier.width(FLOW_TEXT_COLUMN_DP.dp) else Modifier.fillMaxWidth()),
                ) {
                    Text("MADE FOR YOU", style = TrosicType.flowEyebrow, color = T.c.onFeatureMuted, maxLines = 1)
                    Text(
                        copy.title,
                        style = TrosicType.flowTitle,
                        color = T.c.onFeature,
                        modifier = Modifier.padding(top = HomeSpacing.headingToArt),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Two intentional lines, per §10 - "No text may run behind the artwork."
                    Text(
                        FLOW_SUPPORT_LINES[0],
                        style = TrosicType.flowCopy,
                        color = T.c.onFeature,
                        modifier = Modifier.padding(top = HomeSpacing.headingToArt),
                        maxLines = 1,
                    )
                    Text(FLOW_SUPPORT_LINES[1], style = TrosicType.flowCopy, color = T.c.onFeature, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                // Daily mix, bottom left: an equaliser glyph and a label, 6 dp apart.
                // DZ4: the glyph is the shared equaliser motif — still bars until something is
                // playing, beating while the transport is. It reports "music is playing", not
                // "this card is playing": the home feed does not carry the queue's track ids.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HomeSpacing.featureGlyphGap)) {
                    TrosicEqualizer(active = playing, heightDp = 16f, tint = T.c.brand)
                    Text("DAILY MIX", style = TrosicType.flowEyebrow, color = T.c.onFeatureMuted, maxLines = 1)
                    // Real figures when the app can compute them, in the slot that is already here.
                    // The previous hero showed nothing at all until a batch was loaded, and rather
                    // than lose that number this row carries it - still absent when it would be
                    // invented, which is the rule from 1.10.25.
                    copy.stats?.let { figure ->
                        Text("·", style = TrosicType.flowEyebrow, color = T.c.onFeatureMuted, maxLines = 1)
                        Text(figure, style = TrosicType.flowEyebrow, color = T.c.onFeatureMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // The artwork zone, right-aligned and vertically centred. Positioned in a Box so it can
            // be a sibling of the text column rather than a child of it - which is what stops the
            // text's padding from ever shifting the artwork.
            if (stack.isNotEmpty()) {
                val artZone = flowArtZone(featureWidth)
                val scale = flowCoverScale(artZone)
                Box(
                    Modifier
                        .align(if (sideBySide) Alignment.CenterEnd else Alignment.BottomEnd)
                        .padding(end = if (sideBySide) Spacing.md else Spacing.lg)
                        .width(artZone.dp)
                        .height((FLOW_FEATURE_HEIGHT_DP * scale).dp),
                ) {
                    stack.forEachIndexed { index, cover ->
                        val url = heroCovers(covers).getOrNull(index) ?: return@forEachIndexed
                        Box(
                            Modifier
                                // Anchored by right edge, so the front cover (largest inset) sits
                                // nearest the panel's centre and the back cover nearest its edge.
                                .align(Alignment.CenterEnd)
                                .padding(end = (cover.rightInsetDp * scale).dp)
                                .size(width = (cover.widthDp * scale).dp, height = (cover.heightDp * scale).dp)
                                .graphicsLayer { rotationZ = cover.rotationDegrees }
                                .clip(RoundedCornerShape(Radius.artwork))
                                .background(T.c.s3),
                        ) {
                            DesignCoverImage(url, Modifier.fillMaxSize(), fallback = {})
                        }
                    }
                }
            }

            // The one saturated control on the screen. 42 dp visible inside a 44 dp target, 12 dp
            // from the right and bottom edges, per §10.
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(HomeSpacing.featurePlayInset)
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressScale(.92f, onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(FLOW_PLAY_DISC_DP.dp).clip(CircleShape).background(T.c.brand),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon(
                        "play",
                        size = 20.dp,
                        tint = T.c.onBrand,
                        filled = true,
                        // "Give the button an accessible name such as `Play Flow`" (§10).
                        modifier = Modifier.offset(x = 1.dp),
                        contentDescription = "Play ${copy.title}",
                    )
                }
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
        modifier.heightIn(min = 72.dp).clip(RoundedCornerShape(Radius.card)).background(T.c.s1)
            .border(1.dp, T.c.line, RoundedCornerShape(Radius.card)).pressScale(.97f, onClick).padding(horizontal = Spacing.step14, vertical = 13.dp),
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
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val public = state.publicBrowse
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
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
                        PublicChartRow(track, track.position ?: index + 1, loading = track.id == resolvingId) { onPlayPublic(track) }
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
            .background(T.c.s1).border(1.dp, T.c.line, RoundedCornerShape(Radius.full)).pressScale(.97f, onClick)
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

@Composable
private fun PublicChartRow(track: DeezerPublicTrack, rank: Int, loading: Boolean, onClick: () -> Unit) {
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
private fun DesignErrorBanner(message: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.sm).clip(RoundedCornerShape(Radius.control)).background(T.c.s1).padding(Spacing.md)) {
        Text(message, style = TrosicType.settingSub, color = T.c.danger)
    }
}

private fun formatFans(fans: Int): String = java.text.NumberFormat.getIntegerInstance().format(fans) + " fans"

// ----------------------------------------------------------------------------- Library

@Composable
private fun LibraryDesignScreen(
    busy: Boolean,
    error: String?,
    items: List<DesignLibraryItem>,
    filter: String,
    query: String,
    sort: String,
    onFilter: (String) -> Unit,
    onQuery: (String) -> Unit,
    onSort: () -> Unit,
    onCreate: (() -> Unit)?,
    onItem: (DesignLibraryItem) -> Unit,
    likedCount: Int,
) {
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val visible = items.filter { item ->
        (filter == "All" || item.category == filter) &&
            (query.isBlank() || "${item.title} ${item.creator} ${item.note}".contains(query.trim(), ignoreCase = true))
    }.let { list ->
        // Only orderings the data can actually back. "Recently played" was a passthrough (it
        // returned the list unchanged) and "Recently added" was literally `reversed()`, so both
        // promised a chronology nothing supplies: DesignLibraryItem carries no timestamp, and only
        // the favourites list is ever loaded. A sort the app cannot compute is not offered.
        when (sort) {
            "A–Z" -> list.sortedBy { it.title.lowercase() }
            "Z–A" -> list.sortedByDescending { it.title.lowercase() }
            else -> list
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        if (busy && items.isEmpty()) item { LoadingInline() }
        item {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    // The tab loads LibrarySection.TRACKS; its content is the favourites list, so
                    // calling the page "Playlists" described something it has never shown.
                    Text("Library", style = TrosicType.pageTitle, color = T.c.t1)
                    Text(visible.size.toString(), style = TrosicType.libraryCount, color = T.c.t3, modifier = Modifier.padding(start = Spacing.sm))
                }
                if (onCreate != null) {
                    Box(Modifier.size(48.dp).clip(CircleShape).pressScale(.92f, onCreate), contentAlignment = Alignment.Center) {
                        TrosicIcon("plus", size = 20.dp, tint = T.c.t1, contentDescription = "New playlist")
                    }
                }
            }
        }
        error?.let { message -> item { DesignErrorBanner(message) } }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step14, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Row(
                    Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.s1).border(1.dp, T.c.line, RoundedCornerShape(Radius.full)).pressScale(.96f, onSort).padding(horizontal = Spacing.step10, vertical = Spacing.step6),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.step6),
                ) {
                    TrosicIcon(if (sort == "Z–A") "down" else "arrow-up", size = 13.dp, tint = T.c.t2)
                    Text(sort, style = TrosicType.sortButton, color = T.c.t2, maxLines = 1)
                }
                LibrarySearchField(query, onQuery, Modifier.weight(1f))
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(start = Spacing.xl, end = Spacing.xl, top = Spacing.xs, bottom = 0.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                // Only chips that can match something. The Library tab calls showLibrary(TRACKS),
                // and the presenter loads one section per call, so albums/artists/playlists are
                // always empty here and "Added"/"Other" could only ever show an empty grid. They
                // return with the loading fix, not before. Derived rather than hardcoded so the
                // two cannot drift again.
                itemsIndexed(items.map { it.category }.distinct().let { listOf("All") + it }) { index, label ->
                    TrosicChip(label, selected = label == filter) { onFilter(label) }
                }
            }
        }
        if (visible.isEmpty()) {
            item { Text("Nothing here yet.", style = TrosicType.emptyText, color = T.c.t3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.step48)) }
        } else {
            itemsIndexed(visible.chunked(2)) { rowIndex, row ->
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
                            visible.size,
                            Modifier.weight(1f),
                        ) { onItem(item) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(Spacing.lg))
            }
        }
    }
}

@Composable
private fun LibrarySearchField(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.heightIn(min = 38.dp).widthIn(max = 220.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.s1)
            .border(1.dp, T.c.line, RoundedCornerShape(Radius.full)).padding(horizontal = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        TrosicIcon("search", size = 16.dp, tint = T.c.t3)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search your library", style = TrosicType.searchHint, color = T.c.t3, maxLines = 1)
            // The editor owns what is typed; the caller only filters with it.
            //
            // This used to seed the field from `value`, and a `snapshotFlow` collector then
            // mirrored every edit back out as `onValue`. The seed is gone. What is left is the
            // outward half only, which is not a second owner of anything: it reports text the
            // field already has, and `value` is the caller's copy of the result, never an input
            // this field reads back.
            val state = rememberTextFieldState()
            LaunchedEffect(state) {
                snapshotFlow { state.text.toString() }.collect { if (it != value) onValue(it) }
            }
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TrosicType.searchHint.copy(color = T.c.t1),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LibraryCard(item: DesignLibraryItem, seed: Int, likedCount: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    BoxWithConstraints(modifier) {
        val cardWidth = maxWidth
        // A single click owner per card: the whole Column gets pressScale for non-editorial
        // cards. EDITORIAL cards are handled by TrosicCard's own onClick. No outer clickable
        // plus inner pressScale - that made tapping the artwork fire onItem twice.
        Column(
            Modifier.fillMaxWidth()
                .then(if (item.kind == DesignLibraryItem.Kind.EDITORIAL) Modifier else Modifier.pressScale(.97f, onClick))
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
                    val avatarSize = minOf(cardWidth, 112.dp)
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
                    onClick = onClick,
                )
            }
            if (item.kind != DesignLibraryItem.Kind.EDITORIAL) {
                Column(Modifier.fillMaxWidth().padding(top = 9.dp)) {
                    Text(item.title, style = TrosicType.libraryTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.creator, style = TrosicType.librarySub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val note = when (item.id) {
                        "favourite-tracks" -> "$likedCount ${if (likedCount == 1) "track" else "tracks"}"
                        else -> item.note
                    }
                    if (note.isNotEmpty()) Text(note, style = TrosicType.libraryNote, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Spacing.base))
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
    onRemove: (Track) -> Unit,
    explicitAllowed: Boolean,
    onExplore: () -> Unit,
    onArtist: (String) -> Unit,
) {
    val tracks = state.tracks.filter { explicitAllowed || it.explicit != true }
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.step18).clip(RoundedCornerShape(Radius.hero)).background(T.c.s1)
                    .border(1.dp, T.c.line, RoundedCornerShape(Radius.hero)).padding(Spacing.step18),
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
                    active = track.id == activeId,
                    removeAction = true,
                    coverUrl = track.albumArt?.full,
                    onArtist = track.artists.firstOrNull()?.id?.let { id -> { onArtist(id) } },
                    onClick = { onToggle(track) },
                    onMore = { onRemove(track) },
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
    likedIds: Set<String>,
    explicitAllowed: Boolean,
    onBack: () -> Unit,
    onPlay: (Boolean) -> Unit,
    onTrack: (Track) -> Unit,
    onAlbum: (String) -> Unit,
    onFavourite: (Track) -> Unit,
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
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + safeBottom),
    ) {
        item {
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
        item {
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
        state.error?.let { error -> item { DesignErrorBanner(error) } }
        if (state.busy && artist == null) item { LoadingInline() }
        if (artist != null) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(top = Spacing.lg, bottom = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.step10),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrosicButton("Play", icon = "play", solid = true, modifier = Modifier.weight(1f)) { onPlay(false) }
                    TrosicButton("Shuffle", icon = "shuffle", solid = false, modifier = Modifier.weight(1f)) { onPlay(true) }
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
                            .clip(RoundedCornerShape(Radius.control)).background(T.c.s1)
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
                        favourite = likedIds.contains(track.id),
                        onClick = { onTrack(track) },
                        onFavourite = { onFavourite(track) },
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

/** Popular artist track row: rank, cover, title and artist, favourite action, and duration. */
@Composable
internal fun ArtistPopularRow(
    index: Int,
    track: Track,
    active: Boolean,
    favourite: Boolean,
    onClick: () -> Unit,
    onFavourite: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (active) T.c.s1 else Color.Transparent)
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
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.step6),
        ) {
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
            // Keep the full-size hit target beside, not inside, the text column: its height must
            // not stretch the title line and create a false gap before the artist name.
            // Always render it so liking state never shifts the title or artist horizontally.
            Box(
                Modifier
                    .size(52.dp)
                    .pressScale(.88f, onFavourite),
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon(
                    "heart",
                    size = 13.dp,
                    tint = if (favourite) T.c.brand else T.c.t3,
                    filled = favourite,
                    contentDescription = if (favourite) "Remove from favourites" else "Add to favourites",
                )
            }
        }
        Text(track.durationString.orEmpty(), style = TrosicType.duration, color = T.c.t3, maxLines = 1)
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
            .background(if (selected) T.c.t1 else T.c.s1)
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

@Composable
private fun QueueScreen(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    knownTracks: Map<String, Track>,
    onClear: () -> Unit,
    onMore: (MediaItem) -> Unit,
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
                    TrosicTrackRow(
                        snapshot.nowPlaying.title,
                        snapshot.nowPlaying.subtitle.orEmpty(),
                        if (snapshot.durationMs > 0) formatClock(snapshot.durationMs / 1000L) else "",
                        active = true,
                        coverUrl = snapshot.nowPlaying.coverUrl,
                        onClick = { actions?.togglePlay() },
                        onMore = null,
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
                    onMore = { onMore(item) },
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
        Modifier.fillMaxSize().background(T.c.bg).padding(horizontal = Spacing.xxl),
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
            Modifier.padding(top = Spacing.step18).clip(RoundedCornerShape(Radius.full)).background(T.c.s1)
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
    // The text lives in the field's own TextFieldState: the value/onValueChange overload is
    // deprecated, and the new one owns the selection as well. The field is created empty and
    // `state.query` is only what the results are searched with - one direction, no seeding.
    val searchField = rememberTextFieldState()
    val query = state.query
    // One direction only: the field reports what was typed, and nothing writes back into it.
    //
    // The reverse direction used to re-seed the field from `state.query`, which made the user's
    // own keystroke bounce back into the editor they were typing in - and, like the sign-in
    // field, wrote into a state object the current composition had already snapshotted. The
    // seeding is gone; `state.query` still drives the search, it just no longer drives the field.
    LaunchedEffect(searchField) {
        snapshotFlow { searchField.text.toString() }.collect { if (it != query) onQuery(it) }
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
        Modifier.widthIn(max = contentWidth).fillMaxSize().background(T.c.bg)
            // safeDrawing, not statusBars: this is a full-screen surface, so it also has to clear a
            // display cutout - which is on a side in landscape, where status bars are zero.
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = Spacing.step10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
            Row(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.s1)
                    .border(1.dp, T.c.line2, RoundedCornerShape(Radius.full)).padding(horizontal = Spacing.lg),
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
                            .clip(RoundedCornerShape(Radius.full)).background(T.c.s1)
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
            .background(if (selected) T.c.t1 else T.c.s1)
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

@Composable
private fun HistorySheetContent(history: List<RecentListen>, onTrack: (String) -> Unit) {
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
            }
        }
    }
}
