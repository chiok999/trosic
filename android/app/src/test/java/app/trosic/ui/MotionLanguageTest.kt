package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * DZ4 — the beating heart, as arithmetic and as wiring.
 *
 * The plan's motion signature is three things: an equaliser that beats while something plays, a
 * cover that breathes 1.0 ↔ 1.02 (and rests at 0.92 while paused), and a skeleton that pulses
 * while a section loads. All three were previously scattered or static: the equaliser lived
 * privately in one track row, the cover never moved, the skeleton held a fixed 0.8 alpha.
 *
 * The values and the two states (moving / still) are pure functions in Motion.kt, so the ranges
 * are asserted here on the JVM. The wiring — one shared `TrosicEqualizer` at every site the accent
 * marks "playing", a breathing cover, a pulsing `ShimmerBlock`, everything through
 * `designMotionDuration` and static under reduce-motion — is a source scan, because a composable
 * needs a device to exercise and the repo already guards non-compilable invariants this way.
 */
class MotionLanguageTest {

    private val ui = File("src/main/java/app/trosic/ui")

    private fun source(name: String): String = File(ui, name).readText()

    private fun code(name: String): String =
        source(name).lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")

    // ------------------------------------------------------------------ equaliser maths

    @Test
    fun `the equaliser is three bars with the old still heights`() {
        assertEquals(3, EQUALIZER_BAR_COUNT)
        assertEquals(listOf(5f, 9f, 6f), EQUALIZER_REST_BARS_DP)
        assertEquals(12f, EQUALIZER_HEIGHT_DP, 0.001f)
        assertEquals(2.5f, EQUALIZER_BAR_WIDTH_DP, 0.001f)
    }

    @Test
    fun `a paused bar holds its rest height and a playing bar sweeps from four to twelve`() {
        for (i in 0 until EQUALIZER_BAR_COUNT) {
            assertEquals(
                "bar $i paused is its rest height",
                EQUALIZER_REST_BARS_DP[i],
                equalizerBarHeightDp(i, phase = 1f, active = false),
                0.001f,
            )
            assertEquals(
                "bar $i at the bottom of its sweep",
                EQUALIZER_MIN_BAR_DP,
                equalizerBarHeightDp(i, phase = 0f, active = true),
                0.001f,
            )
            assertEquals(
                "bar $i at the top of its sweep",
                EQUALIZER_MAX_BAR_DP,
                equalizerBarHeightDp(i, phase = 1f, active = true),
                0.001f,
            )
        }
        // Out-of-range phase clamps rather than drawing an oversized bar.
        assertEquals(12f, equalizerBarHeightDp(0, phase = 4f, active = true), 0.001f)
        assertEquals(4f, equalizerBarHeightDp(0, phase = -2f, active = true), 0.001f)
    }

    @Test
    fun `bar geometry scales with height`() {
        // A 10 dp motif in the mini player keeps the 2.5 : 12 proportion.
        assertEquals(2.5f * (10f / 12f), equalizerBarWidthDp(10f), 0.001f)
        assertEquals(5f * (10f / 12f), equalizerBarHeightDp(0, phase = 0f, active = false, heightDp = 10f), 0.001f)
        assertEquals(12f * (10f / 12f), equalizerBarHeightDp(0, phase = 1f, active = true, heightDp = 10f), 0.001f)
    }

    // ------------------------------------------------------------------ breathing

    @Test
    fun `the cover breathes between one and one point zero two while playing`() {
        assertEquals(BREATH_MIN, breathScale(playing = true, reduceMotion = false, phase = 0f), 0.0001f)
        assertEquals(BREATH_MAX, breathScale(playing = true, reduceMotion = false, phase = 1f), 0.0001f)
        assertEquals(1.01f, breathScale(playing = true, reduceMotion = false, phase = 0.5f), 0.0001f)
    }

    @Test
    fun `the paused cover rests at zero point nine two and reduce-motion holds one`() {
        assertEquals(BREATH_PAUSED, breathScale(playing = false, reduceMotion = false, phase = 0.7f), 0.0001f)
        // Reduce-motion: 1.0 in every state — a shrinking still-frame is a layout change nobody asked for.
        assertEquals(1f, breathScale(playing = true, reduceMotion = true, phase = 1f), 0.0001f)
        assertEquals(1f, breathScale(playing = false, reduceMotion = true, phase = 1f), 0.0001f)
    }

    // ------------------------------------------------------------------ skeleton

    @Test
    fun `the skeleton pulses between its low and high alpha and holds high under reduce-motion`() {
        assertEquals(SKELETON_ALPHA_LOW, skeletonAlpha(phase = 0f, reduceMotion = false), 0.0001f)
        assertEquals(SKELETON_ALPHA_HIGH, skeletonAlpha(phase = 1f, reduceMotion = false), 0.0001f)
        assertEquals(SKELETON_ALPHA_HIGH, skeletonAlpha(phase = 0f, reduceMotion = true), 0.0001f)
        assertEquals("the reduce-motion value is the old fixed alpha", 0.8f, SKELETON_ALPHA_HIGH, 0.001f)
    }

    // ------------------------------------------------------------------ wiring

    @Test
    fun `one shared equaliser is used at every site the accent marks playing`() {
        val components = source("DesignComponents.kt")
        assertTrue("the shared motif is TrosicEqualizer", components.contains("internal fun TrosicEqualizer("))
        assertFalse("the private track-row equaliser is gone", components.contains("private fun MiniEqualizer("))
        // The track row uses it, active.
        val row = components.substringAfter("internal fun TrosicTrackRow(")
            .substringBefore("internal fun TrosicEqualizer(")
        assertTrue("the active track row draws the shared equaliser", row.contains("TrosicEqualizer(active = true)"))
        // The mini player shows it, beating only while playing.
        val mini = components.substringAfter("internal fun TrosicMiniPlayer(")
            .substringBefore("internal fun BoxScope.TrosicFloatingMiniPlayer")
        assertTrue("the mini player draws the equaliser", mini.contains("TrosicEqualizer(active = playing"))
        // The player's NOW PLAYING line.
        val player = code("DesignPlayer.kt")
        assertTrue("the player draws the equaliser beside NOW PLAYING", player.contains("TrosicEqualizer(active = snapshot.playing"))
        // The Flow card's DAILY MIX glyph.
        val screens = source("DesignScreens.kt")
        assertTrue("the Flow hero's glyph is the shared equaliser", screens.contains("TrosicEqualizer(active = playing"))
        assertFalse("the static music icon is no longer the glyph", screens.contains("TrosicIcon(\"music\""))
    }

    @Test
    fun `the equaliser is driven by designMotionDuration and goes still under reduce-motion`() {
        val fn = source("DesignComponents.kt").substringAfter("internal fun TrosicEqualizer(")
            .substringBefore("internal fun TrosicButton(")
        assertTrue("reduce-motion is read in the equaliser", fn.contains("LocalReduceMotion.current"))
        assertTrue("it only moves when active and not reduced", fn.contains("active && !reduce"))
        assertTrue("period goes through designMotionDuration", fn.contains("designMotionDuration(EQUALIZER_PERIOD_MS)"))
        assertTrue("stagger goes through designMotionDuration", fn.contains("designMotionDuration(index * EQUALIZER_STAGGER_MS)"))
    }

    @Test
    fun `the player cover breathes through the pure function and reduce-motion`() {
        val player = code("DesignPlayer.kt")
        assertTrue("the cover scale comes from breathScale", player.contains("breathScale(snapshot.playing, reduceMotion, breathPhase)"))
        assertTrue("the cover face applies the scale", player.contains("scaleX = breath") && player.contains("scaleY = breath"))
        assertTrue("the breath period goes through designMotionDuration", player.contains("designMotionDuration(BREATH_PERIOD_MS)"))
        assertTrue("reduce-motion gates the breath", player.contains("snapshot.playing && !reduceMotion"))
    }

    @Test
    fun `the skeleton block pulses through the shared helper`() {
        val results = code("SearchResults.kt")
        assertTrue("the skeleton groups read the shared alpha", results.contains("val alpha = rememberSkeletonAlpha()"))
        assertTrue("the block applies the animated alpha", results.contains("this.alpha = alpha"))
        assertTrue("the blocks take the group's alpha", results.contains("ShimmerBlock(height = 14.dp, shape = RoundedCornerShape(Radius.micro), widthFraction = .3f, alpha = alpha)"))
        assertFalse("the old fixed 0.8 alpha is gone", results.contains("alpha = 0.8f"))
        val components = source("DesignComponents.kt")
        assertTrue("the helper exists", components.contains("internal fun rememberSkeletonAlpha()"))
        assertTrue("the helper is static under reduce-motion", components.contains("return skeletonAlpha(0f, reduceMotion = true)"))
    }

    @Test
    fun `the home hero's equaliser is only active while music plays`() {
        val screens = code("DesignScreens.kt")
        assertTrue(
            "the screen passes the real playing state to the hero",
            screens.contains("playing = snapshot.playing && snapshot.hasItem"),
        )
        val call = screens.substringAfter("private fun HomeDesignScreen(")
            .substringBefore("private fun HomeGreetingHeader(")
        assertTrue("the hero receives the playing flag", call.contains("playing = playing"))
    }
}
