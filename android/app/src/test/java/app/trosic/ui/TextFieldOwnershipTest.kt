package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One owner for every text field's contents.
 *
 * The sign-in screen crashed the app on a pasted ARL. It kept the text in two places at once and
 * moved it between them with a `snapshotFlow` collector that wrote the remembered string from the
 * field's own coroutine. `TextFieldState` edits are applied to the global snapshot by the field,
 * so the write landed in a state object the composition reading that value had already
 * snapshotted, and Compose throws rather than draw a value it cannot reconcile. Pasting 192
 * characters at once hits it every time.
 *
 * This file is the second attempt at a guard. The first one passed the library filter field while
 * that field still seeded itself from the caller - it exempted any collector that called
 * `onValue(` or `onQuery(`, which is exactly the shape of an outward report *and* of the
 * remaining mirror. Two things follow, and both are checked below:
 *
 *  - a field may be created **empty**; a `rememberTextFieldState(x)` is a seed, and a seed is
 *    what lets an outside value overwrite what the user is typing,
 *  - reporting outward is allowed, and that is the only thing a collector next to a field may do.
 *
 * It also checks the negative-padding rule the repo already has a test for: that test's pattern
 * requires a `(` before the minus, so `Modifier.padding(-4.dp)` never matched it and thirteen of
 * them - added during the UI remediation, in draw paths on every signed-in screen - shipped.
 * Padding is the one modifier that throws at draw time on a negative value, which is the exact
 * failure being chased here.
 */
class TextFieldOwnershipTest {

    private val uiRoot = File("src/main/java/app/trosic/ui")
    private val mainRoot = File("src/main/java")

    private fun sources(): List<File> =
        uiRoot.listFiles { file -> file.extension == "kt" }?.toList().orEmpty()

    @Test
    fun `the ui sources are where this test expects them`() {
        assertTrue("looked in ${uiRoot.absolutePath}", sources().size >= 10)
    }

    @Test
    fun `no text field is seeded from outside state`() {
        // Empty creation only. A seed means the caller's value is an input to the editor, so the
        // field and the caller both own the text - the crash, and the fight while typing.
        val pattern = Regex("""rememberTextFieldState\s*\(\s*[^)\s]""")
        val offenders = sources().flatMap { file ->
            pattern.findAll(file.readText()).map { match ->
                val line = file.readText().substring(0, match.range.first).count { it == '\n' } + 1
                "${file.name}:$line"
            }
        }.toList()

        assertTrue(
            "a text field is being created from an outside value at $offenders. " +
                "Create it empty and read it at the point of use.",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `a field is never written back into`() {
        val writers = listOf("setTextAndPlaceCursorAtEnd", "setTextAndPlaceCursorBefore")
        val offenders = sources().filter { file ->
            file.readLines().any { line ->
                writers.any { it in line } && !line.trimStart().startsWith("import ")
            }
        }.map { it.name }

        assertTrue(
            "a text field is being written back into from outside: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `the sign-in field reads its text at submit, not from a mirror`() {
        val screen = File(uiRoot, "TrosicLandingScreen.kt").readText()
        assertTrue(
            "the ARL submit button must read the field itself",
            screen.contains("val cookies = arlState.text.toString()") && screen.contains("onSignIn(cookies)"),
        )
        assertTrue(
            "the login screen must not keep its own copy of the pasted ARL",
            !screen.contains("var arl by remember"),
        )
        assertTrue(
            "the ARL field must be created empty",
            screen.contains("val arlState = rememberTextFieldState()"),
        )
    }

    @Test
    fun `a collector beside a field only reports outward`() {
        // The permitted shape: snapshotFlow observes the field's text, and the collector forwards
        // it to the caller as a plain String. Forbidden: the collector writes a remembered
        // mutable state (`x = `) or calls into the field.
        val offenders = mutableListOf<String>()
        for (file in sources()) {
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (!line.contains("snapshotFlow {")) return@forEachIndexed
                val window = lines.drop(index).take(4).joinToString("\n")
                if (!window.contains(".text.toString()")) return@forEachIndexed
                val collector = window.lines().firstOrNull { ".collect" in it }.orEmpty()
                val writesLocalState = Regex("""collect\s*\{\s*\w+\s*=""").containsMatchIn(collector)
                if (writesLocalState) offenders += "${file.name}:${index + 1}"
            }
        }
        assertTrue(
            "a text field's text is collected back into local state at $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `no composable asks for negative padding`() {
        // Kept here as well as in NoNegativePaddingTest because that test's pattern cannot match
        // the common `padding(-4.dp)` form. Both must pass; this one matches the real shape.
        val pattern = Regex("""\.padding\s*\(\s*-\d""")
        val offenders = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                pattern.findAll(file.readText()).map { match ->
                    "${file.name}:${file.readText().substring(0, match.range.first).count { it == '\n' } + 1}"
                }
            }
            .toList()

        assertTrue(
            "negative Compose padding throws at draw time: $offenders",
            offenders.isEmpty(),
        )
    }
}
