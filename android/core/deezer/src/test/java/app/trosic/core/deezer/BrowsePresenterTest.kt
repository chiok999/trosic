package app.trosic.core.deezer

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

        assertEquals(BrowseState.SignedOut(), presenter.state.value)
        // It is not deleted here: only an explicit sign-out clears it.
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
        assertEquals(3, http.requests.size)

        presenter.back()

        home(presenter.state.value)
        // `back` must not refetch: it is a navigation, not a refresh.
        assertEquals(3, http.requests.size)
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
