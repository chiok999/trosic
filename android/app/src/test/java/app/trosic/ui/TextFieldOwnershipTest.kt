package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One owner for every text field's contents.
 *
 * The sign-in screen crashed the app on a pasted ARL. It kept the text in two places at once -
 * a Compose state (`var arl by remember { mutableStateOf("") }`) and the `TextFieldState` - and
 * moved the text between them with a `snapshotFlow` collector that wrote `arl` from the field's
 * own coroutine. `TextFieldState` edits are applied to the global snapshot by the field, so the
 * write landed in a state object the composition reading that value had already snapshotted, and
 * Compose throws rather than draw a value it cannot reconcile. Pasting 192 characters at once
 * hits it every time; typing slowly enough sometimes does not, which is how it survived review.
 *
 * The same mirror existed on the library search field and the search overlay. All three are the
 * same bug, so the rule is checked across the whole UI: a field may report its text outward, and
 * nothing may write back into it from outside.
 *
 * A source scan because the failure needs a real composition - the throw comes from Compose's
 * snapshot machinery, not from anything these classes do on their own.
 */
class TextFieldOwnershipTest {

    private val uiRoot = File("src/main/java/app/trosic/ui")

    private fun sources(): List<File> =
        uiRoot.listFiles { file -> file.extension == "kt" }?.toList().orEmpty()

    @Test
    fun `the ui sources are where this test expects them`() {
        assertTrue("looked in ${uiRoot.absolutePath}", sources().size >= 10)
    }

    @Test
    fun `nothing seeds a text field back from outside`() {
        // setTextAndPlaceCursorAtEnd / setTextAndPlaceCursorAtEnd from a LaunchedEffect is how the
        // mirror was implemented on the two search fields: the caller's value written into the
        // editor the user was typing in.
        val offenders = sources()
            .filter { file ->
                file.readLines().any { line ->
                    line.contains("setTextAndPlaceCursorAtEnd") && !line.trimStart().startsWith("import ")
                }
            }
            .map { it.name }

        assertTrue(
            "a text field is being written back into from outside: $offenders. " +
                "Let the field own its text and read it at the point of use.",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `the sign-in field reads its text at submit, not from a mirror`() {
        val screen = File(uiRoot, "DesignScreens.kt").readText()
        assertTrue(
            "the ARL submit button must read the field itself",
            screen.contains("onSignIn(arlState.text.toString())"),
        )
        assertTrue(
            "the login screen must not keep its own copy of the pasted ARL",
            !screen.contains("var arl by remember"),
        )
        assertTrue(
            "the ARL field must be created empty - seeding it from state is the mirror again",
            screen.contains("val arlState = rememberTextFieldState()"),
        )
    }

    @Test
    fun `no field is mirrored into composition state by a snapshotFlow collector`() {
        // A snapshotFlow may observe a LazyListState or similar - that is what it is for. What it
        // must not do is feed a `TextFieldState` back out into state the same composition reads.
        val offenders = mutableListOf<String>()
        for (file in sources()) {
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (!line.contains("snapshotFlow {")) return@forEachIndexed
                val window = lines.drop(index).take(4).joinToString("\n")
                val readsAField = window.contains(".text.toString()")
                val writesState = window.contains(".collect {") && !window.contains("onValue(") &&
                    !window.contains("onQuery(")
                if (readsAField && writesState) offenders += "${file.name}:${index + 1}"
            }
        }
        assertTrue(
            "a text field is collected back into local state at $offenders",
            offenders.isEmpty(),
        )
    }
}
