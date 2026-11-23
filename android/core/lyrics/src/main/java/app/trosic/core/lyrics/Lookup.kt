package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The lookup: ask every enabled provider at once, drop the sheets that belong to another
 * recording, and rank what is left.
 *
 * Follows Sonora's `state/src/lyrics.rs` + `logic/src/lyrics.rs` (GPL-3.0-or-later), as the Dart
 * `lib/lyrics/service.dart` did. The three rules that matter:
 *
 *  * a provider that fails, times out or answers nonsense is an empty answer, never a failed
 *    lookup - one host being down must not blank the lyrics screen;
 *  * the whole fan-out is bounded, so one slow source cannot hold the screen hostage;
 *  * the ranking, not the provider order, picks the winner.
 *
 * Caching is not here: it needs a file, and files belong to the app. The caller caches the
 * result of [best].
 */
class LyricsLookup(
    /**
     * The providers to ask, in the order ties are broken.
     *
     * Order is policy, so it is the caller's to set - the app lets the user switch providers off,
     * and the default list is the one in [defaultProviders].
     */
    val providers: List<LyricsProvider>,
    /** Word-timed sheets win ties when this is on, because the screen can highlight them. */
    val preferWordSynced: Boolean = true,
    /** Per-provider budget. A parameter only so a test can watch the timeout path. */
    val timeoutMs: Long = PROVIDER_TIMEOUT_MS.toLong(),
) {
    companion object {
        /**
         * The providers this app asks by default.
         *
         * Musixmatch is deliberately absent even though the Dart ships it: its anonymous desktop
         * token stopped being honoured for search, so every query came back as the same canned
         * match which the ranker then threw away. A request per lookup for nothing is worse than
         * not asking. The Apple/TTML source is absent because the TTML parser is not ported yet.
         */
        fun defaultProviders(http: Http, api: DeezerApi): List<LyricsProvider> =
            listOf(
                // The app's own catalogue: the most trusted answer, and the only one that works
                // from an id alone.
                DeezerProvider(api),
                LrcLibProvider(http),
                NeteaseProvider(http),
                KugouProvider(http),
            )
    }

    /** The tie-break order: the order the providers are listed in. */
    val priority: List<String> get() = providers.map { it.name }

    /**
     * Every usable sheet, best first.
     *
     * Asks all providers concurrently on [Dispatchers.IO], gives each one [timeoutMs], and ranks
     * whatever arrived. An empty list means "nothing found", which is a normal answer for an
     * instrumental and for a track nobody has transcribed.
     */
    suspend fun search(query: LyricsQuery): List<LyricsHit> {
        // Without a title there is nothing to search for; only the providers that work by id
        // can still answer.
        val asked = providers.filter { query.title.isNotBlank() || it.answersByIdOnly }

        val answers = coroutineScope {
            asked.map { provider ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(timeoutMs) {
                        // A provider's own bug is an empty answer too: one bad sheet must not
                        // take the screen with it.
                        runCatching { provider.search(query) }.getOrDefault(emptyList())
                    } ?: emptyList()
                }
            }.awaitAll()
        }

        return rank(
            answers.flatten(),
            query = query,
            priority = priority,
            preferWordSynced = preferWordSynced,
        )
    }

    /** The winning sheet, or null when nobody had one. */
    suspend fun best(query: LyricsQuery): LyricsHit? = search(query).firstOrNull()
}
