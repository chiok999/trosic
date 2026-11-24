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
 * Pass a [LyricsCache] and [lookup] becomes the whole pipeline the screen needs: cache, then
 * fan-out, then rank, then store what won. Without one, [search] is the same thing minus the
 * memory, which is what a test wants.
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
    /** When present, [lookup] reads it first and stores whatever the ranking picks. */
    val cache: LyricsCache? = null,
) {
    companion object {
        /**
         * The cache key for a query.
         *
         * The track id when there is one, because that is the only identifier that cannot be
         * wrong about which recording this is. Without one - a queue entry from a head unit, say
         * - the folded title and artist stand in, which is exactly as precise as the search the
         * providers will be given anyway.
         */
        fun keyFor(query: LyricsQuery): String =
            query.trackId?.takeIf { it.isNotEmpty() }?.let { "$it:lyrics" }
                ?: "${fold(query.artist)}/${fold(query.title)}"

        /**
         * The providers this app asks by default.
         *
         * Musixmatch is deliberately absent even though the Dart ships it: its anonymous desktop
         * token stopped being honoured for search, so every query came back as the same canned
         * match which the ranker then threw away. A request per lookup for nothing is worse than
         * not asking.
         */
        fun defaultProviders(http: Http, api: DeezerApi): List<LyricsProvider> =
            listOf(
                // The app's own catalogue: the most trusted answer, and the only one that works
                // from an id alone.
                DeezerProvider(api),
                // Apple's syllable-timed sheets. Ranked above Deezer's own catalogue on trust
                // alone, because a word-timed sheet from a different master still beats a
                // line-timed one from the right one.
                BinimumProvider(http),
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
        val asked = ask(providersToAsk(query), query)
        return rank(
            asked.flatMap { it.hits },
            query = query,
            priority = priority,
            preferWordSynced = preferWordSynced,
        )
    }

    private fun providersToAsk(query: LyricsQuery): List<LyricsProvider> =
        // Without a title there is nothing to search for; only the providers that work by id
        // can still answer.
        providers.filter { query.title.isNotBlank() || it.answersByIdOnly }

    /** One provider's reply. [replied] is false for a failure or a timeout, so it can be retried. */
    private data class ProviderAnswer(
        val name: String,
        val hits: List<LyricsHit>,
        val replied: Boolean,
    )

    private suspend fun ask(
        asked: List<LyricsProvider>,
        query: LyricsQuery,
    ): List<ProviderAnswer> = coroutineScope {
        asked.map { provider ->
            async(Dispatchers.IO) {
                val result = withTimeoutOrNull(timeoutMs) {
                    // A provider's own bug is an empty answer too: one bad sheet must not
                    // take the screen with it. It is *not* marked as answered, though, so the
                    // next lookup gives it another chance.
                    runCatching { provider.search(query) }
                }
                when {
                    result == null -> ProviderAnswer(provider.name, emptyList(), false)
                    result.isFailure -> ProviderAnswer(provider.name, emptyList(), false)
                    else -> ProviderAnswer(provider.name, result.getOrDefault(emptyList()), true)
                }
            }
        }.awaitAll()
    }

    /** The winning sheet, or null when nobody had one. */
    suspend fun best(query: LyricsQuery): LyricsHit? = search(query).firstOrNull()

    /**
     * The sheet to show for a track, from the cache when there is one.
     *
     * This is the entry point the screen calls. A cached *miss* is honoured too: a track nobody
     * has transcribed would otherwise re-ask every provider on every open of the player, which is
     * four round trips forever for an answer that is not going to change.
     */
    suspend fun lookup(query: LyricsQuery): LyricsOutcome {
        val target = cache
        if (target == null) {
            val hit = best(query) ?: return LyricsOutcome.NotFound
            return LyricsOutcome.Found(hit, cached = false)
        }

        val key = keyFor(query)
        val wanted = providersToAsk(query)
        val enabled = wanted.map { it.name }.toSet()
        val cached = target.read(key)
        if (cached != null && cached.enabled == enabled && wanted.all { it.name in cached.answered }) {
            val hit = cached.hit ?: return LyricsOutcome.NotFound
            return LyricsOutcome.Found(hit, cached = true)
        }

        // Ask only the providers that have not answered. When the enabled set changed, every
        // provider is new to this entry and all of them are asked again; the old sheet stays as
        // a candidate so a provider that went away does not blank a sheet we already had.
        val pending = if (cached?.enabled == enabled) {
            wanted.filter { it.name !in cached.answered }
        } else {
            wanted
        }
        val answers = ask(pending, query)
        val candidates = listOfNotNull(cached?.hit) + answers.flatMap { it.hits }
        val hit = rank(
            candidates,
            query = query,
            priority = priority,
            preferWordSynced = preferWordSynced,
        ).firstOrNull()
        val answered = cached?.answered.orEmpty() +
            answers.filter { it.replied }.map { it.name }
        // Stored either way. The miss is the entry that saves the next lookup's requests; the
        // answered set makes sure it only saves the requests that actually got an answer.
        target.write(key, hit, answered, enabled)
        return hit?.let { LyricsOutcome.Found(it, cached = false) } ?: LyricsOutcome.NotFound
    }
}

/** What a lookup came back with. */
sealed class LyricsOutcome {
    /** [cached] is true when the sheet came from the cache and no provider was asked. */
    data class Found(val hit: LyricsHit, val cached: Boolean) : LyricsOutcome()

    /** Nobody had a usable sheet. A normal answer, and the one that gets cached as a miss. */
    object NotFound : LyricsOutcome()
}
