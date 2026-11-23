package app.trosic.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Apple's TTML sheets.
 *
 * This source is the reason the app has word-timed lyrics at all, so what is pinned here is the
 * behaviour that would otherwise be invisible: a syllable split across two spans has to read back
 * as one word, a background vocal has to land in its own lane rather than in the sung text, and a
 * sheet with no timing has to survive as plain text instead of being dropped.
 */
class TtmlTest {

    private val syllableSheet = """
        <?xml version="1.0" encoding="UTF-8"?>
        <tt xml:lang="en" xmlns="http://www.w3.org/ns/ttml"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <head>
            <metadata>
              <ttm:agent xml:id="v1" type="person"/>
              <iTunesMetadata>
                <songwriters>
                  <songwriter>Jane Doe</songwriter>
                  <songwriter>John Roe</songwriter>
                </songwriters>
              </iTunesMetadata>
            </metadata>
          </head>
          <body>
            <div>
              <p begin="00:01.000" end="00:03.000" ttm:agent="v1">
                <span begin="00:01.000" end="00:01.400">Hel</span><span begin="00:01.400" end="00:01.800">lo</span>
                <span ttm:role="x-bg">ooh</span>
                <span ttm:role="x-translation">bonjour</span>
              </p>
              <p begin="00:03.000" ttm:agent="v1">
                <span begin="00:03.000" end="00:03.500">World</span>
              </p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    @Test
    fun `a syllable split across spans reads back as one word`() {
        val sheet = parseTtml(syllableSheet)!!

        assertEquals("Hello", sheet.lines.first().text)
        val words = sheet.lines.first().words
        assertEquals(2, words.size)
        assertEquals("Hel", words[0].text)
        assertEquals(1_000L, words[0].startMs)
        assertEquals(1_400L, words[0].endMs)
        assertEquals("lo", words[1].text)
    }

    @Test
    fun `the sheet is timed and its timing is kept`() {
        val sheet = parseTtml(syllableSheet)!!

        assertTrue(sheet.timed)
        assertEquals(1_000L, sheet.lines[0].startMs)
        assertEquals(3_000L, sheet.lines[0].endMs)
        assertEquals(3_000L, sheet.lines[1].startMs)
    }

    @Test
    fun `a background vocal goes in its own lane, not in the sung line`() {
        val line = parseTtml(syllableSheet)!!.lines.first()

        assertEquals("ooh", line.background)
        assertFalse(line.text.contains("ooh"))
    }

    @Test
    fun `a translation is left out entirely`() {
        val line = parseTtml(syllableSheet)!!.lines.first()

        assertFalse(line.text.contains("bonjour"))
        assertFalse(line.background.contains("bonjour"))
    }

    @Test
    fun `songwriters are collected from the metadata`() {
        assertEquals(listOf("Jane Doe", "John Roe"), parseTtml(syllableSheet)!!.writers)
    }

    @Test
    fun `a sheet with no timing survives as plain text`() {
        val sheet = parseTtml(
            """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p>First line</p>
                <p>Second line</p>
              </div></body>
            </tt>
            """.trimIndent(),
        )!!

        assertFalse(sheet.timed)
        assertEquals("First line", sheet.lines[0].text)
        assertTrue(sheet.lines[0].words.isEmpty())
        assertEquals("First line\nSecond line", sheet.plain)
    }

    @Test
    fun `a line that ends before it starts is clamped, not emitted negative`() {
        val sheet = parseTtml(
            """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:05.000" end="00:02.000">Broken</p>
              </div></body>
            </tt>
            """.trimIndent(),
        )!!

        val line = sheet.lines.single()
        assertEquals(5_000L, line.startMs)
        // The end is re-derived downstream by `normalizeLines`, which is why the property that
        // matters here is the invariant rather than a number: a line must never end before it
        // starts, because a negative span sorts ahead of its own start and the highlight then
        // hangs on the line before it.
        assertTrue(line.endMs.toString(), line.endMs!! >= line.startMs)
    }

    @Test
    fun `an empty document is an empty sheet, not a failure`() {
        val sheet = parseTtml("<tt xmlns=\"http://www.w3.org/ns/ttml\"></tt>")!!

        assertTrue(sheet.isEmpty)
        assertFalse(sheet.timed)
        assertTrue(sheet.writers.isEmpty())
    }

    @Test
    fun `something that is not xml is null`() {
        assertNull(parseTtml("this is not a document"))
    }

    @Test
    fun `a document with a doctype is refused`() {
        // A sheet comes from a third-party host, so it is untrusted: a document that could pull in
        // an external entity would turn "fetch lyrics" into a way of reading files off the device.
        assertNull(
            parseTtml(
                """<?xml version="1.0"?><!DOCTYPE tt [<!ENTITY x "y">]><tt>&x;</tt>""",
            ),
        )
    }

    @Test
    fun `clock values are read in every shape Apple uses`() {
        assertEquals(12_500L, clockMs("00:12.500"))
        assertEquals(3_723_250L, clockMs("1:02:03.250"))
        assertEquals(12_500L, clockMs("12.5s"))
        assertEquals(0L, clockMs("0"))
    }

    @Test
    fun `a value that is not a clock is no timing at all`() {
        assertNull(clockMs(null))
        assertNull(clockMs(""))
        assertNull(clockMs("soon"))
        assertNull(clockMs("-00:01.000"))
    }
}
