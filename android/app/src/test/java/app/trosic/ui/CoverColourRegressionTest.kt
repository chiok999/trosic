package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class CoverColourRegressionTest {
    private val black = 0xFF101010.toInt()
    private val white = 0xFFF0F0F0.toInt()
    private val grey = 0xFF808080.toInt()
    private val red = 0xFFE01020.toInt()

    private fun art(vararg parts: Pair<Int, Int>) =
        parts.flatMap { (colour, n) -> List(n) { colour } }.toIntArray()

    @Test
    fun `one stray pixel does not erase the rest of the cover`() {
        val pixels = art(black to 3900, white to 3900, grey to 2200, red to 1)
        assertTrue(extractArtworkSwatches(pixels).size >= 3)
    }

    @Test
    fun `shades of one colour pool their area`() {
        // 100 different blues, each one far below the 2 percent floor on its own.
        val pixels = IntArray(10_000) { i ->
            (0xFF shl 24) or ((40 + i % 100) shl 16) or ((90 + i / 100) shl 8) or 200
        }
        assertTrue(extractArtworkSwatches(pixels).sumOf { it.share } >= 0.25)
    }

    @Test
    fun `two light colours stay different on the player`() {
        val pixels = art(0xFFFFFFFF.toInt() to 50, 0xFFFFE066.toInt() to 50)
        val stops = paletteFor(pixels, Rgb(0x0E, 0x0D, 0x12)).gradientColors
        assertTrue(stops.distinct().size >= 3)
    }
}
