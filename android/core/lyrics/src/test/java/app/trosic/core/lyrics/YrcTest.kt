package app.trosic.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YrcTest {
    @Test
    fun `YRC word timestamps are relative to the line start`() {
        val line = parseYrc("[1000,2000](0,600,0)Head(600,700,0)lights").single()

        assertEquals(1_000L, line.startMs)
        assertEquals(3_000L, line.endMs)
        assertEquals("Headlights", line.text)
        assertEquals(2, line.words.size)
        assertEquals(1_000L, line.words[0].startMs)
        assertEquals(1_600L, line.words[0].endMs)
        assertEquals("lights", line.words[1].text)
    }

    @Test
    fun `metadata rows and malformed rows are skipped`() {
        val lines = parseYrc(
            """
            [ti:Night Drive]
            [broken,2000](0,500,0)bad
            [1000,500](0,500,0)Headlights
            """.trimIndent(),
        )

        assertEquals(1, lines.size)
        assertEquals("Headlights", lines.single().text)
    }

    @Test
    fun `a YRC row without timed words preserves its line text`() {
        val line = parseYrc("[1000,500]Headlights on").single()

        assertEquals("Headlights on", line.text)
        assertTrue(line.words.isEmpty())
        assertEquals(1_500L, line.endMs)
    }
}
