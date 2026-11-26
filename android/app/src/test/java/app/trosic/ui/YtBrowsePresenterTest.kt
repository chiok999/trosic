package app.trosic.ui

import app.trosic.youtube.YtCatalog
import app.trosic.youtube.YtTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The YouTube browse state machine.
 *
 * Every interesting behaviour here is about a request being replaced, failing, or arriving out of
 * order, so this uses real coroutines and a fake catalogue that it can hold open. A version of
 * this class whose "last request wins" logic is only tested with instant answers would pass and
 * still show results for the wrong query on a phone.
 */
class YtBrowsePresenterTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun track(id: String, title: String = "Track $id"): YtTrack =
        YtTrack(videoId = id, title = title)

    /** A catalogue whose calls block until the test releases them. */
    private class FakeCatalog : YtCatalog {
        val homeCalls = mutableListOf<String>()
        val searchCalls = mutableListOf<String>()
        val relatedCalls = mutableListOf<String>()

        var homeGate: CompletableDeferred<Unit>? = null
        var searchGate: CompletableDeferred<Unit>? = null

        var homeResult: List<YtTrack> = emptyList()
        var searchResult: List<YtTrack> = emptyList()
        var relatedResult: List<YtTrack> = emptyList()
        var failure: Exception? = null

        override suspend fun home(limit: Int): List<YtTrack> {
            homeCalls += "home"
            homeGate?.await()
            failure?.let { throw it }
            return homeResult
        }

        override suspend fun searchSongs(query: String, limit: Int): List<YtTrack> {
            searchCalls += query
            searchGate?.await()
            failure?.let { throw it }
            return searchResult
        }

        override suspend fun related(videoId: String, limit: Int): List<YtTrack> {
            relatedCalls += videoId
            return relatedResult
        }
    }

    private suspend fun awaitState(
        presenter: YtBrowsePresenter,
        message: String,
        predicate: (YtBrowseState) -> Boolean,
    ): YtBrowseState =
        withTimeout(5_000) {
            while (true) {
                val current = presenter.state.value
                if (predicate(current)) return@withTimeout current
                delay(5)
            }
            @Suppress("UNREACHABLE_CODE")
            presenter.state.value
        }

    @Test
    fun `the initial state is idle, not an empty result`() {
        val presenter = YtBrowsePresenter(FakeCatalog(), scope)
        assertEquals(YtBrowseState.Idle, presenter.state.value)
    }

    @Test
    fun `a blank query never reaches the network`() = runBlocking {
        val catalog = FakeCatalog()
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("   ")

        assertEquals("an empty box is not a search for the empty string", emptyList<String>(), catalog.searchCalls)
        assertEquals(YtBrowseState.Idle, presenter.state.value)
    }

    @Test
    fun `a query is trimmed before it is sent`() = runBlocking {
        val catalog = FakeCatalog()
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("  daft punk  ")
        awaitState(presenter, "results arrive") { it is YtBrowseState.Results }

        assertEquals(listOf("daft punk"), catalog.searchCalls)
    }

    @Test
    fun `a second search cancels the first, and only the second's results are shown`() = runBlocking {
        val catalog = FakeCatalog()
        val firstGate = CompletableDeferred<Unit>()
        catalog.searchGate = firstGate
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("first")
        awaitState(presenter, "first request starts") { catalog.searchCalls.size == 1 }

        // The user types more. The first request is still blocked; the second must replace it.
        catalog.searchGate = null
        catalog.searchResult = listOf(track("second-id"))
        presenter.search("second")

        val shown = awaitState(presenter, "second results") { it is YtBrowseState.Results }
        val results = shown as YtBrowseState.Results

        assertEquals("second", results.query)
        assertEquals(listOf("second-id"), results.tracks.map { it.videoId })

        // Releasing the abandoned first request must not overwrite what the user is looking at.
        firstGate.complete(Unit)
        delay(100)
        assertEquals(
            "a cancelled search must not replace a newer one",
            "second",
            (presenter.state.value as YtBrowseState.Results).query,
        )
    }

    @Test
    fun `an empty result is an answer, not an error`() = runBlocking {
        val catalog = FakeCatalog()
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("nothing matches this")
        val shown = awaitState(presenter, "results") { it is YtBrowseState.Results }

        val results = shown as YtBrowseState.Results
        assertTrue("an empty list with no error is a genuine no-match", results.tracks.isEmpty())
        assertEquals(null, results.error)
    }

    @Test
    fun `a failed search reports the reason and the query, not an empty result`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.failure = IllegalStateException("the network is down")
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("kate bush")
        val shown = awaitState(presenter, "failure") { it is YtBrowseState.Failed }

        val failed = shown as YtBrowseState.Failed
        assertEquals("kate bush", failed.query)
        assertEquals("the network is down", failed.reason)
    }

    @Test
    fun `a failure with no message still says something rather than nothing`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.failure = IllegalStateException()
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("x")
        val shown = awaitState(presenter, "failure") { it is YtBrowseState.Failed }

        assertTrue(
            "a blank reason would render as an empty banner",
            (shown as YtBrowseState.Failed).reason.isNotBlank(),
        )
    }

    @Test
    fun `the home feed loads and reports its tracks`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.homeResult = listOf(track("a"), track("b"))
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.home()
        val shown = awaitState(presenter, "home") { it is YtBrowseState.Home }

        assertEquals(listOf("a", "b"), (shown as YtBrowseState.Home).tracks.map { it.videoId })
    }

    @Test
    fun `a failed home load is a failure state, not an empty home`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.failure = RuntimeException("refused")
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.home()
        val shown = awaitState(presenter, "failure") { it is YtBrowseState.Failed }

        // The distinction matters: an empty home would render as "nothing to play", which reads
        // as a fact about the catalogue rather than about the request.
        assertEquals(null, (shown as YtBrowseState.Failed).query)
    }

    @Test
    fun `related keeps the seed title for the heading`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.relatedResult = listOf(track("r1"))
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.related("seed-id", "The Seed Song")
        val shown = awaitState(presenter, "related") { it is YtBrowseState.Related && it.tracks.isNotEmpty() }

        val related = shown as YtBrowseState.Related
        assertEquals("seed-id", related.videoId)
        assertEquals("The Seed Song", related.seedTitle)
        assertEquals(listOf("r1"), related.tracks.map { it.videoId })
    }

    @Test
    fun `reset returns to idle and cancels what was running`() = runBlocking {
        val catalog = FakeCatalog()
        catalog.searchGate = CompletableDeferred()
        val presenter = YtBrowsePresenter(catalog, scope)

        presenter.search("something")
        awaitState(presenter, "request starts") { catalog.searchCalls.isNotEmpty() }

        presenter.reset()

        assertEquals(YtBrowseState.Idle, presenter.state.value)
    }
}
