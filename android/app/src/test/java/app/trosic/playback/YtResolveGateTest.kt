package app.trosic.playback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The single-flight gate.
 *
 * Every test here is about a race, which is why they use real coroutines and real concurrency
 * rather than mocks. A version of this class that "looks right" and collapses two jobs into one
 * only under load is exactly the version that ships.
 *
 * Types are written out rather than inferred throughout. The gate's signature involves a
 * `suspend () -> T` inside a `Deferred<T>`, which is more than the compiler can pin down from a
 * bare `async { }` in a test; the first version of this file leaned on inference and did not
 * compile.
 */
class YtResolveGateTest {

    private val gate = YtResolveGate()

    @After
    fun tearDown() {
        gate.clearForTest()
    }

    /**
     * Work that blocks until [release] completes, and counts its own invocations.
     *
     * Blocking inside the job is the point: it holds the entry open so a second caller arrives
     * while the first is genuinely in flight, rather than after it has already finished.
     */
    private class GatedWork(val started: AtomicInteger, val release: CompletableDeferred<Unit>) {
        suspend fun run(value: String): String {
            started.incrementAndGet()
            release.await()
            return value
        }
    }

    /** Waits for a condition without spinning forever if the code under test is wrong. */
    private suspend fun awaitUntil(message: String, condition: () -> Boolean) {
        withTimeout(5_000) {
            while (!condition()) delay(5)
        }
    }

    @Test
    fun `two callers for one video share a single job`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val work = GatedWork(started, release)

        val a: Deferred<Deferred<String>> = async { gate.join("video-1") { work.run("url") } }
        val b: Deferred<Deferred<String>> = async { gate.join("video-1") { work.run("url") } }

        awaitUntil("both callers reached the gate") { gate.inFlightCount() == 1 }
        release.complete(Unit)

        val first: Deferred<String> = a.await()
        val second: Deferred<String> = b.await()

        assertEquals("the work must run exactly once", 1, started.get())
        assertSame("both callers must receive the same job", first, second)
        assertEquals("url", first.await())
    }

    @Test
    fun `many callers for one video still run the work once`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val work = GatedWork(started, release)

        val jobs: List<Deferred<Deferred<String>>> =
            (1..25).map { async { gate.join("same") { work.run("x") } } }

        awaitUntil("the single job started") { gate.inFlightCount() == 1 }
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals("25 concurrent callers, one resolve", 1, started.get())
    }

    @Test
    fun `different videos resolve concurrently rather than queueing`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val work = GatedWork(started, release)

        val jobs: List<Deferred<Deferred<String>>> =
            (1..5).map { i -> async { gate.join("video-$i") { work.run("u$i") } } }

        // All five must be inside the work before any can finish: if they serialised, this
        // would never reach five and the timeout would fire.
        awaitUntil("five distinct videos are in flight at once") { started.get() == 5 }
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals("five distinct videos means five resolves at once", 5, started.get())
    }

    @Test
    fun `the entry is removed once the job completes, so a later resolve starts fresh`() =
        runBlocking {
            val started = AtomicInteger(0)

            val first: Deferred<String> =
                gate.join("v") {
                    started.incrementAndGet()
                    "first"
                }
            assertEquals("first", first.await())

            // A resolved URL expires in about six hours; keeping the entry would pin a dead URL.
            awaitUntil("the completed entry is gone") { gate.inFlightCount() == 0 }

            val second: Deferred<String> =
                gate.join("v") {
                    started.incrementAndGet()
                    "second"
                }
            assertEquals("second", second.await())
            assertEquals("a completed resolve must not be reused", 2, started.get())
        }

    @Test
    fun `a failing resolve does not poison the next one for the same video`() = runBlocking {
        val attempts = AtomicInteger(0)

        val failed: Deferred<String> =
            gate.join("v") {
                attempts.incrementAndGet()
                throw IllegalStateException("boom")
            }
        val observed = runCatching { failed.await() }
        assertEquals("the caller must see the failure, not silence", true, observed.isFailure)

        awaitUntil("the failed entry is gone") { gate.inFlightCount() == 0 }

        val retried: Deferred<String> =
            gate.join("v") {
                attempts.incrementAndGet()
                "ok"
            }
        assertEquals("ok", retried.await())
        assertEquals("a failure must not be cached", 2, attempts.get())
    }

    @Test
    fun `a caller that arrives after completion is not handed the finished job`() = runBlocking {
        val first: Deferred<String> = gate.join("v") { "done" }
        first.await()

        // Deliberately no wait: whatever the interleaving, the next caller gets a new job.
        val second: Deferred<String> = gate.join("v") { "fresh" }

        assertNotSame("a completed job must never be reused", first, second)
        assertEquals("fresh", second.await())
        assertEquals("done", first.await())
    }

    @Test
    fun `concurrent bursts across many keys never exceed one job per key`() = runBlocking {
        val perKey = ConcurrentHashMap<String, AtomicInteger>()
        val keys = (1..8).map { "k$it" }
        fun counter(key: String): AtomicInteger =
            perKey.computeIfAbsent(key) { AtomicInteger(0) }
        val release = CompletableDeferred<Unit>()

        val jobs: List<Deferred<Deferred<String>>> =
            (1..40).map { i ->
                val key = keys[i % keys.size]
                async {
                    gate.join(key) {
                        counter(key).incrementAndGet()
                        release.await()
                        key
                    }
                }
            }

        awaitUntil("all eight keys have a job") { gate.inFlightCount() == keys.size }
        release.complete(Unit)
        jobs.awaitAll()

        keys.forEach { key ->
            assertEquals("key $key must have resolved exactly once", 1, counter(key).get())
        }
    }

    @Test
    fun `the gate reports nothing in flight when idle`() {
        assertEquals(0, gate.inFlightCount())
    }

    @Test
    fun `one caller cancelling its await does not kill the job for another`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val work = GatedWork(started, release)

        val job: Deferred<String> = gate.join("v") { work.run("shared") }

        // A player that gives up on prep must not take the shared resolve down with it.
        val impatient = async { runCatching { withTimeout(50) { job.await() } } }
        assertEquals(true, impatient.await().isFailure)

        release.complete(Unit)
        assertEquals(
            "the shared job must still produce its value for anyone still waiting",
            "shared",
            job.await(),
        )
        assertEquals(1, started.get())
    }

    @Test
    fun `a throwing sibling does not cancel an unrelated in-flight resolve`() = runBlocking {
        // The supervisor is what makes this true; without it the gate would fail every other
        // track whenever one resolve threw.
        val release = CompletableDeferred<Unit>()

        val good: Deferred<String> =
            gate.join("healthy") {
                release.await()
                "fine"
            }
        val bad: Deferred<String> = gate.join("broken") { throw IllegalStateException("boom") }

        assertEquals(true, runCatching { bad.await() }.isFailure)
        release.complete(Unit)

        assertEquals("the unrelated resolve must survive", "fine", good.await())
    }
}
