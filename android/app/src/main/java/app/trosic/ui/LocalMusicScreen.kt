package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.collect

private enum class LocalLibraryTab(val label: String) {
    SONGS("Songs"), ARTISTS("Artists"), ALBUMS("Albums"), PLAYLISTS("Playlists"),
}

/**
 * Device-library page following the supplied Trosic mockup, with the same grouped local-media
 * behavior as BitChord. Deezer's pinned stream files enter only through Downloads, never this list.
 */
@Composable
internal fun LocalMusicScreen(
    tracks: List<LocalTrack>,
    signedIn: Boolean,
    onConnectDeezer: () -> Unit,
    hasPermission: Boolean,
    initialTab: Int = 0,
    playlistRevision: Int = 0,
    initialPlaylistId: String? = null,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onRequestPermission: () -> Unit,
    onTrackPlay: (List<LocalTrack>, Int) -> Unit,
    onTrackActions: (LocalTrack) -> Unit,
) {
    val context = LocalContext.current
    val playlistStore = remember(context) { DevicePlaylistStore(context) }
    var playlists by remember(playlistStore) { mutableStateOf(playlistStore.read()) }
    var selectedTab by remember(initialTab) { mutableStateOf(LocalLibraryTab.entries[initialTab.coerceIn(0, LocalLibraryTab.entries.lastIndex)]) }
    var selectedGroup by remember(initialPlaylistId) { mutableStateOf(initialPlaylistId) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var sortMode by remember { mutableIntStateOf(0) }
    var createPlaylist by remember { mutableStateOf(false) }
    LaunchedEffect(playlistRevision) { playlists = playlistStore.read() }

    val groupedTracks = remember(tracks, selectedTab) {
        when (selectedTab) {
            LocalLibraryTab.ALBUMS -> tracks.filter { !it.album.isNullOrBlank() }
                .groupBy { it.album.orEmpty() }
            LocalLibraryTab.ARTISTS -> tracks.groupBy { it.artist }
            else -> emptyMap()
        }
    }
    val selectedPlaylist = remember(playlists, selectedGroup) { playlists.firstOrNull { it.id == selectedGroup } }
    val visibleTracks = remember(tracks, playlists, selectedTab, selectedGroup, query, sortMode) {
        val playlist = playlists.firstOrNull { it.id == selectedGroup }
        val source = when {
            selectedTab == LocalLibraryTab.PLAYLISTS && playlist != null ->
                tracks.filter { it.uri in playlist.trackUris }
            selectedTab == LocalLibraryTab.ALBUMS && selectedGroup != null ->
                tracks.filter { it.album == selectedGroup }
            selectedTab == LocalLibraryTab.ARTISTS && selectedGroup != null ->
                tracks.filter { it.artist == selectedGroup }
            else -> tracks
        }
        val needle = query.trim()
        source.filter { track ->
            needle.isEmpty() || listOf(track.title, track.artist, track.album.orEmpty())
                .any { it.contains(needle, ignoreCase = true) }
        }.let { filtered ->
            when (sortMode) {
                1 -> filtered.sortedByDescending { it.title.lowercase() }
                2 -> filtered.sortedByDescending { it.dateAddedSeconds }
                else -> if (selectedTab == LocalLibraryTab.ALBUMS && selectedGroup != null ||
                    selectedTab == LocalLibraryTab.PLAYLISTS && playlist != null
                ) filtered.sortedWith(compareBy<LocalTrack> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
                else filtered.sortedBy { it.title.lowercase() }
            }
        }
    }
    val groupedNames = remember(groupedTracks) { groupedTracks.keys.sortedBy(String::lowercase) }
    val totalDuration = tracks.sumOf { it.durationMs.coerceAtLeast(0L) }

    BackHandler(enabled = selectedGroup != null || searchOpen) {
        if (selectedGroup != null) selectedGroup = null else {
            searchOpen = false
            query = ""
        }
    }

    if (createPlaylist) {
        CreatePlaylistDialog(
            onDismiss = { createPlaylist = false },
            onCreate = { name ->
                playlistStore.create(name)?.let { playlists = playlistStore.read() }
                createPlaylist = false
            },
        )
    }

    Column(
        Modifier.fillMaxSize().background(T.c.bg).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleTool("back", "Back to Library", onClick = {
                if (selectedGroup != null) selectedGroup = null else onBack()
            })
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(CircleShape).background(T.c.s1).padding(horizontal = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleTool("search", if (searchOpen) "Close search" else "Search", onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) query = ""
                })
                CircleTool("sort", "Sort ${listOf("A–Z", "Z–A", "Recently added")[sortMode]}", onClick = {
                    sortMode = (sortMode + 1) % 3
                })
                CircleTool("user", "Settings", onClick = onSettings)
            }
        }

        LazyColumn(
            Modifier.fillMaxSize().weight(1f),
            contentPadding = PaddingValues(bottom = LocalBottomInset.current + 12.dp),
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.padding(top = 16.dp).size(132.dp).shadow(12.dp, RoundedCornerShape(Radius.hero))
                            .clip(RoundedCornerShape(Radius.hero)).background(ColorPalette.localTile),
                        contentAlignment = Alignment.Center,
                    ) {
                        TrosicIcon("folder", size = 72.dp, tint = ColorPalette.midnight)
                        TrosicIcon("music", size = 30.dp, tint = ColorPalette.cyan,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(end = Spacing.step26, bottom = 22.dp))
                    }
                    Text("Local music", Modifier.padding(top = 18.dp), style = TrosicType.pageTitle, color = T.c.t1)
                    Text("Audio files on device", Modifier.padding(top = Spacing.base), style = TrosicType.heroDescription, color = T.c.t2)
                    Text(
                        "♪  ${tracks.size} Tracks · ${formatMinutes(totalDuration)}",
                        Modifier.padding(top = 4.dp), style = TrosicType.settingSub, color = T.c.t3,
                    )
                }
            }
            if (!signedIn) {
                item { DeezerConnectCard(onConnectDeezer) }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 18.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ActionPill("play", "Play", primary = true, enabled = tracks.isNotEmpty()) {
                        onTrackPlay(tracks, 0)
                    }
                    ActionPill("shuffle", "Shuffle", primary = false, enabled = tracks.isNotEmpty()) {
                        onTrackPlay(tracks.shuffled(), 0)
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(CircleShape).background(T.c.s1)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    LocalLibraryTab.entries.forEach { tab ->
                        val active = tab == selectedTab
                        Text(
                            tab.label,
                            Modifier.weight(1f).clip(CircleShape)
                                .background(if (active) T.c.bg else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { selectedTab = tab; selectedGroup = null; query = ""; searchOpen = false }
                                .padding(horizontal = 4.dp, vertical = Spacing.step10),
                            style = TrosicType.chip,
                            color = if (active) T.c.t1 else T.c.t2,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (searchOpen) {
                item {
                    LocalSearchField(query, onQuery = { query = it })
                }
            }
            if (!hasPermission) {
                item { PermissionState(onRequestPermission) }
            } else if (tracks.isEmpty()) {
                item { EmptyLocalMusic() }
            } else if (selectedTab == LocalLibraryTab.ARTISTS || selectedTab == LocalLibraryTab.ALBUMS) {
                if (selectedGroup == null) {
                    items(groupedNames, key = { "group:$it" }) { name ->
                        GroupRow(name, "${groupedTracks[name]?.size ?: 0} songs") { selectedGroup = name }
                    }
                } else {
                    item {
                        Text("${visibleTracks.size} songs", Modifier.fillMaxWidth().padding(start = 22.dp, top = 12.dp, bottom = 4.dp), style = TrosicType.settingSub, color = T.c.t3)
                    }
                    itemsIndexed(visibleTracks, key = { _, track -> track.uri }) { index, track ->
                        LocalTrackRow(track, onPlay = { onTrackPlay(visibleTracks, index) }, onMore = { onTrackActions(track) })
                    }
                }
            } else if (selectedTab == LocalLibraryTab.PLAYLISTS && selectedGroup == null) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Your playlists", Modifier.weight(1f), style = TrosicType.sectionTitle, color = T.c.t1)
                        Text("＋ New", Modifier.clip(CircleShape).background(T.c.s1).clickable { createPlaylist = true }
                            .padding(horizontal = Spacing.step14, vertical = 10.dp), style = TrosicType.chip, color = T.c.t1)
                    }
                }
                if (playlists.isEmpty()) {
                    item { EmptyPlaylistState(onCreate = { createPlaylist = true }) }
                } else {
                    items(playlists, key = { it.id }) { playlist ->
                        GroupRow(playlist.name, "${playlist.trackUris.size} songs · on this device") { selectedGroup = playlist.id }
                    }
                }
            } else {
                if (selectedTab == LocalLibraryTab.PLAYLISTS && selectedPlaylist != null) {
                    item {
                        Text("${visibleTracks.size} songs", Modifier.fillMaxWidth().padding(start = 22.dp, top = 12.dp, bottom = 4.dp), style = TrosicType.settingSub, color = T.c.t3)
                    }
                }
                if (visibleTracks.isEmpty()) {
                    item { EmptyLocalMusic() }
                } else {
                    itemsIndexed(visibleTracks, key = { _, track -> track.uri }) { index, track ->
                        LocalTrackRow(track, onPlay = { onTrackPlay(visibleTracks, index) }, onMore = { onTrackActions(track) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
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
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.text.toString()) }, enabled = canCreate) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private object ColorPalette {
    val localTile = androidx.compose.ui.graphics.Color(0xFFECEFF4)
    val cyan = androidx.compose.ui.graphics.Color(0xFF20BDF3)
    val midnight = androidx.compose.ui.graphics.Color(0xFF0C1F3F)
}

@Composable
private fun CircleTool(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { TrosicIcon(icon, size = 20.dp, tint = T.c.t1, contentDescription = description) }
}

@Composable
private fun RowScope.ActionPill(icon: String, label: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
            .background(if (primary) ColorPalette.midnight else androidx.compose.ui.graphics.Color(0xFFE1E6EF))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        TrosicIcon(icon, size = 18.dp, tint = if (primary) androidx.compose.ui.graphics.Color.White else ColorPalette.midnight, filled = primary)
        Spacer(Modifier.width(8.dp))
        Text(label, style = TrosicType.solidButton, color = if (primary) androidx.compose.ui.graphics.Color.White else ColorPalette.midnight)
    }
}


@Composable
private fun PermissionState(onGrant: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your music stays on your device", style = TrosicType.detailTitle, color = T.c.t1, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text("Allow audio access to find and play music already stored on this phone. Trosic does not upload these files.", style = TrosicType.heroDescription, color = T.c.t2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Text("Allow access", Modifier.clip(CircleShape).background(T.c.brand).clickable(onClick = onGrant).padding(horizontal = 24.dp, vertical = Spacing.step14), style = TrosicType.solidButton, color = T.c.onBrand)
    }
}

@Composable
private fun EmptyLocalMusic() {
    Box(Modifier.fillMaxWidth().padding(26.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No local music found", style = TrosicType.detailTitle, color = T.c.t1)
            Spacer(Modifier.height(8.dp))
            Text("Add audio files to your device, then reopen this library.", style = TrosicType.heroDescription, color = T.c.t2, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun EmptyPlaylistState(onCreate: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TrosicIcon("list", size = 28.dp, tint = T.c.t3)
        Text("No local playlists yet", Modifier.padding(top = 12.dp), style = TrosicType.detailTitle, color = T.c.t1)
        Text("Create one to organize music stored on this device.", Modifier.padding(top = 6.dp), style = TrosicType.heroDescription, color = T.c.t2, textAlign = TextAlign.Center)
        Text("Create playlist", Modifier.padding(top = 16.dp).clip(CircleShape).background(T.c.s1).clickable(onClick = onCreate).padding(horizontal = 18.dp, vertical = 12.dp), style = TrosicType.chip, color = T.c.t1)
    }
}

@Composable
private fun GroupRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp).clip(RoundedCornerShape(Radius.card))
            .background(T.c.s1).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(Radius.small)).background(T.c.s2), contentAlignment = Alignment.Center) {
            TrosicIcon("music", size = 20.dp, tint = T.c.t3)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1)
        }
        TrosicIcon("right", size = 16.dp, tint = T.c.t3)
    }
}

@Composable
private fun LocalTrackRow(track: LocalTrack, onPlay: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.step14, vertical = Spacing.base).clip(RoundedCornerShape(Radius.card))
            .clickable(onClick = onPlay).padding(horizontal = 6.dp, vertical = Spacing.step6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(Radius.small)).background(T.c.s2), contentAlignment = Alignment.Center) {
            TrosicIcon("music", size = 20.dp, tint = T.c.t3)
            AsyncImage(model = track.artworkUri.toUri(), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(Spacing.step10))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onMore), contentAlignment = Alignment.Center) {
            TrosicIcon("more", size = 19.dp, tint = T.c.t2, contentDescription = "Track actions for ${track.title}")
        }
    }
}

@Composable
private fun LocalSearchField(value: String, onQuery: (String) -> Unit) {
    val state = rememberTextFieldState()
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect(onQuery) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).clip(CircleShape).background(T.c.s1)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrosicIcon("search", size = 17.dp, tint = T.c.t3)
        Spacer(Modifier.width(Spacing.step10))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search local music", style = TrosicType.searchHint, color = T.c.t3)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TrosicType.searchBody.copy(color = T.c.t1),
            )
        }
    }
}

private fun formatMinutes(durationMs: Long): String {
    val minutes = (durationMs.coerceAtLeast(0L) / 60_000L)
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}
