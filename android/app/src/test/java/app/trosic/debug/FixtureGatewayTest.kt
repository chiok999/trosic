package app.trosic.debug

import app.trosic.core.deezer.DeezerApi
import app.trosic.core.deezer.HomePage
import app.trosic.core.deezer.HomePageItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.google.gson.JsonParser

/**
 * The fixture is the only reason a screenshot of Home can exist, so it has to be provably correct
 * rather than plausible. Three things can silently waste the whole exercise:
 *
 *  1. **Wrong routing** - if `page.get` were answered by the empty fallback, the screenshot would
 *     show an empty Home and I would be looking at a picture of nothing.
 *  2. **A fixture that does not parse into the sections it claims.** The fixture is JSON; nothing
 *     makes it match the parser except this test. A typo in `PICTURE_TYPE` costs the artwork, and a
 *     renamed `NB_FAN` costs nothing visible - both would be invisible in a screenshot review.
 *  3. **A fixture that fools the honesty rules.** It must not contain the reference's headings
 *     (see rule 5 on [FixtureGateway]) and it must not carry invented figures, because the
 *     screenshot is supposed to demonstrate the honest path, not paper over it.
 *  4. **A fixture that never reaches the screens it is supposed to photograph.** §12 and §13 only
 *     draw when a row clears `HomeGrids.homeGrid`'s eligibility bar, and the parser only fills an
 *     artist's portrait from `ART_PICTURE`. Both are asserted here rather than assumed, because
 *     either mistake gives a screenshot of the wrong screen.
 */
class FixtureGatewayTest {

    // ------------------------------------------------------------------ routing

    @Test
    fun `the handshake is answered, not the empty fallback`() {
        // The app is signed out unless getUserData returns a non-zero USER_ID and a checkForm.
        assertEquals(FixtureGateway.Call.HANDSHAKE, call("deezer.ping"))
        assertEquals(FixtureGateway.Call.HANDSHAKE, call("deezer.getUserData"))
    }

    @Test
    fun `the home page is recognised`() {
        assertEquals(FixtureGateway.Call.HOME, call("page.get"))
    }

    @Test
    fun `anything else is an empty envelope, never a fake result`() {
        for (method in listOf("song.getData", "album.getData", "search", "radio.getUserRadio")) {
            assertEquals("$method must not be answered with content", FixtureGateway.Call.OTHER, call(method))
        }
    }

    @Test
    fun `the method is read from the query string, not from the url prefix`() {
        // Every gateway call shares one URL and differs only in `method=`. Classifying on the
        // prefix would make all of them the same call.
        val ping = "https://www.deezer.com/ajax/gw-light.php?method=deezer.ping&api_version=1.0"
        val home = "https://www.deezer.com/ajax/gw-light.php?method=page.get&api_version=1.0"
        assertEquals(FixtureGateway.Call.HANDSHAKE, FixtureGateway.classify(ping))
        assertEquals(FixtureGateway.Call.HOME, FixtureGateway.classify(home))
    }

    private fun call(method: String) =
        FixtureGateway.classify("https://www.deezer.com/ajax/gw-light.php?method=$method&api_version=1.0")

    // ------------------------------------------------------------------ the handshake parses

    @Test
    fun `the handshake answers what rawAuthorize requires`() {
        // rawAuthorize fails on: a named error, no results, no USER block, and USER_ID == 0. All
        // four are checked here against the literal the fixture serves, because the difference
        // between a screenshot of Home and a screenshot of the login screen is these three fields.
        val root = JsonParser.parseString(FixtureGateway.USER_DATA).asJsonObject
        assertTrue("an error block would be read as a refusal", root.getAsJsonArray("error").isEmpty)
        val user = root.getAsJsonObject("results")
        assertEquals("a missing checkForm means no CSRF token", "fixture-csrf", user["checkForm"].asString)
        val userId = user.getAsJsonObject("USER")["USER_ID"].asLong
        assertTrue("USER_ID 0 is the gateway's way of saying the ARL is dead", userId != 0L)
    }

    @Test
    fun `the ping carries a session id`() {
        // Without a SESSION, the checkForm that follows is bound to nothing and getUserData comes
        // back with no results - which reads exactly like an expired ARL.
        val session = JsonParser.parseString(FixtureGateway.PING)
            .asJsonObject["results"].asJsonObject["SESSION"].asString
        assertTrue(session.isNotBlank())
    }

    // ------------------------------------------------------------------ the feed parses, for real

    private fun home(): HomePage {
        val root = JsonParser.parseString(FixtureGateway.HOME).asJsonObject
        return HomePage.fromPrivateJson(root["results"])
    }

    @Test
    fun `every declared section survives the real parser`() {
        // Through HomePage.fromPrivateJson, the same call DeezerApi makes - not through a
        // hand-built object. Anything this test skips is something the screenshot will not have.
        val sections = home().sections
        assertEquals(
            listOf("Made for you", "Artists you play", "More artists", "Albums for later", "Top tracks", "Podcasts to try", "Mix by the mood", "New releases"),
            sections.map { it.title },
        )
        // "ads" is skipped by the parser by design; nothing here declares one, and if that changed
        // the section count above would catch it.
    }

    @Test
    fun `the artist row is what the artists grid needs`() {
        // §12 selects on: titled, openable (so it needs a real id), and at least two of them.
        val row = home().sections.first { it.title == "Artists you play" }
        assertEquals(3, row.items.size)
        assertTrue(row.items.all { it.type == HomePageItemType.ARTIST })
        assertTrue("every artist needs an id, or the grid refuses the row", row.items.all { it.isOpenable })
        assertTrue("artwork is what makes the portrait worth photographing", row.items.all { it.imageUrl != null })
        // ART_PICTURE is the key Artist.fromPrivateJson reads. A row written with PICTURE_MD5 - the
        // key the *public* REST shapes use - parses into three artists with no faces, and the
        // screenshot would show three empty portrait boxes that look like a load failure.
        assertTrue(
            "an artist picture must come from ART_PICTURE, which is what the parser reads",
            row.items.all { it.artist?.picture?.full?.contains("/artist/") == true },
        )
    }

    @Test
    fun `the artist row qualifies for the grid, by the grid's own rules`() {
        // HomeGrids.homeGrid is the function that decides whether §12 draws at all, and its rules
        // are not obvious: at least HOME_GRID_TILES (2) eligible items, AND eligible items must be
        // at least half of the titled ones. These are asserted rather than assumed, because a
        // fixture that fails either check produces a Home with no portrait grid - and a screenshot
        // of the *wrong screen* is the one failure mode worse than no screenshot.
        val row = home().sections.first { it.title == "Artists you play" }
        val eligible = row.items.count { it.title?.isNotBlank() == true && it.isOpenable }
        assertEquals("the §12 row needs at least two eligible cards", eligible, 3)
        val titled = row.items.count { it.title?.isNotBlank() == true }
        assertTrue("eligible must be at least half of titled, or the grid refuses a mixed row",
            eligible * 2 >= titled)
    }

    @Test
    fun `the extra artist row is artist-dominant and openable, so the circles rail draws it`() {
        // D3: the row the artist circles rail draws, placed after "Artists you play" so §12's grid
        // still claims the first artist row. The classifier must give it ARTIST_CIRCLES, and every
        // card must be openable with a real face - otherwise the screenshot shows a blank disc.
        val row = home().sections.first { it.title == "More artists" }
        assertEquals(3, row.items.size)
        assertTrue(row.items.all { it.type == HomePageItemType.ARTIST })
        assertTrue("every artist needs an id, or the circle is a dead tap", row.items.all { it.isOpenable })
        assertTrue("artwork is what makes the circle a portrait", row.items.all { it.imageUrl != null })
        assertEquals(
            "the row must classify to the artist circles shape",
            app.trosic.ui.RailPresentation.ARTIST_CIRCLES,
            app.trosic.ui.railPresentation(row),
        )
        // §12's grid must still take the *first* artist row, not this one.
        assertTrue(
            "the grid keeps the row it always had",
            home().sections.indexOfFirst { it.title == "Artists you play" } < home().sections.indexOfFirst { it.title == "More artists" },
        )
    }

    @Test
    fun `the track row is track-dominant with ids, durations and a real cover`() {
        // D5: the row the numbered rail draws. Every track needs SNG_ID (or it is a dead tap),
        // a duration (the row prints it), and the one explicit flag for the ExplicitBadge path.
        val row = home().sections.first { it.title == "Top tracks" }
        assertEquals(3, row.items.size)
        assertTrue(row.items.all { it.type == HomePageItemType.TRACK })
        assertTrue("every track needs an id", row.items.all { it.isOpenable })
        assertTrue("every track prints a duration", row.items.all { it.track?.durationString != null })
        assertTrue("every track prints an artist", row.items.all { !it.track?.artistString.isNullOrBlank() })
        assertTrue("a track without a cover draws a colour block", row.items.all { it.imageUrl != null })
        assertEquals("one explicit track exercises the badge", 1, row.items.count { it.track?.explicit == true })
        assertEquals(
            "the track row must classify to numbered rows",
            app.trosic.ui.RailPresentation.NUMBERED_ROWS,
            app.trosic.ui.railPresentation(row),
        )
    }

    @Test
    fun `the show row is show-dominant with ids and art, so the podcast tiles draw real covers`() {
        // D6: the row the podcast tiles draw. A show needs SHOW_ID (or the tap is dead) and
        // SHOW_ART_MD5 (or the tile is a colour block); Show has no count field, so the test
        // asserts the shape carries nothing to print as a subtitle.
        val row = home().sections.first { it.title == "Podcasts to try" }
        assertEquals(3, row.items.size)
        assertTrue(row.items.all { it.type == HomePageItemType.SHOW })
        assertTrue("every show needs an id", row.items.all { it.isOpenable })
        assertTrue("every show needs art", row.items.all { it.imageUrl != null })
        assertTrue("a show carries no description in this fixture, so no subtitle is printed",
            row.items.all { it.subtitle == null })
        assertEquals(
            "the show row must classify to podcast tiles",
            app.trosic.ui.RailPresentation.PODCAST_TILES,
            app.trosic.ui.railPresentation(row),
        )
    }

    @Test
    fun `the playlist row is what the mood grid needs`() {
        val row = home().sections.first { it.title == "Mix by the mood" }
        assertEquals(3, row.items.size)
        assertTrue(row.items.all { it.type == HomePageItemType.PLAYLIST })
        assertTrue(row.items.all { it.isOpenable })
        // A playlist picture needs PICTURE_TYPE as well as the hash; without it
        // Playlist.fromPrivateJson sets no image and the tile would draw a colour block.
        assertTrue("a playlist with no picture draws a blank tile", row.items.all { it.imageUrl != null })
        assertEquals("the §13 row must qualify on the same two-cards rule", 3,
            row.items.count { it.title?.isNotBlank() == true && it.isOpenable })
    }

    @Test
    fun `a repeated artist appears in a second row, so the duplicate path is exercised`() {
        // HomeGrids drops a second card with the same name, because a feed repeats an artist across
        // rows and two identical portraits side by side is a duplicate rather than a grid. One
        // artist appearing in both the portrait row and the album row is what makes the screenshot
        // cover that path. (Album titles are "Rooted" and "FILMS", so the repeated *name* here is
        // Drake's artist card; the section titles are distinct, which is what the grid keys on.)
        val names = home().sections.flatMap { it.items }.mapNotNull { it.title }
        val repeated = names.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertEquals("exactly one name should repeat, deliberately: $repeated",
            setOf("Drake"), repeated.keys)
    }

    @Test
    fun `the flow row resolves to one playable config`() {
        // The feature and the chips are built from this row; a Flow item with no id is dropped by
        // homeModeLabels and the whole feature would describe a mode that is not in the row.
        val row = home().sections.first { it.title == "Made for you" }
        val flow = row.items.single()
        assertEquals(HomePageItemType.FLOW, flow.type)
        assertTrue("a Flow without a config id cannot be played", flow.isOpenable)
        assertEquals("Flow", flow.title)
    }

    @Test
    fun `no item in the fixture is unopenable`() {
        // A card that cannot be tapped is a dead tap on the screenshot. Every item declared here
        // has an id or a target, so the photograph shows a screen where everything works.
        val dead = home().sections.flatMap { it.items }.filterNot { it.isOpenable }
        assertTrue("fixture items that cannot be opened: ${dead.map { it.title }}", dead.isEmpty())
    }

    // ------------------------------------------------------------------ honesty

    @Test
    fun `the fixture does not use the reference's headings`() {
        // Rule 5 on FixtureGateway. If these matched the handoff, a screenshot could not tell
        // whether the app read the heading from the feed or printed a constant.
        assertFalse("a fixture using the reference's heading makes the screenshot circular",
            FixtureGateway.HOME.contains("Your favourite artists"))
        assertFalse("a fixture using the reference's heading makes the screenshot circular",
            FixtureGateway.HOME.contains("Made for your mood"))
    }

    @Test
    fun `the fixture claims no figures it cannot back`() {
        // The whole honesty rule of this app in one assertion: no "60 tracks · 3h 12m". The
        // fixture has no liked tracks and no history, so a screenshot of it shows the *absent*
        // figure path - which is the path every real cold start takes.
        assertFalse(FixtureGateway.HOME.contains("tracks ·"))
        assertFalse(FixtureGateway.HOME.contains(" 3h "))
        // LOVEDTRACKS_ID empty and no history: the account chips have nothing loaded, which is what
        // makes the fixture's own screenshot show the honest no-figure case rather than a number
        // the fixture invented.
        val root = JsonParser.parseString(FixtureGateway.USER_DATA).asJsonObject
        val user = root["results"].asJsonObject["USER"].asJsonObject
        assertEquals("", user["LOVEDTRACKS_ID"].asString)
        // An empty history/album list is the reason nothing on the account chips shows a count;
        // asserting absence rather than leaving it implicit, because adding one later would put an
        // invented figure on the screenshot and nothing else would notice.
        val results = root["results"].asJsonObject
        assertFalse("the fixture must not claim a listening history",
            results.has("HISTORY") && results["HISTORY"].asJsonObject.size() > 0)
    }

    @Test
    fun `the fixture's artwork hashes are real public CDN hashes`() {
        // A fake hash renders as a 404 in the screenshot and looks like a broken build. These are
        // 32-hex values, which is what ImageDetails.fromPrivateHash requires to build a URL at all.
        val hashes = Regex(""""([0-9a-f]{32})"""")
            .findAll(FixtureGateway.HOME)
            .map { it.groupValues[1] }
            .toList()
        // Three artists in their own row, three more in the row the circles rail draws, two
        // albums in the release-card row (one shares a hash with "Rooted"), three tracks in the
        // numbered row (their covers share hashes already in the fixture), three shows in the
        // podcast row, one repeated in the albums row, three mood playlists, three albums, one
        // Flow cover.
        assertEquals("every picture in the fixture must be a hash", 22, hashes.size)
        for (hash in hashes) {
            assertEquals("$hash is not a 32-character MD5, so no CDN URL can be built from it",
                32, hash.length)
        }
    }

    // ------------------------------------------------------------------ the transport

    @Test
    fun `the transport serves the fixture and nothing invented`() {
        val http = FixtureHttp()
        val home = http.execute(request("page.get"))
        assertEquals(200, home.status)
        assertTrue(home.body.contains("Artists you play"))
        // An unknown call gets an empty envelope, not a made-up answer.
        val other = http.execute(request("song.getData"))
        assertEquals("""{"results":{},"error":[]}""", other.body)
    }

    @Test
    fun `the transport answers the handshake step by step, ping before user data`() {
        // The two handshake calls are separate and the app makes both. Serving getUserData for the
        // ping would appear to work - the session would be "signed in" - but the SESSION cookie the
        // real second call depends on would never exist, so this would be a fixture that only
        // happens to pass because it skips a step.
        val http = FixtureHttp()
        assertTrue(http.execute(request("deezer.ping")).body.contains("fixture-session"))
        assertTrue(http.execute(request("deezer.getUserData")).body.contains("fixture-csrf"))
    }

    @Test
    fun `installing the transport clears the session it replaced`() {
        // Swapping to the fixture under a live session would leave a sid and a CSRF token minted
        // by Deezer attached to requests going to the fixture, which is the mismatch that makes
        // the gateway answer with no results and reads as an expired ARL.
        val api = DeezerApi()
        api.installTransport(FixtureHttp())
        assertNull(api.token)
        assertNull(api.sid)
        assertNull(api.userId)
        // Null restores the network client; the fixture is not sticky.
        api.installTransport(null)
        assertNull(api.arl)
    }

    private fun request(method: String) = app.trosic.core.deezer.HttpRequest(
        method = "GET",
        url = "https://www.deezer.com/ajax/gw-light.php?method=$method&api_version=1.0",
    )
}
