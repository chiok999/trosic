package app.trosic.core.deezer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 5 of the Library audit: the Favourite tracks card must go back to the Library (M13), and
 * the grid's rename/delete/remove wrappers must hit the calls they name, preserving what a
 * rename must not destroy. Harness mirrors [BrowsePresenterTest]'s library fixtures.
 */
class LibraryStep5PresenterTest {

    private val userResults =
        """{"USER":{"USER_ID":123456,"BLOG_NAME":"listener","LOVEDTRACKS_ID":"777",
            "OPTIONS":{"license_token":"lt"}},"checkForm":"csrf"}""".trimIndent()

    private val homeResults = """
        {"sections":[
          {"title":"Mixes","layout":"grid","items":[
            {"type":"album","data":{"ALB_ID":"302127","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk"}},
            {"type":"playlist","data":{"PLAYLIST_ID":"908622995","TITLE":"Flow"}}]},
          {"title":"Ads","layout":"ads","items":[]}
        ]}
    """.trimIndent()

    private val savedArtistsResults = """{"TAB":{"artists":{"data":[]}}}"""

    private class FakeSettings(override val arl: String?) : AppSettings {
        override val locale: DeezerLocale = DeezerLocale()
        override fun saveArl(arl: String?) {}
    }

    private fun TestScope.signedInPresenter(http: FakeHttp): BrowsePresenter {
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(
            this,
            DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined),
            FakeSettings("the-arL"),
            io = StandardTestDispatcher(testScheduler),
        )
        presenter.start()
        return presenter
    }

    private fun tracksPage(): String =
        """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":1},"SONGS":{"total":1,"data":[{"SNG_ID":"1","SNG_TITLE":"Loved"}]}}"""

    private fun artistsPage(name: String = "Daft Punk"): String =
        """{"TAB":{"artists":{"data":[{"ART_ID":"27","ART_NAME":"$name"}]}}}"""

    private fun profileAlbums(title: String): String =
        """{"TAB":{"albums":{"data":[{"ALB_ID":"302127","ALB_TITLE":"$title","ART_NAME":"Daft Punk"}]}}}"""

    /** One successful answer per section request, in request order, tab pages terminated. */
    private fun enqueueLibraryPages(http: FakeHttp) {
        http.enqueueResults(tracksPage())
        http.enqueueResults(profileAlbums("Discovery"))
        http.enqueueResults("""{"TAB":{"albums":{"data":[]}}}""")
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""{"TAB":{"playlists":{"data":[{"PLAYLIST_ID":"900","TITLE":"Mix"}]}}}""")
        http.enqueueResults("""{"TAB":{"playlists":{"data":[]}}}""")
    }

    private fun combined(http: FakeHttp): List<String> =
        http.requests.map { it.url + "\n" + (it.body ?: "") }

    @Test
    fun `favourite tracks opened from the library card goes back to the library`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)
        presenter.loadLibraryAll()
        advanceUntilIdle()
        assertTrue(presenter.state.value is BrowseState.Library)

        http.enqueueResults(tracksPage())
        presenter.showFavourites(fromLibraryCard = true)
        advanceUntilIdle()

        val favourites = presenter.state.value as BrowseState.Favourites
        assertEquals(BrowseTab.LIBRARY, favourites.originTab)
        assertEquals("Loved", favourites.tracks.single().title)

        presenter.back()
        advanceUntilIdle()
        assertTrue("Back from the card's page must return to the Library", presenter.state.value is BrowseState.Library)
    }

    @Test
    fun `favourite tracks opened from the tab goes back home`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()

        http.enqueueResults(tracksPage())
        presenter.showFavourites()
        advanceUntilIdle()

        val favourites = presenter.state.value as BrowseState.Favourites
        assertEquals(BrowseTab.FAVOURITES, favourites.originTab)

        presenter.back()
        advanceUntilIdle()
        assertTrue(presenter.state.value is BrowseState.Home)
    }

    @Test
    fun `renaming a playlist preserves its description`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(
            """{"DATA":{"PLAYLIST_ID":"900","TITLE":"Mix","DESCRIPTION":"Keep me","STATUS":2,"NB_SONG":0}}""",
        )

        assertTrue(presenter.renamePlaylist("900", "Renamed"))

        val update = combined(http).lastOrNull { "playlist.update" in it }
        assertTrue("expected a playlist.update call, saw ${combined(http)}", update != null)
        assertTrue("the new title must reach the gateway", "Renamed" in update!!)
        assertTrue("the existing description must survive a rename", "Keep me" in update)
    }

    @Test
    fun `removing an artist from the library calls artist deleteFavorite`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()

        assertTrue(presenter.setArtistSaved("27", saved = false))

        assertTrue(
            "expected artist.deleteFavorite, saw ${combined(http)}",
            combined(http).any { "artist.deleteFavorite" in it },
        )
    }

    @Test
    fun `deleting an owned playlist calls playlist delete, not deleteFavorite`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()

        assertTrue(presenter.deleteOwnPlaylist("900"))

        assertTrue(
            "expected playlist.delete without deleteFavorite, saw ${combined(http)}",
            combined(http).any { "playlist.delete" in it && "deleteFavorite" !in it },
        )
        assertFalse(combined(http).any { "playlist.deleteFavorite" in it })
    }
}
