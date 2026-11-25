package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Compose's `Modifier.padding` throws `IllegalArgumentException: Padding must be non-negative`
 * while the tree is being drawn. One `-8.dp` on a track row's overflow button was enough to
 * kill the app the instant a song was tapped, and no unit test noticed until a device log was
 * finally shared. This is the cheapest guard against the same typo coming back.
 */
class NoNegativePaddingTest {

    @Test
    fun `no composable asks for negative padding`() {
        val root = File("src/main/java")
        assertFalse("missing source root ${root.absolutePath}", !root.isDirectory)

        val pattern = Regex(
            """\.padding\s*\([^)]*\(\s*-""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                pattern.findAll(file.readText()).map { match ->
                    "${file.name}:${file.readText().substring(0, match.range.first).count { it == '\n' } + 1}"
                }
            }
            .toList()

        assertFalse("negative Compose padding crashes at draw time: $offenders", offenders.isNotEmpty())
    }
}
