package app.trosic.lyrics

import app.trosic.core.lyrics.parseTtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one lyrics test that has to run on a device.
 *
 * `:core:lyrics` is tested on the JVM, and the JVM's XML factory is not Android's: Android throws
 * from `DocumentBuilderFactory.setXIncludeAware(false)`, which once turned every TTML sheet into
 * "no lyrics" on a phone while all 133 JVM tests passed. This parses an Apple-style sheet with
 * the platform's own parser, so that class of difference fails a build instead of a release.
 */
class TtmlOnDeviceTest {
    @Test
    fun appleStyleSheetParsesWithThePlatformXmlParser() {
        val sheet = parseTtml(
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word" xml:lang="en"><head><metadata><ttm:agent type="person" xml:id="v1"/><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><songwriters><songwriter>A Writer</songwriter></songwriters></iTunesMetadata></metadata></head><body dur="0:04.000"><div begin="1.000" end="4.000"><p begin="1.000" end="4.000" ttm:agent="v1"><span begin="1.000" end="1.500">Night</span> <span begin="1.500" end="2.000">drive</span> <span ttm:role="x-bg"><span begin="2.500" end="3.000">(drive)</span></span></p></div></body></tt>""",
        )
        assertNotNull("TTML did not parse on this device", sheet)
        sheet!!
        assertTrue(sheet.timed)
        assertEquals("Night drive", sheet.lines.single().text)
        assertEquals(2, sheet.lines.single().words.size)
        assertEquals("(drive)", sheet.lines.single().background)
        assertEquals(listOf("A Writer"), sheet.writers)
    }
}
