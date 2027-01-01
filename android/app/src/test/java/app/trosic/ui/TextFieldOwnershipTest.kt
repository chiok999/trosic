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
 *  - a field is created **once**; `rememberTextFieldState()` starts it empty, and the two
 *    search fields - plus the playlist rename editor - may pass `initialText =` to seed it
 *    once, at creation, from the value it was opened with (the caller's query, the current
 *    playlist title).
 *    `remember` applies a seed exactly once, at creation, so it cannot overwrite typing -
 *    what overwrites typing is re-creating the field or writing into it afterwards, and both
 *    stay forbidden below,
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
    fun `text fields are created empty, or seeded once from the caller query`() {
        // `remember` applies an initial value exactly once, when the field state is created, so
        // seeding cannot overwrite typing - that takes re-creation or a write-back, both pinned
        // elsewhere in this file. The two search fields seed from the caller's current query so
        // a recreated field (reopen, rotation) shows the text that is actually filtering instead
        // of an empty box over stale results. The playlist and folder rename editors seed the
        // same way, once, from the title or name they were opened with - an editor that opens
        // empty would force a retype of the whole name. Any further seeded field is a new outside input to an
        // editor and has to argue its way in here, with the count below.
        val pattern = Regex("""rememberTextFieldState\s*\(([^)]*)\)""")
        val seeded = mutableListOf<String>()
        for (file in sources()) {
            val text = file.readText()
            for (match in pattern.findAll(text)) {
                val arg = match.groupValues[1].trim()
                if (arg.isEmpty()) continue
                val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                seeded += "${file.name}:$line = rememberTextFieldState($arg)"
            }
        }

        assertTrue(
            "expected exactly the two search fields and the playlist and folder rename " +
                "editors seeded once via initialText, found $seeded. Create fields empty, or " +
                "seed only via initialText at creation.",
            seeded.size == 4 && seeded.all { it.contains("initialText =") },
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
