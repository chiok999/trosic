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
     */
    private fun row(
        title: String,
        subtitle: String?,
        videoId: String? = null,
        browseId: String? = null,
        thumbnail: String? = null,
    ): String {
        val members = mutableListOf<String>()

        val titleColumn =
            """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}}"""
        val columns = mutableListOf(titleColumn)
        if (subtitle != null) {
            val runs = subtitle.split("|")
                .joinToString(",") { """{"text":"${it.trim()}"}""" }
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

    private fun envelope(vararg inner: String): List<kotlinx.serialization.json.JsonElement> =
        listOf(json.parseToJsonElement("""{"contents":{${inner.joinToString(",")}}}"""))

    @Test
    fun `reads title, artists and duration from the web client's subtitle line`() {
        val roots = envelope(
            """"shelf":${shelf(row("Bohemian Rhapsody", "Queen|•|A Night at the Opera|•|5:55", videoId = "fJ9rUzIMcZQ"))}""",
        )

        val tracks = parser.parse(roots, 10)

        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertEquals("fJ9rUzIMcZQ", track.videoId)
        assertEquals("Bohemian Rhapsody", track.title)
        assertEquals(listOf("Queen", "A Night at the Opera"), track.artists)
        assertEquals(355, track.durationSeconds)
        assertEquals("Queen, A Night at the Opera", track.artistLine)
    }

    @Test
    fun `artist rows are not tracks, because they carry a browse endpoint`() {
        // Same renderer, same shape, no video id - the only reliable discriminator.
        val roots = envelope(
            """"shelf":${shelf(row("Queen", "Artist", browseId = "UCiMhD4jzUqG-IgPzUmmytRQ"))}""",
        )

        assertTrue("artist row must not become a track", parser.parse(roots, 10).isEmpty())
    }

    @Test
    fun `a live stream keeps an unknown duration rather than claiming zero`() {
        // "LIVE" is not a clock. Showing 0:00 would be a lie the UI cannot detect.
        val roots = envelope(
            """"shelf":${shelf(row("Some Radio", "Various|•|LIVE", videoId = "live123"))}""",
        )

        val track = parser.parse(roots, 10).single()

        assertNull(track.durationSeconds)
        assertEquals(listOf("Various"), track.artists)
    }

    @Test
    fun `LIVE is not credited as an artist`() {
        // The bug this pins: the trailing subtitle segment is a *property* of the row, and
        // on a live stream it is the word LIVE rather than a clock. Filtering it only when
        // it parsed as a time left live tracks credited to an artist called "LIVE".
        val roots = envelope(
            """"shelf":${shelf(row("Some Radio", "Various|•|LIVE", videoId = "live123"))}""",
        )

        assertEquals(listOf("Various"), parser.parse(roots, 10).single().artists)
    }

    @Test
    fun `a subtitle that is only a duration yields no artists`() {
        // Happens on compilation rows: "5:55" and nothing else.
        val roots = envelope(
            """"shelf":${shelf(row("Untitled Mix", "5:55", videoId = "mix"))}""",
        )

        val track = parser.parse(roots, 10).single()

        assertTrue(track.artists.isEmpty())
        assertEquals(355, track.durationSeconds)
    }

    @Test
    fun `an explicit marker is a flag, not part of the artist name`() {
        val roots = envelope(
            """"shelf":${shelf(row("Explicit Song", "Artist Name|•|Explicit|•|3:00", videoId = "exp1"))}""",
        )

        val track = parser.parse(roots, 10).single()

        assertEquals(listOf("Artist Name"), track.artists)
        assertTrue("E marker should set the flag", track.isExplicit)
    }

    @Test
    fun `the same track listed twice is returned once`() {
        val roots = envelope(
            """"shelfA":${shelf(row("One", "A|•|2:00", videoId = "same"))}""",
            """"shelfB":${shelf(row("One", "A|•|2:00", videoId = "same"))}""",
        )

        assertEquals(1, parser.parse(roots, 10).size)
    }

    @Test
    fun `document order is preserved, because it is YouTube's ranking`() {
        val roots = envelope(
            """"shelf":${shelf(
                row("First", "A|•|1:00", videoId = "a"),
                row("Second", "B|•|2:00", videoId = "b"),
                row("Third", "C|•|3:00", videoId = "c"),
            )}""",
        )

        assertEquals(listOf("a", "b", "c"), parser.parse(roots, 10).map { it.videoId })
    }

    @Test
    fun `limit is honoured`() {
        val roots = envelope(
            """"shelf":${shelf(
                row("a", "A|•|1:00", videoId = "1"),
                row("b", "B|•|2:00", videoId = "2"),
                row("c", "C|•|3:00", videoId = "3"),
            )}""",
        )

        assertEquals(2, parser.parse(roots, 2).size)
    }

    @Test
    fun `a row with no title is skipped rather than rendered blank`() {
        val roots = envelope(""""shelf":${shelf(row("   ", "A|•|1:00", videoId = "blank"))}""")

        assertTrue(parser.parse(roots, 10).isEmpty())
    }

    @Test
    fun `hours-long durations parse correctly`() {
        val roots = envelope(
            """"shelf":${shelf(row("Long Mix", "DJ|•|1:02:03", videoId = "long"))}""",
        )

        assertEquals(3723, parser.parse(roots, 10).single().durationSeconds)
    }

    @Test
    fun `malformed json is an empty result, not a crash`() {
        val roots = listOf(json.parseToJsonElement("""{"contents":{"musicResponsiveListItemRenderer":"not an object"}}"""))

        assertTrue(parser.parse(roots, 10).isEmpty())
    }

    @Test
    fun `thumbnail picks the largest listed`() {
        val roots = envelope(
            """"shelf":${shelf(row("T", "A|•|1:00", videoId = "v", thumbnail = "https://img/large.jpg"))}""",
        )

        assertEquals("https://img/large.jpg", parser.parse(roots, 10).single().thumbnailUrl)
    }
}
