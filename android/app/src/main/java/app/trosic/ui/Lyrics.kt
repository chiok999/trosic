package app.trosic.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.trosic.core.lyrics.LyricsCacheStore
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsOutcome
import app.trosic.core.lyrics.LyricsQuery
import app.trosic.core.lyrics.activeLineAt
import java.io.File

/**
 * The lyrics panel on the player screen.
 *
 * Everything the panel knows comes from [LyricsLookup]; this file is only the part that has to be
 * a composable. There is no view model and no state machine here on purpose — the lookup already
 * owns the interesting decisions (which provider won, whether the answer is cached, whether the
 * track is an instrumental), and a second layer of state on top of it would be a second place for
 * them to disagree.
 */

/** What the panel has to draw. */
sealed interface LyricsUi {
    object Loading : LyricsUi

    data class Ready(val hit: LyricsHit) : LyricsUi

    /** Nobody had a sheet, or there was no track to ask about. */
    object None : LyricsUi
}

/**
 * Asks for the lyrics of the track that is on screen, once per track.
 *
 * Keyed on the track id, so a seek or a pause does not re-ask, and so the next track does. The
 * lookup itself is cheap on a repeat - it answers from its cache - but a recomposition is not a
 * reason to walk the provider list again.
 */
@Composable
fun rememberLyrics(
    lookup: LyricsLookup?,
    trackId: String,
    title: String,
    artist: String,
    durationMs: Long,
): LyricsUi {
    val state by produceState<LyricsUi>(LyricsUi.Loading, lookup, trackId, title, artist) {
        if (lookup == null || title.isBlank()) {
            value = LyricsUi.None
            return@produceState
        }
        value = when (val outcome = withContext(Dispatchers.IO) { lookup.lookup(
            LyricsQuery(
                title = title,
                artist = artist,
                durationMs = durationMs.takeIf { it > 0 },
                trackId = trackId.takeIf { it.isNotEmpty() },
            ),
        ) }) {
            is LyricsOutcome.Found -> LyricsUi.Ready(outcome.hit)
            LyricsOutcome.NotFound -> LyricsUi.None
        }
    }
    return state
}

/**
 * The sheet, following the song.
 *
 * The list scrolls itself to the line being sung, and stops doing so the moment the user drags
 * it - a panel that fights the reader is worse than one that stops keeping up. [onSeek] is how a
 * tap on a line becomes a jump to it, which is the reason a synced sheet is worth having at all.
 */
@Composable
fun LyricsPanel(
    state: LyricsUi,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        LyricsUi.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        LyricsUi.None -> LyricsMessage(
            modifier = modifier,
            text = "No lyrics found for this track",
        )

        is LyricsUi.Ready -> when {
            // An instrumental arrives as a hit with no lines and no plain text, so without this
            // branch it would draw an empty sheet - which reads as a failed lookup, not as an
            // answer. Saying it out loud is the whole value of the flag.
            state.hit.instrumental -> LyricsMessage(
                modifier = modifier,
                text = "This track is instrumental",
            )

            state.hit.synced -> SyncedSheet(
                modifier = modifier,
                hit = state.hit,
                positionMs = positionMs,
                onSeek = onSeek,
            )

            else -> PlainSheet(modifier = modifier, hit = state.hit)
        }
    }
}

@Composable
private fun SyncedSheet(
    hit: LyricsHit,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val active = hit.activeLineAt(positionMs)

    // Following, until the user takes over. DragInteraction is the only scroll that is the
    // user's: the panel's own animateScrollToItem is a fling, not a drag.
    var following by remember(hit) { mutableStateOf(true) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) following = false
        }
    }

    // Off by a few lines rather than centring: the line being sung sits in the upper third, so
    // what comes next is already on screen.
    LaunchedEffect(active, following) {
        if (following && active >= 0) listState.animateScrollToItem(active)
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(hit.lines) { index, line ->
                val isActive = index == active
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(line.startMs) }
                        .padding(vertical = 2.dp),
                ) {
                    if (line.hasBackground) {
                        Text(
                            text = line.background,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        SheetCaption(hit = hit)
    }
}

/** An unsynchronised sheet: readable, scrollable, and honest about having no timing. */
@Composable
private fun PlainSheet(hit: LyricsHit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(hit.plain.split('\n')) { _, line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SheetCaption(hit = hit)
    }
}

/** Where the sheet came from, and who wrote it. The only attribution the screen carries. */
@Composable
private fun SheetCaption(hit: LyricsHit) {
    val writers = hit.writers.filter { it.isNotBlank() }.joinToString(", ")
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            text = if (writers.isEmpty()) "via ${hit.source}" else "via ${hit.source} · $writers",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun LyricsMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The cache file.
 *
 * One file in `filesDir`, next to `settings.json`, because that is where the app already keeps
 * the things it owns and the only place it can write without asking. A corrupt or half-written
 * document costs a few provider requests and nothing else: `LyricsCache` treats an unreadable
 * document as an empty cache.
 */
internal class FileLyricsCacheStore(private val file: File) : LyricsCacheStore {
    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(document: String) {
        file.writeText(document)
    }
}
