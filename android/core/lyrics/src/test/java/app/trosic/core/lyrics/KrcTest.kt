package app.trosic.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The word-timed formats, and the wrapper KuGou serves them in.
 *
 * These are the only parsers in the pipeline whose input is not text a human wrote: the times are
 * relative to the line, the metadata lines use the same brackets as the lyric lines, and a
 * syllable with no offset has to stay in the text but come out of the highlighting.
 */
class KrcTest {

    @Test
    fun `krc word times are relative to the line, not the song`() {
        val line = parseKrc("[60000,4000]<0,600,0>Head<600,700,0>lights<1300,700,0> on").single()

        assertEquals(60_000L, line.startMs)
        assertEquals(64_000L, line.endMs)
        assertEquals("Headlights on", line.text)

        val words = line.words
        assertEquals(3, words.size)
        assertEquals(60_000L, words[0].startMs)
        assertEquals(60_600L, words[0].endMs)
        assertEquals("Head", words[0].text)
        assertEquals(60_600L, words[1].startMs)
        assertEquals("lights", words[1].text)
        assertEquals(61_300L, words[2].startMs)
        // The space between two phrases is a word of its own, and is timed like one.
        assertEquals(" on", words[2].text)
    }

    @Test
    fun `a yrc line parses the same way with round brackets`() {
        val line = parseYrc("[1000,2000](0,600,0)Head(600,700,0)lights").single()

        assertEquals(1_000L, line.startMs)
        assertEquals(3_000L, line.endMs)
        assertEquals("Headlights", line.text)
        assertEquals(2, line.words.size)
        assertEquals("lights", line.words[1].text)
    }

    @Test
    fun `the metadata lines share the brackets and are skipped`() {
        val lines = parseKrc(
            """
            [id:12345]
            [ti:Night Drive]
            [ar:The Comets]
            [1000,500]<0,500,0>Headlights
            """.trimIndent(),
        )

        assertEquals(1, lines.size)
        assertEquals("Headlights", lines[0].text)
    }

    @Test
    fun `a line with no word stamps still gives its text`() {
        val line = parseKrc("[1000,500]Headlights").single()

        assertEquals("Headlights", line.text)
        assertTrue(line.words.isEmpty())
        assertEquals(1_500L, line.endMs)
    }

    @Test
    fun `a word with no offset stays in the text but is not timed`() {
        val line = parseKrc("[1000,500]<0,500,0>Head<x>lights").single()

        assertEquals("Headlights", line.text)
        assertEquals(1, line.words.size)
    }

    @Test
    fun `a word with no length has no end`() {
        val word = parseKrc("[1000,500]<0,0,0>Head").single().words.single()

        assertEquals(1_000L, word.startMs)
        assertNull(word.endMs)
    }

    @Test
    fun `an unclosed stamp does not lose the rest of the line`() {
        val line = parseKrc("[1000,500]<0,500,0>Head<broken lights").single()

        assertEquals("Head<broken lights", line.text)
        assertEquals(1, line.words.size)
    }

    @Test
    fun `a packed kugou sheet unpacks to the sheet that was packed`() {
        val sheet = "[1000,2000]<0,600,0>Head<600,700,0>lights\n[3000,1000]<0,1000,0>Road"

        assertEquals(sheet, unpackKrc(packKrc(sheet)))
    }

    @Test
    fun `a payload that is not a packed sheet is null, not an exception`() {
        assertNull(unpackKrc(""))
        assertNull(unpackKrc("aGVhZA==")) // four bytes and no more: the header, nothing else
        assertNull(unpackKrc("!!!not base64!!!"))
        assertNull(unpackKrc(java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4, 5, 6))))
    }
}
