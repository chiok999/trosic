package app.trosic.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * DZ2 — the corner family.
 *
 * The app had 62 hand-written `RoundedCornerShape(...)` calls over 19 distinct values. The
 * most-used literal, 19 dp (9 calls), was not a design step: it was `height / 2` on a 38 dp row,
 * an accidental pill. Three tokens (`Radius.tile`, `Radius.hero`, `Radius.bar`) had zero call sites.
 *
 * The measured deezer.com corner set (designlang, 4 Nov 2026) is 3 / 9 / 12 / 16 / 20 / 256.
 * `Radius` is that set plus the pill, and every corner in `ui/` now reads through it — this test
 * fails if a numeric `RoundedCornerShape(..dp)` comes back.
 *
 * The mini player is **not** a capsule. The plan assumed one; a screenshot of the Nov 2025 Deezer
 * home (140 px frame, pixels scanned) shows a rounded card whose corner turns over about 4 px of a
 * 140 px width — roughly 11 dp at 390 dp. It takes the measured 12 dp control step instead.
 */
class CornerFamilyTest {

    private val ui = File("src/main/java/app/trosic/ui")

    @Test
    fun `the corner family is the measured set`() {
        assertEquals("micro", 3f, Radius.micro.value, 0.01f)
        assertEquals("small art", 9f, Radius.small.value, 0.01f)
        assertEquals("controls", 12f, Radius.control.value, 0.01f)
        assertEquals("cards", 16f, Radius.card.value, 0.01f)
        assertEquals("hero surfaces", 20f, Radius.hero.value, 0.01f)
        assertEquals("pill / circle", 1000f, Radius.full.value, 0.01f)
    }

    @Test
    fun `the legacy names resolve to the family, not to their old values`() {
        assertEquals("the Flow feature takes the hero step", Radius.hero, Radius.feature)
        assertEquals("the mini player takes the control step", Radius.control, Radius.player)
        assertEquals("artwork takes the small-art step", Radius.small, Radius.artwork)
        assertEquals("the logo box takes the small-art step", Radius.small, Radius.logoBox)
        assertEquals("tile resolves to the control step", Radius.control, Radius.tile)
    }

    @Test
    fun `no numeric corner literal is left in the UI sources`() {
        val offenders = ui.listFiles { f -> f.extension == "kt" }.orEmpty().flatMap { file ->
            file.readText().lines().mapIndexedNotNull { index, line ->
                val trimmed = line.trimStart()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@mapIndexedNotNull null
                if (Regex("""RoundedCornerShape\(\s*[0-9]""").containsMatchIn(line)) {
                    "${file.name}:${index + 1}"
                } else null
            }
        }
        assertTrue(
            "every corner must read through Radius.* — numeric literals returned: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `the accidental pills are gone`() {
        val sources = ui.listFiles { f -> f.extension == "kt" }.orEmpty()
            .joinToString("\n") { it.readText() }
        for (old in listOf("19.dp", "17.dp", "15.dp", "13.dp", "11.dp")) {
            assertFalse(
                "the $old corner literal must not come back in a shape call",
                Regex("""RoundedCornerShape\(\s*${Regex.escape(old)}\s*\)""").containsMatchIn(sources),
            )
        }
    }

    @Test
    fun `the mini player card uses the control step`() {
        val components = File(ui, "DesignComponents.kt").readText()
        val mini = components.substringAfter("internal fun TrosicMiniPlayer(")
            .substringBefore("internal fun BoxScope.TrosicFloatingMiniPlayer")
        assertTrue("the mini player card clips to Radius.player", mini.contains("clip(RoundedCornerShape(Radius.player))"))
        assertTrue("and its border follows", mini.contains("border(1.dp, T.c.line2, RoundedCornerShape(Radius.player))"))
        assertFalse("a capsule is not what the reference shows", mini.contains("Radius.full"))
    }

    @Test
    fun `the card token still drives the rails`() {
        // HomeRailsTest pins the podcast tile at Radius.card; this is the companion check that
        // Radius.card is the card step rather than the old 14.
        assertEquals(16f, Radius.card.value, 0.01f)
        assertFalse("the old 14 dp card radius must be gone", Radius.card == 14.dp)
    }
}
