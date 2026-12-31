package app.trosic.core.deezer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** Shaped like a real ARL: hex and long enough to pass `looksLikeArl`. */
    private val validArl = "0123456789abcdef".repeat(12)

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

/** Counts dispatches, so a test can prove the presenter routes through the dispatcher it was given. */
    private class RecordingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        var dispatches = 0
            private set

        override fun isDispatchNeeded(context: CoroutineContext) = delegate.isDispatchNeeded(context)
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatches++
            delegate.dispatch(context, block)
        }
    }

    @Test
    fun `the presenter runs its calls on the dispatcher it was given, not the caller's`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val io = RecordingDispatcher(StandardTestDispatcher(testScheduler))
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = io)

        presenter.start()
        advanceUntilIdle()

        // The whole point: DeezerApi blocks, so if the presenter ignored this and inherited the
        // caller's dispatcher, an Android caller on the main thread gets a
        // NetworkOnMainThreadException that rawAuthorize then swallows into "bad ARL".
        assertTrue("the presenter never dispatched onto its io dispatcher", io.dispatches > 0)
        assertTrue(http.requests.isNotEmpty())
    }

    @Test
    fun `no stored ARL shows the login screen without touching the network`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null), io = StandardTestDispatcher(testScheduler))

        presenter.start()
        advanceUntilIdle()

        assertEquals(BrowseState.SignedOut(), presenter.state.value)
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `Local Music cold start keeps a saved Deezer session signed in without network access`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(
            this,
            DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined),
            FakeSettings(validArl),
            io = StandardTestDispatcher(testScheduler),
            musicNetworkAllowed = { false },
        )

        presenter.start()
        advanceUntilIdle()

        assertEquals(BrowseState.SavedAccountOffline, presenter.state.value)
        assertTrue("Local Music startup must not contact Deezer", http.requests.isEmpty())
    }

    @Test
    fun `Local Music cold start without a saved Deezer session remains signed out`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(
            this,
            DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined),
            FakeSettings(null),
            io = StandardTestDispatcher(testScheduler),
            musicNetworkAllowed = { false },
        )

        presenter.start()
        advanceUntilIdle()

        assertEquals(BrowseState.SignedOut(), presenter.state.value)
        assertTrue("Local Music startup must not contact Deezer", http.requests.isEmpty())
    }

    @Test
    fun `a stored ARL signs in and lands on the home page`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))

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
    fun `opening an artist builds a split discography from the one pageArtist answer`() = runTest {
        // pageArtist answers profile, albums and top tracks together, so the artist route must
        // not fan out. The split is what the page draws, and it is decided here rather than in
        // the composable so it can be checked without a device.
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val artistResults = """
            {"DATA":{"ART_ID":"246791","ART_NAME":"NF","NB_FAN":663276,"ART_PICTURE":"abc"},
             "ALBUMS":{"total":4,"data":[
                {"ALB_ID":"1","ALB_TITLE":"Perception","record_type":"album","DIGITAL_RELEASE_DATE":"2017-09-01"},
                {"ALB_ID":"2","ALB_TITLE":"Clouds","record_type":"ep","DIGITAL_RELEASE_DATE":"2021-03-26"},
                {"ALB_ID":"3","ALB_TITLE":"Let You Down","record_type":"single","DIGITAL_RELEASE_DATE":"2017-01-01"},
                {"ALB_ID":"4","ALB_TITLE":"Guest Spot","ROLE_ID":5,"record_type":"album","DIGITAL_RELEASE_DATE":"2020-01-01"}]},
             "TOP":{"data":[{"SNG_ID":"11","SNG_TITLE":"The Search"},{"SNG_ID":"12","SNG_TITLE":"Let You Down"}]}}
        """.trimIndent()
        http.enqueueResults(artistResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))

        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("246791")
        advanceUntilIdle()

        val page = presenter.state.value as BrowseState.ArtistPage
        assertEquals("NF", page.artist?.name)
        assertEquals(663276, page.artist?.fans)
        assertEquals(
            listOf("Perception"),
            page.paging.of(ReleaseFilter.ALBUM).map { it.title },
        )
        // Newest first across both non-album buckets, so the 2021 EP leads the 2017 single.
        assertEquals(
            listOf("Clouds", "Let You Down"),
            (page.paging.of(ReleaseFilter.EP) + page.paging.of(ReleaseFilter.SINGLE)).map { it.title },
        )
        assertEquals("a featured appearance must not become a release", 3, page.paging.countOf(ReleaseFilter.ALL))
        assertEquals(2, page.topTracks.size)
        assertNull(page.error)
    }

    @Test
    fun `show more keeps requesting until Deezer returns nothing new`() = runTest {
        // The requirement is that the grid never stops at a fixed count. Two pages then an empty
        // one: the button must survive the first two and disappear after the third.
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(
            """{"DATA":{"ART_ID":"5","ART_NAME":"A","NB_FAN":1},
                "ALBUMS":{"total":1,"data":[{"ALB_ID":"1","ALB_TITLE":"First","record_type":"album","DIGITAL_RELEASE_DATE":"2010-01-01"}]},
                "TOP":{"data":[]}}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("5")
        advanceUntilIdle()

        val page = presenter.state.value as BrowseState.ArtistPage
        assertEquals(1, page.paging.countOf(ReleaseFilter.ALL))
        assertTrue("pageArtist's own block is not the whole discography", page.paging.canLoadMore)

        http.enqueueResults(
            """{"data":[{"ALB_ID":"2","ALB_TITLE":"Second","record_type":"album","DIGITAL_RELEASE_DATE":"2015-01-01"}]}""",
        )
        presenter.loadMoreReleases()
        advanceUntilIdle()
        assertEquals(2, (presenter.state.value as BrowseState.ArtistPage).paging.countOf(ReleaseFilter.ALL))

        http.enqueueResults("""{"data":[]}""")
        presenter.loadMoreReleases()
        advanceUntilIdle()
        val done = presenter.state.value as BrowseState.ArtistPage
        assertEquals(2, done.paging.countOf(ReleaseFilter.ALL))
        assertFalse("nothing left, so Show more must disappear", done.paging.canLoadMore)
    }

    @Test
    fun `a chip filters everything loaded, not the last page`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(
            """{"DATA":{"ART_ID":"5","ART_NAME":"A"},
                "ALBUMS":{"total":2,"data":[
                  {"ALB_ID":"1","ALB_TITLE":"Album One","record_type":"album","DIGITAL_RELEASE_DATE":"2010-01-01"},
                  {"ALB_ID":"2","ALB_TITLE":"Single One","record_type":"single","DIGITAL_RELEASE_DATE":"2019-01-01"}]},
                "TOP":{"data":[]}}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("5")
        advanceUntilIdle()

        presenter.setReleaseFilter(ReleaseFilter.SINGLE)
        val filtered = presenter.state.value as BrowseState.ArtistPage
        assertEquals(ReleaseFilter.SINGLE, filtered.releaseFilter)
        assertEquals(listOf("Single One"), filtered.paging.of(filtered.releaseFilter).map { it.title })
        // The counts still describe the whole list, so the chip labels do not lie.
        assertEquals(2, filtered.paging.countOf(ReleaseFilter.ALL))
        assertEquals(1, filtered.paging.countOf(ReleaseFilter.ALBUM))
    }

    @Test
    fun `popular expands to every held track and collapses back to five`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val ten = (1..10).joinToString(",") { """{"SNG_ID":"$it","SNG_TITLE":"T$it"}""" }
        http.enqueueResults(
            """{"DATA":{"ART_ID":"5","ART_NAME":"A"},"ALBUMS":{"data":[]},"TOP":{"data":[$ten]}}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("5")
        advanceUntilIdle()

        assertEquals(5, (presenter.state.value as BrowseState.ArtistPage).popularShown)
        presenter.togglePopular()
        assertEquals(10, (presenter.state.value as BrowseState.ArtistPage).popularShown)
        presenter.togglePopular()
        assertEquals(5, (presenter.state.value as BrowseState.ArtistPage).popularShown)
    }

    @Test
    fun `popular never reveals more than the design ceiling, even when more arrived`() = runTest {
        // pageArtist can return more than the table is meant to reveal. Expanding to whatever
        // happened to arrive would let the endpoint decide the layout, so the ceiling wins.
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val forty = (1..40).joinToString(",") { """{"SNG_ID":"$it","SNG_TITLE":"T$it"}""" }
        http.enqueueResults(
            """{"DATA":{"ART_ID":"5","ART_NAME":"A"},"ALBUMS":{"data":[]},"TOP":{"data":[$forty]}}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("5")
        advanceUntilIdle()

        assertEquals(5, (presenter.state.value as BrowseState.ArtistPage).popularShown)
        presenter.togglePopular()
        assertEquals(
            "the ceiling is the design's, not the endpoint's",
            10,
            (presenter.state.value as BrowseState.ArtistPage).popularShown,
        )
        presenter.togglePopular()
        assertEquals(5, (presenter.state.value as BrowseState.ArtistPage).popularShown)
    }

    @Test
    fun `a non-numeric artist id is refused instead of being sent as zero`() = runTest {
        // Sending art_id 0 is a real request and Deezer answers it, so a bad id would draw some
        // other artist's releases under this artist's name. Nothing should go out at all.
        val http = FakeHttp()
        val api = DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined)

        var message: String? = null
        try {
            api.discographyPage("not-a-number", start = 0, nb = 50)
        } catch (e: Exception) {
            message = e.message
        }
        assertNotNull("a non-numeric id must be refused, not sent as 0", message)
        assertTrue(
            "the message must name the real problem: $message",
            message!!.contains("not numeric"),
        )
        assertEquals("no request may reach the network", 0, http.requests.size)
    }

    @Test
    fun `see all opens the section's own page and keeps the items it returned`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        // The section page is a `page.get` like any other, so it answers in the gateway envelope.
        http.enqueueResults(
            """{"sections":[
                 {"title":"Albums","layout":"grid","hasMoreItems":true,"items":[
                   {"type":"album","data":{"ALB_ID":"1","ALB_TITLE":"A","DIGITAL_RELEASE_DATE":"2019-01-01"}},
                   {"type":"album","data":{"ALB_ID":"2","ALB_TITLE":"B","DIGITAL_RELEASE_DATE":"2021-01-01"}}]}]}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.openSection("Albums", "/albums/0")
        advanceUntilIdle()

        val page = presenter.state.value as BrowseState.SectionPage
        assertEquals("Albums", page.title)
        // The slash is stripped because that is the form `page.get` takes; the value is still
        // exactly the row's own target.
        assertEquals("albums/0", page.pagePath)
        val items = page.sections.flatMap { it.items }
        assertEquals("both real items survive, so a tile can open its album", 2, items.size)
        assertEquals(listOf("A", "B"), items.map { it.title })
        assertTrue("newest first is the default", page.newestFirst)
        assertNull(page.kind)
    }

    @Test
    fun `back from a section page returns to the screen it was opened from`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""{"sections":[{"title":"Albums","layout":"grid","items":[]}]}""")
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openSection("Albums", "/albums/0")
        advanceUntilIdle()
        assertTrue(presenter.state.value is BrowseState.SectionPage)

        presenter.back()
        assertTrue(
            "back must land on the home page, not refetch or empty out",
            presenter.state.value is BrowseState.Home,
        )
    }

    @Test
    fun `a section with no target opens on the items the feed already gave us`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(
            """{"sections":[{"title":"Picks","layout":"grid","items":[
                 {"type":"album","data":{"ALB_ID":"9","ALB_TITLE":"Kept"}}]}]}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        val callsBefore = http.requests.size

        presenter.openSection("Picks", null)
        advanceUntilIdle()

        val page = presenter.state.value as BrowseState.SectionPage
        assertEquals("the feed's own item is shown", listOf("Kept"), page.sections.flatMap { it.items }.map { it.title })
        assertEquals("and nothing extra was requested", callsBefore, http.requests.size)
    }

    @Test
    fun `chips narrow to one kind and back to all of them`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(
            """{"sections":[{"title":"Mixed","layout":"grid","items":[
                 {"type":"album","data":{"ALB_ID":"1","ALB_TITLE":"Album"}},
                 {"type":"artist","data":{"ART_ID":"5","ART_NAME":"Artist"}},
                 {"type":"album","data":{"ALB_ID":"2","ALB_TITLE":"Album 2"}}]}]}""",
        )
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openSection("Mixed", "/mixed")
        advanceUntilIdle()

        presenter.setSectionKind(HomePageItemType.ALBUM)
        assertEquals(HomePageItemType.ALBUM, (presenter.state.value as BrowseState.SectionPage).kind)

        presenter.setSectionKind(null)
        assertNull("All restores every kind", (presenter.state.value as BrowseState.SectionPage).kind)
    }

    @Test
    fun `the sort control flips the order`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""{"sections":[{"title":"Albums","layout":"grid","items":[]}]}""")
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()
        presenter.openSection("Albums", "/albums/0")
        advanceUntilIdle()

        assertTrue((presenter.state.value as BrowseState.SectionPage).newestFirst)
        presenter.toggleSectionOrder()
        assertFalse((presenter.state.value as BrowseState.SectionPage).newestFirst)
        presenter.toggleSectionOrder()
        assertTrue((presenter.state.value as BrowseState.SectionPage).newestFirst)
    }

    @Test
    fun `an artist that fails to load keeps the page with an error instead of the queue`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueGarbage()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))

        presenter.start()
        advanceUntilIdle()
        presenter.openArtist("nope")
        advanceUntilIdle()

        val page = presenter.state.value as BrowseState.ArtistPage
        assertNotNull("the failure must be reported on the page", page.error)
        // The route is still the artist page, not a bounced sign-out or a dead screen.
        assertEquals("nope", page.id)
        // Back still works, because the parent route was pushed before the request.
        presenter.back()
        advanceUntilIdle()
        assertTrue(presenter.state.value !is BrowseState.ArtistPage)
    }

    @Test
    fun `a rejected ARL shows the provider reason without claiming it is certainly invalid`() = runTest {
        val http = FakeHttp()
        // Deezer answers a dead ARL with USER_ID 0 rather than an HTTP error.
        http.enqueueResults("""{"USER":{"USER_ID":0},"checkForm":"x"}""")
        val settings = FakeSettings("expired-arL")
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, io = StandardTestDispatcher(testScheduler))

        presenter.start()
        advanceUntilIdle()

        val state = presenter.state.value
        assertTrue(state is BrowseState.SignedOut)
        // The gateway's own reason comes through, rather than a bare "it did not work".
        assertEquals(
            "Couldn't verify the Deezer session: the account service returned user id 0, " +
                "which usually means the ARL expired or was revoked",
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
        val settings = FakeSettings(validArl)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, io = StandardTestDispatcher(testScheduler))

        presenter.signInWithArl(validArl)
        advanceUntilIdle()

        val state = presenter.state.value
        assertTrue(state is BrowseState.SignedOut)
        assertEquals(
            "Couldn't verify the Deezer session: the gateway refused the call " +
                "(VALID_TOKEN_REQUIRED: Invalid CSRF token)",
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
        http.enqueueResults(savedArtistsResults)
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, io = StandardTestDispatcher(testScheduler))

        // Pasted with the whitespace a clipboard usually brings.
        presenter.signInWithArl("  $validArl  ")
        advanceUntilIdle()

        assertEquals(validArl, settings.saved)
        home(presenter.state.value)
    }

    @Test
    fun `a rejected ARL is not stored and says why`() = runTest {
        val http = FakeHttp()
        http.enqueueResults("""{"USER":{"USER_ID":0}}""")
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, io = StandardTestDispatcher(testScheduler))

        // Well-formed, so it gets as far as Deezer; it is Deezer that turns it down here.
        presenter.signInWithArl(validArl)
        advanceUntilIdle()

        assertNotNull(signedOut(presenter.state.value).error)
        // Storing it would make every later launch fail the same way before the user could fix it.
        assertNull(settings.saved)
    }

    @Test
    fun `a pasted cookie header is unwrapped, not sent verbatim`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val settings = FakeSettings(null)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, io = StandardTestDispatcher(testScheduler))

        // What a cookie extension actually puts on the clipboard. Sent verbatim it would reach
        // Deezer as `Cookie: arl=arl=…` and be refused as a bad credential.
        presenter.signInWithArl("sid=fr--abc; arl=$validArl; dzr_login=me")
        advanceUntilIdle()

        assertEquals(validArl, settings.saved)
        assertEquals("arl=$validArl", http.request(0).headers["Cookie"])
    }

    @Test
    fun `something that is not an ARL is refused without a round trip`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null), io = StandardTestDispatcher(testScheduler))

        presenter.signInWithArl("arl=not-hex-at-all")

        val error = signedOut(presenter.state.value).error
        assertNotNull(error)
        assertTrue(error!!.contains("does not look like an ARL"))
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `an empty ARL is refused without a round trip`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null), io = StandardTestDispatcher(testScheduler))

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
        http.enqueueResults(savedArtistsResults)

        val settings = FakeSettings(null)
        val login = DeezerLogin("client-id", "client-secret", http)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, login, io = StandardTestDispatcher(testScheduler))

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
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), settings, DeezerLogin("cid", "csec", http), io = StandardTestDispatcher(testScheduler))

        presenter.signInWithPassword("user@example.com", "wrong")
        advanceUntilIdle()

        assertEquals("Wrong password", signedOut(presenter.state.value).error)
        assertNull(settings.saved)
    }

    @Test
    fun `the login screen is told whether a password could work at all`() = runTest {
        val http = FakeHttp()
        val bare = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null), io = StandardTestDispatcher(testScheduler))
        val withCredentials = BrowsePresenter(
            this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null),
            DeezerLogin("cid", "csec", http), io = StandardTestDispatcher(testScheduler),
        )

        // The screen hides the password form on the first, so nobody types a password into a
        // build that can only answer with an error about a client id.
        assertEquals(false, bare.canSignInWithPassword)
        assertEquals(true, withCredentials.canSignInWithPassword)
    }

    @Test
    fun `a build without credentials says to paste an ARL instead`() = runTest {
        val http = FakeHttp()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings(null), io = StandardTestDispatcher(testScheduler))

        presenter.signInWithPassword("user@example.com", "hunter2")

        assertEquals(
            "This build does not include provider login credentials, so use an ARL instead.",
            signedOut(presenter.state.value).error,
        )
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `signing out clears the stored ARL and the session`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val settings = FakeSettings("the-arL")
        val api = DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined)
        val presenter = BrowsePresenter(this, api, settings, io = StandardTestDispatcher(testScheduler))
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
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(albumResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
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
        assertEquals(4, http.callCount)

        presenter.back()

        home(presenter.state.value)
        // `back` must not refetch: it is a navigation, not a refresh.
        assertEquals(4, http.callCount)
    }

    @Test
    fun `a tile opens the screen for its kind`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(albumResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        val section = home(presenter.state.value).sections[0]
        presenter.open(section.items[0]) // the album tile
        advanceUntilIdle()
        assertEquals("Discovery", (presenter.state.value as BrowseState.Detail).title)
    }

    @Test
    fun `Explore loads its channel and a category returns to the cached Explore page`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(homeResults) // channels/explore
        http.enqueueResults(homeResults) // channels/charts
        val api = DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined)
        api.publicExplore() // Prime public responses; this test is about the account-channel back stack.
        val presenter = BrowsePresenter(this, api, FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.showExplore()
        advanceUntilIdle()
        assertEquals(1, (presenter.state.value as BrowseState.Explore).sections.size)

        presenter.openChannel("/channels/charts", "Charts")
        advanceUntilIdle()
        val channel = presenter.state.value as BrowseState.Channel
        assertEquals("Charts", channel.title)
        assertEquals(1, channel.sections.size)

        presenter.back()
        assertTrue(presenter.state.value is BrowseState.Explore)
        assertEquals(3, http.callsTo("page.get").size)
        assertEquals(4, http.requests.count { it.url.startsWith(DeezerApi.PUBLIC_API) })
    }

    @Test
    fun `an artist detail keeps its profile albums and top tracks`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""
            {"DATA":{"ART_ID":"27","ART_NAME":"Daft Punk","ART_PICTURE":"artist-hash","NB_FAN":"1234"},
             "ALBUMS":{"total":1,"data":[{"ALB_ID":"302127","ALB_TITLE":"Discovery","ART_NAME":"Daft Punk"}]},
             "TOP":{"data":[{"SNG_ID":"1","SNG_TITLE":"One"}]}}
        """.trimIndent())
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.openArtist("27")
        advanceUntilIdle()

        // This used to assert BrowseState.Detail: the artist page had no route of its own and was
        // squeezed into the generic detail screen. It has one now, so the assertion moves with
        // the behaviour rather than being deleted - the same three facts must survive.
        val page = presenter.state.value as BrowseState.ArtistPage
        assertEquals("Daft Punk", page.artist?.name)
        assertEquals("Discovery", page.paging.of(ReleaseFilter.ALBUM).single().title)
        assertEquals("One", page.topTracks.single().title)
    }

    @Test
    fun `channel cards use the generic item target when the channel payload has none`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults("""{"sections":[]}""")
        val item = HomePageItem(
            type = HomePageItemType.CHANNEL,
            channel = DeezerChannel(title = "Jazz", target = ""),
            target = "channels/jazz",
        )
        assertTrue(item.isOpenable)

        presenter.open(item)
        advanceUntilIdle()

        val channel = presenter.state.value as BrowseState.Channel
        assertEquals("Jazz", channel.title)
        assertEquals(2, http.callsTo("page.get").size)
        assertTrue(http.callsTo("page.get").last().url.contains("channels%2Fjazz"))
    }

    @Test
    fun `Flow tiles load a service-backed radio queue`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        // A Flow is four rounds; the first deals the track and the rest are empty, which is the
        // single-call answer the presenter used to get.
        http.enqueueResults("""{"data":[{"SNG_ID":"11","SNG_TITLE":"Live selection"}]}""")
        repeat(FlowDepth.ROUNDS - 1) { http.enqueueResults("""{"data":[]}""") }
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.open(
            HomePageItem(
                type = HomePageItemType.FLOW,
                flow = DeezerFlow(id = "mood-7", title = "Your flow"),
            ),
        )
        advanceUntilIdle()

        val detail = presenter.state.value as BrowseState.Detail
        assertEquals(DetailKind.FLOW, detail.kind)
        assertEquals("Your flow", detail.title)
        assertEquals("Live selection", detail.tracks.single().title)
        assertTrue(http.callsTo("radio.getUserRadio").first().body!!.contains("\"config_id\":\"mood-7\""))
    }

    @Test
    fun `smart track list tiles fetch their current tracks`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""{"DATA":{"SMARTTRACKLIST_ID":"55","TITLE":"Made for you"},
            "SONGS":{"data":[{"SNG_ID":"12","SNG_TITLE":"Live selection"}]}}""")
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.open(
            HomePageItem(
                type = HomePageItemType.SMARTTRACKLIST,
                smartTrackList = SmartTrackList(id = "55", title = "Cached title"),
            ),
        )
        advanceUntilIdle()

        val detail = presenter.state.value as BrowseState.Detail
        assertEquals(DetailKind.SMARTTRACKLIST, detail.kind)
        assertEquals("Made for you", detail.title)
        assertEquals("Live selection", detail.tracks.single().title)
        assertEquals(1, http.callsTo("deezer.pageSmartTracklist").size)
    }

    @Test
    fun `show tiles load their episodes from the service and retain their back target`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults("""{"EPISODES":{"data":[
            {"EPISODE_ID":"e1","EPISODE_TITLE":"Live episode","EPISODE_DIRECT_STREAM_URL":"https://cdn.example/episode.mp3",
             "SHOW_ID":"podcast-1","SHOW_NAME":"Live show","SHOW_ART_MD5":"cover"}
        ]}}""")
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.open(HomePageItem(type = HomePageItemType.SHOW, show = Show(id = "podcast-1", name = "Show")))
        advanceUntilIdle()

        val show = presenter.state.value as BrowseState.ShowPage
        assertEquals("Live show", show.show.name)
        assertEquals("Live episode", show.episodes.single().title)
        assertEquals(1, http.callsTo("deezer.pageShow").size)
        presenter.back()
        assertTrue(presenter.state.value is BrowseState.Home)
    }

    @Test
    fun `search exposes live show and episode results instead of an empty screen`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults("""{"SHOW":{"data":[{"SHOW_ID":"podcast-1","SHOW_NAME":"Live show"}]},
            "EPISODE":{"data":[{"EPISODE_ID":"e1","EPISODE_TITLE":"Live episode","EPISODE_DIRECT_STREAM_URL":"https://cdn.example/e.mp3",
            "SHOW_ID":"podcast-1","SHOW_NAME":"Live show"}]}}""")

        presenter.search("show")
        advanceUntilIdle()

        val results = search(presenter.state.value).results
        assertFalse(results.isEmpty)
        assertEquals("Live show", results.shows.single().name)
        assertEquals("Live episode", results.episodes.single().title)
    }

    @Test
    fun `a failed home page keeps what was on screen and reports the failure`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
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

    /**
     * Answers the four public searches for [title].
     *
     * The page runs them as four separate calls, so a test about search registers the four
     * paths. They are keyed exactly as [FakeHttp] looks them up: the request path after the host.
     */
    private fun FakeHttp.answerSearch(title: String, query: String = "daft punk") {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        publicBodies["search?q=$encoded&limit=50"] =
            """{"data":[{"id":"1","title":"$title","duration":200,
                "artist":{"id":"27","name":"$title artist"},"album":{"id":"302127","title":"$title album"}}]}"""
        publicBodies["search/artist?q=$encoded&limit=30"] =
            """{"data":[{"id":"27","name":"$title artist","nb_fan":10}]}"""
        publicBodies["search/album?q=$encoded&limit=30"] =
            """{"data":[{"id":"302127","title":"$title album","artist":{"id":"27","name":"$title artist"}}]}"""
        publicBodies["search/playlist?q=$encoded&limit=30"] =
            """{"data":[{"id":"908622995","title":"$title playlist","user":{"id":"7","name":"Made by"}}]}"""
    }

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
    private fun TestScope.signedInPresenter(http: FakeHttp): BrowsePresenter {
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        return presenter
    }

    @Test
    fun `a search fills every section it is given`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One")
        http.enqueueResults("{}")

        presenter.search("daft punk")
        advanceUntilIdle()

        val state = search(presenter.state.value)
        assertEquals("daft punk", state.query)
        assertEquals("One", state.results.tracks[0].title)
        assertEquals("One artist", state.results.artists[0].name)
        assertEquals(1, state.results.albums.size)
        assertEquals(1, state.results.playlists.size)
        // The owner is what the playlist row says under the title, so it has to survive the read.
        assertEquals("Made by", state.results.playlists[0].user?.name)
        assertTrue(!state.busy)
        assertTrue("every section landed, so nothing is pending", state.pending.isEmpty())
    }

    @Test
    fun `an empty query clears the results instead of searching for nothing`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "daft")
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()
        assertEquals(1, search(presenter.state.value).results.tracks.size)
        val before = http.callCount

        presenter.search("   ")

        assertTrue(search(presenter.state.value).results.isEmpty)
        // Deezer answers an empty query with the charts, which is not what an empty box means:
        // clearing the box must not put a request on the wire at all.
        assertEquals(before, http.callCount)
    }

    @Test
    fun `multiple keystrokes during the debounce issue only the latest search`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("Fresh", query = "da")
        http.enqueueResults("{}")

        presenter.search("d")
        presenter.search("da")
        advanceUntilIdle()

        val state = search(presenter.state.value)
        assertEquals("da", state.query)
        assertEquals("Fresh", state.results.tracks[0].title)
        // Only the settled query is ever sent: "d" was still inside the debounce when "da"
        // arrived, so no request mentions it.
        val asked = http.requests.map { it.url }.filter { it.contains("/search") }
        assertTrue("expected search requests, saw none", asked.isNotEmpty())
        assertTrue("the superseded query went out too: $asked", asked.none { it.contains("?q=d&") || it.contains("q=d/") })
        assertTrue("the settled query was never sent: $asked", asked.any { it.contains("q=da") })
    }

    @Test
    fun `a failed search keeps the results that were on screen`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "daft")
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()

        // Every public search now answers nothing at all, and the gateway behind the podcast
        // lookup fails too: this is a search where nothing could be fetched.
        http.publicBodies.clear()
        http.failingPublic = true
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
        http.answerSearch("One", query = "daft")
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()
        val before = http.callCount

        presenter.showHome()
        presenter.showSearch()

        assertEquals("daft", search(presenter.state.value).query)
        assertEquals("opening the tab again must not search again", before, http.callCount)
    }

    @Test
    fun `back from an album found by search returns to the search, not the home page`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "discovery")
        http.enqueueResults("{}")
        http.enqueueResults(albumResults)
        presenter.search("discovery")
        advanceUntilIdle()

        presenter.openAlbum("302127")
        advanceUntilIdle()
        assertTrue(presenter.state.value is BrowseState.Detail)

        presenter.back()

        assertEquals("discovery", search(presenter.state.value).query)
    }

    @Test
    fun `search preserves typed spaces but requests trimmed query`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "juice")
        http.enqueueResults("{}")
        presenter.search("juice ")
        assertEquals("juice ", search(presenter.state.value).query)
        advanceUntilIdle()
        assertEquals("juice ", search(presenter.state.value).query)
        assertTrue(http.requests.any { it.url.contains("search?q=juice&") })
    }

    @Test
    fun `partial failure is visible and retry requests only the failed section`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "daft")
        val path = "search/artist?q=daft&limit=30"
        http.failingPublicPaths.add(path)
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()
        assertTrue(SearchSection.ARTISTS in search(presenter.state.value).failed)
        assertEquals("One", search(presenter.state.value).results.tracks.single().title)
        http.failingPublicPaths.clear()
        val before = http.requests.size
        presenter.retrySearchSection(SearchSection.ARTISTS)
        advanceUntilIdle()
        assertTrue(search(presenter.state.value).failed.isEmpty())
        val requests = http.requests.drop(before).filter { it.url.contains("/search") }
        assertEquals(1, requests.size)
        assertTrue(requests.single().url.contains("search/artist"))
    }

    @Test
    fun `repeated search reuses cached public responses`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.answerSearch("One", query = "daft")
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()
        val before = http.requests.count { it.url.startsWith(DeezerApi.PUBLIC_API + "/search") }
        http.enqueueResults("{}")
        presenter.search("daft")
        advanceUntilIdle()
        assertEquals(before, http.requests.count { it.url.startsWith(DeezerApi.PUBLIC_API + "/search") })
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
    fun `standalone favourites loads from Deezer and removes only after the refreshed list confirms it`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(
            """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":1},
               "SONGS":{"total":1,"data":[{"SNG_ID":"1","SNG_TITLE":"Loved"}]}}""".trimIndent(),
        )

        presenter.showFavourites()
        advanceUntilIdle()

        val loaded = presenter.state.value as BrowseState.Favourites
        assertEquals("Loved", loaded.tracks.single().title)
        assertEquals(1, loaded.totalTracks)
        // The list is read in pages now, so this is the first page's size rather than an
        // impossible single request. A one-track playlist is one page, hence exactly one call.
        assertTrue(http.callsTo("deezer.pagePlaylist").single().body.orEmpty().contains("\"nb\":2000"))

        http.enqueueResults("{}") // favorite_song.remove
        http.enqueueResults(
            """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":0},"SONGS":{"total":0,"data":[]}}""",
        )
        presenter.removeFavouriteTrack("1")
        advanceUntilIdle()

        val emptied = presenter.state.value as BrowseState.Favourites
        assertTrue(emptied.tracks.isEmpty())
        assertEquals(0, emptied.totalTracks)
    }

    @Test
    fun `an account with no favourites playlist is an error, not a request for an empty id`() = runTest {
        val http = FakeHttp()
        // A user with no LOVEDTRACKS_ID.
        http.enqueueResults("""{"USER":{"USER_ID":123456},"checkForm":"csrf"}""")
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.showLibrary(LibrarySection.TRACKS)
        advanceUntilIdle()

        assertEquals("This account has no favourites playlist.", library(presenter.state.value).error)
        assertEquals(3, http.callCount)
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

    private fun tracksPage(): String =
        """{"DATA":{"PLAYLIST_ID":"777","NB_SONG":1},"SONGS":{"total":1,"data":[{"SNG_ID":"1","SNG_TITLE":"Loved"}]}}"""

    private fun artistsPage(): String =
        """{"TAB":{"artists":{"data":[{"ART_ID":"27","ART_NAME":"Daft Punk"}]}}}"""

    private fun playlistsPage(): String =
        """{"TAB":{"playlists":{"data":[{"PLAYLIST_ID":"900","TITLE":"Mix"}]}}}"""

    private fun emptyAlbumsPage(): String = """{"TAB":{"albums":{"data":[]}}}"""

    private fun emptyPlaylistsPage(): String = """{"TAB":{"playlists":{"data":[]}}}"""

    /** One successful answer per section request, in request order, tab pages terminated. */
    private fun enqueueLibraryPages(http: FakeHttp, albums: String = profileAlbums("Discovery")) {
        http.enqueueResults(tracksPage())
        http.enqueueResults(albums)
        http.enqueueResults(emptyAlbumsPage())
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(playlistsPage())
        http.enqueueResults(emptyPlaylistsPage())
    }

    @Test
    fun `the Library tab loads every section and reports no failures`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)

        presenter.loadLibraryAll()
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertFalse(loaded.busy)
        assertEquals("Loved", loaded.tracks.single().title)
        assertEquals("Discovery", loaded.albums.single().title)
        assertEquals("Daft Punk", loaded.artists.single().name)
        assertEquals("Mix", loaded.playlists.single().title)
        assertTrue(loaded.sectionErrors.isEmpty())
        assertEquals(null, loaded.error)
    }

    @Test
    fun `one failing library section keeps the others and names itself`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        http.enqueueResults(tracksPage())
        http.enqueueResults("{}", """{"QUOTA_EXCEEDED":1}""")
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(playlistsPage())
        http.enqueueResults(emptyPlaylistsPage())

        presenter.loadLibraryAll()
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertEquals("Loved", loaded.tracks.single().title)
        assertTrue(loaded.albums.isEmpty())
        assertEquals("Daft Punk", loaded.artists.single().name)
        assertEquals("Mix", loaded.playlists.single().title)
        assertEquals(setOf(LibrarySection.ALBUMS), loaded.sectionErrors.keys)
        assertEquals("Couldn't load your albums right now.", loaded.sectionErrors[LibrarySection.ALBUMS])
        assertEquals(null, loaded.error)
    }

    @Test
    fun `an account with no favourites playlist still loads its other library sections`() = runTest {
        val http = FakeHttp()
        http.enqueueResults("""{"USER":{"USER_ID":123456},"checkForm":"csrf"}""")
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        http.enqueueResults(profileAlbums("Discovery"))
        http.enqueueResults(emptyAlbumsPage())
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(playlistsPage())
        http.enqueueResults(emptyPlaylistsPage())

        presenter.loadLibraryAll()
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertTrue(loaded.tracks.isEmpty())
        assertEquals("This account has no favourites playlist.", loaded.sectionErrors[LibrarySection.TRACKS])
        assertEquals("Discovery", loaded.albums.single().title)
        assertEquals("Daft Punk", loaded.artists.single().name)
        assertEquals("Mix", loaded.playlists.single().title)
    }

    @Test
    fun `a refused library reload keeps the loaded sections and names the failure`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)
        presenter.loadLibraryAll()
        advanceUntilIdle()

        http.enqueueResults(tracksPage())
        http.enqueueResults("{}", """{"QUOTA_EXCEEDED":1}""")
        http.enqueueResults(artistsPage())
        http.enqueueResults(savedArtistsResults)
        http.enqueueResults(playlistsPage())
        http.enqueueResults(emptyPlaylistsPage())
        presenter.loadLibraryAll(force = true)
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertEquals("Discovery", loaded.albums.single().title)
        assertEquals(setOf(LibrarySection.ALBUMS), loaded.sectionErrors.keys)
    }

    @Test
    fun `the Library tab inside the freshness window does not refetch`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)
        presenter.loadLibraryAll()
        advanceUntilIdle()

        val calls = http.callCount
        presenter.loadLibraryAll()
        advanceUntilIdle()

        assertEquals(calls, http.callCount)
        val loaded = library(presenter.state.value)
        assertFalse(loaded.busy)
        assertEquals("Discovery", loaded.albums.single().title)
    }

    @Test
    fun `a forced library reload bypasses the freshness window`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)
        presenter.loadLibraryAll()
        advanceUntilIdle()

        enqueueLibraryPages(http, albums = profileAlbums("Discovery", "Homework"))
        presenter.loadLibraryAll(force = true)
        advanceUntilIdle()

        assertEquals(2, library(presenter.state.value).albums.size)
    }

    @Test
    fun `back to a library left busy by search loads it instead of spinning`() = runTest {
        val http = FakeHttp()
        val presenter = signedInPresenter(http)
        advanceUntilIdle()
        enqueueLibraryPages(http)

        presenter.loadLibraryAll()
        // Search opens over the still-loading library: its job is cancelled and the busy page
        // is stacked. Back must restart the load, not restore the spinner forever.
        presenter.showSearch()
        presenter.back()
        advanceUntilIdle()

        val loaded = library(presenter.state.value)
        assertFalse(loaded.busy)
        assertEquals("Discovery", loaded.albums.single().title)
    }

    @Test
    fun `the library is restored from disk when the gateway refuses after a cold start`() = runTest {
        val file = java.io.File.createTempFile("trosic-library-cache", ".json").also { it.deleteOnExit() }
        val http = FakeHttp()
        val first = BrowsePresenter(
            this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"),
            io = StandardTestDispatcher(testScheduler), metadataCache = MetadataCache(file),
        )
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        first.start()
        advanceUntilIdle()
        enqueueLibraryPages(http)
        first.loadLibraryAll()
        advanceUntilIdle()
        assertEquals("Discovery", library(first.state.value).albums.single().title)

        // Cold start over the same file, with the gateway refusing every section: the disk
        // lists render and each refusal is named, instead of an empty library.
        val refusing = FakeHttp()
        val second = BrowsePresenter(
            this, DeezerApi(refusing, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"),
            io = StandardTestDispatcher(testScheduler), metadataCache = MetadataCache(file),
        )
        refusing.enqueueResults(userResults)
        refusing.enqueueResults(homeResults)
        refusing.enqueueResults(savedArtistsResults)
        second.start()
        advanceUntilIdle()
        repeat(4) { refusing.enqueueResults("{}", """{"QUOTA_EXCEEDED":1}""") }
        second.loadLibraryAll()
        advanceUntilIdle()

        val restored = library(second.state.value)
        assertEquals("Loved", restored.tracks.single().title)
        assertEquals("Discovery", restored.albums.single().title)
        assertEquals("Daft Punk", restored.artists.single().name)
        assertEquals("Mix", restored.playlists.single().title)
        assertEquals(LibrarySection.entries.toSet(), restored.sectionErrors.keys)
    }

    @Test
    fun `a failed detail page is an error on that screen, not a crash`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults)
        http.enqueueResults(homeResults)
        http.enqueueResults(savedArtistsResults)
        http.enqueueGarbage()
        val presenter = BrowsePresenter(this, DeezerApi(http, authorizationDispatcher = Dispatchers.Unconfined), FakeSettings("the-arL"), io = StandardTestDispatcher(testScheduler))
        presenter.start()
        advanceUntilIdle()

        presenter.openAlbum("302127")
        advanceUntilIdle()

        val detail = presenter.state.value as BrowseState.Detail
        assertNotNull(detail.error)
        assertTrue(detail.tracks.isEmpty())
    }
}
