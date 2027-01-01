package app.trosic.core.deezer

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Sonora library engine (docs/sonora/library.md): parts landing one by one, per-section
 * snapshot keeping, favourite edits laid over in-flight loads, undoable delayed removals and
 * debounced reorder writes. The queue-based tests mirror [LibraryStep5PresenterTest]'s
 * harness; the landing/overlay tests need one gateway answer held open, so they run the
 * presenter on a real dispatcher against [RoutedHttp], which answers by method instead of by
 * queue position and can hold the favourite-tracks answer on a latch.
 */
class LibrarySonoraEngineTest {

    private val userResults =
        """{"USER":{"USER_ID":123456,"BLOG_NAME":"listener","LOVEDTRACKS_ID":"777",
            "OPTIONS":{"license_token":"lt"}},"checkForm":"csrf"}""".trimIndent()

    private val homeResults = """
        {"sections":[
          {"title":"Mixes","layout":"grid","items":[
            {"type":"album","data":{"ALB_ID":"302127","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk"}}]}
        ]}
    """.trimIndent()

    private val savedArtistsResults = """{"TAB":{"artists":{"data":[]}}}"""

    private class FakeSettings(override val arl: String?) : AppSettings {
        override val locale: DeezerLocale = DeezerLocale()
        override fun saveArl(arl: String?) {}
    }

    private fun TestScope.signedInPresenter(
        http: FakeHttp,
        cache: MetadataCache? = null,
    ): BrowsePresenter {
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(
            this,
            DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined),
            FakeSettings("the-arL"),
            io = StandardTestDispatcher(testScheduler),
            metadataCache = cache,
        )
        presenter.start()
        return presenter
    }

    private fun tracksPage(title: String = "Loved", id: String = "1"): String =
        """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":1},"SONGS":{"total":1,"data":[{"SNG_ID":"$id","SNG_TITLE":"$title"}]}}"""

    private fun emptyTracksPage(): String =
        """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":0},"SONGS":{"total":0,"data":[]}}"""

    private fun profileAlbums(title: String): String =
        """{"TAB":{"albums":{"data":[{"ALB_ID":"302127","ALB_TITLE":"$title","ART_NAME":"Daft Punk"}]}}}"""

    private fun emptyAlbumsPage(): String = """{"TAB":{"albums":{"data":[]}}}"""

    private fun artistsPage(name: String = "Daft Punk"): String =
        """{"TAB":{"artists":{"data":[{"ART_ID":"27","ART_NAME":"$name"}]}}}"""

    private fun playlistsPage(title: String = "Mix"): String =
        """{"TAB":{"playlists":{"data":[{"PLAYLIST_ID":"900","TITLE":"$title"}]}}}"""

    private fun emptyPlaylistsPage(): String = """{"TAB":{"playlists":{"data":[]}}}"""

    /** One successful answer per section request, in request order, tab pages terminated. */
    private fun enqueueLibraryPages(http: FakeHttp) {
        http.enqueueResults(tracksPage())
        http.enqueueResults(profileAlbums("Discovery"))
        http.enqueueResults(emptyAlbumsPage())
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(playlistsPage())
        http.enqueueResults(emptyPlaylistsPage())
    }

    private fun library(state: BrowseState): BrowseState.Library = state as BrowseState.Library

    // ------------------------------------------------------------------ settle rule

    @Test
    fun `the shelf settles failed only when every fatal part failed with nothing to show`() {
        val fatal = mapOf(
            LibrarySection.TRACKS to "t",
            LibrarySection.PLAYLISTS to "p",
            LibrarySection.ALBUMS to "a",
        )
        assertEquals("t p a", LibrarySettle.settledError(fatal, hasContent = false))
        assertNull(LibrarySettle.settledError(fatal, hasContent = true))
        assertNull(LibrarySettle.settledError(fatal - LibrarySection.ALBUMS, hasContent = false))
        assertNull(LibrarySettle.settledError(emptyMap(), hasContent = false))
    }

    // ------------------------------------------------------------------ snapshots

    @Test
    fun `per-section stamps round-trip and library rows read at any age`() {
        val file = File.createTempFile("trosic-stamps", ".json").also { it.deleteOnExit() }
        val cache = MetadataCache(file)
        cache.save(
            MetadataSnapshot(
                libraryTracks = listOf(
                    CachedTrack(id = "1", title = "Loved", artist = null, imageUrl = null, durationSeconds = null),
                ),
                librarySavedAt = mapOf("tracks" to 123L, "albums" to 456L),
                savedAt = 0L,
            ),
        )
        val read = cache.load()!!
        assertEquals(123L, read.librarySavedAt["tracks"])
        assertEquals(456L, read.librarySavedAt["albums"])
        assertEquals("Loved", read.libraryTracks.single().title)
        // The home block still ages out; the library rows stay readable - priming ignores age
        // and sheds them only when fresh rows land.
        assertTrue(read.isStale)

        // A pre-stamps file (older build) reads with empty stamps, rows intact.
        file.writeText("""{"library":{"tracks":[{"i":"9","ti":"Old"}]},"savedAt":0}""")
        val legacy = cache.load()!!
        assertEquals("Old", legacy.libraryTracks.single().title)
        assertTrue(legacy.librarySavedAt.isEmpty())
    }

    @Test
    fun `a refused section keeps its disk rows and stamp while landed sections move on`() = runTest {
        val file = File.createTempFile("trosic-keep", ".json").also { it.deleteOnExit() }
        val firstHttp = FakeHttp()
        val first = signedInPresenter(firstHttp, MetadataCache(file))
        advanceUntilIdle()
        enqueueLibraryPages(firstHttp)
        first.loadLibraryAll()
        advanceUntilIdle()
        assertEquals("Discovery", library(first.state.value).albums.single().title)
        val kept = MetadataCache(file).load()!!
        assertEquals(
            setOf("tracks", "albums", "artists", "playlists"),
            kept.librarySavedAt.keys,
        )

        // Cold start over the same file: albums refused, tracks/providers newer.
        val secondHttp = FakeHttp()
        val second = signedInPresenter(secondHttp, MetadataCache(file))
        advanceUntilIdle()
        secondHttp.enqueueResults(tracksPage("Loved Again"))
        secondHttp.enqueueResults("{}", """{"QUOTA_EXCEEDED":1}""")
        secondHttp.enqueueResults(artistsPage())
        secondHttp.enqueueResults(savedArtistsResults)
        secondHttp.enqueueResults(playlistsPage())
        secondHttp.enqueueResults(emptyPlaylistsPage())
        second.loadLibraryAll()
        advanceUntilIdle()

        val loaded = library(second.state.value)
        assertEquals("Loved Again", loaded.tracks.single().title)
        assertEquals("Discovery", loaded.albums.single().title)
        assertEquals(setOf(LibrarySection.ALBUMS), loaded.sectionErrors.keys)

        val after = MetadataCache(file).load()!!
        assertEquals("Discovery", after.libraryAlbums.single().title)
        assertEquals(kept.librarySavedAt["albums"], after.librarySavedAt["albums"])
        assertEquals("Loved Again", after.libraryTracks.single().title)
        assertTrue(after.librarySavedAt["tracks"]!! >= kept.librarySavedAt["tracks"]!!)
    }

    // ------------------------------------------------------------------ undoable removals

    private fun loadedFavourites(presenter: BrowsePresenter, http: FakeHttp, scope: TestScope) {
        http.enqueueResults(tracksPage())
        presenter.showFavourites()
        scope.run { advanceUntilIdle() }
        val loaded = presenter.state.value as BrowseState.Favourites
        assertEquals(1, loaded.tracks.size)
    }

    @Test
    fun `unfavouriting waits out the undo window and undo beats the write`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        loadedFavourites(presenter, http, this)

        val token = presenter.removeFavouriteTrackDelayed("1")
        assertNotNull(token)
        // Gone locally at once, not yet asked of the gateway.
        assertTrue((presenter.state.value as BrowseState.Favourites).tracks.isEmpty())
        assertTrue(http.requests.none { it.url.contains("favorite_song.remove") })

        assertTrue(presenter.undoPendingRemoval(token!!))
        assertEquals(1, (presenter.state.value as BrowseState.Favourites).tracks.size)

        advanceTimeBy(REMOVAL_UNDO_WINDOW_MS + 1_000)
        advanceUntilIdle()
        assertTrue(http.requests.none { it.url.contains("favorite_song.remove") })
        assertEquals(1, (presenter.state.value as BrowseState.Favourites).tracks.size)
    }

    @Test
    fun `unfavouriting writes once the window closes`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        loadedFavourites(presenter, http, this)

        presenter.removeFavouriteTrackDelayed("1")
        http.enqueueResults("{}") // favorite_song.remove
        http.enqueueResults(emptyTracksPage()) // verification refresh
        advanceTimeBy(REMOVAL_UNDO_WINDOW_MS)
        advanceUntilIdle()

        assertEquals(1, http.callsTo("favorite_song.remove").size)
        assertTrue((presenter.state.value as BrowseState.Favourites).tracks.isEmpty())
    }

    // ------------------------------------------------------------------ section-scoped reload

    @Test
    fun `reloading one section refetches only that section`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)
        presenter.loadLibraryAll()
        advanceUntilIdle()
        val albumCallsBefore = http.requests.count { (it.body ?: "").contains("\"albums\"") }

        http.enqueueResults(playlistsPage("Mix Again"))
        http.enqueueResults(emptyPlaylistsPage())
        presenter.reloadLibrarySection(LibrarySection.PLAYLISTS)
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertEquals("Mix Again", loaded.playlists.single().title)
        assertEquals("Discovery", loaded.albums.single().title)
        assertEquals(
            albumCallsBefore,
            http.requests.count { (it.body ?: "").contains("\"albums\"") },
        )
        assertEquals(0, http.pending)
    }

    // ------------------------------------------------------------------ debounced reorder

    @Test
    fun `rapid playlist moves coalesce into one gateway write`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(
            """{"DATA":{"PLAYLIST_ID":"900","TITLE":"Mix","NB_SONG":3,"PARENT_USER_ID":"123456"},
               "SONGS":{"total":3,"data":[
                 {"SNG_ID":"1","SNG_TITLE":"One"},
                 {"SNG_ID":"2","SNG_TITLE":"Two"},
                 {"SNG_ID":"3","SNG_TITLE":"Three"}]}}""".trimIndent(),
        )
        presenter.openPlaylist("900")
        advanceUntilIdle()
        val detail = presenter.state.value as BrowseState.Detail
        assertTrue("fixture must be movable, was ${detail.reorder}", detail.reorder.movable)

        assertTrue(presenter.moveTrack(0, 1))
        assertTrue(presenter.moveTrack(1, 2))

        // The write, when the pause comes: read the full order back, then send the new one.
        http.enqueueResults(
            """{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"},{"SNG_ID":"3"}],"total":3}""",
        )
        http.enqueueResults("{}") // playlist.updateOrder
        advanceTimeBy(700)
        advanceUntilIdle()

        assertEquals(1, http.callsTo("playlist.updateOrder").size)
        val shown = presenter.state.value as BrowseState.Detail
        assertEquals(listOf("2", "3", "1"), shown.tracks.map { it.id })
    }

    // ------------------------------------------------------------------ gated landing + overlay

    /**
     * Answers by gateway method instead of queue order, so concurrent sections cannot eat
     * each other's fixtures. [tracksGate], when armed, holds the first favourite-tracks
     * answer open: the section is genuinely in flight while the others land.
     */
    private inner class RoutedHttp : Http {
        val requests = CopyOnWriteArrayList<HttpRequest>()
        @Volatile var gateEntered = CountDownLatch(1)
        @Volatile var tracksGate: CountDownLatch? = null
        private val tabCalls = ConcurrentHashMap<String, Int>()

        private fun envelope(results: String) =
            HttpResponse(200, """{"results":$results,"error":[]}""", emptyMap())

        override fun execute(request: HttpRequest): HttpResponse {
            requests.add(request)
            val method = request.url.substringAfter("method=", "").substringBefore('&')
            return when (method) {
                DeezerApi.METHOD_PING -> envelope("""{"SESSION":"session-id"}""")
                DeezerApi.METHOD_USER_DATA -> envelope(userResults)
                "deezer.pagePlaylist" -> {
                    gateEntered.countDown()
                    tracksGate?.await(15, TimeUnit.SECONDS)
                    envelope(
                        """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":2},"SONGS":{"total":2,"data":[
                          {"SNG_ID":"1","SNG_TITLE":"Loved"},{"SNG_ID":"2","SNG_TITLE":"Second"}]}}""",
                    )
                }
                "deezer.pageProfile" -> {
                    val body = request.body.orEmpty()
                    val tab = listOf("albums", "artists", "playlists").first { body.contains("\"$it\"") }
                    val call = tabCalls.merge(tab, 1) { a, b -> a + b } ?: 1
                    val data = if (call > 1) {
                        "[]"
                    } else {
                        when (tab) {
                            "albums" -> """[{"ALB_ID":"302127","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk"}]"""
                            "artists" -> """[{"ART_ID":"27","ART_NAME":"Daft Punk"}]"""
                            else -> """[{"PLAYLIST_ID":"900","TITLE":"Mix"}]"""
                        }
                    }
                    envelope("""{"TAB":{"$tab":{"data":$data}}}""")
                }
                else -> envelope("{}")
            }
        }
    }

    private fun TestScope.gatedPresenter(http: RoutedHttp): BrowsePresenter {
        val presenter = BrowsePresenter(
            this,
            DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined),
            FakeSettings("the-arL"),
            io = Dispatchers.Default,
        )
        presenter.start()
        return presenter
    }

    private fun awaitCondition(description: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(10)
        }
        assertTrue("timed out waiting for: $description", check())
    }

    @Test
    fun `sections publish as they land while favourite tracks are still in flight`() = runTest {
        val http = RoutedHttp()
        val presenter = gatedPresenter(http)
        awaitCondition("home after sign-in") { presenter.state.value is BrowseState.Home }

        http.tracksGate = CountDownLatch(1)
        presenter.loadLibraryAll()
        awaitCondition("albums landed while tracks gated, still busy") {
            val landed = presenter.state.value as? BrowseState.Library
            landed != null && landed.busy && landed.albums.isNotEmpty() && landed.tracks.isEmpty()
        }

        http.tracksGate?.countDown()
        awaitCondition("library settled") {
            val landed = presenter.state.value as? BrowseState.Library
            landed != null && !landed.busy && landed.tracks.isNotEmpty()
        }
        val settled = library(presenter.state.value)
        assertEquals(2, settled.tracks.size)
        assertEquals("Discovery", settled.albums.single().title)
        assertEquals("Daft Punk", settled.artists.single().name)
        assertEquals("Mix", settled.playlists.single().title)
        assertTrue(settled.sectionErrors.isEmpty())
    }

    @Test
    fun `an unfavourite during a library load is laid over that load's answer`() = runTest {
        val http = RoutedHttp()
        val presenter = gatedPresenter(http)
        awaitCondition("home after sign-in") { presenter.state.value is BrowseState.Home }

        presenter.showFavourites()
        awaitCondition("favourites loaded") {
            (presenter.state.value as? BrowseState.Favourites)?.tracks?.size == 2
        }

        http.tracksGate = CountDownLatch(1)
        http.gateEntered = CountDownLatch(1)
        presenter.loadLibraryAll()
        assertTrue("tracks fetch reached the gate", http.gateEntered.await(15, TimeUnit.SECONDS))

        val token = presenter.removeFavouriteTrackDelayed("1")
        assertNotNull("the track is in the loaded favourites, so the delayed path applies", token)

        http.tracksGate?.countDown()
        awaitCondition("library settled without the unliked track") {
            val landed = presenter.state.value as? BrowseState.Library
            landed != null && !landed.busy && landed.tracks.map { it.id } == listOf("2")
        }

        assertTrue(presenter.undoPendingRemoval(token!!))
        awaitCondition("undo put the track back") {
            (presenter.state.value as? BrowseState.Library)?.tracks?.any { it.id == "1" } == true
        }
    }
}
