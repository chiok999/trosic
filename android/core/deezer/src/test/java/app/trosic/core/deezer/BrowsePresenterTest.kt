package app.trosic.core.deezer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the native screens show, and why.
 *
 * This is the part of the Compose app that can be verified without a phone: which state a
 * rejected ARL produces, whether a blip empties the home screen or annotates it, what gets
 * stored and what must not. The rendering above it is thin enough to read; the decisions here
 * are not.
 */
class BrowsePresenterTest {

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

    private val albumResults = """
        {"DATA":{"ALB_ID":"302127","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk","DIGITAL_RELEASE_DATE":"2001-03-12"},
         "SONGS":{"total":2,"data":[{"SNG_ID":"1","DURATION":"60"},{"SNG_ID":"2","DURATION":"90"}]}}
    """.trimIndent()

    /** Records what was stored; nothing is stored unless [saveArl] runs. */
    private class FakeSettings(override val arl: String?) : AppSettings {
        var saved: String? = null
        override val locale: DeezerLocale = DeezerLocale()
        override fun saveArl(arl: String?) {
            saved = arl
        }
    }

    private fun home(state: BrowseState): BrowseState.Home {
        assertTrue("expected the home screen, got $state", state is BrowseState.Home)
        return state as BrowseState.Home
    }

    private fun signedOut(state: BrowseState): BrowseState.SignedOut {
        assertTrue("expected the login screen, got $state", state is BrowseState.SignedOut)
        return state as BrowseState.SignedOut
    }

    // ------------------------------------------------------------------ startup

    @Test
    fun `no stored ARL shows the login screen without touching the network`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings(null))

        presenter.start()

        assertEquals(BrowseState.SignedOut(), presenter.state.value)
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `a stored ARL signs in and lands on the home page`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))

        presenter.start()
        advanceUntilIdle()

        val state = home(presenter.state.value)
        // The "ads" layout is dropped by the model, so one section survives.
        assertEquals(1, state.sections.size)
        assertEquals("Mixes", state.sections[0].title)
        assertEquals(2, state.sections[0].items.size)
        assertNull(state.error)
        assertTrue(http.request(0).headers["Cookie"]!!.contains("arl=the-arL"))
    }

    @Test
    fun `an ARL Deezer no longer accepts shows the login screen, not an error`() = runTest {
        val http = FakeHttp()
        // Deezer answers a dead ARL with USER_ID 0 rather than an HTTP error.
        http.enqueueResults("""{"USER":{"USER_ID":0},"checkForm":"x"}""")
        val settings = FakeSettings("expired-arL")
        val presenter = BrowsePresenter(this, DeezerApi(http), settings)

        presenter.start()
        advanceUntilIdle()

        val state = presenter.state.value
        assertTrue(state is BrowseState.SignedOut)
        // The gateway's own reason comes through, rather than a bare "it did not work".
        assertEquals(
            "Deezer did not accept that ARL - Deezer answered with user id 0, " +
                "which is what an expired or revoked ARL looks like.",
            (state as BrowseState.SignedOut).error,
        )
        // It is not deleted here: only an explicit sign-out clears it.
        assertNull(settings.saved)
    }

    @Test
    fun `a refused session says so instead of blaming the ARL`() = runTest {
        val http = FakeHttp()
        // The shape the gateway answers with when the session is wrong but the credential is
        // fine - which is the case that sent the login screen blaming a perfectly good ARL.
        http.enqueueResults("{}", error = """{"VALID_TOKEN_REQUIRED":{"MESSAGE":"Invalid CSRF token"}}""")
        val settings = FakeSettings("brand-new-arL")
        val presenter = BrowsePresenter(this, DeezerApi(http), settings)

        presenter.signInWithArl("brand-new-arL")
        advanceUntilIdle()

        val state = presenter.state.value
        assertTrue(state is BrowseState.SignedOut)
        assertEquals(
            "Deezer did not accept that ARL - the gateway refused the call " +
                "(VALID_TOKEN_REQUIRED: Invalid CSRF token).",
            (state as BrowseState.SignedOut).error,
        )
        // And the ARL is not stored: it was never accepted.
        assertNull(settings.saved)
    }

    // ------------------------------------------------------------------ sign in

    @Test
    fun `signing in with an ARL stores it only after Deezer accepts it`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http), settings)

        presenter.signInWithArl("  new-arL  ")
        advanceUntilIdle()

        assertEquals("new-arL", settings.saved)
        home(presenter.state.value)
    }

    @Test
    fun `a rejected ARL is not stored and says why`() = runTest {
        val http = FakeHttp()
        http.enqueueResults("""{"USER":{"USER_ID":0}}""")
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http), settings)

        presenter.signInWithArl("not-an-arL")
        advanceUntilIdle()

        assertNotNull(signedOut(presenter.state.value).error)
        // Storing it would make every later launch fail the same way before the user could fix it.
        assertNull(settings.saved)
    }

    @Test
    fun `an empty ARL is refused without a round trip`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings(null))

        presenter.signInWithArl("   ")

        assertNotNull(signedOut(presenter.state.value).error)
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `a password sign-in exchanges for an ARL and then follows the same path`() = runTest {
        val http = FakeHttp()
        // The three login hops...
        http.enqueueBody("", headers = mapOf("Set-Cookie" to listOf("sid=s1; path=/")))
        http.enqueueBody("""{"access_token":"tok"}""", headers = mapOf("Set-Cookie" to listOf("dzr_login=me")))
        http.enqueueBody("""{"results":"arl-from-password"}""")
        // ...then the gateway calls the ARL path makes.
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)

        val settings = FakeSettings(null)
        val login = DeezerLogin("client-id", "client-secret", http)
        val presenter = BrowsePresenter(this, DeezerApi(http), settings, login)

        presenter.signInWithPassword("user@example.com", "hunter2")
        advanceUntilIdle()

        assertEquals("arl-from-password", settings.saved)
        home(presenter.state.value)
    }

    @Test
    fun `a wrong password reports Deezer's own message`() = runTest {
        val http = FakeHttp()
        http.enqueueBody("", headers = mapOf("Set-Cookie" to listOf("sid=s1")))
        http.enqueueBody("""{"error":{"type":"PARAMETER_ERROR","message":"Wrong password"}}""")
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http), settings, DeezerLogin("cid", "csec", http))

        presenter.signInWithPassword("user@example.com", "wrong")
        advanceUntilIdle()

        assertEquals("Wrong password", signedOut(presenter.state.value).error)
        assertNull(settings.saved)
    }

    @Test
    fun `a build without credentials says to paste an ARL instead`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings(null))

        presenter.signInWithPassword("user@example.com", "hunter2")

        assertEquals(
            "This build has no Deezer client id, so paste an ARL instead.",
            signedOut(presenter.state.value).error,
        )
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `signing out clears the stored ARL and the session`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        val settings = FakeSettings("the-arL")
        val api = DeezerApi(http)
        val presenter = BrowsePresenter(this, api, settings)
        presenter.start()
        advanceUntilIdle()
        assertTrue(api.isAuthorized)

        presenter.signOut()

        assertEquals(BrowseState.SignedOut(), presenter.state.value)
        assertNull(settings.saved)
        assertNull(api.arl)
        assertTrue(!api.isAuthorized)
    }

    // ------------------------------------------------------------------ browsing

    @Test
    fun `opening an album shows its tracks and back returns without refetching`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(albumResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        advanceUntilIdle()

        presenter.openAlbum("302127")
        advanceUntilIdle()

        val detail = presenter.state.value
        assertTrue(detail is BrowseState.Detail)
        detail as BrowseState.Detail
        assertEquals(DetailKind.ALBUM, detail.kind)
        assertEquals("Discovery", detail.title)
        assertEquals("Daft Punk", detail.subtitle)
        assertEquals(2, detail.tracks.size)
        assertEquals(3, http.callCount)

        presenter.back()

        home(presenter.state.value)
        // `back` must not refetch: it is a navigation, not a refresh.
        assertEquals(3, http.callCount)
    }

    @Test
    fun `a tile opens the screen for its kind`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(albumResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        advanceUntilIdle()

        val section = home(presenter.state.value).sections[0]
        presenter.open(section.items[0]) // the album tile
        advanceUntilIdle()
        assertEquals("Discovery", (presenter.state.value as BrowseState.Detail).title)
    }

    @Test
    fun `a failed home page keeps what was on screen and reports the failure`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        advanceUntilIdle()
        assertEquals(1, home(presenter.state.value).sections.size)

        http.enqueueGarbage()
        presenter.refresh()
        advanceUntilIdle()

        val state = home(presenter.state.value)
        assertNotNull(state.error)
        // The sections survive the blip; an empty home screen looks like a logged-out account.
        assertEquals(1, state.sections.size)
        assertTrue(!state.busy)
    }

    // ------------------------------------------------------------------ search

    private fun searchResults(title: String) = """
        {"TRACK":{"data":[{"SNG_ID":"1","SNG_TITLE":"$title"}]},
         "ARTIST":{"data":[{"ART_ID":"27","ART_NAME":"$title artist"}]},
         "ALBUM":{"data":[{"ALB_ID":"302127","ALB_TITLE":"$title album"}]},
         "PLAYLIST":{"data":[{"PLAYLIST_ID":"908622995","TITLE":"$title playlist"}]}}
    """.trimIndent()

    /** `deezer.pageProfile` nests a tab's list two levels deeper than the other endpoints. */
    private fun profileAlbums(vararg titles: String): String {
        val items = titles.joinToString(",") { title ->
            "{\"ALB_ID\":\"302127\",\"ALB_TITLE\":\"$title\"}"
        }
        return "{\"TAB\":{\"albums\":{\"data\":[$items]}}}"
    }

    private fun search(state: BrowseState): BrowseState.Search {
        assertTrue("expected the search screen, got $state", state is BrowseState.Search)
        return state as BrowseState.Search
    }

    private fun library(state: BrowseState): BrowseState.Library {
        assertTrue("expected the library, got $state", state is BrowseState.Library)
        return state as BrowseState.Library
    }

    /** A presenter that is signed in and sitting on the home page. */
    private fun CoroutineScope.signedInPresenter(http: FakeHttp): BrowsePresenter {
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        return presenter
    }

    @Test
    fun `a search fills every section it is given`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("One"))

        presenter.search("daft punk")
        advanceUntilIdle()

        val state = search(presenter.state.value)
        assertEquals("daft punk", state.query)
        assertEquals("One", state.results.tracks[0].title)
        assertEquals("One artist", state.results.artists[0].name)
        assertEquals(1, state.results.albums.size)
        assertEquals(1, state.results.playlists.size)
        assertTrue(!state.busy)
    }

    @Test
    fun `an empty query clears the results instead of searching for nothing`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("One"))
        presenter.search("daft")
        advanceUntilIdle()
        assertEquals(1, search(presenter.state.value).results.tracks.size)

        presenter.search("   ")

        assertTrue(search(presenter.state.value).results.isEmpty)
        // Deezer answers an empty query with the charts, which is not what an empty box means.
        assertEquals(3, http.callCount)
    }

    @Test
    fun `the last search wins, even when an earlier one answers later`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("Stale"))
        http.enqueueResults(searchResults("Fresh"))

        // Two keystrokes, both fired before either has answered.
        presenter.search("d")
        presenter.search("da")
        advanceUntilIdle()

        val state = search(presenter.state.value)
        assertEquals("da", state.query)
        assertEquals("Fresh", state.results.tracks[0].title)
    }

    @Test
    fun `a failed search keeps the results that were on screen`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("One"))
        presenter.search("daft")
        advanceUntilIdle()

        http.enqueueGarbage()
        presenter.search("punk")
        advanceUntilIdle()

        val state = search(presenter.state.value)
        assertNotNull(state.error)
        assertEquals("One", state.results.tracks[0].title)
        assertEquals("punk", state.query)
    }

    @Test
    fun `returning to the search tab does not search again`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("One"))
        presenter.search("daft")
        advanceUntilIdle()
        assertEquals(3, http.callCount)

        presenter.showHome()
        presenter.showSearch()

        assertEquals("daft", search(presenter.state.value).query)
        assertEquals(3, http.callCount)
    }

    @Test
    fun `back from an album found by search returns to the search, not the home page`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(searchResults("One"))
        http.enqueueResults(albumResults)
        presenter.search("discovery")
        advanceUntilIdle()

        presenter.openAlbum("302127")
        advanceUntilIdle()
        assertTrue(presenter.state.value is BrowseState.Detail)

        presenter.back()

        assertEquals("discovery", search(presenter.state.value).query)
    }

    // ------------------------------------------------------------------ library

    @Test
    fun `favourite tracks come from the account's favourites playlist`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(
            """{"DATA":{"PLAYLIST_ID":"777"},
               "SONGS":{"total":1,"data":[{"SNG_ID":"1","SNG_TITLE":"Loved"}]}}""".trimIndent(),
        )

        presenter.showLibrary(LibrarySection.TRACKS)
        advanceUntilIdle()

        assertEquals("deezer.pagePlaylist", http.methodOf(http.requests.size - 1))
        assertEquals(1, library(presenter.state.value).tracks.size)
        assertEquals("Loved", library(presenter.state.value).tracks[0].title)
    }

    @Test
    fun `an account with no favourites playlist is an error, not a request for an empty id`() = runTest {
        val http = FakeHttp()
        // A user with no LOVEDTRACKS_ID.
        http.enqueueResults("""{"USER":{"USER_ID":123456},"checkForm":"csrf"}""")
        http.enqueueResults(homeResults)
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        advanceUntilIdle()

        presenter.showLibrary(LibrarySection.TRACKS)
        advanceUntilIdle()

        assertEquals("This account has no favourites playlist.", library(presenter.state.value).error)
        assertEquals(2, http.callCount)
    }

    @Test
    fun `each library tab loads its own list`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(profileAlbums("Discovery"))

        presenter.showLibrary(LibrarySection.ALBUMS)
        advanceUntilIdle()

        assertEquals("Discovery", library(presenter.state.value).albums[0].title)
    }

    @Test
    fun `switching back to a library tab shows what it had while it refreshes`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(profileAlbums("Discovery"))
        presenter.showLibrary(LibrarySection.ALBUMS)
        advanceUntilIdle()

        http.enqueueResults(profileAlbums("Discovery", "Homework"))
        presenter.showHome()
        presenter.showLibrary(LibrarySection.ALBUMS)

        // Before the refresh lands the tab is not blank: the cached list is still there.
        val showing = library(presenter.state.value)
        assertEquals(1, showing.albums.size)
        assertTrue(showing.busy)

        advanceUntilIdle()
        assertEquals(2, library(presenter.state.value).albums.size)
    }

    @Test
    fun `a failed detail page is an error on that screen, not a crash`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueGarbage()
        val presenter = BrowsePresenter(this, DeezerApi(http), FakeSettings("the-arL"))
        presenter.start()
        advanceUntilIdle()

        presenter.openAlbum("302127")
        advanceUntilIdle()

        val detail = presenter.state.value as BrowseState.Detail
        assertNotNull(detail.error)
        assertTrue(detail.tracks.isEmpty())
    }
}
