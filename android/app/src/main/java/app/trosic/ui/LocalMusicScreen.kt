package app.trosic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.trosic.SealedStreamCache
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

private enum class LocalLibraryTab(val label: String) {
    TRACKS("Songs"), ALBUMS("Albums"), ARTISTS("Artists"), FOLDERS("Folders"), SAVED("Saved offline"),
}

/** Offline-first library screen. Device files and Deezer's sealed cache stay separate sources. */
@Composable
internal fun LocalMusicScreen(
    actions: PlayerActions?,
    onBack: () -> Unit,
    onConnectAccount: () -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(LocalMusicRepository.hasPermission(context)) }
    var loading by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var savedTracks by remember { mutableStateOf<List<SealedStreamCache.PinnedTrack>>(emptyList()) }
    var selectedTab by remember { mutableStateOf(LocalLibraryTab.TRACKS) }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = LocalMusicRepository.hasPermission(context)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            loading = true
            tracks = withContext(Dispatchers.IO) { LocalMusicRepository.scan(context) }
            loading = false
        } else {
            tracks = emptyList()
        }
    }
    LaunchedEffect(context) {
        savedTracks = withContext(Dispatchers.IO) {
            runCatching { SealedStreamCache.get(context).pinnedTracks() }.getOrDefault(emptyList())
        }
    }

    val groupedTracks = remember(tracks, selectedTab) {
        when (selectedTab) {
            LocalLibraryTab.ALBUMS -> tracks.filter { !it.album.isNullOrBlank() }.groupBy { it.album.orEmpty() }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            LocalLibraryTab.ARTISTS -> tracks.groupBy { it.artist }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            LocalLibraryTab.FOLDERS -> tracks.mapNotNull { track -> track.path?.substringBeforeLast('/')?.let { it to track } }
                .groupBy({ it.first }, { it.second }).toSortedMap(String.CASE_INSENSITIVE_ORDER)
            else -> emptyMap()
        }
    }
    val visibleTracks = remember(tracks, selectedTab, selectedGroup, query) {
        tracks.filter { track ->
            val inGroup = selectedGroup == null || when (selectedTab) {
                LocalLibraryTab.ALBUMS -> track.album.orEmpty() == selectedGroup
                LocalLibraryTab.ARTISTS -> track.artist == selectedGroup
                LocalLibraryTab.FOLDERS -> track.path?.substringBeforeLast('/') == selectedGroup
                else -> true
            }
            val needle = query.trim()
            inGroup && (needle.isEmpty() || listOf(track.title, track.artist, track.album.orEmpty())
                .any { it.contains(needle, ignoreCase = true) })
        }.let { filtered ->
            if (selectedTab == LocalLibraryTab.ALBUMS && selectedGroup != null) {
                filtered.sortedWith(compareBy<LocalTrack> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
            } else filtered
        }
    }

    Column(Modifier.fillMaxSize().background(T.c.bg).windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable { if (selectedGroup != null) selectedGroup = null else onBack() }
                .padding(horizontal = 12.dp, vertical = 8.dp), style = TrosicType.pageTitle, color = T.c.t1)
            Column(Modifier.weight(1f)) {
                Text(selectedGroup ?: "On this device", style = TrosicType.pageTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Local music works without Deezer or internet", style = TrosicType.settingSub, color = T.c.t3)
            }
            Text("Deezer", Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.full)).background(T.c.s1).clickable(onClick = onConnectAccount).padding(horizontal = 14.dp, vertical = 10.dp), style = TrosicType.chip, color = T.c.t1)
        }

        if (selectedGroup == null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(LocalLibraryTab.entries) { tab ->
                    val selected = tab == selectedTab
                    Text(
                        tab.label,
                        Modifier.clip(RoundedCornerShape(Radius.full))
                            .background(if (selected) T.c.brandFill else T.c.s1)
                            .clickable { selectedTab = tab; query = "" }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        style = TrosicType.chip,
                        color = if (selected) T.c.onBrand else T.c.t2,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        when {
            selectedTab == LocalLibraryTab.SAVED -> SavedOfflineTracks(
                tracks = savedTracks,
                actions = actions,
            )
            !hasPermission -> PermissionState { permissionRequest.launch(LocalMusicRepository.permission()) }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = T.c.brand)
            }
            tracks.isEmpty() -> EmptyLocalMusic()
            selectedGroup == null && selectedTab in setOf(LocalLibraryTab.ALBUMS, LocalLibraryTab.ARTISTS, LocalLibraryTab.FOLDERS) -> {
                val groups = groupedTracks.keys.toList()
                LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it }) { name ->
                        GroupRow(name, "${groupedTracks[name]?.size ?: 0} songs") { selectedGroup = name }
                    }
                }
            }
            else -> {
                if (selectedTab == LocalLibraryTab.TRACKS || selectedGroup != null) {
                    key(selectedTab, selectedGroup) {
                        QueryField(onValue = { query = it })
                    }
                    if (visibleTracks.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${visibleTracks.size} songs", Modifier.weight(1f), style = TrosicType.settingSub, color = T.c.t3)
                            Text("Play all", Modifier.clip(RoundedCornerShape(Radius.full)).background(T.c.brandFill).clickable {
                                actions?.playLocalQueue(visibleTracks, 0)
                            }.padding(horizontal = 16.dp, vertical = 10.dp), style = TrosicType.chip, color = T.c.onBrand)
                        }
                    }
                }
                if (visibleTracks.isEmpty()) {
                    EmptyLocalMusic()
                } else {
                    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(visibleTracks, key = { _, track -> track.uri }) { index, track ->
                            LocalTrackRow(track) { actions?.playLocalQueue(visibleTracks, index) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionState(onGrant: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your music stays on your device", style = TrosicType.detailTitle, color = T.c.t1)
        Spacer(Modifier.height(10.dp))
        Text("Allow audio access to find and play music already stored on this phone. Trosic does not upload these files.", style = TrosicType.heroDescription, color = T.c.t2)
        Spacer(Modifier.height(20.dp))
        Text("Allow access", Modifier.clip(RoundedCornerShape(Radius.full)).background(T.c.brandFill).clickable(onClick = onGrant).padding(horizontal = 24.dp, vertical = 14.dp), style = TrosicType.solidButton, color = T.c.onBrand)
    }
}

@Composable
private fun EmptyLocalMusic() {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No local music found", style = TrosicType.detailTitle, color = T.c.t1)
            Spacer(Modifier.height(8.dp))
            Text("Add audio files to your device, then reopen this library.", style = TrosicType.heroDescription, color = T.c.t2)
        }
    }
}

@Composable
private fun EmptySavedOffline() {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nothing saved for offline playback", style = TrosicType.detailTitle, color = T.c.t1)
            Spacer(Modifier.height(8.dp))
            Text("Pinned Deezer tracks will appear here. Your device music is in the Songs tab.", style = TrosicType.heroDescription, color = T.c.t2)
        }
    }
}

@Composable
private fun GroupRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(T.c.s1).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TrosicType.rowSub, color = T.c.t3)
        }
        Text("›", style = TrosicType.pageTitle, color = T.c.t3)
    }
}

@Composable
private fun LocalTrackRow(track: LocalTrack, onPlay: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).clickable(onClick = onPlay).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = track.artworkUri.toUri(),
            contentDescription = null,
            modifier = Modifier.size(50.dp).clip(RoundedCornerShape(Radius.album)).background(T.c.s2),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(track.artist, track.album).joinToString(" · "), style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatLocalDuration(track.durationMs), style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun QueryField(onValue: (String) -> Unit) {
    val queryState = rememberTextFieldState()
    LaunchedEffect(queryState) {
        snapshotFlow { queryState.text.toString() }.collect(onValue)
    }
    BasicTextField(
        state = queryState,
        lineLimits = TextFieldLineLimits.SingleLine,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.full)).background(T.c.s1).padding(horizontal = 16.dp, vertical = 12.dp),
        textStyle = TrosicType.searchBody.copy(color = T.c.t1),
        decorator = { inner -> Box { if (queryState.text.isEmpty()) Text("Search this device", style = TrosicType.searchHint, color = T.c.t3); inner() } },
    )
}

@Composable
private fun SavedOfflineTracks(
    tracks: List<SealedStreamCache.PinnedTrack>,
    actions: PlayerActions?,
) {
    if (tracks.isEmpty()) return EmptySavedOffline()
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tracks, key = { it.id }) { track ->
            GroupRow(track.title, "${track.artist} · ${track.fileSize / (1024 * 1024)} MB · saved in Trosic") {
                actions?.playOffline(track)
            }
        }
    }
}

private fun formatLocalDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1_000L
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
