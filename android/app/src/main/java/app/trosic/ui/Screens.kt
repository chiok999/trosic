package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.trosic.core.deezer.BrowsePresenter
import app.trosic.core.deezer.BrowseState
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.Track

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
) {
    val state by presenter.state.collectAsStateWithLifecycle()
    var playerOpen by remember { mutableStateOf(false) }

    // The full player is an overlay, not a screen in the column: the mini player and the
    // content underneath stay composed, so closing it is instant and the queue is untouched.
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                when (val current = state) {
                    is BrowseState.Loading -> CenteredSpinner()

                    is BrowseState.SignedOut -> LoginScreen(
                        error = current.error,
                        onSignInWithArl = presenter::signInWithArl,
                        onSignInWithPassword = presenter::signInWithPassword,
                    )

                    is BrowseState.Home -> HomeScreen(
                        state = current,
                        onOpen = { presenter.open(it) },
                        onRefresh = presenter::refresh,
                        onSignOut = presenter::signOut,
                    )

                    is BrowseState.Detail -> DetailScreen(
                        state = current,
                        activeTrackId = snapshot.nowPlaying.trackId,
                        busy = current.busy,
                        onBack = presenter::back,
                        onToggleTrack = { track -> toggleTrack(track, current.tracks, snapshot, actions) },
                    )
                }
            }

            // Nothing to resume from the login screen, so the bar stays out of its way.
            if (snapshot.hasItem && state !is BrowseState.SignedOut) {
                MiniPlayer(item = snapshot.nowPlaying, onExpand = { playerOpen = true })
            }
        }

        if (playerOpen) {
            NowPlayingScreen(
                snapshot = snapshot,
                actions = actions,
                onClose = { playerOpen = false },
            )
        }
    }

    // Consumes back while the player is up, so one press closes it instead of also popping
    // whatever screen is underneath.
    BackHandler(enabled = playerOpen) { playerOpen = false }
}

/**
 * Tap a row: resume it if it is the current track, otherwise start the list from there.
 *
 * Queueing the whole list rather than the one track is what makes next/previous work at all —
 * a queue of one is why "skip" feels broken in a lot of music apps.
 */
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
    onSignInWithPassword: (String, String) -> Unit,
) {
    var arl by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Trosic", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text("Sign in to Deezer to start listening.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))

        if (usePassword) {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                label = "Sign in",
                enabled = email.isNotBlank() && password.isNotBlank(),
                onClick = { onSignInWithPassword(email.trim(), password) },
            )
            TextButton(onClick = { usePassword = false }) { Text("Paste an ARL instead") }
        } else {
            OutlinedTextField(
                value = arl,
                onValueChange = { arl = it },
                label = { Text("ARL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "The `arl` cookie from a browser session that is already signed in.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                label = "Use this ARL",
                enabled = arl.isNotBlank(),
                onClick = { onSignInWithArl(arl) },
            )
            TextButton(onClick = { usePassword = true }) { Text("Sign in with a password") }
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

// --------------------------------------------------------------------------- home

@Composable
private fun HomeScreen(
    state: BrowseState.Home,
    onOpen: (HomePageItem) -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Home",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefresh) {
                Icon(IconRefresh, contentDescription = "Refresh")
            }
            TextButton(onClick = onSignOut) {
                Text("Sign out", style = MaterialTheme.typography.bodySmall)
            }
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

        if (state.sections.isEmpty() && !state.busy) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing here yet.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                // No item keys: two albums in one section can share a title, and a duplicate
                // key is a hard crash rather than a rendering glitch.
                items(state.sections) { section ->
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = section.title ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(section.items) { item ->
                                Tile(item = item, onClick = { onOpen(item) })
                            }
                        }
                    }
                }
                if (state.busy) {
                    item { CenteredSpinner() }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- detail

@Composable
private fun DetailScreen(
    state: BrowseState.Detail,
    activeTrackId: String,
    busy: Boolean,
    onBack: () -> Unit,
    onToggleTrack: (Track) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(IconBack, contentDescription = "Back")
            }
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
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
                    val subtitle = state.subtitle
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.tracks.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { onToggleTrack(state.tracks.first()) }) {
                            Icon(IconPlay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play")
                        }
                    }
                }
            }

            val error = state.error
            if (error != null) {
                item {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorText,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            items(state.tracks) { track ->
                TrackRow(
                    track = track,
                    active = track.id != null && track.id == activeTrackId,
                    busy = busy && track.id != null && track.id == activeTrackId,
                    onToggle = { onToggleTrack(track) },
                )
            }
        }
    }
}

// --------------------------------------------------------------------------- player

@Composable
private fun NowPlayingScreen(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(IconBack, contentDescription = "Close player")
            }
            Spacer(Modifier.weight(1f))
        }

        Spacer(Modifier.height(16.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CoverArt(url = snapshot.nowPlaying.coverUrl, size = 280.dp)
        }
        Spacer(Modifier.height(24.dp))

        Text(
            text = snapshot.nowPlaying.title,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = snapshot.nowPlaying.subtitle ?: "",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(24.dp))
        ProgressRow(
            positionMs = rememberTickingPosition(actions?.controller, snapshot.playing),
            durationMs = snapshot.durationMs,
            onSeek = { actions?.seekTo(it) },
        )
        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { actions?.toggleShuffle() }) {
                Icon(
                    imageVector = IconShuffle,
                    contentDescription = "Shuffle",
                    tint = if (snapshot.shuffle) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = { actions?.previous() }) {
                Icon(IconPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = { actions?.togglePlay() }) {
                Icon(
                    imageVector = if (snapshot.playing) IconPause else IconPlay,
                    contentDescription = if (snapshot.playing) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
            }
            IconButton(onClick = { actions?.next() }) {
                Icon(IconNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = { actions?.cycleRepeat() }) {
                Icon(
                    imageVector = if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) {
                        IconRepeatOne
                    } else {
                        IconRepeat
                    },
                    contentDescription = "Repeat",
                    tint = if (snapshot.repeatMode == Player.REPEAT_MODE_OFF) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

/**
 * The seek bar.
 *
 * `durationMs` is 0 while the stream is still being resolved; a slider over a zero duration
 * would park the handle at the end, so the row shows an indeterminate bar in that window.
 */
@Composable
private fun ProgressRow(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    if (durationMs <= 0L) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text("Loading…", style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    var seeking by remember(durationMs) { mutableStateOf<Float?>(null) }
    val fraction = (seeking ?: (positionMs.toFloat() / durationMs)).coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = { seeking = it },
            onValueChangeFinished = {
                seeking?.let { onSeek((it * durationMs).toLong()) }
                seeking = null
            },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatClock(positionMs / 1000),
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formatClock(durationMs / 1000),
                style = MaterialTheme.typography.bodySmall,
            )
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
