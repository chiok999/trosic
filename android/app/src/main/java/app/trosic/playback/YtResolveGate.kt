package app.trosic.playback

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Makes sure one video is resolved once, even when several callers ask at the same time.
 *
 * ## The bug it prevents
 *
 * Resolving a track is expensive: a PO token may need to be minted, which binds a service and
 * runs JavaScript in another process. A queue that skips quickly asks for the *same* video more
 * than once in the ordinary course of things:
 *
 * - the player prepares an item while the UI is still showing the previous one
 * - a retry fires while the first attempt is still running
 * - the user taps next twice
 *
 * The token provider has its own single-flight keyed by video id, so the *mint* is already
 * deduplicated - but the resolve around it is not, and two resolves racing on one video means
 * two player responses, two decisions about which client to use, and one of them discarded.
 *
 * ## Why a ConcurrentHashMap rather than a Mutex
 *
 * A `Mutex` would work for the lookup, but not for the removal: `invokeOnCompletion` fires on
 * whichever thread completed the job, and suspending there - or re-entering the same mutex -
 * is a deadlock waiting to happen. Guarding one map with two different locks is worse still: a
 * suspend mutex for reads and `synchronized` for writes is a data race that looks correct.
 *
 * `ConcurrentHashMap` gives one lock with a non-suspending API, so the same map is consistently
 * protected and completion can clean up from any thread.
 *
 * `computeIfAbsent` is the operation that matters: it makes lookup-and-create atomic, so "two
 * callers, one job" is a guarantee rather than a likely outcome.
 *
 * ## Why the entry is removed on completion
 *
 * A resolved URL expires in about six hours, and an entry kept after completion would pin a dead
 * URL for the life of the process. Removing it means a later resolve - a re-resolve after a 403,
 * or the same track queued again tomorrow - starts fresh, which is what the expiry demands.
 */
internal class YtResolveGate {

    private val inFlight = ConcurrentHashMap<String, Deferred<Any?>>()

    /**
     * The scope created jobs run in.
     *
     * A supervisor, deliberately: one failed resolve must not cancel its siblings, because a
     * queue skipping through three tracks should not lose the fourth to an unrelated failure.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Returns the in-flight job for [key], starting one if none exists.
     *
     * [start] is a suspend lambda, which is already lazy - the body only runs when a coroutine
     * invokes it, so no work happens for a caller who finds an existing job. That laziness is
     * why there is no extra `() ->` wrapper: an earlier version had one, and it made every call
     * site read `join(key) { { work() } }` for no benefit.
     *
     * [start] is invoked inside `computeIfAbsent`, which holds the bin lock, so the launch must
     * not block. `async` with the default start simply hands the coroutine to the dispatcher.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> join(key: String, start: suspend () -> T): Deferred<T> {
        val created =
            inFlight.computeIfAbsent(key) {
                val job = scope.async { start() }
                job.invokeOnCompletion {
                    // Racy by design and correct: a later join may already have replaced this
                    // entry, and removing a newer job because an older one finished would
                    // reintroduce exactly the duplicate this class exists to prevent.
                    inFlight.remove(key, job)
                }
                job as Deferred<Any?>
            }
        return created as Deferred<T>
    }

    /** How many resolves are currently running. For tests, not for logic. */
    fun inFlightCount(): Int = inFlight.size

    /** Test hook: drop everything. Never called in production. */
    fun clearForTest() = inFlight.clear()
}
