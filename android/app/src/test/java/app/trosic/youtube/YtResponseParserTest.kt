package app.trosic.youtube

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parsing tests over payloads shaped like the real ones.
 *
 * These matter more than most tests in this repo. A parser bug on this surface does not
 * look like a bug - it looks like "that song is not on YouTube", which is a plausible thing
 * for a user to believe and an impossible thing for them to report usefully. The cases
 * below are the ones that actually bite: a row that is an artist rather than a track, a
 * live stream with no duration, an explicit track, and the same track listed twice.
 */
class YtResponseParserTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val parser = YtResponseParser(json)

    /**
     * One `musicResponsiveListItemRenderer` in the web client's two-column layout.
     *
     * Built by assembling a list of JSON members and joining them, rather than by
     * concatenating string fragments with their own leading commas - the first version of
     * this helper did the latter and produced `{,"flexColumns":...`, which every test then
     * failed on for a reason that had nothing to do with the parser.
     *
     * A subtitle run, as the web client emits it: text plus where it links.
     *
     * The link is not decoration. It is the only thing that distinguishes an artist from an
     * album in a subtitle, so a fixture without one cannot express the difference - and the
     * version of this helper that had no link is exactly why the album-as-artist bug shipped
     * with a passing test asserting the wrong answer.
     */
    private data class Run(val text: String, val browseId: String? = null)

    /** Shorthand for the separator runs that sit between the real segments. */
    private val dot = Run("•")

    private fun row(
        title: String,
        subtitle: List<Run>?,
        videoId: String? = null,
        browseId: String? = null,
        thumbnail: String? = null,
    ): String {
        val members = mutableListOf<String>()

        val titleColumn =
            """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}}"""
        val columns = mutableListOf(titleColumn)
        if (subtitle != null) {
            val runs = subtitle.joinToString(",") { run ->
                val link =
                    run.browseId?.let { id ->
                        ""","navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}}"""
                    }.orEmpty()
                """{"text":"${run.text}"$link}"""
            }
            columns += """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$runs]}}}"""
        }
        members += """"flexColumns":[${columns.joinToString(",")}]"""

        when {
            videoId != null -> members += """"navigationEndpoint":{"watchEndpoint":{"videoId":"$videoId"}}"""
            browseId != null -> members += """"navigationEndpoint":{"browseEndpoint":{"browseId":"$browseId"}}"""
        }
        if (thumbnail != null) {
            members +=
                """"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"$thumbnail"}]}}}"""
        }

        return """{"musicResponsiveListItemRenderer":{${members.joinToString(",")}}}"""
    }

    private fun shelf(vararg rows: String) =
        """{"musicShelfRenderer":{"contents":[${rows.joinToString(",")}]}}"""

    private fun envelope(vararg inner: String): kotlinx.serialization.json.JsonElement =
        json.parseToJsonElement("""{"contents":{${inner.joinToString(",")}}}""")

    @Test
    fun `reads title, artists and duration from the web client's subtitle line`() {
        val root = envelope(
            """"shelf":${shelf(row(
                "Bohemian Rhapsody",
                listOf(
                    Run("Queen", "UCiMhD4jzUqG-IgPzUmmytRQ"),
                    dot,
                    Run("A Night at the Opera", "MPREb_4pL8gzRtw1p"),
                    dot,
                    Run("5:55"),
                ),
                videoId = "fJ9rUzIMcZQ",
            ))}""",
        )

        val tracks = parser.parse(root, 10)

        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertEquals("fJ9rUzIMcZQ", track.videoId)
        assertEquals("Bohemian Rhapsody", track.title)
        // The album is part of the subtitle and not part of the credit. The previous
        // version of this test asserted the opposite - "Queen, A Night at the Opera" - and
        // so locked the bug in: the fixture carried no browse ids, the parser had nothing to
        // discriminate on, and a two-artist credit looked correct.
        assertEquals(listOf("Queen"), track.artists)
        assertEquals(355, track.durationSeconds)
        assertEquals("Queen", track.artistLine)
    }

    @Test
    fun `an album in the subtitle is not credited as a second artist`() {
        // The live probe's output: "artists=[Queen, A Night At The Opera]" for Bohemian
        // Rhapsody. An album browse id is what distinguishes the two; without it the parser
        // had no choice but to credit every non-separator segment as an artist.
        val root = envelope(
            """"shelf":${shelf(
                row(
                    "Bohemian Rhapsody",
                    listOf(
                        Run("Queen", "UCiMhD4jzUqG-IgPzUmmytRQ"),
                        dot,
                        Run("A Night At The Opera", "MPREb_4pL8gzRtw1p"),
                        dot,
                        Run("5:55"),
                    ),
                    videoId = "fJ9rUzIMcZQ",
                ),
            )}"""",
        )

        assertEquals(listOf("Queen"), parser.parse(root, 10).single().artists)
    }

    @Test
    fun `a genuine collaboration still yields both artists`() {
        // The rule must not be "only the first segment counts" - that would fix the album and
        // break every duet. Two linked artists, both kept.
        val root = envelope(
            """"shelf":${shelf(
                row(
                    "Under Pressure",
                    listOf(
                        Run("Queen", "UCiMhD4jzUqG-IgPzUmmytRQ"),
                        dot,
                        Run("David Bowie", "UC8YgWcDKi1rLbQ1OopFSEqV"),
                        dot,
                        Run("4:04"),
                    ),
                    videoId = "a01QQZyl-_I",
                ),
            )}"""",
        )

        assertEquals(listOf("Queen", "David Bowie"), parser.parse(root, 10).single().artists)
    }

    @Test
    fun `a release_detail browse id also marks an album`() {
        // The second half of the discriminator. Some surfaces link an album through a
        // release page instead of an MPRE entity, and the rule covers both because the two
        // shapes have both been observed by ytmusicapi against the live service.
        val root = envelope(
            """"shelf":${shelf(
                row(
                    "Some Song",
                    listOf(
                        Run("The Artist", "UCartist"),
                        dot,
                        Run("Some Album", "MPTRrelease_detail_123"),
                        dot,
                        Run("3:00"),
                    ),
                    videoId = "v-reldetail",
                ),
            )}"""",
        )

        assertEquals(listOf("The Artist"), parser.parse(root, 10).single().artists)
    }

    @Test
    fun `artist rows are not tracks, because they carry a browse endpoint`() {
        // Same renderer, same shape, no video id - the only reliable discriminator.
        val root = envelope(
            """"shelf":${shelf(row("Queen", listOf(Run("Artist")), browseId = "UCiMhD4jzUqG-IgPzUmmytRQ"))}""",
        )

        assertTrue("artist row must not become a track", parser.parse(root, 10).isEmpty())
    }

    @Test
    fun `a live stream keeps an unknown duration rather than claiming zero`() {
        // "LIVE" is not a clock. Showing 0:00 would be a lie the UI cannot detect.
        val root = envelope(
            """"shelf":${shelf(row("Some Radio", listOf(Run("Various", "UCartist"), dot, Run("LIVE")), videoId = "live123"))}""",
        )

        val track = parser.parse(root, 10).single()

        assertNull(track.durationSeconds)
        assertEquals(listOf("Various"), track.artists)
    }

    @Test
    fun `LIVE is not credited as an artist`() {
        // The bug this pins: the trailing subtitle segment is a *property* of the row, and
        // on a live stream it is the word LIVE rather than a clock. Filtering it only when
        // it parsed as a time left live tracks credited to an artist called "LIVE".
        val root = envelope(
            """"shelf":${shelf(row("Some Radio", listOf(Run("Various", "UCartist"), dot, Run("LIVE")), videoId = "live123"))}""",
        )

        assertEquals(listOf("Various"), parser.parse(root, 10).single().artists)
    }

    @Test
    fun `a subtitle that is only a duration yields no artists`() {
        // Happens on compilation rows: "5:55" and nothing else.
        val root = envelope(
            """"shelf":${shelf(row("Untitled Mix", listOf(Run("5:55")), videoId = "mix"))}""",
        )

        val track = parser.parse(root, 10).single()

        assertTrue(track.artists.isEmpty())
        assertEquals(355, track.durationSeconds)
    }

    @Test
    fun `an explicit marker is a flag, not part of the artist name`() {
        val root = envelope(
            """"shelf":${shelf(row("Explicit Song", listOf(Run("Artist Name", "UCartist"), dot, Run("Explicit"), dot, Run("3:00")), videoId = "exp1"))}""",
        )

        val track = parser.parse(root, 10).single()

        assertEquals(listOf("Artist Name"), track.artists)
        assertTrue("E marker should set the flag", track.isExplicit)
    }

    @Test
    fun `the same track listed twice is returned once`() {
        val root = envelope(
            """"shelfA":${shelf(row("One", listOf(Run("A", "UCa"), dot, Run("2:00")), videoId = "same"))}""",
            """"shelfB":${shelf(row("One", listOf(Run("A", "UCa"), dot, Run("2:00")), videoId = "same"))}""",
        )

        assertEquals(1, parser.parse(root, 10).size)
    }

    @Test
    fun `document order is preserved, because it is YouTube's ranking`() {
        val root = envelope(
            """"shelf":${shelf(
                row("First", listOf(Run("A", "UCa"), dot, Run("1:00")), videoId = "a"),
                row("Second", listOf(Run("B", "UCb"), dot, Run("2:00")), videoId = "b"),
                row("Third", listOf(Run("C", "UCc"), dot, Run("3:00")), videoId = "c"),
            )}""",
        )

        assertEquals(listOf("a", "b", "c"), parser.parse(root, 10).map { it.videoId })
    }

    @Test
    fun `limit is honoured`() {
        val root = envelope(
            """"shelf":${shelf(
                row("a", listOf(Run("A", "UCa"), dot, Run("1:00")), videoId = "1"),
                row("b", listOf(Run("B", "UCb"), dot, Run("2:00")), videoId = "2"),
                row("c", listOf(Run("C", "UCc"), dot, Run("3:00")), videoId = "3"),
            )}""",
        )

        assertEquals(2, parser.parse(root, 2).size)
    }

    @Test
    fun `a row with no title is skipped rather than rendered blank`() {
        val root = envelope(""""shelf":${shelf(row("   ", listOf(Run("A", "UCa"), dot, Run("1:00")), videoId = "blank"))}""")

        assertTrue(parser.parse(root, 10).isEmpty())
    }

    @Test
    fun `hours-long durations parse correctly`() {
        val root = envelope(
            """"shelf":${shelf(row("Long Mix", listOf(Run("DJ", "UCdj"), dot, Run("1:02:03")), videoId = "long"))}""",
        )

        assertEquals(3723, parser.parse(root, 10).single().durationSeconds)
    }

    @Test
    fun `malformed json is an empty result, not a crash`() {
        val root = json.parseToJsonElement("""{"contents":{"musicResponsiveListItemRenderer":"not an object"}}""")

        assertTrue(parser.parse(root, 10).isEmpty())
    }

    @Test
    fun `thumbnail picks the largest listed`() {
        val root = envelope(
            """"shelf":${shelf(row("T", listOf(Run("A", "UCa"), dot, Run("1:00")), videoId = "v", thumbnail = "https://img/large.jpg"))}""",
        )

        assertEquals("https://img/large.jpg", parser.parse(root, 10).single().thumbnailUrl)
    }
}
