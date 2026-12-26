package app.trosic.core.lyrics

import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The lookup: start the enabled providers together, then resolve their answers in configured
 * source order, reject wrong recordings, and cancel lower-priority work once the reference's
 * selection rule has a winner. `search` remains a diagnostic path that gathers and ranks all
 * replies.
 *
 * Follows BitChord's `LyricsRepository` fan-out, ISRC identification, and ordered selection,
 * together with the separately selected Sonora eligibility/ranking rules. Providers share one
 * request context for recording identity and overlapping TTML downloads.
 *
 * A provider that fails, times out or answers nonsense is an empty answer. A slow lower-priority
 * source does not hold a higher-priority winner hostage, and a source failure does not fail the
 * entire lyrics lookup.
 *
 * Pass a [LyricsCache] and [lookup] becomes the whole pipeline the screen needs: cache, then
 * fan-out, then rank, then store what won. Without one, [search] is the same thing minus the
 * memory, which is what a test wants.
 */
class LyricsLookup(
    /** The registered provider inventory; a lookup may receive a settings-filtered selection. */
    val providers: List<LyricsProvider>,
    /** Word-timed sheets win ties when this is on, because the screen can highlight them. */
    val preferWordSynced: Boolean = true,
    /** Per-provider budget. A parameter only so a test can watch the timeout path. */
    val timeoutMs: Long = PROVIDER_TIMEOUT_MS.toLong(),
    /** When present, [lookup] reads it first and stores whatever the ranking picks. */
    val cache: LyricsCache? = null,
    /** App/session owner for lookups observed by screens; screen cancellation only detaches a collector. */
    private val sessionScope: CoroutineScope? = null,
) {
    private data class SessionKey(val query: LyricsQuery, val preferences: LyricsPreferences?)
    private data class LookupSession(
        val state: MutableStateFlow<LyricsOutcome?>,
        val job: Job,
    )

    private val sessionsLock = Any()
    private val sessions = mutableMapOf<SessionKey, LookupSession>()

    /**
     * A hot result stream owned by the app, not by the composable that happens to display it.
     * A screen can stop collecting on Back; another screen opening the same track attaches to the
     * same in-flight provider work. Completed outcomes are written through [lookup]'s normal cache.
     */
    fun observe(query: LyricsQuery, preferences: LyricsPreferences? = null): StateFlow<LyricsOutcome?>? {
        val owner = sessionScope ?: return null
        val key = SessionKey(query, preferences?.normalized())
        synchronized(sessionsLock) {
            // Match the UI's keyed-effect behavior when the active track or source policy changes:
            // abandon stale work for this cache identity, but keep one shared request for screens
            // observing the same track and settings.
            val cacheKey = keyFor(query)
            val stale = sessions.keys.filter {
                it != key && keyFor(it.query) == cacheKey
            }
            stale.forEach { oldKey -> sessions.remove(oldKey)?.job?.cancel() }
            sessions[key]?.let { return it.state.asStateFlow() }
            val state = MutableStateFlow<LyricsOutcome?>(null)
            val job = owner.launch(start = CoroutineStart.LAZY) {
                try {
                    val outcome = lookup(query, preferences) { update -> state.value = update }
                    state.value = outcome
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    state.value = LyricsOutcome.NotFound
                } finally {
                    synchronized(sessionsLock) {
                        if (sessions[key]?.state === state) sessions.remove(key)
                    }
                }
            }
            sessions[key] = LookupSession(state, job)
            job.start()
            return state.asStateFlow()
        }
    }
    companion object {
        /**
         * Bump whenever a release changes what a provider can answer.
         *
         * A cached entry records which providers "answered", and a provider that was broken
         * answered with nothing - so without this, tracks played before the fix would keep their
         * old sheet for the cache's sixty days and never ask the repaired sources.
         */
        const val CACHE_REVISION = 2

        /**
         * The cache key for a query.
         *
         * The track id when there is one, because that is the only identifier that cannot be
         * wrong about which recording this is. Without one - a queue entry from a head unit, say
         * - the folded title and artist stand in, which is exactly as precise as the search the
         * providers will be given anyway.
         */
        fun keyFor(query: LyricsQuery): String =
            query.cacheKey?.takeIf { it.isNotBlank() }
                ?: query.trackId?.takeIf { it.isNotEmpty() }?.let { "$it:lyrics" }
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
                // Apple Music sources first: they return the finest word/syllable timing and are
                // the priority chosen for Trosic's fresh-install settings.
                LrcRedProvider(http),
                BinimumProvider(http),
                BetterLyricsProvider(http),
                LyricsPlusProvider(http),
                UnisonProvider(http),
                KugouProvider(http),
                LrcLibProvider(http),
                // Trosic-only catalogue/provider integrations follow the matched BitChord set.
                DeezerProvider(api),
                NeteaseProvider(http),
            )
    }

    /** The tie-break order for the registered providers on a fresh install. */
    val priority: List<String> get() = providers.map { it.name }

    /**
     * Every usable sheet, best first. When settings are supplied, disabled sources are never
     * contacted and the saved source order controls same-quality ties.
     *
     * Asks all providers concurrently on [Dispatchers.IO], gives each one [timeoutMs], and ranks
     * whatever arrived. An empty list means "nothing found", which is a normal answer for an
     * instrumental and for a track nobody has transcribed.
     */
    suspend fun search(
        query: LyricsQuery,
        preferences: LyricsPreferences? = null,
    ): List<LyricsHit> {
        if (preferences != null && (!preferences.enabled || !preferences.onlineLookupEnabled)) return emptyList()
        val selected = providersToAsk(query, preferences)
        val wordFirst = preferences?.preferWordSynced ?: preferWordSynced
        val sourceOrder = preferences?.normalized()?.sourceOrder ?: priority
        val asked = ask(selected, query)
        return rank(
            asked.flatMap { it.hits },
            query = query,
            priority = sourceOrder,
            preferWordSynced = wordFirst,
        )
    }

    private fun providersToAsk(
        query: LyricsQuery,
        preferences: LyricsPreferences? = null,
    ): List<LyricsProvider> {
        if (preferences != null && !preferences.enabled) return emptyList()
        val configured = preferences?.normalized()
        val enabled = configured?.enabledSources
        val orderedNames = configured?.sourceOrder
        val candidates = when {
            enabled == null -> providers
            orderedNames != null -> orderedNames.mapNotNull { name ->
                providers.firstOrNull { it.name == name && name in enabled }
            }
            else -> providers.filter { it.name in enabled }
        }
        // Without a title there is nothing to search for; only the providers that work by id
        // can still answer.
        return candidates.filter {
            query.title.isNotBlank() ||
                (it.answersByIdOnly && !query.trackId.isNullOrBlank()) ||
                (it.answersByIsrcOnly && !query.isrc.isNullOrBlank())
        }
    }

    /** One provider's reply. [replied] is false for a failure or a timeout, so it can be retried. */
    private data class ProviderAnswer(
        val name: String,
        val hits: List<LyricsHit>,
        val replied: Boolean,
    )

    private suspend fun ask(
        asked: List<LyricsProvider>,
        query: LyricsQuery,
        stopOnWinner: Boolean = false,
        preferWordSynced: Boolean = this@LyricsLookup.preferWordSynced,
        priority: List<String> = this@LyricsLookup.priority,
        onAnswer: suspend (ProviderAnswer) -> Unit = {},
    ): List<ProviderAnswer> = coroutineScope {
        val knownIsrc = query.isrc?.let(LrcRedMatcher::canonicalIsrc)
        val providerSearchQuery = query.copy(
            title = query.title.forLyricsSearch(),
            artist = query.artist.artistForLyricsSearch(),
            isrc = knownIsrc,
        )
        val binimum = asked.firstOrNull { it is BinimumProvider } as? BinimumProvider
        val context = binimum?.requestContext(this)
        val providerQuery = if (context != null) {
            if (knownIsrc != null) {
                context.rememberKnownIsrc(knownIsrc)
            } else {
                val identified = withTimeoutOrNull(2_500L) {
                    try {
                        binimum?.identify(providerSearchQuery)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                context.rememberBinimum(identified)
            }
            providerSearchQuery.copy(isrc = knownIsrc ?: context.recordingIsrc)
        } else providerSearchQuery

        suspend fun askProviders(providers: List<LyricsProvider>): List<ProviderAnswer> = coroutineScope {
            val pending = providers.map { provider ->
                provider to async(Dispatchers.IO) {
                    withTimeoutOrNull(timeoutMs) {
                        try {
                            val hits = if (context == null) provider.search(providerQuery)
                                else provider.search(providerQuery, context)
                            ProviderAnswer(provider.name, hits, replied = true)
                        } catch (cancelled: CancellationException) {
                            // Do not turn a timeout or caller cancellation into a successful empty reply.
                            throw cancelled
                        } catch (_: Exception) {
                            ProviderAnswer(provider.name, emptyList(), replied = false)
                        }
                    } ?: ProviderAnswer(provider.name, emptyList(), replied = false)
                }
            }.toMutableList()
            val answers = mutableListOf<ProviderAnswer>()
            if (stopOnWinner) {
                try {
                    for ((_, job) in pending) {
                        val answer = job.await()
                        answers += answer
                        onAnswer(answer)
                        val winner = rank(
                            answers.flatMap { it.hits },
                            query = providerSearchQuery,
                            priority = priority,
                            preferWordSynced = preferWordSynced,
                        ).firstOrNull()
                        if (winner?.wordSynced == true || (!preferWordSynced && winner?.synced == true)) break
                    }
                    answers
                } finally {
                    pending.forEach { it.second.cancel() }
                }
            } else {
                while (pending.isNotEmpty()) {
                    val (index, answer) = select<Pair<Int, ProviderAnswer>> {
                        pending.forEachIndexed { index, (_, job) ->
                            job.onAwait { index to it }
                        }
                    }
                    pending.removeAt(index)
                    answers += answer
                    onAnswer(answer)
                }
                answers
            }
        }

        askProviders(asked)
    }

    /** The winning sheet, or null when nobody had one. */
    suspend fun best(query: LyricsQuery): LyricsHit? = search(query).firstOrNull()

    /**
     * The sheet to show for a track, from the cache when there is one.
     *
     * This is the entry point the screen calls. A cached *miss* is honoured too: a track nobody
     * has transcribed would otherwise re-ask every enabled provider on every open of the player,
     * issuing the same parallel requests forever for an answer that is not going to change.
     */
    suspend fun lookup(
        query: LyricsQuery,
        preferences: LyricsPreferences? = null,
        onUpdate: suspend (LyricsOutcome) -> Unit = {},
    ): LyricsOutcome {
        val target = cache
        if (preferences != null && !preferences.enabled) {
            onUpdate(LyricsOutcome.Disabled)
            return LyricsOutcome.Disabled
        }
        val wanted = providersToAsk(query, preferences)
        val wordFirst = preferences?.preferWordSynced ?: preferWordSynced
        val sourceOrder = preferences?.normalized()?.sourceOrder ?: priority
        if (target == null && preferences != null && !preferences.onlineLookupEnabled) {
            onUpdate(LyricsOutcome.NotFound)
            return LyricsOutcome.NotFound
        }
        if (target == null) {
            val received = mutableListOf<ProviderAnswer>()
            val answers = ask(
                wanted,
                query,
                stopOnWinner = true,
                preferWordSynced = wordFirst,
                priority = sourceOrder,
            ) { answer ->
                received += answer
                rank(
                    received.flatMap { it.hits },
                    query = query,
                    priority = sourceOrder,
                    preferWordSynced = wordFirst,
                ).firstOrNull()?.let { onUpdate(LyricsOutcome.Found(it, cached = false)) }
            }
            val hit = rank(
                answers.flatMap { it.hits },
                query = query,
                priority = sourceOrder,
                preferWordSynced = wordFirst,
            ).firstOrNull()
            val outcome = hit?.let { LyricsOutcome.Found(it, cached = false) } ?: LyricsOutcome.NotFound
            onUpdate(outcome)
            return outcome
        }

        val key = keyFor(query)
        // The stored setting signature makes order changes trigger a fresh ranking as well as
        // source toggles. Names are stable keys and cannot collide with a provider name.
        // CACHE_REVISION and the word-timing choice are part of it too: an entry written under
        // other rules - or by a build whose providers were broken - is asked again, not trusted.
        val enabled = wanted.map { it.name }.toSet() +
            "@order:${sourceOrder.joinToString("|")}" + "@word:$wordFirst" + "@rev:$CACHE_REVISION"
        val cached = target.read(key)
        val activeNames = wanted.map { it.name }.toSet()
        val priorHit = cached?.hit
            ?.takeIf { cached?.enabled == enabled || it.source in activeNames }
            ?.let { cachedHit ->
                rank(
                    listOf(cachedHit),
                    query = query,
                    priority = sourceOrder,
                    preferWordSynced = wordFirst,
                ).firstOrNull()
            }
        if (preferences != null && !preferences.onlineLookupEnabled) {
            val outcome = priorHit?.let { LyricsOutcome.Found(it, cached = true) } ?: LyricsOutcome.NotFound
            onUpdate(outcome)
            return outcome
        }
        val cacheStillApplies = cached?.hit == null || priorHit != null
        if (cached != null && cacheStillApplies && cached.enabled == enabled &&
            wanted.all { it.name in cached.answered }
        ) {
            val outcome = priorHit?.let { LyricsOutcome.Found(it, cached = true) } ?: LyricsOutcome.NotFound
            onUpdate(outcome)
            return outcome
        }

        // A usable cached sheet is shown immediately. Pending providers may improve it, but cannot
        // put the known answer back behind a loading state.
        priorHit?.let { onUpdate(LyricsOutcome.Found(it, cached = true)) }
        val pending = if (cached?.enabled == enabled && cacheStillApplies) {
            wanted.filter { it.name !in cached.answered }
        } else {
            wanted
        }
        val queryForProviders = query.copy(isrc = query.isrc?.takeIf(String::isNotBlank) ?: cached?.hit?.isrc)
        val received = mutableListOf<ProviderAnswer>()
        val answers = ask(
            pending,
            queryForProviders,
            stopOnWinner = true,
            preferWordSynced = wordFirst,
            priority = sourceOrder,
        ) { answer ->
            received += answer
            val improved = rank(
                listOfNotNull(priorHit) + received.flatMap { it.hits },
                query = query,
                priority = sourceOrder,
                preferWordSynced = wordFirst,
            ).firstOrNull()
            improved?.let { onUpdate(LyricsOutcome.Found(it, cached = it == priorHit)) }
        }
        val hit = rank(
            listOfNotNull(priorHit) + answers.flatMap { it.hits },
            query = query,
            priority = sourceOrder,
            preferWordSynced = wordFirst,
        ).firstOrNull()
        val answered = (if (cached?.enabled == enabled && cacheStillApplies) cached.answered else emptySet()) +
            answers.filter { it.replied }.map { it.name }
        // Stored either way. The miss is the entry that saves the next lookup's requests; the
        // answered set makes sure it only saves the requests that actually got an answer.
        target.write(key, hit, answered, enabled)
        val outcome = hit?.let { LyricsOutcome.Found(it, cached = it == priorHit) } ?: LyricsOutcome.NotFound
        onUpdate(outcome)
        return outcome
    }
}

/** What a lookup came back with. */
sealed class LyricsOutcome {
    /** [cached] is true when the sheet came from the cache and no provider was asked. */
    data class Found(val hit: LyricsHit, val cached: Boolean) : LyricsOutcome()

    /** Lyrics are switched off; no source is contacted. */
    object Disabled : LyricsOutcome()

    /** Nobody had a usable sheet. A normal answer, and the one that gets cached as a miss. */
    object NotFound : LyricsOutcome()
}
