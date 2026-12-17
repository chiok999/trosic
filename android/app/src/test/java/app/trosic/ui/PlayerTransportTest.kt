package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase F2 — the transport: 72 dp play, 48 dp neighbours, a dot under active shuffle/repeat.
 *
 * Before this the play disc was 61 dp and only shuffle carried the active dot, so an active
 * repeat showed itself by tint alone. The sizes are the phase plan's (`docs/remaining-work-phases.md`
 * F2); the dots are the plan's "dot under active shuffle/repeat".
 */
class PlayerTransportTest {

    private val code: String = File("src/main/java/app/trosic/ui/DesignPlayer.kt").readText()
        .lines()
        .map { it.trimStart() }
        .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
        .joinToString("\n")

    @Test
    fun `the play disc is 72 dp and the row grows with it`() {
        assertTrue(code.contains("Modifier.size(72.dp)"))
        assertTrue("the transport row's floor follows the 72 dp disc", code.contains(".heightIn(min = 72.dp)"))
        assertFalse("the old 61 dp disc must not come back", code.contains("Modifier.size(61.dp)"))
        assertFalse("the old 61 dp row floor must not come back", code.contains(".heightIn(min = 61.dp)"))
    }

    @Test
    fun `both shuffle and repeat carry a 5 dp active dot`() {
        assertEquals("one dot per control", 2, code.split("Modifier.size(5.dp)").size - 1)
        assertTrue("shuffle's dot reads the real state", code.contains("if (snapshot.shuffle) palette.accent else Color.Transparent"))
        assertTrue("repeat's dot reads the real mode", code.contains("val repeatActive = snapshot.repeatMode != Player.REPEAT_MODE_OFF"))
        assertTrue("repeat's dot follows the mode", code.contains("if (repeatActive) palette.accent else Color.Transparent"))
    }

    @Test
    fun `the dots sit on the 4 dp grid and the controls stay 48 dp targets`() {
        // The shared spacing tokens preserve the dots' 4 dp spacing without raw literals.
        assertFalse("no 3 dp spacer left in the player", code.contains("Spacer(Modifier.height(3.dp))"))
        assertTrue(
            "both dot spacers use the 4 dp token",
            code.split("Spacer(Modifier.height(Spacing.xs))").size - 1 >= 2,
        )
        // Neighbour targets stay 48 dp - the plan does not grow them.
        assertTrue(code.contains("Modifier.size(48.dp).pressScale(.92f, onPrevious, enabled = active)"))
        assertTrue(code.contains("Modifier.size(48.dp).pressScale(.92f, onNext, enabled = active)"))
    }
}
