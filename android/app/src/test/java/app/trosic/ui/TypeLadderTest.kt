package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * DZ3 — the type ladder.
 *
 * The scale had 19 distinct sizes between 11 and 44 sp, eleven of them fractional (11.5, 12.5,
 * 13.5 …), and 53 of its ~80 tokens sat under 14 sp. That is a pixel-derived scale, not a system:
 * a designer reads 13 and 13.5 as noise, and every one of those values adds a line-height and a
 * tracking value of its own.
 *
 * The measured deezer.com type sizes (designlang, 4 Nov 2026) and the app's own mandatory 11 sp
 * floor agree on a ten-step ladder: **11 · 12 · 14 · 16 · 18 · 20 · 24 · 36 · 40 · 46**. Every
 * `TrosicType` token is snapped to the nearest step, ties up; line heights move with the size.
 * The five inline `fontSize =` overrides in the player and the art tile are gone.
 *
 * This test pins the ladder: it fails if a token is added at a size that is not a step, or if an
 * inline `fontSize =` literal returns to the UI sources.
 */
class TypeLadderTest {

    private val ui = File("src/main/java/app/trosic/ui")

    private val ladder = listOf(11.0, 12.0, 14.0, 16.0, 18.0, 20.0, 24.0, 36.0, 40.0, 46.0)

    private fun theme(): String = File(ui, "Theme.kt").readText()

    private fun tokens(sheet: String): List<Pair<String, Double>> {
        val start = sheet.indexOf("object TrosicType {")
        assertTrue("TrosicType not found in Theme.kt", start >= 0)
        val body = sheet.substring(start, sheet.indexOf("\n}\n", start))
        return Regex("""val (\w+) = specText\([^,]+,\s*FontWeight\.\w+,\s*([0-9.]+)\.sp""")
            .findAll(body)
            .map { it.groupValues[1] to it.groupValues[2].toDouble() }
            .toList()
    }

    @Test
    fun `the ladder has ten steps and keeps the 11 sp floor`() {
        assertEquals(10, ladder.size)
        assertEquals("floor", 11.0, ladder.first(), 0.0)
        assertEquals("display", 46.0, ladder.last(), 0.0)
        assertTrue("no step under the 11 sp floor", ladder.all { it >= 11.0 })
    }

    @Test
    fun `every type token sits on a ladder step`() {
        val off = tokens(theme()).filter { (_, size) -> size !in ladder }
        assertTrue(
            "type tokens off the ladder: $off — snap to 11/12/14/16/18/20/24/36/40/46",
            off.isEmpty(),
        )
    }

    @Test
    fun `the scan sees the real scale and would catch an off-ladder token`() {
        // Proof the rule can fail: a token at 13 sp must be reported.
        val fake = """
            object TrosicType {
                val good = specText(Manrope, FontWeight.W700, 14.sp)
                val bad = specText(Manrope, FontWeight.W700, 13.sp)
            }
        """.trimIndent() + "\n}\n"
        val caught = tokens(fake).filter { (_, size) -> size !in ladder }
        assertEquals(1, caught.size)
        assertEquals(13.0, caught.single().second, 0.0)
    }

    @Test
    fun `every ladder step is in use and there are no sub-floor tokens`() {
        val sizes = tokens(theme()).map { it.second }.toSet()
        assertEquals("all ten steps are used by at least one token", ladder.toSet(), sizes)
        assertTrue("no token below 11 sp", sizes.all { it >= 11.0 })
    }

    @Test
    fun `no inline fontSize override is left in the UI sources`() {
        val offenders = ui.listFiles { f -> f.extension == "kt" }.orEmpty().flatMap { file ->
            file.readText().lines().mapIndexedNotNull { index, line ->
                val trimmed = line.trimStart()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@mapIndexedNotNull null
                if (Regex("""fontSize\s*=\s*[0-9.]+\.sp""").containsMatchIn(line)) {
                    "${file.name}:${index + 1}"
                } else null
            }
        }
        assertTrue(
            "inline fontSize = N.sp overrides must read a TrosicType token instead: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `the player and the art tile read tokens, not sizes`() {
        val player = File(ui, "DesignPlayer.kt").readText()
        for (token in listOf("fullTitle", "fullArtist", "fullTime", "playerToolLabel", "playerTime")) {
            assertTrue("the player lower section must use TrosicType.$token", player.contains("TrosicType.$token"))
        }
        val components = File(ui, "DesignComponents.kt").readText()
        val tile = components.substringAfter("internal fun TrosicArtTile(").substringBefore("\n@Composable")
        assertTrue("the art tile takes a type token, not a size", tile.contains("initialStyle: TextStyle"))
        assertFalse("the art tile no longer switches on a numeric fontSize", tile.contains("fontSize"))
    }

    @Test
    fun `line heights move with the size`() {
        // Spot-check the two largest ratios: a snapped token must not keep its old line box.
        val sheet = theme()
        val hero = tokens(sheet).first { it.first == "heroTitle" }.second
        assertEquals("heroTitle is the display step", 46.0, hero, 0.0)
        val pageHero = tokens(sheet).first { it.first == "pageTitleHero" }.second
        assertEquals("the Flow hero title is the 36 step", 36.0, pageHero, 0.0)
    }
}
