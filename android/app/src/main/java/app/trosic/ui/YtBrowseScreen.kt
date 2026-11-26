package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.trosic.youtube.YtTrack

/**
 * The YouTube Music browse screen.
 *
 * ## What it is for, and what it deliberately is not
 *
 * This is the smallest screen that makes the second route real: search, a home feed, and related
 * tracks. It is not a copy of the Deezer browse experience - no curated feeds, no account, no
 * library - because an anonymous YouTube Music session does not have those things, and a screen
 * that pretends it does would be a screen full of empty rows.
 *
 * ## Why it takes tracks as `YtTrack` and returns taps as callbacks
 *
 * The screen owns no playback logic. Tapping a row reports the track and the list it came from;
 * the caller decides how to build a queue, because that decision needs `YtMediaItem` and the
 * explicit-content setting, and putting it here would make this file untestable and the decision
 * duplicated.
 */
@Composable
internal fun YtBrowseScreen(
    state: YtBrowseState,
    onSearch: (String) -> Unit,
    onHome: () -> Unit,
    onRelated: (videoId: String, title: String) -> Unit,
    onBack: () -> Unit,
    onTrack: (YtTrack, List<YtTrack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }

    // The home feed is what a user sees before typing. Loading it here rather than in the caller
    // keeps the screen usable on its own, and the presenter is idempotent about a second call.
    LaunchedEffect(Unit) {
        if (state is YtBrowseState.Idle) onHome()
    }

    Column(modifier.fillMaxSize().background(T.c.bg)) {
        YtSearchBar(
            query = query,
            onQueryChange = { query = it },
            onSubmit = { onSearch(query) },
            onBack = onBack,
        )

        when (state) {
            is YtBrowseState.Idle, is YtBrowseState.Loading -> Centred("Searching YouTube Music…")

            is YtBrowseState.Home ->
                TrackList(
                    heading = "From YouTube Music",
                    tracks = state.tracks,
                    emptyText = "YouTube Music offered nothing to play right now.",
                    onTrack = { track -> onTrack(track, state.tracks) },
                    onRelated = onRelated,
                )

            is YtBrowseState.Results ->
                TrackList(
                    heading = if (state.tracks.isEmpty()) "No results for \"${state.query}\"" else "Results for \"${state.query}\"",
                    tracks = state.tracks,
                    emptyText = "Nothing matched that search. YouTube Music returns nothing rather than an error when a query has no matches.",
                    onTrack = { track -> onTrack(track, state.tracks) },
                    onRelated = onRelated,
                )

            is YtBrowseState.Related ->
                TrackList(
                    heading = "Up next after \"${state.seedTitle}\"",
                    tracks = state.tracks,
                    emptyText = "No related tracks for this one.",
                    onTrack = { track -> onTrack(track, state.tracks) },
                    onRelated = onRelated,
                )

            is YtBrowseState.Failed ->
                // A failure is not an empty list, and saying so is the whole point of the state.
                // The retry re-runs what was asked for, which is why the query is carried.
                Centred(
                    text = state.reason,
                    action = "Try again",
                    onAction = {
                        val failedQuery = state.query
                        if (failedQuery != null) onSearch(failedQuery) else onHome()
                    },
                )
        }
    }
}

@Composable
private fun YtSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Back",
            style = TrosicType.seeAll,
            color = T.c.t2,
            modifier = Modifier.pressScale(.94f, onBack).padding(4.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShapeYt)
                .background(T.c.s2)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (query.isEmpty()) {
                Text("Search YouTube Music", style = TrosicType.rowSub, color = T.c.t3)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TrosicType.rowTitle.copy(color = T.c.t1),
                keyboardOptions =
                    androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = ImeAction.Search,
                    ),
                keyboardActions =
                    androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { onSubmit() },
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private val RoundedCornerShapeYt = androidx.compose.foundation.shape.RoundedCornerShape(11.dp)

@Composable
private fun TrackList(
    heading: String,
    tracks: List<YtTrack>,
    emptyText: String,
    onTrack: (YtTrack) -> Unit,
    onRelated: (videoId: String, title: String) -> Unit,
) {
    if (tracks.isEmpty()) {
        Centred(emptyText)
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                heading,
                style = TrosicType.pageTitle,
                color = T.c.t1,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        items(tracks, key = { it.videoId }) { track ->
            TrosicTrackRow(
                title = track.title,
                // A playlist row legitimately has no artist. An empty string would render as a
                // gap where a name belongs, so the absence gets words instead.
                artist = track.artistLine ?: "YouTube Music",
                duration = track.durationSeconds?.let { formatClock(it.toLong()) }.orEmpty(),
                explicit = track.isExplicit,
                coverUrl = track.thumbnailUrl,
                onClick = { onTrack(track) },
                onMore = { onRelated(track.videoId, track.title) },
            )
        }
        item { Spacer(Modifier.height(96.dp)) }
    }
}

@Composable
private fun Centred(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            style = TrosicType.rowSub,
            color = T.c.t2,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                action,
                style = TrosicType.chip,
                color = T.c.t1,
                modifier = Modifier.pressScale(.94f, onAction).padding(8.dp),
            )
        }
    }
}
