package app.trosic.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase F1 — the player cover's size, as arithmetic.
 *
 * The phase plan gives three numbers: the cover is `width − 44`, capped at 340 dp, floored at
 * 160 dp. The 44 is the player's own horizontal padding (22 dp on each side), so the cover fills
 * the column the player is drawn in rather than a size picked from one screenshot. The old code
 * had a single fixed `widthIn(max = 272.dp)` and no floor at all.
 *
 * What this file is not: a claim about how the cover looks. Whether 340 reads right on a 411 dp
 * phone is a judgement for an eye on a device; the numbers themselves are testable here.
 */
class PlayerCoverTest {

    @Test
    fun `the cover is the player column minus its two 22 dp gutters`() {
        // On a 390 dp window: 390 - 44 = 346, capped to 340.
        assertEquals(340f, playerCoverSize(390.dp).value, 0.01f)
        // On a 360 dp phone the cap does not bind: 360 - 44 = 316.
        assertEquals(316f, playerCoverSize(360.dp).value, 0.01f)
        // 411 dp: 411 - 44 = 367 -> capped 340.
        assertEquals(340f, playerCoverSize(411.dp).value, 0.01f)
        // 320 dp: 320 - 44 = 276.
        assertEquals(276f, playerCoverSize(320.dp).value, 0.01f)
    }

    @Test
    fun `the cap is 340 and the floor is the audit's 160`() {
        assertEquals(340f, PLAYER_COVER_MAX_DP, 0.01f)
        assertEquals(160f, PLAYER_COVER_MIN_DP, 0.01f)
        // A huge window cannot grow the cover past the cap, even inside the capped column.
        assertEquals(340f, playerCoverSize(900.dp).value, 0.01f)
        assertEquals(340f, playerCoverSize(1200.dp).value, 0.01f)
        // A narrow window hits the floor rather than collapsing.
        assertEquals(160f, playerCoverSize(100.dp).value, 0.01f)
        assertEquals(160f, playerCoverSize(0.dp).value, 0.01f)
        // Just above the floor: 204 - 44 = 160 exactly.
        assertEquals(160f, playerCoverSize(204.dp).value, 0.01f)
        assertEquals(164f, playerCoverSize(208.dp).value, 0.01f)
    }

    @Test
    fun `the gutter is 22 dp each side, matching the player's own padding`() {
        assertEquals(22f, PLAYER_COVER_GUTTER_DP, 0.01f)
        val source = File("src/main/java/app/trosic/ui/DesignPlayer.kt").readText()
        val code = source.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertTrue(
            "the player must keep its 22 dp side padding, or the 44 in the formula is a lie",
            code.contains(".padding(start = Spacing.step22, end = Spacing.step22, top = Spacing.md, bottom = Spacing.step22)"),
        )
    }

    @Test
    fun `the player uses the derived size and the fixed 272 cap is gone`() {
        val source = File("src/main/java/app/trosic/ui/DesignPlayer.kt").readText()
        val code = source.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertTrue("the cover must be sized by the pure function", code.contains("val coverSide = playerCoverSize(windowWidth)"))
        assertTrue(code.contains("Modifier.widthIn(max = coverSide)"))
        assertFalse("the old fixed 272 cap must be gone", code.contains("widthIn(max = 272.dp)"))
        // The cover-coloured wash is F1's other half and already existed; pin that it is still
        // driven by the playing cover rather than a constant.
        assertTrue(code.contains("rememberCoverPalette(snapshot.nowPlaying.coverUrl)"))
    }
}
