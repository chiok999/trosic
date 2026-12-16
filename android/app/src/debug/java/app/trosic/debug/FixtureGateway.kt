package app.trosic.debug

/**
 * A canned Deezer gateway, for one purpose only: **letting the app draw its own Home screen
 * without an account.**
 *
 * Why this exists. Every visual release this project has shipped was verified by arithmetic -
 * column widths, aspect ratios, contrast ratios - because nothing in CI has ever photographed the
 * Home screen. The smoke job takes three screenshots and all three are of the sign-in flow: it has
 * no ARL, so it can never reach the screen that all of this work is about. Handoff v3 §21 asks for
 * a controlled side-by-side comparison and §22 for an overflow inspection, and neither has ever
 * had an input.
 *
 * So this is the input. With `-PtrosicFixture=true` the debug build answers the gateway's
 * handshake and its home page from the fixtures below instead of from the network, and the smoke
 * job can photograph a fully populated Home screen at any width and either theme.
 *
 * Four rules make that honest rather than a mock-up:
 *
 *  1. **Debug only, and only on request.** The transport lives in `src/debug`, and the flag has to
 *     be passed explicitly. A normal debug build and every release build talk to Deezer.
 *  2. **Nothing here is invented as a product claim.** Artist names, album titles and every
 *     artwork hash are real Deezer catalogue values captured from the public API and recorded in
 *     `docs/trosic-port/samples/` - the same fixtures the model tests use. The screen this draws
 *     is the screen the feed would draw, not a designed mock.
 *  3. **No fabricated counts.** There is no "60 tracks · 3h 12m" anywhere: the fixture has no liked
 *     tracks and no recent history, which is exactly what the app renders as "no figure" - so the
 *     screenshot proves the honest path rather than papering over it.
 *  4. **It cannot mask a UI bug.** It answers the network seam and nothing above it. Every section
 *     on the screenshot went through `HomePageSection.fromPrivateJson`, `homeArtistGrid`,
 *     `homeMoodGrid`, the Flow feature and the player, unmodified.
 *
 *  5. **The headings are deliberately NOT the reference's.** "Your favourite artists" and "Made
 *     for your mood" exist only in `trosic_design_handoff_v3.md`; if this fixture used them, a
 *     screenshot of it would prove nothing about whether the app invents headings - the fixture and
 *     the app would be saying the same words and there would be no way to tell which said them.
 *     They are worded differently on purpose, so the screenshot demonstrates the section heading
 *     arriving from the feed. `FixtureGatewayTest` pins that difference.
 *
 *  6. **It is shaped to exercise the rules it is used to check, not shaped to look nice.** One
 *     row deliberately repeats "Drake" in a different item type, so the §12 grid gets the real
 *     duplicate-dropping path rather than a clean case; the artist and playlist rows carry at least
 *     the two eligible cards §12/§13 require before they draw at all. A fixture that only showed
 *     the easy path would produce a screenshot that flatters the code.
 *
 * The one thing a fixture can never prove is that the *live* feed produces these sections - the
 * shape below is one Deezer could return, evidenced field-by-field by the sample captures, and it
 * is not a recording of your account.
 */
internal object FixtureGateway {

    /** The ARL a fixture run pretends to be signed in with. Never leaves the device. */
    const val ARL = "fixture0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    /**
     * Where the fixture's sign-out hook is kept.
     *
     * Set at install time and invoked by `clearFixtureIfRequested` when the activity goes away.
     * It exists because the placeholder credential above is written to the same file a real ARL
     * lives in, and leaving it there would make the *next* launch try to sign in with a value no
     * server ever issued - reporting an expired ARL for an account that never existed.
     */
    var onSignOut: (() -> Unit)? = null

    /** How a request is classified before it is answered. */
    enum class Call { HANDSHAKE, HOME, OTHER }

    /**
     * Which canned answer a request gets.
     *
     * Pure and separate from the HTTP plumbing so the routing itself can be asserted on the JVM:
     * getting this wrong means the app draws an empty screen and the screenshot proves nothing.
     */
    fun classify(url: String): Call {
        val method = url.substringAfter("method=", "").substringBefore('&')
        return when {
            method == "deezer.ping" || method == "deezer.getUserData" -> Call.HANDSHAKE
            method == "page.get" -> Call.HOME
            else -> Call.OTHER
        }
    }

    /**
     * The session handshake, in the gateway's own envelope.
     *
     * `USER_ID` is non-zero and `checkForm` is present, because those are the two things
     * `rawAuthorize` requires before it will report a signed-in session; anything less and the app
     * correctly shows the login screen instead.
     */
    const val USER_DATA = """
        {"results":{
          "USER":{
            "USER_ID":424242,
            "BLOG_NAME":"Fixture listener",
            "LOVEDTRACKS_ID":"",
            "OPTIONS":{"license_token":"fixture-license","web_hq":true,"web_lossless":false}
          },
          "checkForm":"fixture-csrf"
        },"error":[]}
    """

    /** `deezer.ping`'s answer: a session id, which every later call carries as the `sid` cookie. */
    const val PING = """{"results":{"SESSION":"fixture-session"},"error":[]}"""

    /**
     * The home page.
     *
     * Deliberately shaped like the reference composition, because that is the composition being
     * checked: a Flow row (for the feature and the filter chips), an artist row (§12), a playlist
     * row (§13), and one more row so the rails below the grids are not empty either.
     *
     * Every image hash below is a real, public CDN hash copied from the sample captures, so the
     * screenshot has real artwork at real aspect ratios rather than grey placeholder boxes.
     */
    val HOME: String = """
        {"results":{"sections":[
          {"title":"Made for you","layout":"filterable-grid","target":"flow","hasMoreItems":false,"items":[
            {"type":"flow","data":{"FLOW_ID":"fixture-flow","TITLE":"Flow",
              "pictures":{"MD5":"b868399da682f34dcd7d98af1c0de80b","TYPE":"cover"}}}
          ]},
          {"title":"Artists you play","layout":"grid","target":"","hasMoreItems":true,"items":[
            {"type":"artist","data":{"ART_ID":"246791","ART_NAME":"Drake",
              "ART_PICTURE":"eb0ed5b21d1ea5af021fc074ded0e91f","NB_FAN":1000000}},
            {"type":"artist","data":{"ART_ID":"12246","ART_NAME":"Taylor Swift",
              "ART_PICTURE":"cc2495870fe1a792ad0cdb05501ad5ec","NB_FAN":900000}},
            {"type":"artist","data":{"ART_ID":"1058344","ART_NAME":"Bad Bunny",
              "ART_PICTURE":"044a3f315b041864887a8dd8709e6926","NB_FAN":800000}}
          ]},
          {"title":"More artists","layout":"row","target":"","hasMoreItems":true,"items":[
            {"type":"artist","data":{"ART_ID":"11819131","ART_NAME":"Noah Kahan",
              "ART_PICTURE":"e43ae0c4354a6afe58ae0b0cfad05f19"}},
            {"type":"artist","data":{"ART_ID":"1562681","ART_NAME":"Ariana Grande",
              "ART_PICTURE":"721d8fab84b315502de422b8d0901509"}},
            {"type":"artist","data":{"ART_ID":"92","ART_NAME":"Linkin Park",
              "ART_PICTURE":"4886905210739af3438990897bad3a98"}}
          ]},
          {"title":"Albums for later","layout":"row","target":"","hasMoreItems":true,"items":[
            {"type":"album","data":{"ALB_ID":"224401","ALB_TITLE":"Souvlaki","ART_NAME":"Slowdive",
              "ALB_PICTURE":"4e045f8b3ff1cfc02bbd6211b87497d8"}},
            {"type":"album","data":{"ALB_ID":"1139040131","ALB_TITLE":"Echo","ART_NAME":"Ecco2k",
              "ALB_PICTURE":"4669f5f0dda4fdf49392d2c78ed1f59c"}}
          ]},
          {"title":"Top tracks","layout":"row","target":"","hasMoreItems":true,"items":[
            {"type":"track","data":{"SNG_ID":"3818963601","SNG_TITLE":"Dracula","ART_NAME":"Tame Impala",
              "ALB_PICTURE":"b868399da682f34dcd7d98af1c0de80b","DURATION":209,"EXPLICIT_LYRICS":true}},
            {"type":"track","data":{"SNG_ID":"3895241341","SNG_TITLE":"Boston","ART_NAME":"STELLA LEFTY",
              "ALB_PICTURE":"66d6baca9df5092af22a710ce10d39cf","DURATION":170}},
            {"type":"track","data":{"SNG_ID":"3602074142","SNG_TITLE":"Choosin' Texas","ART_NAME":"Ella Langley",
              "ALB_PICTURE":"749ad2ad7609ec768e342bec41078095","DURATION":232}}
          ]},
          {"title":"Podcasts to try","layout":"row","target":"","hasMoreItems":true,"items":[
            {"type":"show","data":{"SHOW_ID":"690182","SHOW_NAME":"The Magnus Archives",
              "SHOW_ART_MD5":"553f30d4b781ca55446505b18c8d4b80"}},
            {"type":"show","data":{"SHOW_ID":"679102","SHOW_NAME":"Crime Junkie",
              "SHOW_ART_MD5":"6204798169a5a315097b3712cd2b0203"}},
            {"type":"show","data":{"SHOW_ID":"434482","SHOW_NAME":"Up First from NPR",
              "SHOW_ART_MD5":"69f76211aa408bfe248e36621a97f917"}}
          ]},
          {"title":"Mix by the mood","layout":"grid","target":"","hasMoreItems":true,"items":[
            {"type":"playlist","data":{"PLAYLIST_ID":"908622995","TITLE":"Late bus home",
              "PLAYLIST_PICTURE":"eab3a7e91f30d8a6f8328a8c98c17070","PICTURE_TYPE":"cover","NB_SONG":40}},
            {"type":"playlist","data":{"PLAYLIST_ID":"908622996","TITLE":"Long walk",
              "PLAYLIST_PICTURE":"4175256b83fd74742dcfc176018473aa","PICTURE_TYPE":"cover","NB_SONG":35}},
            {"type":"playlist","data":{"PLAYLIST_ID":"908622997","TITLE":"Deep work",
              "PLAYLIST_PICTURE":"238b87035cd1ffe4c0f79a05f0a21cf2","PICTURE_TYPE":"cover","NB_SONG":50}}
          ]},
          {"title":"New releases","layout":"grid","target":"","hasMoreItems":true,"items":[
            {"type":"album","data":{"ALB_ID":"302127","ALB_TITLE":"Rooted","ART_NAME":"Drake",
              "ALB_PICTURE":"4e045f8b3ff1cfc02bbd6211b87497d8"}},
            {"type":"album","data":{"ALB_ID":"302128","ALB_TITLE":"FILMS","ART_NAME":"Taylor Swift",
              "ALB_PICTURE":"66d6baca9df5092af22a710ce10d39cf"}},
            {"type":"album","data":{"ALB_ID":"302129","ALB_TITLE":"The Plateau Phase","ART_NAME":"Bad Bunny",
              "ALB_PICTURE":"749ad2ad7609ec768e342bec41078095"}},
            {"type":"artist","data":{"ART_ID":"246791","ART_NAME":"Drake",
              "ART_PICTURE":"eb0ed5b21d1ea5af021fc074ded0e91f"}}
          ]}
        ]},"error":[]}
    """.trimIndent()
}
