package app.trosic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.trosic.R
import app.trosic.SealedStreamCache
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

private val Midnight = Color(0xFF0C1F3F)
private val Slate = Color(0xFFE9EDF3)

/** The signed-out home/library and the local detail page share one offline navigation shell. */
@Composable
internal fun BoxScope.OfflineExperienceScreen(
    localOnly: Boolean,
    localFavouriteUris: Set<String>,
    onToggleLocalFavourite: (String) -> Unit,
    selectedTab: Int,
    localMusicOpen: Boolean,
    downloadsOpen: Boolean,
    localInitialTab: Int = 0,
    signedIn: Boolean,
    actions: PlayerActions?,
    recentHistory: List<RecentListen>,
    replayHistory: List<ReplayListen>,
    replayStory: ReplayYearStory?,
    replayOpen: Boolean,
    onOpenReplay: () -> Unit,
    onCloseReplay: () -> Unit,
    onShareReplayCard: (ReplayYearStory, ReplayYearSlide) -> Unit,
    onPlayReplayRecord: (ReplayListen?) -> Unit,
    onTabSelect: (Int) -> Unit,
    onOpenLocalMusic: () -> Unit,
    onOpenLocalPlaylists: () -> Unit,
    onOpenDownloads: () -> Unit,
    onConnectDeezer: () -> Unit,
    onSettings: () -> Unit,
    onPlayLocal: (List<LocalTrack>, Int) -> Unit,
    onPlayDeezerOffline: (SealedStreamCache.PinnedTrack) -> Unit,
    onBackFromLocal: () -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(LocalMusicRepository.hasPermission(context)) }
    var tracks by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var savedTracks by remember { mutableStateOf<List<SealedStreamCache.PinnedTrack>>(emptyList()) }
    var permissionBusy by remember { mutableStateOf(false) }
    var selectedTrack by remember { mutableStateOf<LocalTrack?>(null) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var playlists by remember { mutableStateOf(DevicePlaylistStore(context).read()) }
    var playlistRevision by remember { mutableStateOf(0) }
    val playlistStore = remember(context) { DevicePlaylistStore(context) }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted && LocalMusicRepository.hasPermission(context)
    }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) {
            tracks = emptyList()
            return@LaunchedEffect
        }
        permissionBusy = true
        tracks = withContext(Dispatchers.IO) { LocalMusicRepository.scan(context) }
        permissionBusy = false
    }
    LaunchedEffect(context, localOnly) {
        savedTracks = if (localOnly) emptyList() else withContext(Dispatchers.IO) {
            runCatching { SealedStreamCache.get(context).pinnedTracks() }.getOrDefault(emptyList())
        }
    }

    val localTrackUris = remember(tracks) { tracks.mapTo(mutableSetOf()) { it.uri } }
    val localRecentHistory = remember(recentHistory, localTrackUris) {
        recentHistory.filter { it.id in localTrackUris }
    }
    val localReplayHistory = remember(replayHistory, localTrackUris) {
        replayHistory.filter { it.trackId in localTrackUris }
    }
    val activeReplayStory = remember(replayStory, localReplayHistory, localOnly) {
        if (localOnly) replayStory?.year?.let { replayYearStory(localReplayHistory, it) } else replayStory
    }
    val localFavouriteTracks = remember(tracks, localFavouriteUris) {
        tracks.filter { it.uri in localFavouriteUris }
    }
    val localTab = if (localMusicOpen || downloadsOpen) 2 else selectedTab
    Box(Modifier.fillMaxSize().background(T.c.bg)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    localMusicOpen -> LocalMusicScreen(
                        tracks = tracks,
                        signedIn = signedIn,
                        onConnectDeezer = onConnectDeezer,
                        hasPermission = hasPermission,
                        initialTab = localInitialTab,
                        playlistRevision = playlistRevision,
                        onBack = onBackFromLocal,
                        onSettings = onSettings,
                        onRequestPermission = { permissionRequest.launch(LocalMusicRepository.permission()) },
                        onTrackPlay = onPlayLocal,
                        onTrackActions = { selectedTrack = it; playlists = playlistStore.read(); showPlaylistPicker = false },
                    )
                    downloadsOpen && !localOnly -> DeezerDownloadsPage(
                        tracks = savedTracks,
                        onBack = onBackFromLocal,
                        onLocalMusic = onOpenLocalMusic,
                        onPlay = onPlayDeezerOffline,
                    )
                    localOnly && selectedTab == 1 -> LocalExplorePage(
                        tracks = tracks,
                        hasPermission = hasPermission,
                        loading = permissionBusy,
                        localFavouriteUris = localFavouriteUris,
                        onSettings = onSettings,
                        onRequestPermission = { permissionRequest.launch(LocalMusicRepository.permission()) },
                        onOpenLocalMusic = onOpenLocalMusic,
                        onPlayLocal = onPlayLocal,
                        onToggleFavourite = onToggleLocalFavourite,
                    )
                    localOnly && selectedTab == 3 -> LocalFavouritesPage(
                        tracks = localFavouriteTracks,
                        hasPermission = hasPermission,
                        loading = permissionBusy,
                        onSettings = onSettings,
                        onOpenLocalMusic = onOpenLocalMusic,
                        onPlayLocal = onPlayLocal,
                        onToggleFavourite = onToggleLocalFavourite,
                    )
                    selectedTab == 0 -> OfflineHomePage(
                        localOnly = localOnly,
                        signedIn = signedIn,
                        tracks = tracks,
                        recentHistory = if (localOnly) localRecentHistory else recentHistory,
                        replayHistory = if (localOnly) localReplayHistory else replayHistory,
                        replayYear = activeReplayStory?.year,
                        onOpenReplay = onOpenReplay,
                        hasPermission = hasPermission,
                        loading = permissionBusy,
                        onRequestPermission = { permissionRequest.launch(LocalMusicRepository.permission()) },
                        onConnectDeezer = onConnectDeezer,
                        onSettings = onSettings,
                        onLocal = onOpenLocalMusic,
                        onDownloads = onOpenDownloads,
                        onPlayLocal = onPlayLocal,
                    )
                    selectedTab == 2 -> OfflineLibraryPage(
                        localOnly = localOnly,
                        signedIn = signedIn,
                        tracks = tracks,
                        history = if (localOnly) localRecentHistory else recentHistory,
                        onSettings = onSettings,
                        onConnectDeezer = onConnectDeezer,
                        onLocal = onOpenLocalMusic,
                        onDownloads = onOpenDownloads,
                        onPlaylists = onOpenLocalPlaylists,
                    )
                    selectedTab == 1 -> OfflinePlaceholderPage(
                        title = "Explore",
                        description = "Connect Deezer to explore music. Your device music is always available in Library.",
                        action = "Local music",
                        onAction = onOpenLocalMusic,
                    )
                    else -> OfflinePlaceholderPage(
                        title = "Favourites",
                        description = "Your Deezer favourites appear after you connect an account.",
                        action = if (signedIn) "Open Deezer library" else "Connect Deezer",
                        onAction = if (signedIn) onOpenDownloads else onConnectDeezer,
                    )
                }
            }
            TrosicTabBar(localTab) { index ->
                if (localMusicOpen || downloadsOpen) onBackFromLocal()
                onTabSelect(index)
            }
        }

        TrosicBottomSheet(
            visible = selectedTrack != null,
            title = if (showPlaylistPicker) "Add to playlist" else selectedTrack?.title,
            onDismiss = { selectedTrack = null; showPlaylistPicker = false },
        ) {
            val track = selectedTrack
            if (showPlaylistPicker) {
                if (playlists.isEmpty()) {
                    Text("Create a device playlist from the Playlists tab first.", Modifier.padding(20.dp), style = TrosicType.heroDescription, color = T.c.t2)
                } else {
                    playlists.forEach { playlist ->
                        SheetActionRow("list", playlist.name, "${playlist.trackUris.size} songs") {
                            track?.let { playlistStore.addTrack(playlist.id, it.uri) }
                            playlists = playlistStore.read()
                            playlistRevision++
                            selectedTrack = null
                            showPlaylistPicker = false
                        }
                    }
                }
            } else if (track != null) {
                val isFavourite = track.uri in localFavouriteUris
                SheetActionRow(
                    "heart",
                    if (isFavourite) "Remove from Favorites" else "Add to Favorites",
                    "Saved only on this device",
                ) {
                    onToggleLocalFavourite(track.uri)
                    selectedTrack = null
                }
                SheetActionRow("play", "Play", "Start this local track") {
                    onPlayLocal(listOf(track), 0)
                    selectedTrack = null
                }
                SheetActionRow("next", "Play next", "Add after the current track") {
                    actions?.enqueue(localMediaItemFor(track), playNext = true)
                    selectedTrack = null
                }
                SheetActionRow("queue", "Add to queue", "Add to the end of the queue") {
                    actions?.enqueue(localMediaItemFor(track), playNext = false)
                    selectedTrack = null
                }
                SheetActionRow("list", "Add to playlist", "Save in a device playlist") {
                    playlists = playlistStore.read()
                    showPlaylistPicker = true
                }
            }
        }
        if (replayOpen && activeReplayStory != null) {
            ReplayYearStoryScreen(
                story = activeReplayStory,
                onClose = onCloseReplay,
                onShare = onShareReplayCard,
                onPlayRecord = onPlayReplayRecord,
            )
        }
    }
}

@Composable
private fun OfflineHomePage(
    localOnly: Boolean,
    signedIn: Boolean,
    tracks: List<LocalTrack>,
    recentHistory: List<RecentListen>,
    replayHistory: List<ReplayListen>,
    hasPermission: Boolean,
    loading: Boolean,
    onRequestPermission: () -> Unit,
    onConnectDeezer: () -> Unit,
    onSettings: () -> Unit,
    onLocal: () -> Unit,
    onDownloads: () -> Unit,
    replayYear: Int?,
    onOpenReplay: () -> Unit,
    onPlayLocal: (List<LocalTrack>, Int) -> Unit,
) {
    val replay = replayHistory.sortedByDescending { it.playedAtEpochMs }
    val mostPlayedIds = replay.groupingBy { it.trackId }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key }.toSet()
    val recentlyAdded = tracks.sortedByDescending { it.dateAddedSeconds }
    val recentLocal = recentHistory.firstOrNull { listen -> tracks.any { it.uri == listen.id } }
    val recentIndex = tracks.indexOfFirst { it.uri == recentLocal?.id }.takeIf { it >= 0 }
    val homeListState = rememberLazyListState()
    LazyColumn(
        state = homeListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 12.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(painterResource(R.drawable.trosic_brand_icon), null, Modifier.size(42.dp).clip(RoundedCornerShape(Radius.control)))
                    Text("Trosic", Modifier.padding(start = 10.dp), style = TrosicType.pageTitle, color = Midnight)
                    Spacer(Modifier.weight(1f))
                    ProfileButton(onSettings)
                }
                if (replayYear != null || localOnly) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (replayYear != null) ReplayYearButton(replayYear, onOpenReplay)
                        if (localOnly) {
                            Text(
                                "LOCAL MUSIC",
                                Modifier.clip(CircleShape).background(Color(0xFF176E7A)).padding(horizontal = 12.dp, vertical = Spacing.step6),
                                style = TrosicType.chip,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
        if (!signedIn) {
            item { DeezerConnectCard(onConnectDeezer) }
        }
        item {
            Text(
                if (localOnly) "Your local collection" else "On Your Device",
                Modifier.padding(start = 18.dp, top = 26.dp, bottom = 12.dp),
                style = TrosicType.detailTitle,
                color = T.c.t1,
            )
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.step18),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    OfflineFeatureCard(
                        title = "Recently Played",
                        subtitle = if (recentLocal == null) "Pick up where you left off" else "${recentLocal.title} · ${recentLocal.artist}",
                        icon = "clock",
                        gradient = listOf(Midnight, Color(0xFF11ADD8)),
                        secondaryIcon = "music",
                        onClick = {
                            if (recentIndex != null) onPlayLocal(tracks, recentIndex) else onLocal()
                        },
                    )
                }
                item {
                    OfflineFeatureCard(
                        title = "Local Shuffle",
                        subtitle = if (tracks.isEmpty()) "Play all device tracks" else "Shuffle ${tracks.size} device tracks",
                        icon = "shuffle",
                        gradient = listOf(Color(0xFF361477), Color(0xFF078D9A)),
                        onClick = { if (tracks.isNotEmpty()) onPlayLocal(tracks.shuffled(), 0) else onLocal() },
                    )
                }
                item {
                    OfflineFeatureCard(
                        "Most Played",
                        if (mostPlayedIds.isEmpty()) "Your listening history" else "${mostPlayedIds.size} favorites from your plays",
                        "heart_pulse", listOf(Midnight, Color(0xFF2C5383)),
                        onClick = {
                            val mostPlayed = tracks.filter { it.uri in mostPlayedIds }
                            if (mostPlayed.isNotEmpty()) onPlayLocal(mostPlayed, 0) else onLocal()
                        },
                    )
                }
                item {
                    OfflineFeatureCard(
                        "Recently Added",
                        if (recentlyAdded.isEmpty()) "New music on this phone" else "${recentlyAdded.first().title} · ${recentlyAdded.first().artist}",
                        "disc", listOf(Color(0xFF18244C), Color(0xFF168CA6)),
                        onClick = { if (recentlyAdded.isNotEmpty()) onPlayLocal(recentlyAdded, 0) else onLocal() },
                    )
                }
                if (!localOnly) item {
                    OfflineFeatureCard("Downloads", "Deezer offline saves", "download", listOf(Color(0xFF23174D), Color(0xFF337594)), onClick = onDownloads)
                }
                item {
                    OfflineFeatureCard("Folders", "Browse device music", "folder", listOf(Color(0xFF13243C), Color(0xFF1C718C)), onClick = onLocal)
                }
            }
        }
        if (loading) item {
            Row(Modifier.fillMaxWidth().padding(22.dp), horizontalArrangement = Arrangement.Center) {
                androidx.compose.material3.CircularProgressIndicator(color = T.c.brand)
            }
        }
        if (localOnly && !hasPermission && !loading) item {
            LocalModeEmptyState(
                title = "Allow audio access",
                description = "Trosic needs audio access to show music stored on this device.",
                action = "Allow audio access",
                onAction = onRequestPermission,
            )
        } else if (localOnly && tracks.isEmpty() && !loading) item {
            LocalModeEmptyState(
                title = "No local music yet",
                description = "Audio files on this device will appear here when available.",
                action = "Open Local Music",
                onAction = onLocal,
            )
        } else if (tracks.isEmpty() && !loading) item {
            Text("Allow audio access in Local music to discover songs on this device.", Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp), style = TrosicType.settingSub, color = T.c.t3, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun DeezerConnectCard(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp).clip(RoundedCornerShape(Radius.hero))) {
        AnimatedWelcomeGradient(Modifier.matchParentSize(), motion = LocalReduceMotion.current.not())
        Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
            Text("Sign in to Deezer", style = TrosicType.detailTitle, color = Color.White)
            Row(
                Modifier.padding(top = 14.dp).clip(CircleShape).background(Color.White).clickable(onClick = onClick)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrosicIcon("music", size = 20.dp, tint = Color(0xFFCB7A22))
                Text("Connect Deezer", Modifier.padding(start = 8.dp), style = TrosicType.solidButton, color = Color.Black)
            }
        }
    }
}

@Composable
private fun OfflineFeatureCard(
    title: String,
    subtitle: String,
    icon: String,
    gradient: List<Color>,
    secondaryIcon: String? = null,
    onClick: () -> Unit,
) {
    Column(
        Modifier.width(184.dp).height(198.dp).clip(RoundedCornerShape(Radius.hero))
            .background(Brush.linearGradient(gradient)).clickable(onClick = onClick).padding(Spacing.step18),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            secondaryIcon?.let { TrosicIcon(it, size = 23.dp, tint = Color.White) }
            TrosicIcon(icon, Modifier.padding(start = if (secondaryIcon == null) 0.dp else 14.dp), size = 24.dp, tint = Color.White)
        }
        Spacer(Modifier.weight(1f))
        Text(title, style = TrosicType.detailTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle, Modifier.padding(top = 4.dp), style = TrosicType.heroDescription, color = Color.White.copy(alpha = .78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OfflineLibraryPage(
    localOnly: Boolean,
    signedIn: Boolean,
    tracks: List<LocalTrack>,
    history: List<RecentListen>,
    onSettings: () -> Unit,
    onConnectDeezer: () -> Unit,
    onLocal: () -> Unit,
    onDownloads: () -> Unit,
    onPlaylists: () -> Unit,
) {
    val minutes = history.sumOf { it.durationSeconds.coerceAtLeast(0) } / 60
    val topListen = history.firstOrNull()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 14.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Library", Modifier.weight(1f), style = TrosicType.pageTitleHero, color = T.c.t1)
                RoundTool("clock", "Listening history", onClick = onLocal)
                RoundTool("user", "Settings", onClick = onSettings)
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(start = 18.dp, end = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    ListeningStatsCard(
                        metric = minutes.toString(), label = "MINUTES LISTENED",
                        top = "YOUR LISTENING EXPERIENCE", plays = "${history.size} plays · All time",
                    )
                }
                item {
                    ListeningStatsCard(
                        metric = topListen?.title ?: "—", label = "TOP SONG",
                        top = "YOUR LISTENING EXPERIENCE", plays = "${history.size} plays · All time",
                    )
                }
                item {
                    ListeningStatsCard(
                        metric = topListen?.artist ?: "—", label = "TOP ARTIST",
                        top = "YOUR LISTENING EXPERIENCE", plays = "${history.size} plays · All time",
                    )
                }
            }
        }
        if (!localOnly) item { OfflineLibraryRow("download", "Downloads", "Deezer offline saves", onDownloads) }
        item { OfflineLibraryRow("folder", "Local music", "${tracks.size} audio files on this device", onLocal) }
        item {
            Text(
                if (localOnly) "Playlists on this device" else "Playlists",
                Modifier.padding(start = 20.dp, top = 22.dp, bottom = 10.dp),
                style = TrosicType.sectionTitle,
                color = T.c.t1,
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LibraryTile("＋", "New playlist", Modifier.weight(1f), onClick = onPlaylists)
                if (!localOnly) {
                    LibraryTile("♥♪", if (signedIn) "Deezer playlists" else "Connect to Deezer", Modifier.weight(1f), onClick = if (signedIn) onPlaylists else onConnectDeezer)
                }
            }
        }
    }
}

@Composable
private fun ListeningStatsCard(metric: String, label: String, top: String, plays: String) {
    Column(
        Modifier.width(318.dp).height(170.dp).clip(RoundedCornerShape(Radius.hero))
            .background(Brush.linearGradient(listOf(Color(0xFF101A36), Color(0xFF082F45))))
            .border(1.dp, Color(0xFF38BDE3).copy(alpha = .75f), RoundedCornerShape(Radius.hero))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(top, Modifier.weight(1f), style = TrosicType.settingSub, color = Color.White.copy(alpha = .72f), maxLines = 1)
            TrosicIcon("music", size = 21.dp, tint = Color.White)
        }
        Text(metric, Modifier.padding(top = 10.dp), style = TrosicType.pageTitleHero, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = TrosicType.settingSub, color = Color.White.copy(alpha = .75f))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("TROSIC LISTENER", style = TrosicType.chip, color = Color.White)
                Text(plays, style = TrosicType.settingSub, color = Color.White.copy(alpha = .75f), maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("MEMBER SINCE", style = TrosicType.chip, color = Color.White.copy(alpha = .66f))
                val now = Calendar.getInstance()
                Text("${now.get(Calendar.MONTH) + 1}/${now.get(Calendar.YEAR) % 100}", style = TrosicType.settingSub, color = Color.White)
            }
        }
    }
}

@Composable
private fun OfflineLibraryRow(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 58.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrosicIcon(icon, size = 22.dp, tint = T.c.t1)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1)
            Text(subtitle, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TrosicIcon("right", size = 17.dp, tint = T.c.t3)
    }
}

@Composable
private fun LibraryTile(label: String, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(122.dp).clip(RoundedCornerShape(Radius.card)).background(Slate).clickable(onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = TrosicType.pageTitleHero, color = Midnight)
        Text(title, style = TrosicType.rowTitle, color = T.c.t1, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun LocalExplorePage(
    tracks: List<LocalTrack>,
    hasPermission: Boolean,
    loading: Boolean,
    localFavouriteUris: Set<String>,
    onSettings: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onPlayLocal: (List<LocalTrack>, Int) -> Unit,
    onToggleFavourite: (String) -> Unit,
) {
    val recentlyAdded = remember(tracks) { tracks.sortedByDescending { it.dateAddedSeconds } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 14.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Explore", style = TrosicType.pageTitleHero, color = T.c.t1)
                    Text("Discover music on this device", style = TrosicType.settingSub, color = T.c.t3)
                }
                RoundTool("user", "Settings", onSettings)
            }
        }
        when {
            !hasPermission -> item {
                LocalModeEmptyState(
                    title = "Allow audio access",
                    description = "Trosic needs audio access to explore music stored on this device.",
                    action = "Allow audio access",
                    onAction = onRequestPermission,
                )
            }
            loading -> item {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    androidx.compose.material3.CircularProgressIndicator(color = T.c.brand)
                }
            }
            recentlyAdded.isEmpty() -> item {
                LocalModeEmptyState(
                    title = "No local music yet",
                    description = "Audio files on this device will appear here when available.",
                    action = "Open Local Music",
                    onAction = onOpenLocalMusic,
                )
            }
            else -> {
                item {
                    Text(
                        "Recently added",
                        Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                        style = TrosicType.sectionTitle,
                        color = T.c.t1,
                    )
                }
                itemsIndexed(recentlyAdded.take(30), key = { _, track -> track.uri }) { index, track ->
                    LocalModeTrackRow(
                        track = track,
                        favourite = track.uri in localFavouriteUris,
                        onPlay = { onPlayLocal(recentlyAdded, index) },
                        onToggleFavourite = { onToggleFavourite(track.uri) },
                    )
                }
                item {
                    OfflineLibraryRow(
                        "folder",
                        "Browse all local music",
                        "${tracks.size} tracks on this device",
                        onOpenLocalMusic,
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalFavouritesPage(
    tracks: List<LocalTrack>,
    hasPermission: Boolean,
    loading: Boolean,
    onSettings: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onPlayLocal: (List<LocalTrack>, Int) -> Unit,
    onToggleFavourite: (String) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 14.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Favorites", style = TrosicType.pageTitleHero, color = T.c.t1)
                    Text("Tracks you favorited on this device", style = TrosicType.settingSub, color = T.c.t3)
                }
                RoundTool("user", "Settings", onSettings)
            }
        }
        when {
            !hasPermission -> item {
                LocalModeEmptyState(
                    title = "Allow audio access",
                    description = "Your local favorites are stored on this device. Allow audio access to play them.",
                    action = "Open Local Music",
                    onAction = onOpenLocalMusic,
                )
            }
            loading -> item {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    androidx.compose.material3.CircularProgressIndicator(color = T.c.brand)
                }
            }
            tracks.isEmpty() -> item {
                LocalModeEmptyState(
                    title = "No local favorites yet",
                    description = "Tap the heart beside a local track to save it here. This list is separate from Deezer favorites.",
                    action = "Browse local music",
                    onAction = onOpenLocalMusic,
                )
            }
            else -> itemsIndexed(tracks, key = { _, track -> track.uri }) { index, track ->
                LocalModeTrackRow(
                    track = track,
                    favourite = true,
                    onPlay = { onPlayLocal(tracks, index) },
                    onToggleFavourite = { onToggleFavourite(track.uri) },
                )
            }
        }
    }
}

@Composable
private fun LocalModeTrackRow(
    track: LocalTrack,
    favourite: Boolean,
    onPlay: () -> Unit,
    onToggleFavourite: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = Spacing.base),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(Radius.small)).background(T.c.s2),
            contentAlignment = Alignment.Center,
        ) {
            TrosicIcon("music", size = 20.dp, tint = T.c.t3)
            AsyncImage(model = track.artworkUri.toUri(), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(start = Spacing.step10)) {
            Text(track.title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onToggleFavourite),
            contentAlignment = Alignment.Center,
        ) {
            TrosicIcon(
                "heart",
                size = 19.dp,
                tint = if (favourite) T.c.brand else T.c.t3,
                filled = favourite,
                contentDescription = if (favourite) "Remove ${track.title} from local favorites" else "Add ${track.title} to local favorites",
            )
        }
    }
}

@Composable
private fun LocalModeEmptyState(
    title: String,
    description: String,
    action: String,
    onAction: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        TrosicIcon("music", size = 32.dp, tint = T.c.t3)
        Text(title, style = TrosicType.sectionTitle, color = T.c.t1, textAlign = TextAlign.Center)
        Text(description, style = TrosicType.settingSub, color = T.c.t2, textAlign = TextAlign.Center)
        Text(
            action,
            Modifier.padding(top = Spacing.xs).clip(CircleShape).background(T.c.s1)
                .clickable(onClick = onAction).padding(horizontal = 18.dp, vertical = 11.dp),
            style = TrosicType.chip,
            color = T.c.t1,
        )
    }
}

@Composable
private fun OfflinePlaceholderPage(title: String, description: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = TrosicType.pageTitleHero, color = T.c.t1)
        Text(description, Modifier.padding(top = 12.dp), style = TrosicType.heroDescription, color = T.c.t2, textAlign = TextAlign.Center)
        Text(action, Modifier.padding(top = 22.dp).clip(CircleShape).background(T.c.brand).clickable(onClick = onAction).padding(horizontal = 22.dp, vertical = Spacing.step14), style = TrosicType.solidButton, color = T.c.onBrand)
    }
}

@Composable
private fun DeezerDownloadsPage(
    tracks: List<SealedStreamCache.PinnedTrack>,
    onBack: () -> Unit,
    onLocalMusic: () -> Unit,
    onPlay: (SealedStreamCache.PinnedTrack) -> Unit,
) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundTool("back", "Back", onBack)
            Text("Deezer downloads", Modifier.padding(start = 12.dp), style = TrosicType.pageTitle, color = T.c.t1)
        }
        if (tracks.isEmpty()) {
            OfflinePlaceholderPage("No Deezer downloads", "Saved Deezer streams are separate from the music files stored on this device.", "Local music", onLocalMusic)
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = LocalBottomInset.current + 12.dp)) {
                items(tracks, key = { it.id }) { track ->
                    OfflineLibraryRow("download", track.title, "${track.artist} · saved in Trosic", { onPlay(track) })
                }
            }
        }
    }
}

@Composable
private fun RoundTool(icon: String, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        TrosicIcon(icon, size = 20.dp, tint = T.c.t1, contentDescription = label)
    }
}

@Composable
private fun ProfileButton(onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(T.c.s1).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        TrosicIcon("user", size = 20.dp, tint = T.c.t2, contentDescription = "Settings")
    }
}

@Composable
private fun SheetActionRow(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrosicIcon(icon, size = 20.dp, tint = T.c.t1)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1)
            Text(subtitle, style = TrosicType.rowSub, color = T.c.t3)
        }
    }
}
