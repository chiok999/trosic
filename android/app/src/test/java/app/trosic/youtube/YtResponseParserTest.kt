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

    /** One `musicResponsiveListItemRenderer` with the web client's two-column layout. */
    private fun row(
        title: String,
        subtitle: String?,
        videoId: String? = null,
        browseId: String? = null,
        thumbnail: String? = null,
    ): String {
        val subtitleJson =
            if (subtitle == null) {
                ""
            } else {
                val runs = subtitle.split("|").joinToString(",") {
                    """{"text":"${it.trim()}"}"""
                }
                ""","flexColumns":[
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$runs]}}}
                ]"""
            }
        val firstColumn =
            if (subtitle == null) {
                ""","flexColumns":[
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}}
                ]"""
            } else {
                subtitleJson
            }
        val endpoint =
            when {
                videoId != null -> ""","navigationEndpoint":{"watchEndpoint":{"videoId":"$videoId"}}"""
                browseId != null -> ""","navigationEndpoint":{"browseEndpoint":{"browseId":"$browseId"}}"""
                else -> ""
            }
        val thumb =
            if (thumbnail == null) {
                ""
            } else {
                ""","thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"$thumbnail"}]}}}"""
            }
        return """{"musicResponsiveListItemRenderer":{$firstColumn$endpoint$thumb}}"""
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
