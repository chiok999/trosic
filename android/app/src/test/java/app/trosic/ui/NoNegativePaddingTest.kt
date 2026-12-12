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

    /** Line numbers of `.padding(...)` calls whose own arguments contain a negative number. */
    private fun negativePaddingLines(text: String): List<Int> {
        val hits = mutableListOf<Int>()
        val call = Regex("""\.padding\s*\(""")
        val negative = Regex("""(?<![\w.])-\d""")
        for (match in call.findAll(text)) {
            var index = match.range.last + 1
            var depth = 1
            while (index < text.length && depth > 0) {
                when (text[index]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                index++
            }
            val arguments = text.substring(match.range.last + 1, index)
            if (negative.containsMatchIn(arguments)) {
                hits += text.substring(0, match.range.first).count { it == '\n' } + 1
            }
        }
        return hits
    }
}
