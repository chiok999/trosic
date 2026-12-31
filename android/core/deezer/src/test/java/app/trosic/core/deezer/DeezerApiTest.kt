package app.trosic.core.deezer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The client's protocol, tested against [FakeHttp].
 *
 * What is covered is the part that is invisible until it breaks in front of a user: which token
 * goes on which call, when the CSRF token is refreshed, that a bad ARL reports false instead of
 * throwing, that one authorization is shared by three callers, and that a rejected token cannot
 * loop. The MD5 vectors in the login tests are `hashlib` output, not this code's.
 */
class DeezerApiTest {

    private val userResults = """
        {"USER":{"USER_ID":123456,"BLOG_NAME":"listener","LOVEDTRACKS_ID":"777",
                 "OPTIONS":{"license_token":"license-token"}},
         "checkForm":"csrf-token"}
    """.trimIndent()

    private val sidCookie = mapOf("Set-Cookie" to listOf("sid=abc123; path=/; domain=.deezer.com; Max-Age=3600"))

    private fun api(http: FakeHttp, arl: String? = "arl-value"): DeezerApi {
        // A real dispatcher keeps authorize() suspended at await(), so the concurrency tests
        // really do have five callers in flight at once.
        val api = DeezerApi(http, authorizationDispatcher = Dispatchers.Default)
        api.arl = arl
        return api
    }

    @Test
    fun `local music policy blocks catalogue requests but lyrics have an independent gate`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        api.musicNetworkAllowed = { false }
        try {
            api.search("night drive")
            fail("catalogue search must be blocked in Local Music mode")
        } catch (expected: DeezerApiException) {
            assertTrue(expected.message.orEmpty().contains("Local Music"))
        }
        assertTrue(http.requests.isEmpty())

        http.enqueueResults("{}")
        api.lyricsNetworkAllowed = { true }
        api.lyricsLegacy("1")
        assertEquals(1, http.callsTo("song.getLyrics").size)

        api.lyricsNetworkAllowed = { false }
        try {
            api.lyricsLegacy("2")
            fail("lyrics provider calls must respect their independent setting")
        } catch (expected: DeezerApiException) {
            assertTrue(expected.message.orEmpty().contains("lyrics"))
        }
        assertEquals(1, http.callsTo("song.getLyrics").size)
    }

    @Test
    fun `batch track resolution makes one gateway request and preserves rows`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults("""{"data":[{"SNG_ID":"1","SNG_TITLE":"One"},{"SNG_ID":"2","SNG_TITLE":"Two"}]}""")
        val tracks = api.tracks(listOf("1", "2", "1"))
        assertEquals(listOf("1", "2"), tracks.map { it.id })
        val call = http.callsTo("song.getListData").single()
        assertTrue(call.body.orEmpty().contains("\"sng_ids\""))
        assertTrue(call.body.orEmpty().contains("\"1\""))
        assertTrue(call.body.orEmpty().contains("\"2\""))
    }

    @Test
    fun `playback hydration uses song getData and the effective FALLBACK record`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        val catalogueTrack = Track(id = "100", title = "Catalogue title")
        http.enqueueResults(
            """{"SNG_ID":"100","FALLBACK":{"SNG_ID":"200","SNG_TITLE":"Effective title",
                "MD5_ORIGIN":"effective-md5","MEDIA_VERSION":"7","TRACK_TOKEN":"effective-token"}}""",
        )

        val playable = api.resolvePlaybackTrack(catalogueTrack)

        assertEquals("100", playable.id)
        assertEquals("Catalogue title", playable.title)
        assertEquals("200", playable.fallback?.id)
        assertEquals("effective-md5", playable.fallback?.playbackDetails?.md5Origin)
        assertEquals("7", playable.playbackDetailsFallback?.mediaVersion)
        assertEquals("effective-token", playable.playbackDetailsFallback?.trackToken)
        val call = http.callsTo("song.getData").single()
        assertTrue(call.body.orEmpty().contains("\"SNG_ID\":\"100\""))
        assertTrue(http.callsTo("song.getListData").isEmpty())
    }

    @Test
    fun `playback hydration keeps a normal track record and refuses missing credentials`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"SNG_ID":"42","MD5_ORIGIN":"md5","MEDIA_VERSION":"2","TRACK_TOKEN":"token","genre_id":85}""",
        )
        val playable = api.resolvePlaybackTrack(Track(id = "42", title = "Song"))
        assertNull(playable.fallback)
        assertEquals(85, playable.album?.genreId)
        assertTrue(playable.playbackDetails?.isComplete == true)

        http.enqueueResults("""{"SNG_ID":"43","SNG_TITLE":"No credentials"}""")
        try {
            api.resolvePlaybackTrack(Track(id = "43", title = "No credentials"))
            fail("song.getData without a complete stream record must fail at the source")
        } catch (expected: DeezerApiException) {
            assertTrue(expected.message.orEmpty().contains("song.getData"))
        }
    }

    // ------------------------------------------------------------------ authorization

    @Test
    fun `authorize turns an ARL into a session and keeps the sid`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)

        assertTrue(api.authorize())
        assertTrue(api.isAuthorized)
        assertEquals("csrf-token", api.token)
        assertEquals("abc123", api.sid)
        assertEquals("123456", api.userId)
        assertEquals("listener", api.userName)
        assertEquals("777", api.favoritesPlaylistId)
        assertEquals("license-token", api.licenseToken)

        // The ping goes first, on its own, carrying nothing but the ARL.
        assertEquals(1, http.pingCount)
        val ping = http.callsTo(DeezerApi.METHOD_PING).single()
        assertEquals("GET", ping.method)
        assertEquals("arl=arl-value", ping.headers["Cookie"])
        assertEquals("", http.apiTokenOf(ping))

        val request = http.callsTo(DeezerApi.METHOD_USER_DATA).single()
        assertEquals("POST", request.method)
        assertTrue(request.url.startsWith(DeezerApi.GW_LIGHT + "?"))
        // No CSRF token yet, so the query value is empty - not the literal "null" the Dart sent.
        assertEquals("", http.apiTokenOf(request))
        // The session the ping opened rides along on the call that mints the CSRF token, which
        // is the whole reason the ping exists: the token is bound to that session.
        assertEquals("arl=arl-value; sid=session-id", request.headers["Cookie"])
        assertEquals("en-US", request.headers["Content-Language"])
        // The gateway's own Set-Cookie then replaces the session id with the one it chose.
        assertEquals("abc123", api.sid)
    }

    @Test
    fun `the sid travels on the calls after the one that set it`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        repeat(FlowDepth.ROUNDS) { http.enqueueResults("""{"data":[]}""") }

        api.authorize()
        api.flow()
        // A Flow is four rounds now; every one of them carries the same authority.
        val flow = http.callsTo("radio.getUserRadio").first()
        assertEquals("arl=arl-value; sid=abc123", flow.headers["Cookie"])
        assertEquals("csrf-token", http.apiTokenOf(flow))
    }

    @Test
    fun `the session id the ping mints is what makes a fresh ARL work`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults)

        assertTrue(api.authorize())

        // The ping is the first thing on the wire, before anything asks for user data. This is
        // the regression: without it, getUserData goes out with no sid, the gateway answers with
        // no results, and an ARL minted seconds ago is reported as refused.
        assertEquals(DeezerApi.METHOD_PING, http.methodOf(0))
        assertEquals("session-id", http.callsTo(DeezerApi.METHOD_USER_DATA).single()
            .headers["Cookie"]!!.substringAfter("sid="))
    }

    @Test
    fun `a gateway that will not open a session still lets getUserData be the judge`() = runTest {
        val http = FakeHttp()
        http.pingSession = null
        val api = api(http)
        http.enqueueResults(userResults)

        // A ping that answers no SESSION is not an error of its own; the ARL is still worth
        // trying, and it is getUserData that decides.
        assertTrue(api.authorize())
        assertEquals(1, http.callsTo(DeezerApi.METHOD_USER_DATA).size)
    }

    @Test
    fun `a refused authorization records the reason and clears it on success`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("{}", error = """{"VALID_TOKEN_REQUIRED":{"MESSAGE":"Invalid CSRF token"}}""")

        assertFalse(api.authorize())
        assertEquals(
            "the gateway refused the call (VALID_TOKEN_REQUIRED: Invalid CSRF token)",
            api.lastAuthError,
        )

        // A later success has to wipe it, or the login screen would keep quoting a stale reason.
        http.enqueueResults(userResults)
        assertTrue(api.authorize())
        assertNull(api.lastAuthError)
    }

    @Test
    fun `an answer with no error block still says something useful`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        // No results and an empty error object: the shape that gives the caller nothing to go on,
        // which is exactly when a generic message is least acceptable.
        http.enqueueResults("null")

        assertFalse(api.authorize())
        assertEquals("the gateway answered with no results and named no error", api.lastAuthError)
    }

    @Test
    fun `a rotated ARL replaces the credential and is reported`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        val rotated = "f".repeat(64)
        var reported: String? = null
        api.onArlRotated = { reported = it }
        http.enqueueResults(userResults, headers = mapOf("Set-Cookie" to listOf("arl=$rotated; path=/")))

        assertTrue(api.authorize())

        // Deezer handed back a new credential; the old one is no longer the session.
        assertEquals(rotated, api.arl)
        assertEquals(rotated, reported)
    }

    @Test
    fun `an ARL cookie that is not an ARL is ignored`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = mapOf("Set-Cookie" to listOf("arl=deleted; path=/")))

        assertTrue(api.authorize())

        assertEquals("arl-value", api.arl)
    }

    @Test
    fun `an expired sid is dropped rather than sent on`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = mapOf("Set-Cookie" to listOf("sid=abc123; path=/")))
        assertTrue(api.authorize())
        assertEquals("abc123", api.sid)

        http.enqueueResults("""{"data":[]}""", headers = mapOf("Set-Cookie" to listOf("sid=; Max-Age=0; path=/")))
        api.flow()

        assertNull(api.sid)
    }

    @Test
    fun `other cookies Deezer sets ride along on the next call`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = mapOf("Set-Cookie" to listOf("familyUserId=99; path=/")))
        assertTrue(api.authorize())
        repeat(FlowDepth.ROUNDS) { http.enqueueResults("""{"data":[]}""") }

        api.flow()

        val cookie = http.callsTo("radio.getUserRadio").first().headers["Cookie"]
        assertTrue("the jar cookie was not sent: $cookie", cookie!!.contains("familyUserId=99"))
        assertTrue(cookie.contains("arl=arl-value"))
    }

    @Test
    fun `a logged out account is reported as such, not as an error`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        // Deezer answers an anonymous getUserData with USER_ID 0 rather than an HTTP error.
        http.enqueueResults("""{"USER":{"USER_ID":0},"checkForm":"x"}""")

        assertFalse(api.authorize())
        assertFalse(api.isAuthorized)
        assertNull(api.userId)
    }

    @Test
    fun `a missing or expired ARL reports false instead of throwing`() = runTest {
        val http = FakeHttp()
        val api = api(http, arl = null)
        http.enqueueGarbage()

        assertFalse(api.authorize())
        assertNull(api.token)
    }

    @Test
    fun `a body that is not an object reports false`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueBody("[]")

        assertFalse(api.authorize())
    }

    @Test
    fun `concurrent authorizations share one request`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults, headers = sidCookie)
        // Hold the handshake open until every caller has reached authorize(). Without the
        // barrier a fast fake can finish before the later coroutines are scheduled, which makes
        // a second handshake legitimate and the assertion flaky rather than meaningful.
        val ready = CountDownLatch(5)
        val release = CountDownLatch(1)
        val blocking = object : Http by http {
            override fun execute(request: HttpRequest): HttpResponse {
                if (request.url.contains("method=${DeezerApi.METHOD_USER_DATA}")) {
                    release.await(5, TimeUnit.SECONDS)
                }
                return http.execute(request)
            }
        }
        val api = DeezerApi(blocking, authorizationDispatcher = Dispatchers.Default)
            .also { it.arl = "arl-value" }

        // A cold start asks from the app, the queue restore and the home screen at once. Three
        // getUserData calls would mean three CSRF tokens, and the last one invalidates the rest.
        val results = coroutineScope {
            val jobs = List(5) {
                async(Dispatchers.Default) {
                    ready.countDown()
                    api.authorize()
                }
            }
            check(ready.await(5, TimeUnit.SECONDS)) { "callers never entered authorize" }
            Thread.sleep(50)
            release.countDown()
            jobs.awaitAll()
        }

        assertEquals(5, results.size)
        assertTrue(results.all { it })
        assertEquals(1, http.callsTo(DeezerApi.METHOD_USER_DATA).size)
        assertEquals(1, http.pingCount)
    }

    @Test
    fun `cancelling the caller that started authorization does not cancel its joiners`() = runTest {
        val http = FakeHttp()
        http.enqueueResults(userResults, headers = sidCookie)
        // Hold getUserData open until the first caller has gone away. An authorization owned
        // by that caller's scope would be cancelled with it, and the next caller would await
        // an already-cancelled Deferred instead of getting the session.
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blocking = object : Http by http {
            override fun execute(request: HttpRequest): HttpResponse {
                if (request.url.contains("method=${DeezerApi.METHOD_USER_DATA}")) {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                return http.execute(request)
            }
        }
        val api = DeezerApi(blocking, authorizationDispatcher = Dispatchers.Default).also { it.arl = "arl-value" }

        val first = launch(start = CoroutineStart.UNDISPATCHED) { api.authorize() }
        assertTrue("handshake never started", entered.await(5, TimeUnit.SECONDS))
        // Start the joiner *before* releasing the handshake. Otherwise the handshake can finish
        // and clear its single-flight first, and the "joiner" legitimately becomes a fresh
        // authorization - which has no fixture left and makes this test flaky under CI load.
        // UNDISPATCHED makes the joiner reach await() before this line returns.
        val joiner = async(start = CoroutineStart.UNDISPATCHED) { api.authorize() }
        first.cancel()
        release.countDown()

        assertTrue(joiner.await())
        assertEquals(1, http.pingCount)
        assertEquals(1, http.callsTo(DeezerApi.METHOD_USER_DATA).size)
    }

    @Test
    fun `the next authorization after one finishes is a fresh request`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults)
        http.enqueueResults(userResults)

        assertTrue(api.authorize())
        assertTrue(api.authorize())
        assertEquals(2, http.callsTo(DeezerApi.METHOD_USER_DATA).size)
        assertEquals(2, http.pingCount)
    }

    @Test
    fun `a public quota refusal waits and retries instead of emptying a rail`() = runTest {
        // FakeHttp deliberately answers public paths with empty charts so presenter tests do
        // not consume their gateway fixtures. Here the public answer *is* the subject, so use
        // a small queue of raw responses instead.
        val responses = ArrayDeque(
            listOf(
                HttpResponse(200, """{"error":{"code":4,"message":"Quota exceeded"}}""", emptyMap()),
                HttpResponse(200, """{"data":[{"id":"1","title":"a track"}]}""", emptyMap()),
            ),
        )
        var calls = 0
        val http = object : Http {
            override fun execute(request: HttpRequest): HttpResponse {
                calls++
                return responses.removeFirst()
            }
        }
        val api = DeezerApi(http)

        val answer = api.callPublicApiCached("chart/0/tracks?limit=1")

        assertEquals(1, answer.objects("data").size)
        assertEquals(2, calls)
    }

    // ------------------------------------------------------------------ CSRF handling

    @Test
    fun `an expired CSRF token is refreshed and the call retried once`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("{}", error = """{"VALID_TOKEN_REQUIRED":{"MESSAGE":"Invalid CSRF token"}}""")
        http.enqueueResults(userResults, headers = sidCookie)
        http.enqueueResults("""{"data":[{"SNG_ID":"1","DURATION":"10"}]}""")

        val answer = api.callGwApi("radio.getUserRadio", json("user_id" to 1))

        // The refresh happened once, and the retry carried the token it produced.
        assertEquals(1, http.callsTo(DeezerApi.METHOD_USER_DATA).size)
        val radio = http.callsTo("radio.getUserRadio")
        assertEquals(2, radio.size)
        assertEquals("csrf-token", http.apiTokenOf(radio[1]))
        assertEquals("1", answer.objects("results", "data").first().optString("SNG_ID"))

        // Deliberately one call, not a Flow. A Flow is four concurrent rounds, and driving them
        // through a queue-backed fake is not deterministic: rounds that overtake the handshake
        // consume the very responses a refresh test counts on. The refresh-once-and-retry rule
        // belongs to callGwApi, which is what this asserts; flow() only decides how many calls
        // to make. Three earlier attempts to assert it through flow() failed for that reason.
    }

    // ------------------------------------------------------------ paged playlists (P6a)

    /** A `deezer.pagePlaylist` answer carrying [count] tracks numbered from [from]. */
    private fun playlistPage(from: Int, count: Int, total: Int): String {
        val rows = (from until from + count).joinToString(",") { index ->
            """{"SNG_ID":"${index + 1}","SNG_TITLE":"Track $index"}"""
        }
        return """{"DATA":{"PLAYLIST_ID":"900","TITLE":"Loved","NB_SONG":$total},"SONGS":{"data":[$rows],"total":$total}}"""
    }

    @Test
    fun theFavouriteListIsWalkedPageByPage() = runTest {
        // A clamp at the page size is invisible in a single request: the list just stops early.
        // Paging is what makes a library larger than one page arrive whole.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(playlistPage(0, 2000, 2500))
        http.enqueueResults(playlistPage(2000, 500, 2500))

        val playlist = api.fullPlaylist("900")

        assertEquals(2500, playlist.tracks.size)
        assertEquals(2, http.callsTo("deezer.pagePlaylist").size)
        // Advanced by the rows listed, not by the page size.
        assertTrue(http.callsTo("deezer.pagePlaylist")[1].body.orEmpty().contains("\"start\":2000"))
    }

    @Test
    fun aPlaylistThatFitsInOnePageCostsOneRequest() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(playlistPage(0, 120, 120))

        val playlist = api.fullPlaylist("900")

        assertEquals(120, playlist.tracks.size)
        assertEquals(1, http.callsTo("deezer.pagePlaylist").size)
    }

    @Test
    fun aShortPageAdvancesByWhatItListedRatherThanByTheRequestedSize() = runTest {
        // The failure this guards: stepping by 2000 after a 10-row page skips 1990 tracks.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(playlistPage(0, 10, 2100))
        http.enqueueResults(playlistPage(10, 2000, 2100))
        http.enqueueResults(playlistPage(2010, 90, 2100))

        val playlist = api.fullPlaylist("900")

        assertEquals(2100, playlist.tracks.size)
        val starts = http.callsTo("deezer.pagePlaylist").map { request ->
            Regex("\"start\":(\\d+)").find(request.body.orEmpty())?.groupValues?.get(1)
        }
        assertEquals(listOf("0", "10", "2010"), starts)
    }

    // ------------------------------------------------------------ appearances (P6b)

    @Test
    fun theAppearancesAskForTheFeaturedRoleOnly() = runTest {
        // Without the role filter this returns the artist's own albums a second time.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"data":[{"ALB_ID":"1","ALB_TITLE":"Featured","ART_NAME":"Someone"}]}""",
        )

        val albums = api.appearsOn("27")

        val body = http.callsTo("album.getDiscography").single().body.orEmpty()
        assertTrue(body.contains("\"filter_role_id\":[5]"))
        assertTrue(body.contains("\"art_id\":27"))
        assertEquals(listOf("Featured"), albums.map { it.title })
    }

    @Test
    fun aNonNumericArtistIdIsNoRequestAtAll() = runTest {
        // art_id: 0 answers with some artist's discography, so a bad id must not reach Deezer.
        val http = FakeHttp()
        val api = api(http)

        assertEquals(emptyList<Album>(), api.appearsOn("not-an-id"))
        assertTrue(http.callsTo("album.getDiscography").isEmpty())
    }

    @Test
    fun aRefusedAppearanceListIsEmptyRatherThanAFailedArtistPage() = runTest {
        // The section is secondary, so its failure is the section, not the page.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"error":{"type":"Exception"}}""")

        assertEquals(emptyList<Album>(), api.appearsOn("27"))
    }

    @Test
    fun appearancesOfOneTitleAndArtistAreDedupedOnTheWayOut() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"data":[
                {"ALB_ID":"1","ALB_TITLE":"Same","ART_NAME":"Whoever"},
                {"ALB_ID":"2","ALB_TITLE":"Same","ART_NAME":"Whoever"}]}""",
        )

        assertEquals(listOf("1"), api.appearsOn("27").map { it.id })
    }

    // ------------------------------------------------------------ reorder (P6c)

    @Test
    fun aReorderReadsTheFullOrderThenWritesItInOneCall() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"data":[{"SNG_ID":"a"},{"SNG_ID":"b"},{"SNG_ID":"c"}],"total":3}""",
        )
        http.enqueueResults("{}")

        val done = api.reorderPlaylist("900", listOf("a", "b", "c"), listOf("b", "c", "a"))

        assertTrue(done)
        assertTrue(http.callsTo("playlist.getSongs").single().body.orEmpty().contains("\"start\":0"))
        val write = http.callsTo("playlist.updateOrder").single()
        assertEquals(
            """{"playlist_id":"900","position":"0","order":["b","c","a"]}""",
            write.body,
        )
    }

    @Test
    fun aPlaylistThatChangedUnderTheListenerIsNotWritten() = runTest {
        // The listing lost a track since the screen was drawn: refuse rather than misplace it.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"data":[{"SNG_ID":"a"},{"SNG_ID":"x"},{"SNG_ID":"b"}],"total":3}""")

        val done = api.reorderPlaylist("900", listOf("a", "b"), listOf("b", "a"))

        assertFalse(done)
        assertTrue(http.callsTo("playlist.updateOrder").isEmpty())
    }

    @Test
    fun aReorderNeverWritesAnOrderThatLosesATrack() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"data":[{"SNG_ID":"a"},{"SNG_ID":"b"}],"total":2}""")

        val done = api.reorderPlaylist("900", listOf("a", "b"), listOf("a"))

        assertFalse(done)
        assertTrue(http.callsTo("playlist.updateOrder").isEmpty())
    }

    @Test
    fun theFullOrderIsWalkedWhenItDoesNotFitOnePage() = runTest {
        val http = FakeHttp()
        val api = api(http)
        val first = (0 until 2000).joinToString(",") { """{"SNG_ID":"t$it"}""" }
        http.enqueueResults("""{"data":[$first],"total":2500}""")
        http.enqueueResults("""{"data":[{"SNG_ID":"x0"},{"SNG_ID":"x1"}],"total":2500}""")
        // A short page does not end the walk - only an empty one does, because the total can be
        // stale or unreported. The third call is what proves the walk kept going.
        http.enqueueResults("""{"data":[],"total":2500}""")
        http.enqueueResults("{}")

        val seen = (0 until 2000).map { "t$it" } + listOf("x0", "x1")
        val done = api.reorderPlaylist("900", seen, seen.reversed())

        assertTrue(done)
        assertEquals(3, http.callsTo("playlist.getSongs").size)
        assertEquals(1, http.callsTo("playlist.updateOrder").size)
    }

    // ------------------------------------------------------------ flow depth (P7)

    @Test
    fun aFlowIsAskedFourTimesAndDeduped() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}]}""")
        http.enqueueResults("""{"data":[{"SNG_ID":"2"},{"SNG_ID":"3"}]}""")
        http.enqueueResults("""{"data":[{"SNG_ID":"3"},{"SNG_ID":"4"}]}""")
        http.enqueueResults("""{"data":[{"SNG_ID":"4"},{"SNG_ID":"5"}]}""")

        val tracks = api.flow()

        assertEquals(4, http.callsTo("radio.getUserRadio").size)
        assertEquals(listOf("1", "2", "3", "4", "5"), tracks.map { it.id })
    }

    @Test
    fun aFailedRoundDoesNotEmptyTheFlow() = runTest {
        // The reference's rule: the tracks the other rounds dealt are still a Flow.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"data":[{"SNG_ID":"1"}]}""")
        repeat(FlowDepth.ROUNDS - 1) { http.enqueueResults("{}", error = """{"Exception":{}}""") }

        val tracks = api.flow()

        assertEquals(listOf("1"), tracks.map { it.id })
    }

    @Test
    fun everyRoundFailingSurfacesTheErrorRatherThanAnEmptyFlow() = runTest {
        val http = FakeHttp()
        val api = api(http)
        // Gw-light reports a refusal under HTTP 200, so nothing is thrown unless flow() makes
        // the error block into one. This is the case that caught exactly that.
        // enqueueResults nests its argument under "results"; a refusal belongs in the envelope's
        // own error block, which is what the error= parameter writes.
        repeat(FlowDepth.ROUNDS) { http.enqueueResults("{}", error = """{"Exception":{}}""") }

        var message: String? = null
        try {
            api.flow()
        } catch (e: DeezerApiException) {
            message = e.message
        }
        assertTrue("a refused flow must raise, not return empty", message != null)
        assertTrue("the gateway code should be in the message: $message", message!!.contains("Exception"))
    }

    @Test
    fun theFlowConfigIsSentOnEveryRound() = runTest {
        val http = FakeHttp()
        val api = api(http)
        repeat(4) { http.enqueueResults("""{"data":[]}""") }

        api.flow("my-config")

        assertTrue(http.callsTo("radio.getUserRadio").all { it.body.orEmpty().contains("\"config_id\":\"my-config\"") })
    }

    // ------------------------------------------------------------ credits (G7 UI)

    @Test
    fun creditsReadTheTrackRecordAndGroupItsContributors() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"SNG_ID":"3135556","ART_NAME":"Daft Punk",
               "ARTISTS":[{"ART_ID":"27","ART_NAME":"Daft Punk"}],
               "SNG_CONTRIBUTORS":{
                 "composer":["Thomas Bangalter","Guy-Manuel de Homem-Christo"],
                 "author":["Nile Rodgers"],
                 "producer":["Thomas Bangalter"],
                 "mastering":["Bob Ludwig"]}}""",
        )

        val rows = api.credits("3135556")

        // Exactly one track record, for this id. (Not asserted as a url.let { literal } - that
        // form compares a constant to itself and proved nothing the first time I wrote it.)
        assertEquals(1, http.callsTo("song.getData").size)
        assertTrue(http.callsTo("song.getData").single().body.orEmpty().contains("\"SNG_ID\":\"3135556\""))
        // The track's own artist leads the performance section.
        assertEquals("Daft Punk", rows.first().name)
        assertTrue(rows.any { it.name == "Nile Rodgers" && it.section == CreditSection.WRITING })
        assertTrue(rows.any { it.name == "Bob Ludwig" && it.section == CreditSection.PRODUCTION })
    }

    @Test
    fun aRegionLockedTrackUsesItsFallbackRecord() = runTest {
        // The reference plays the FALLBACK record; its contributors are the ones that exist.
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"SNG_ID":"1","FALLBACK":{"SNG_ID":"1",
                "ARTISTS":[{"ART_ID":"9","ART_NAME":"Someone"}],
                "SNG_CONTRIBUTORS":{"composer":["A Writer"]}}}""",
        )

        val rows = api.credits("1")

        assertEquals("Someone", rows.first().name)
        assertTrue(rows.any { it.name == "A Writer" })
    }

    @Test
    fun aTrackWithNoContributorsIsAnEmptyListNotAnError() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"SNG_ID":"1","ARTISTS":[{"ART_ID":"27","ART_NAME":"Daft Punk"}]}""")

        // creditRows still leads with the track's own artist, so this is one row, not zero.
        val rows = api.credits("1")

        assertEquals(listOf("Daft Punk"), rows.map { it.name })
    }

    private fun rejectedResponse() =
        HttpResponse(200, """{"results":{},"error":{"VALID_TOKEN_REQUIRED":{}}}""", emptyMap())

    // ------------------------------------------------------------------ endpoints

    @Test
    fun `search posts its query in the body and parses every section`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """
            {"TRACK":{"data":[{"SNG_ID":"1","SNG_TITLE":"One"}]},
             "ARTIST":{"data":[{"ART_ID":"27","ART_NAME":"Daft Punk"}]},
             "ALBUM":{"data":[{"ALB_ID":"302127","ALB_TITLE":"Discovery"}]}}
            """.trimIndent(),
        )

        val results = api.search("daft punk")

        assertEquals("deezer.pageSearch", http.methodOf(0))
        assertEquals("""{"nb":128,"query":"daft punk","start":0}""", http.request(0).body)
        assertEquals("One", results.tracks[0].title)
        assertEquals("Daft Punk", results.artists[0].name)
        assertEquals("Discovery", results.albums[0].title)
    }

    @Test
    fun `saved artists use Deezer profile tab with Sonora page size`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults)
        http.enqueueResults("""{"TAB":{"artists":{"data":[{"ART_ID":"27","ART_NAME":"Daft Punk"}]}}}""")
        assertTrue(api.authorize())

        val artists = api.getArtists()

        assertEquals(listOf("Daft Punk"), artists.map { it.name })
        assertEquals("deezer.pageProfile", http.methodOf(http.requests.lastIndex))
        val request = http.requests.last().body.orEmpty()
        assertTrue(request.contains("artists"))
        assertTrue(request.contains("2000"))
    }

    @Test
    fun `the home page requests the layouts and item types the native feed can draw`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"sections":[{"title":"Mixes","layout":"grid","items":[]}]}""")

        val home = api.homePage()

        assertEquals(1, home.sections.size)
        val url = http.request(0).url
        assertEquals("page.get", http.methodOf(0))
        // The gateway input is a JSON document in a query value, so it is percent-encoded.
        assertTrue(url.contains("gateway_input=%7B%22PAGE%22%3A%22home%22"))
        // Ads are requested as an empty list, which is the only way to not be sent any.
        assertTrue(url.contains("%22ads%22%3A%5B%5D"))
        assertTrue(url.contains("%22filterable-grid%22"))
        assertTrue(url.contains("%22grid-preview-one%22"))
        assertTrue(url.contains("%22grid-preview-two%22"))
        assertTrue(url.contains("%22horizontal-grid%22"))
        assertTrue(url.contains("%22item-highlight%22"))
        assertTrue(url.contains("%22large-card%22"))
        assertTrue(url.contains("%22long-card-horizontal-grid%22"))
        assertTrue(url.contains("%22slideshow%22"))
        assertTrue(url.contains("%22small-horizontal-grid%22"))
        assertTrue(url.contains("%22horizontal-list%22"))
        assertTrue(url.contains("%22list%22"))
        assertTrue(url.contains("%22radio%22"))
        assertTrue(url.contains("%22track%22"))
        assertTrue(url.contains("%22user%22"))
        assertFalse(url.contains("deeplink-list"))
    }

    @Test
    fun `an album request asks for the header and the songs`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(
            """{"DATA":{"ALB_ID":"302127","ALB_TITLE":"Discovery","TYPE":"1"},
                "SONGS":{"total":2,"data":[{"SNG_ID":"1","DURATION":"60"},{"SNG_ID":"2","DURATION":"90"}]}}""",
        )

        val album = api.album("302127")

        assertEquals("""{"alb_id":"302127","header":true,"lang":"en"}""", http.request(0).body)
        assertEquals("Discovery", album.title)
        assertEquals(2, album.tracks.size)
        assertEquals(150, album.durationSeconds)
    }

    @Test
    fun `a full playlist asks in pages rather than in one impossible page`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"DATA":{"PLAYLIST_ID":"9","TITLE":"Flow"},"SONGS":{"total":0,"data":[]}}""")

        api.fullPlaylist("9")
        // nb = 100_000 was the old request, and it trusted a page size the gateway never
        // promised. LIBRARY_PAGE is Sonora's 2000, and the walk for a total of 0 ends there.
        assertTrue(http.request(0).body!!.contains("\"nb\":2000"))
    }

    @Test
    fun `creating a playlist sends pairs of id and position and returns the new id`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("908622995")

        val id = api.createPlaylist("Mix", trackIds = listOf("3135556", "916424"))

        assertEquals("908622995", id)
        assertEquals(
            """{"title":"Mix","description":"","songs":[[3135556,0],[916424,1]],"status":1}""",
            http.request(0).body,
        )
    }

    @Test
    fun `a refused playlist create comes back empty, not an object echo`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("{}")

        assertEquals("", api.createPlaylist("Mix"))
    }

    @Test
    fun `favourite ids come back as a list, or null when Deezer omits the block`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults("""{"FAVORITES":{"SONGS":{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}]}}}""")
        assertEquals(listOf("1", "2"), api.getFavoriteTrackIds())

        http.enqueueResults("{}")
        assertNull(api.getFavoriteTrackIds())
    }

    @Test
    fun `the locale is sent on every call`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        api.locale = DeezerLocale("de", "DE")
        http.enqueueResults("""{"data":[]}""")

        api.flow()

        val headers = http.request(0).headers
        assertEquals("de-DE", headers["Content-Language"])
        assertTrue(headers["Accept-Language"]!!.startsWith("de-DE,de;q=0.9"))
    }

    @Test
    fun `a listen is logged with the track id`() = runTest {
        val http = FakeHttp()
        val api = DeezerApi(http, clock = { 1700000000000L })
        http.enqueueResults("{}")

        api.logListen("3135556")

        assertEquals("log.listen", http.methodOf(0))
        val body = http.request(0).body!!
        assertTrue(body.contains("\"timestamp\":1700000000000"))
        assertTrue(body.contains("\"id\":\"3135556\""))
        assertTrue(body.contains("\"format\":\"MP3_128\""))
    }

    // ------------------------------------------------------------------ links

    @Test
    fun `a deezer link is parsed without going to the network`() = runTest {
        val http = FakeHttp()
        val api = api(http)

        val album = api.parseLink("https://www.deezer.com/fr/album/302127")
        assertEquals(DeezerLinkType.ALBUM, album?.type)
        assertEquals("302127", album?.id)

        val track = api.parseLink("https://deezer.com/track/3135556")
        assertEquals(DeezerLinkType.TRACK, track?.type)
        assertEquals("3135556", track?.id)

        assertNull(api.parseLink("https://deezer.com/fr"))
        assertNull(api.parseLink("https://example.com/album/1"))
        assertNull(api.parseLink("not a url at all"))
        assertEquals(0, http.requests.size)
    }

    @Test
    fun `every link shape the manifest accepts resolves to a kind and an id`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueBody("", status = 302, headers = mapOf("Location" to listOf("https://www.deezer.com/album/302127")))
        http.enqueueBody("", status = 302, headers = mapOf("Location" to listOf("https://www.deezer.com/track/3135556")))

        assertEquals(
            DeezerLinkType.ALBUM,
            api.parseLink("https://deezer.page.link/AbCdEf")?.type,
        )
        assertEquals(
            DeezerLinkType.TRACK,
            api.parseLink("https://link.deezer.com/s/AbCdEf")?.type,
        )
        assertEquals(
            DeezerLinkType.ARTIST,
            api.parseLink("deezer://artist/27")?.type,
        )
        assertEquals("27", api.parseLink("deezer://www.deezer.com/artist/27")?.id)
        assertNull(api.parseLink("https://www.deezer.com/album/not-an-id"))
    }

    @Test
    fun `a share link is followed to the real url`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueBody("", status = 302, headers = mapOf("Location" to listOf("https://www.deezer.com/en/playlist/908622995")))

        val link = api.parseLink("https://dzr.page.link/AbCdEf")

        assertEquals(DeezerLinkType.PLAYLIST, link?.type)
        assertEquals("908622995", link?.id)
        // A HEAD that does not follow redirects: the Location header is the answer.
        assertEquals(1, http.requests.size)
        assertEquals("HEAD", http.request(0).method)
        assertFalse(http.request(0).followRedirects)
    }

    @Test
    fun `a share link that redirects in a circle stops`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        // Every hop points back at another share link.
        http.fallback = HttpResponse(302, "", mapOf("Location" to listOf("https://dzr.page.link/loop")))

        assertNull(api.parseLink("https://dzr.page.link/AbCdEf"))
        assertTrue(http.requests.size <= 3)
    }

    // ------------------------------------------------------------------ encoding

    @Test
    fun `query values are encoded the way dart encodes them`() {
        // Not URLEncoder: a space must be %20, not '+', or the gateway reads a different query.
        assertEquals("harder%20better", encodeQueryComponent("harder better"))
        assertEquals("a%2Bb", encodeQueryComponent("a+b"))
        assertEquals("user%40example.com", encodeQueryComponent("user@example.com"))
        assertEquals("caf%C3%A9", encodeQueryComponent("café"))
        assertEquals("-_.!~*'()", encodeQueryComponent("-_.!~*'()"))
        assertEquals("a%3Db", encodeQueryComponent("a=b"))
    }

    // ------------------------------------------------------------------ login

    @Test
    fun `the ARL login walks three hops and keeps the cookies between them`() = runTest {
        val http = FakeHttp()
        val login = DeezerLogin("client-id", "client-secret", http)
        http.enqueueBody("", headers = mapOf("Set-Cookie" to listOf("sid=firstsid; path=/")))
        http.enqueueBody("""{"access_token":"tok"}""", headers = mapOf("Set-Cookie" to listOf("dzr_login=me; path=/")))
        http.enqueueBody("""{"results":"the-arL"}""")

        val arl = login.getArlByEmailAndPassword("user@example.com", "hunter2")

        assertEquals("the-arL", arl)
        assertEquals(3, http.requests.size)
        assertTrue(http.request(0).url.contains("method=deezer.getUserData"))
        assertTrue(http.request(2).url.contains("method=user.getArl"))
        // Hop 2 needs the sid from hop 1; hop 3 needs the auth cookie from hop 2.
        assertEquals("sid=firstsid", http.request(1).headers["Cookie"])
        assertEquals("sid=firstsid;dzr_login=me", http.request(2).headers["Cookie"])
    }

    @Test
    fun `the password is hashed, not sent, and the hash is what deezer signs`() = runTest {
        val http = FakeHttp()
        val login = DeezerLogin("client-id", "client-secret", http)
        http.enqueueBody("", headers = mapOf("Set-Cookie" to listOf("sid=firstsid")))
        http.enqueueBody("""{"access_token":"tok"}""")
        http.enqueueBody("""{"results":"arl"}""")

        login.getArlByEmailAndPassword("user@example.com", "hunter2")

        val url = http.request(1).url
        // Vectors from hashlib, not from this implementation.
        assertTrue(url.contains("password=2ab96390c7dbe3439de74d0c9b0b1767"))
        assertTrue(url.contains("hash=ccefe73ecbebb022a0afd989a9b246e4"))
        assertTrue(url.contains("app_id=client-id"))
        assertTrue(url.contains("login=user%40example.com"))
        assertFalse(url.contains("hunter2"))
    }

    @Test
    fun `a rejected login says why`() = runTest {
        val http = FakeHttp()
        val login = DeezerLogin("client-id", "client-secret", http)
        http.enqueueBody("", headers = mapOf("Set-Cookie" to listOf("sid=firstsid")))
        http.enqueueBody("""{"error":{"type":"PARAMETER_ERROR","message":"Login or password is incorrect"}}""")

        try {
            login.getArlByEmailAndPassword("user@example.com", "wrong")
            fail("expected a DeezerLoginException")
        } catch (e: DeezerLoginException) {
            assertEquals("PARAMETER_ERROR", e.type)
        }
        // No ARL request is made with no access token.
        assertEquals(2, http.requests.size)
    }

    @Test
    fun `a login that returns no token yields no ARL`() = runTest {
        val http = FakeHttp()
        val login = DeezerLogin("client-id", "client-secret", http)
        http.enqueueBody("")
        http.enqueueBody("""{"status":"weird"}""")

        assertNull(login.getArlByEmailAndPassword("user@example.com", "hunter2"))
        assertEquals(2, http.requests.size)
    }
    @Test
    fun `family profiles come from child accounts and skip profiles that cannot be logged into`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        val familyResults = userResults.replace(
            "\"LOVEDTRACKS_ID\":\"777\"",
            "\"LOVEDTRACKS_ID\":\"777\",\"MULTI_ACCOUNT\":{\"ENABLED\":true}",
        )
        http.enqueueResults(familyResults)
        assertTrue(api.authorize())
        assertTrue(api.familyEnabled)
        http.enqueueResults(
            """{"data":[{"USER_ID":111,"BLOG_NAME":"Alex","EXTRA_FAMILY":{"IS_LOGGABLE_AS":true}},
                {"USER_ID":222,"BLOG_NAME":"No switch","EXTRA_FAMILY":{"IS_LOGGABLE_AS":false}},
                {"USER_ID":333,"BLOG_NAME":"Sam"}]}""".trimIndent(),
        )

        assertEquals(
            listOf(FamilyProfile("111", "Alex"), FamilyProfile("333", "Sam")),
            api.familyProfiles(),
        )
        assertEquals(1, http.callsTo("deezer.getChildAccounts").size)
    }

    @Test
    fun `switching family profile verifies the gateway and carries the member cookie`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults)
        assertTrue(api.authorize())
        val childResults = userResults.replace("123456", "654321")
        http.enqueueResults("""{}""") // user.loginMulti
        http.enqueueResults("""{}""") // deezer.userAutolog, best effort
        http.enqueueResults(childResults)

        api.switchProfile("654321")

        assertEquals("654321", api.userId)
        assertEquals("654321", api.activeProfileId)
        val userData = http.callsTo(DeezerApi.METHOD_USER_DATA).last()
        val cookie = userData.headers["Cookie"].orEmpty()
        assertTrue("member cookie missing: $cookie", cookie.contains("familyUserId=654321"))
        val switchCall = http.callsTo("user.loginMulti").single()
        assertEquals("""{"account_id":654321}""", switchCall.body)
    }

    @Test
    fun `a profile switch the gateway ignores fails loudly and drops the member`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults)
        assertTrue(api.authorize())
        http.enqueueResults("""{}""")
        http.enqueueResults("""{}""")
        // The gateway keeps answering as the owner: a silent wrong-account session is the one
        // failure this handshake must never allow.
        http.enqueueResults(userResults)

        try {
            api.switchProfile("654321")
            fail("expected the switch to be rejected")
        } catch (e: DeezerApiException) {
            assertTrue(e.message!!.contains("123456"))
        }
        assertNull(api.activeProfileId)
        // The failed attempt itself carried the cookie - it has to, to test the switch. What
        // matters is that the *next* call is not silently made as the rejected member.
        http.enqueueResults(userResults)
        assertTrue(api.authorize())
        val after = http.callsTo(DeezerApi.METHOD_USER_DATA).last()
        assertFalse(after.headers["Cookie"]!!.contains("familyUserId"))
    }

    // ------------------------------------------------------------------ library writes

    @Test
    fun `saving an album writes the album collection, keyed by ALB_ID`() = runTest {
        // The bug this pins: the album page's Save ran the *playlist* path with an album id.
        // The reference never crosses the two - `set_album_saved` sends album.addFavorite with
        // ALB_ID (`crates/deezer/src/client.rs:1601`).
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults("true")

        api.addFavoriteAlbum("98765")

        assertTrue(http.callsTo("playlist.addFavorite").isEmpty())
        val call = http.callsTo("album.addFavorite").single()
        assertTrue(call.body.orEmpty().contains("\"ALB_ID\":\"98765\""))
    }

    @Test
    fun `removing an album writes the album collection, not a playlist`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults("true")

        api.removeAlbum("98765")

        assertTrue(http.callsTo("playlist.deleteFavorite").isEmpty())
        val call = http.callsTo("album.deleteFavorite").single()
        assertTrue(call.body.orEmpty().contains("\"ALB_ID\":\"98765\""))
    }

    @Test
    fun `an album is in the library only when the album tab lists it`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults(
            """{"TAB":{"albums":{"data":[{"ALB_ID":"111","ALB_TITLE":"Kept"}]}}}""",
        )

        val albums = api.getAlbums()

        assertEquals(listOf("111"), albums.map { it.id })
        assertTrue(albums.single().library == true)
    }

    @Test
    fun `a profile tab pages until the gateway runs out`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults("""{"TAB":{"albums":{"data":[{"ALB_ID":"1","ALB_TITLE":"One"},{"ALB_ID":"2","ALB_TITLE":"Two"}]}}}""")
        http.enqueueResults("""{"TAB":{"albums":{"data":[{"ALB_ID":"3","ALB_TITLE":"Three"}]}}}""")
        http.enqueueResults("""{"TAB":{"albums":{"data":[]}}}""")

        val albums = api.getAlbums()

        assertEquals(listOf("1", "2", "3"), albums.map { it.id })
        val pages = http.callsTo("deezer.pageProfile")
        assertEquals(3, pages.size)
        assertTrue(pages[1].body.orEmpty().contains("\"start\":2"))
        assertTrue(pages[2].body.orEmpty().contains("\"start\":3"))
    }

    @Test
    fun `a refused profile tab throws instead of reading as an empty library`() = runTest {
        val http = FakeHttp()
        val api = api(http)
        http.enqueueResults(userResults, headers = sidCookie)
        assertTrue(api.authorize())
        http.enqueueResults("{}", """{"QUOTA_EXCEEDED":1}""")

        val failure = runCatching { api.getAlbums() }.exceptionOrNull()

        assertTrue(failure is DeezerApiException)
    }

}
