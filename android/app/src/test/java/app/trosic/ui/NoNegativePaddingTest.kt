package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Compose's `Modifier.padding` throws `IllegalArgumentException: Padding must be non-negative`
 * while the tree is being drawn. One `-8.dp` on a track row's overflow button was enough to
 * kill the app the instant a song was tapped, and no unit test noticed until a device log was
 * finally shared. This is the cheapest guard against the same typo coming back.
 *
 * It missed thirteen of them anyway. The pattern used to require a "(" before the minus, so it
 * matched neither `padding(-8.dp)` - the form that actually occurs - nor a negative second
 * argument. Thirteen negative paddings were added during the UI remediation and every one of
 * them sat in a draw path on a signed-in screen while this test kept passing. The check below
 * walks each call's own argument list instead of trying to express that in one regex.
 */
class NoNegativePaddingTest {

    @Test
    fun `no composable asks for negative padding`() {
        val root = File("src/main/java")
        assertFalse("missing source root ${root.absolutePath}", !root.isDirectory)

        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                val text = file.readText()
                negativePaddingLines(text).map { line -> "${file.name}:$line" }
            }
            .toList()

        assertFalse("negative Compose padding crashes at draw time: $offenders", offenders.isNotEmpty())
    }

    /**
     * The rule itself lives in [ScanRules], because a scan that cannot be shown to fail is not a
     * guard. `ScanFixturesTest` runs the same function over the two forms that shipped and missed
     * thirteen of each - `padding(-8.dp)` and a negative second argument - so a pattern that
     * quietly stopped matching would fail there rather than passing here.
     */
    private fun negativePaddingLines(text: String): List<Int> = ScanRules.negativePaddingLines(text)
}
