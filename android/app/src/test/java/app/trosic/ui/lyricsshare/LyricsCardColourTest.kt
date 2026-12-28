package app.trosic.ui.lyricsshare

import app.trosic.ui.amll.model.PaletteColors
import app.trosic.ui.amll.model.PaletteLibrary
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card's contrast promises, checked against the production colour maths
 * over every built-in preset: main ink clears 4.5:1 at every point of the
 * gradient (stops and interior alike), in the card's bare backdrop and on
 * the story panel veil, and already-sung lines stay over 3:1 in the passed
 * tint. The interior matters: a gradient midpoint can sit below both of its
 * stops' luminances, which is where a stop-only check would miss a failure.
 */
class LyricsCardColourTest {

    /** The adjusted gradient as drawn: the stops, plus quarter points between neighbours. */
    private fun gradientSamples(stops: IntArray): List<Int> {
        val out = stops.toMutableList()
        for (i in 0 until stops.lastIndex) {
            val a = stops[i]
            val b = stops[i + 1]
            for (t in listOf(0.25f, 0.5f, 0.75f)) {
                out += opaque(
                    lerp((a shr 16) and 0xFF, (b shr 16) and 0xFF, t),
                    lerp((a shr 8) and 0xFF, (b shr 8) and 0xFF, t),
                    lerp(a and 0xFF, b and 0xFF, t),
                )
            }
        }
        return out
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).roundToInt()

    private fun opaque(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** [fg] (alpha included) composited over the opaque [bg]. */
    private fun over(fg: Int, bg: Int): Int {
        val alpha = (fg ushr 24) / 255f
        fun channel(shift: Int): Int {
            val f = (fg shr shift) and 0xFF
            val b = (bg shr shift) and 0xFF
            return (f * alpha + b * (1f - alpha)).roundToInt()
        }
        return opaque(channel(16), channel(8), channel(0))
    }

    /** The story panel's veil (fill, then sheen) over a backdrop colour. */
    private fun storyPanel(sample: Int, ink: CardInk): Int = over(ink.panelSheen, over(ink.panelFill, sample))

    private fun stopsOf(palette: PaletteColors): IntArray = intArrayOf(palette.c0, palette.c1, palette.c2, palette.c3)

    @Test
    fun everyPresetKeepsMainInkReadableAcrossTheWholeGradient() {
        val failures = mutableListOf<String>()
        for (preset in PaletteLibrary.presets) {
            val ink = cardInkFor(preset.colors)
            val samples = gradientSamples(adjustedStops(stopsOf(preset.colors), ink))
            val worstCard = samples.minOf { contrastRatio(ink.main, it) }
            val worstStory = samples.minOf { contrastRatio(ink.main, storyPanel(it, ink)) }
            if (worstCard < 4.5f || worstStory < 4.5f) {
                failures += "${preset.name}: card=$worstCard story=$worstStory"
            }
        }
        assertTrue("main ink under 4.5:1 somewhere:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun everyPresetKeepsSungLinesReadableInThePassedTint() {
        val failures = mutableListOf<String>()
        for (preset in PaletteLibrary.presets) {
            val ink = cardInkFor(preset.colors)
            val samples = gradientSamples(adjustedStops(stopsOf(preset.colors), ink))
            val worstCard = samples.minOf { sample -> contrastRatio(over(ink.passed, sample), sample) }
            val worstStory = samples.minOf { sample ->
                val panel = storyPanel(sample, ink)
                contrastRatio(over(ink.passed, panel), panel)
            }
            if (worstCard < 3f || worstStory < 3f) {
                failures += "${preset.name}: card=$worstCard story=$worstStory"
            }
        }
        assertTrue("sung lines under 3:1 somewhere:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun oneLightCornerCannotHideTheWords() {
        // Three near-black corners and one cream corner: the lightest stop
        // must not flip the card to dark ink, or the words vanish over the
        // dark corners. Cream in each corner in turn.
        val cream = 0xFFF5EFE0.toInt()
        val nearBlack = 0xFF0B0B0E.toInt()
        for (corner in 0..3) {
            val stops = IntArray(4) { nearBlack }
            stops[corner] = cream
            val palette = PaletteColors(stops[0], stops[1], stops[2], stops[3])
            val ink = cardInkFor(palette)
            assertFalse("cream at corner $corner took dark ink", ink.lightBackdrop)
            val worst = gradientSamples(adjustedStops(stops, ink)).minOf { contrastRatio(ink.main, it) }
            assertTrue("cream at corner $corner: worst main contrast $worst", worst >= 4.5f)
        }
    }

    @Test
    fun saturatedCornersKeepSungLinesReadable() {
        // Pure red against pure green: after adjustment the sung tint sits on
        // fully saturated stops at the luminance ceiling, the harshest case
        // the passed alpha has to survive.
        val palette = PaletteColors(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF00FF00.toInt(), 0xFFFF0000.toInt())
        val ink = cardInkFor(palette)
        val samples = gradientSamples(adjustedStops(stopsOf(palette), ink))
        val worstCard = samples.minOf { sample -> contrastRatio(over(ink.passed, sample), sample) }
        val worstStory = samples.minOf { sample ->
            val panel = storyPanel(sample, ink)
            contrastRatio(over(ink.passed, panel), panel)
        }
        assertTrue("sung on saturated stops: card=$worstCard story=$worstStory", worstCard >= 3f && worstStory >= 3f)
    }

    @Test
    fun darkeningNeverBrightens() {
        // The square-and-cube-root approximation turned these brighter
        // (#646464 came out #848484 at 3.74:1 under white). With the true
        // powers and a floored result every channel must come down, and
        // white must clear 4.5:1 against what is left.
        for (input in listOf(0xFF646464.toInt(), 0xFF007A8C.toInt(), 0xFF2E7D32.toInt(), 0xFFC8C8C8.toInt())) {
            val out = darkenToLuminance(input, 0.16f)
            assertTrue(
                "white on darkened ${input.toString(16)}: ${contrastRatio(0xFFFFFFFF.toInt(), out)}",
                contrastRatio(0xFFFFFFFF.toInt(), out) >= 4.5f,
            )
            for (shift in listOf(16, 8, 0)) {
                assertTrue(
                    "channel at shift $shift brightened: ${input.toString(16)} -> ${out.toString(16)}",
                    ((out shr shift) and 0xFF) <= ((input shr shift) and 0xFF),
                )
            }
        }
    }

    @Test
    fun aBarelyLightPaletteTakesDarkInkAndItsStopsAreLiftedToTheFloor() {
        // Grey 135 sits just inside the band where dark ink wins but even
        // its stops are below the dark-ink luminance floor, so they must be
        // lifted — and the lift must reach the floor, not fall short.
        val grey = 0xFF878787.toInt()
        val palette = PaletteColors(grey, grey, grey, grey)
        val ink = cardInkFor(palette)
        assertTrue("grey 135 should take dark ink", ink.lightBackdrop)
        val adjusted = adjustedStops(stopsOf(palette), ink)
        for (stop in adjusted) {
            assertTrue("lifted stop luminance ${relativeLuminance(stop)}", relativeLuminance(stop) >= 0.2435f - 0.001f)
            assertTrue("main ink on lifted stop: ${contrastRatio(ink.main, stop)}", contrastRatio(ink.main, stop) >= 4.5f)
        }
        assertEquals(adjusted[0], adjusted[3])
    }

    @Test
    fun theNoPaletteCardStillEarnsItsContrast() {
        val ink = cardInkFor(null)
        val stops = intArrayOf(0xFF17141F.toInt(), 0xFF241E33.toInt())
        val adjusted = adjustedStops(stops, ink)
        // Already on the ink's side of the line: untouched.
        assertTrue(adjusted.contentEquals(stops))
        val worst = adjusted.minOf { contrastRatio(ink.main, it) }
        assertTrue("no-palette card worst main contrast $worst", worst >= 4.5f)
    }
}
