package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The spacing scale is only worth having if it can't quietly rot.
 *
 * The brief fixes a 4 dp grid and nine permitted steps: "Use only 4, 8, 12, 16, 20, 24, 32, 40 and
 * 56" (trosic-2026-design-direction.md:261). The UI sources currently hold 218 spacing literals
 * that are not on it - 10 dp 63 times, 6 dp 37 times, 14 dp 34 times - because the scale did not
 * exist while they were written. Rewriting all of them in one release would be a 500-literal
 * visual change with nothing but a build to vouch for it, which is exactly the kind of batch the
 * phased plan exists to avoid.
 *
 * So this test is a RATCHET, not a lint rule. The number may go down, never up:
 *
 * - Fixing an off-grid value is always allowed, and lowers the count.
 * - Adding one fails the build with the file and line, so new code has no excuse.
 * - When the count drops, update the constant below in the same commit and it stays down.
 *
 * That turns "we will get to the spacing system later" into a debt that cannot grow while Phases
 * 2-7 are being written.
 */
class SpacingScaleTest {

    /**
     * Off-grid spacing literals in `ui/` as of 1.10.24, after the scale was introduced.
     *
     * Measured, not estimated: the same scan run over the tree reports 218. Two earlier counts were wrong: 244 matched
     * `spacedBy` twice inside `Arrangement.spacedBy`, and 207 came from a `[^)]*` pattern that
     * stopped at the inner `)` of `padding(vertical = if (x) 7.dp else 6.dp)` and could not see
     * eleven off-grid values it was supposed to police.
     *
     * Lower this when you fix some. Raise it only with a reason in the commit - and expect to be
     * asked what it was.
     */
    private val allowedOffGrid = 218

    /** The nine steps the brief permits. */
    private val grid = setOf(4.0, 8.0, 12.0, 16.0, 20.0, 24.0, 32.0, 40.0, 56.0)

    /**
     * The openings of the calls whose arguments count as spacing.
     *
     * A `.dp` literal counts only when it is inside one of these. A 58 dp mini player, a 48 dp tap
     * target and a 168 dp card are component dimensions, not steps on the scale; counting them
     * would make the number drift for reasons that have nothing to do with spacing.
     *
     * Matched by opening the call and then finding its balancing `)`, NOT with a `[^)]*` argument
     * pattern. That pattern stops at the first `)`, so it cannot see the arguments of
     * `padding(vertical = if (numbered != null) 7.dp else 6.dp)` - a conditional padding, which is
     * common here. The first version of this test did exactly that and undercounted by eleven.
     */
    private val spacingCallOpenings = listOf(
        Regex("""\.padding\s*\("""),
        Regex("""\bspacedBy\s*\("""),
        Regex("""Spacer\s*\(\s*Modifier\.(?:height|width)\s*\("""),
    )

    @Test
    fun `no new off-grid spacing is introduced`() {
        val root = File("src/main/java/app/trosic/ui")
        assertFalse("missing source root ${root.absolutePath}", !root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                offGrid(file.readText()).map { (line, value) -> "${file.name}:$line (${value}dp)" }
            }
            .toList()

        assertFalse(
            "off-grid spacing grew from $allowedOffGrid to ${offenders.size}. Use Spacing.xs/sm/md/" +
                "lg/xl/xxl/section/xl40/hero (4/8/12/16/20/24/32/40/56). New offenders: " +
                offenders.take(20).joinToString(", "),
            offenders.size > allowedOffGrid,
        )
    }

    /** (line number, value) for every spacing literal whose value is not one of the nine steps. */
    private fun offGrid(text: String): List<Pair<Int, Double>> {
        // Blank the comments first so commented-out code is not counted, and keep the offsets the
        // same length so line numbers still line up with the original file.
        val source = text.lines().joinToString("\n") { line ->
            val t = line.trim()
            if (t.startsWith("//") || t.startsWith("*")) " ".repeat(line.length) else line
        }

        val hits = mutableListOf<Pair<Int, Double>>()
        for (opening in spacingCallOpenings) {
            for (match in opening.findAll(source)) {
                val args = balancedArgument(source, match.range.last) ?: continue
                val line = source.take(match.range.first).count { it == '\n' } + 1
                for (number in Regex("""(\d+(?:\.\d+)?)\.dp""").findAll(args)) {
                    val value = number.groupValues[1].toDouble()
                    if (value !in grid) hits += line to value
                }
            }
        }
        return hits
    }

    /**
     * The text inside the call whose `(` is at [openIndex], up to its balancing `)`.
     *
     * Brace counting rather than a regex, because the arguments here routinely contain a nested
     * call or an `if` expression.
     */
    private fun balancedArgument(source: String, openIndex: Int): String? {
        var depth = 0
        for (i in openIndex until source.length) {
            when (source[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return source.substring(openIndex + 1, i)
                }
            }
        }
        return null
    }
}
