package app.trosic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import app.trosic.core.lyrics.LyricsCacheStore
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsOutcome
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.core.lyrics.LyricsQuery
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.withContext

/**
 * The lyrics lookup the player screen drives.
 *
 * Everything here comes from [LyricsLookup]; this file is only the part that has to be a
 * composable. There is no view model and no state machine here on purpose - the lookup already
 * owns the interesting decisions (which provider won, whether the answer is cached, whether the
 * track is an instrumental), and a second layer of state on top of it would be a second place for
 * them to disagree.
 *
 * The panel itself lives in DesignPlayer.kt as `PlayerLyricsFace`, which draws this state in the
 * design system. What used to be here was a second, Material-themed sheet - `LyricsPanel` plus
 * SyncedSheet, PlainSheet, SheetCaption and LyricsMessage - and nothing referenced any of them.
 */

/** What the player has to draw. */
sealed interface LyricsUi {
    object Loading : LyricsUi

    object Disabled : LyricsUi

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
    preferences: LyricsPreferences = LyricsPreferences(),
): LyricsUi {
    val state by produceState<LyricsUi>(LyricsUi.Loading, lookup, trackId, title, artist, durationMs, preferences) {
        value = LyricsUi.Loading
        if (!preferences.enabled) {
            value = LyricsUi.Disabled
            return@produceState
        }
        if (lookup == null || title.isBlank()) {
            value = LyricsUi.None
            return@produceState
        }
        value = when (val outcome = withContext(Dispatchers.IO) { lookup.lookup(
            LyricsQuery(
                title = title,
                artist = artist,
                durationMs = durationMs.takeIf { it > 0 },
                // MediaStore/file URIs identify local cache entries, not Deezer catalogue tracks.
                // Keeping them out of trackId prevents the id-only Deezer provider from requesting
                // lyrics for a content:// URI; cacheKey still gives this local recording durable
                // offline lyrics between launches.
                trackId = trackId.takeIf { it.isNotEmpty() && !isLocalMediaId(it) },
                cacheKey = trackId.takeIf(::isLocalMediaId)?.let { "local:$it:lyrics" },
            ),
            preferences,
        ) }) {
            is LyricsOutcome.Found -> LyricsUi.Ready(outcome.hit)
            LyricsOutcome.Disabled -> LyricsUi.Disabled
            LyricsOutcome.NotFound -> LyricsUi.None
        }
    }
    return state
}

/**
 * The disk half of the lyrics cache, and the only implementation of [LyricsCacheStore] the app
 * ships. It lives here rather than in `:core:lyrics` because that module has no Android imports
 * and no file access of its own - which is what lets every rule in the cache be tested on the JVM
 * against a memory store.
 *
 * One file, read whole and written whole: the document is 400 entries at most and the cache
 * rewrites it rarely, so a partial write is not worth the complexity it would add.
 */
internal class FileLyricsCacheStore(private val file: File) : LyricsCacheStore {
    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(document: String) {
        file.writeText(document)
    }
}
