package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The design brief sets an 11 sp floor and says so without qualification: "never below 11 sp"
 * (trosic-2026-design-direction.md:85). Its label row is 11/14 and calls that "the minimum".
 *
 * Seven tokens were under it when the 2026 direction was applied - five in Theme.kt, at 10.5 and
 * 9 sp, and both lower-player labels in DesignPlayer.kt at 10 sp. They were found by grepping,
 * which is exactly the kind of check that does not survive: the numbers live in `.sp` literals
 * scattered through a 358-line type scale and a 1,110-line player, and the next sub-floor value
 * will be added by someone who never reads this comment.
 *
 * So the floor is a test. Any `.sp` literal under 11 sp anywhere in the UI sources fails the
 * build. The two intentional exceptions are named here rather than left implicit:
 *
 * - `letterSpacing`/`spacing` values are tracking, not type size, and tracked all-caps labels are
 *   meant to carry several sp of letter spacing.
 * - `lineHeight` may legitimately be below 11 sp only because it is never written that way; if it
 *   ever is, the text is too small anyway and the test should say so.
 */
class TypeFloorTest {

    private val floor = 11.0

    @Test
    fun `no UI text is set below the 11 sp floor`() {
        val root = File("src/main/java/app/trosic/ui")
        assertFalse("missing source root ${root.absolutePath}", !root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                subFloorSizeLiterals(file.readText()).map { "${file.name}:${it.first} (${it.second} sp)" }
            }
            .toList()

        assertFalse(
            "text below the 11 sp floor is unreadable at a glance: $offenders",
            offenders.isNotEmpty(),
        )
    }

    /**
     * The rule itself lives in [ScanRules], so `ScanFixturesTest` can prove it catches the
     * spellings this codebase actually uses - including `specText(...)`, which the first version
     * of this check could not see at all.
     */
    private fun subFloorSizeLiterals(text: String): List<Pair<Int, String>> =
        ScanRules.subFloorTypeSizes(text, floor)

}
