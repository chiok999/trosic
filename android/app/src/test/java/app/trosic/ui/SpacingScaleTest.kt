package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The spacing scale is only worth having if it can't quietly rot.
 *
 * The brief fixes a 4 dp grid and nine permitted steps: "Use only 4, 8, 12, 16, 20, 24, 32, 40 and
 * 56" (trosic-2026-design-direction.md:261). The UI sources currently hold 213 spacing literals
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
     * Off-grid spacing literals in `ui/` as of 1.10.52, after DZ4's shared equaliser.
     *
     * 210 → 209: DZ4 moved the equaliser's `spacedBy(2.dp)` to `EQUALIZER_GAP_DP` in Motion.kt, so
     * it is no longer a spacing literal in a composable. (DZ3 touched no spacing.)
     *
     * Measured, not estimated: the same scan run over the tree reports 210 (212 until DZ1 made the
     * button's 22 / 18 dp horizontal paddings one 20 dp step = `Spacing.xl`; 213 in 1.10.34 - two
     * `Spacer(Modifier.height(3.dp))` in DesignPlayer.kt became 4 dp with F2, one under shuffle's
     * active dot and one under repeat's). Two earlier counts were wrong: 244 matched `spacedBy`
     * twice inside `Arrangement.spacedBy`, and 207 came from a `[^)]*` pattern that stopped at the
     * inner `)` of `padding(vertical = if (x) 7.dp else 6.dp)` and could not see eleven off-grid
     * values it was supposed to police.
     *
     * Lower this when you fix some. Raise it only with a reason in the commit - and expect to be
     * asked what it was.
     */
    private val allowedOffGrid = 209

    /** The nine steps the brief permits. */
    private val grid = setOf(4.0, 8.0, 12.0, 16.0, 20.0, 24.0, 32.0, 40.0, 56.0)

    /**
     * The rule itself lives in [ScanRules.offGridSpacing], so `ScanFixturesTest` can prove it
     * catches the shapes that defeated the first two versions of this check: the conditional
     * padding `padding(vertical = if (x) 7.dp else 6.dp)`, which a `[^)]*` pattern stopped at,
     * and `spacedBy` counted twice inside `Arrangement.spacedBy`.
     */
    private fun offGridSpacingFor(text: String): List<Pair<Int, String>> =
        ScanRules.offGridSpacing(text, grid)

    @Test
    fun `no new off-grid spacing is introduced`() {
        val root = File("src/main/java/app/trosic/ui")
        assertFalse("missing source root ${root.absolutePath}", !root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                offGridSpacingFor(file.readText()).map { (line, value) -> "${file.name}:$line (${value}dp)" }
            }
            .toList()

        assertFalse(
            "off-grid spacing grew from $allowedOffGrid to ${offenders.size}. Use Spacing.xs/sm/md/" +
                "lg/xl/xxl/section/xl40/hero (4/8/12/16/20/24/32/40/56). New offenders: " +
                offenders.take(20).joinToString(", "),
            offenders.size > allowedOffGrid,
        )
    }
}
