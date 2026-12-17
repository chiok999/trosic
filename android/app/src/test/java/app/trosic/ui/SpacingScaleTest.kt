package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The spacing scale is only worth having if it can't quietly rot.
 *
 * The supplied deezer.com research specifies a 2 px base; this mobile scale uses 2 dp steps. The
 * prior four-dp handoff scale was only a subset and left hundreds of equivalent raw spacing values
 * scattered through screens, sheets and dialogs. Phase 2 replaces even-valued layout spacing
 * literals with exact-value tokens, preserving existing geometry; odd legacy exceptions stay on
 * this ratchet until they can be visually reviewed.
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
     * The remaining off-grid spacing literals after exact-value token migration. The measured
     * mobile scale uses 2 dp increments; only odd-valued legacy exceptions remain raw. The source
     * scan excludes component dimensions and ignores comments.
     *
     * Lower this when an exception is resolved. Raise it only with a reason in the same change.
     */
    private val allowedOffGrid = 34

    /** Every even 2 dp step in the measured mobile scale. */
    private val grid = (0..56 step 2).map { it.toDouble() }.toSet()

    @Test
    fun `shared spacing aliases preserve the complete measured two dp ladder`() {
        val steps = listOf(
            Spacing.base, Spacing.xs, Spacing.step6, Spacing.sm, Spacing.step10, Spacing.md,
            Spacing.step14, Spacing.lg, Spacing.step18, Spacing.xl, Spacing.step22, Spacing.xxl,
            Spacing.step26, Spacing.step28, Spacing.step30, Spacing.section, Spacing.step34,
            Spacing.step36, Spacing.step38, Spacing.xl40, Spacing.step42, Spacing.step44,
            Spacing.step46, Spacing.step48, Spacing.step50, Spacing.step52, Spacing.step54,
            Spacing.hero,
        )
        assertEquals((2..56 step 2).map { it.toFloat() }, steps.map { it.value })
    }

    /**
     * The rule itself lives in [ScanRules.offGridSpacing], so `ScanFixturesTest` proves the scan
     * catches odd values even inside a conditional and does not count component dimensions.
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
            "off-grid spacing grew from $allowedOffGrid to ${offenders.size}. Use a 2 dp Spacing token " +
                "for even steps and document intentional odd exceptions. New offenders: " +
                offenders.take(20).joinToString(", "),
            offenders.size > allowedOffGrid,
        )
    }
}
