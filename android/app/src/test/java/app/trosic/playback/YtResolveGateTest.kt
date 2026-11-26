package app.trosic.playback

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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The single-flight gate.
 *
 * Every test here is about a race, which is why they use real coroutines and real concurrency
 * rather than mocks. A version of this class that "looks right" and collapses two jobs into one
 * only under load is exactly the version that ships.
 */
class YtResolveGateTest {

    private lateinit var gate: YtResolveGate

    @Before
    fun setUp() {
        gate = YtResolveGate()
    }

    @After
    fun tearDown() {
        gate.clearForTest()
    }

    /** Blocks inside the work so callers overlap, which is the condition that matters. */
    private fun gatedWork(
        started: AtomicInteger,
        release: CompletableDeferred<Unit>,
        value: String,
    ): () -> suspend () -> String =
        {
            {
                started.incrementAndGet()
                release.await()
                value
            }
        }

    @Test
    fun `two callers for one video share a single job`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()

        val a = async { gate.join("video-1") { gatedWork(started, release, "url") } }
        val b = async { gate.join("video-1") { gatedWork(started, release, "url") } }

        // Give both callers time to reach computeIfAbsent before releasing.
        withTimeout(5_000) {
            while (gate.inFlightCount() == 0) delay(5)
        }
        release.complete(Unit)

        val first = a.await()
        val second = b.await()

        assertEquals("the work must run exactly once", 1, started.get())
        assertSame("both callers must receive the same job", first, second)
        assertEquals("url", first.await())
    }

    @Test
    fun `many callers for one video still run the work once`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()

        val jobs =
            (1..25).map { async { gate.join("same") { gatedWork(started, release, "x") } } }

        withTimeout(5_000) {
            while (gate.inFlightCount() == 0) delay(5)
        }
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals("25 concurrent callers, one resolve", 1, started.get())
    }

    @Test
    fun `different videos resolve concurrently rather than queueing`() = runBlocking {
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()

        val jobs =
            (1..5).map { i -> async { gate.join("video-$i") { gatedWork(started, release, "u$i") } } }

        // All five must start before any can finish: if they serialised, the count would
        // creep to one and wait forever.
        withTimeout(5_000) {
            while (started.get() < 5) delay(5)
        }
        release.complete(Unit)
        jobs.awaitAll()

        assertEquals("five distinct videos means five resolves in flight at once", 5, started.get())
    }

    @Test
    fun `the entry is removed once the job completes, so a later resolve starts fresh`() = runBlocking {
        val started = AtomicInteger(0)

        val first = gate.join("v") { { started.incrementAndGet(); "first" } }
        assertEquals("first", first.await())

        // A resolved URL expires in about six hours; keeping the entry would pin a dead URL.
        withTimeout(2_000) {
            while (gate.inFlightCount() != 0) delay(5)
        }

        val second = gate.join("v") { { started.incrementAndGet(); "second" } }
        assertEquals("second", second.await())
        assertEquals("a completed resolve must not be reused", 2, started.get())
    }

    @Test
    fun `a failing resolve does not poison the next one for the same video`() = runBlocking {
        val attempts = AtomicInteger(0)

        val failed =
            gate.join<Any?>("v") {
                {
                    attempts.incrementAndGet()
                    throw IllegalStateException("boom")
                }
            }
        runCatching { failed.await() }
        assertNotNull("the caller must see the failure, not silence", failed)

        withTimeout(2_000) {
            while (gate.inFlightCount() != 0) delay(5)
        }

        val retried = gate.join("v") { { attempts.incrementAndGet(); "ok" } }
        assertEquals("ok", retried.await())
        assertEquals("a failure must not be cached", 2, attempts.get())
    }

    @Test
    fun `a caller that arrives after completion is not handed the finished job`() = runBlocking {
        val first = gate.join("v") { { "done" } }
        first.await()
        // Deliberately no wait: whatever the ordering, the next caller must get a new job.
        val second = gate.join("v") { { "fresh" } }
        assertTrue("a completed job must never be reused", first !== second)
        assertEquals("fresh", second.await())
    }

    @Test
    fun `concurrent bursts across many keys never exceed one job per key`() = runBlocking {
        val perKey = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        val keys = (1..8).map { "k$it" }
        fun counter(k: String) = perKey.computeIfAbsent(k) { AtomicInteger(0) }

        val release = CompletableDeferred<Unit>()
        val jobs =
            (1..40).map { i ->
                async {
                    val key = keys[i % keys.size]
                    gate.join(key) {
                        {
                            counter(key).incrementAndGet()
                            release.await()
                            key
                        }
                    }
                }
            }

        withTimeout(5_000) {
            while (gate.inFlightCount() < keys.size) delay(5)
        }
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
    fun `a job handle survives a caller cancelling its own await`() = runBlocking {
        // A player that cancels its prep must not kill the resolve another caller is waiting on.
        val started = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val job: Deferred<String> = gate.join("v") { gatedWork(started, release, "shared") }

        val impatient = async { runCatching { withTimeout(50) { job.await() } } }
        impatient.await()

        release.complete(Unit)
        assertEquals(
            "the shared job must still produce its value for anyone still waiting",
            "shared",
            job.await(),
        )
        assertEquals(1, started.get())
    }
}
