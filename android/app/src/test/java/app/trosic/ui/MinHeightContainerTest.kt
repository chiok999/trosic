package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `heightIn(min = X)` is a floor. It does not cap anything, so the maximum stays whatever the
 * parent offers - and inside the screen-sized root that is the whole window.
 *
 * A child that then asks to *fill* grows to that maximum, and the container is a curtain rather
 * than a strip. That is how 1.10.20 shipped: the tab bar's button used `fillMaxSize` under a bar
 * that declared only a minimum, the bar grew to the window, its 94%-opaque background covered
 * every page, its icons floated mid-screen and it swallowed every tap. The mini player had the
 * same shape and would have done the same on the first track; the player's transport row had it in
 * five places.
 *
 * Each was invisible to the compiler and to every other test. This one walks the source and flags
 * the shape, so the next one fails in CI instead of on a phone.
 *
 * Scope, stated honestly: this reads a window after the `heightIn(min = ...)` within the same
 * modifier chain, so it catches the mini player and the transport rows. It would **not** have
 * caught the tab bar, where the `fillMaxSize` sits four composables away from the minimum that
 * let it grow - that one is checked directly in [BottomChromeHeightTest]. Two shapes, two tests;
 * neither is sufficient alone, which is why the first attempt at a guard missed the bug entirely.
 */
class MinHeightContainerTest {

    private val ui = File("src/main/java/app/trosic/ui")

    private fun sources(): List<File> =
        ui.listFiles { file -> file.extension == "kt" }?.toList().orEmpty()

    @Test
    fun `the sources are where this test expects them`() {
        assertTrue("looked in ${ui.absolutePath}", sources().size >= 10)
    }

    @Test
    fun `no fill modifier hangs under an unbounded minimum height`() {
        val floor = Regex("""\.heightIn\s*\(\s*min\s*=\s*[^,)]+\)""")
        val fill = Regex("""\.(fillMaxSize|fillMaxHeight)\s*\(\s*\)""")
        val offenders = mutableListOf<String>()

        for (file in sources()) {
            val text = file.readText()
            for (match in floor.findAll(text)) {
                // The rest of the chain: from here to the end of the statement. A `}` or `)` at
                // column-appropriate depth ends it; 400 characters is a generous proxy that stays
                // inside the same modifier chain in every call in this code base.
                val chain = text.substring(match.range.last + 1).take(400)
                if (fill.containsMatchIn(chain)) {
                    offenders += "${file.name}:${text.substring(0, match.range.first).count { it == '\n' } + 1}"
                }
            }
        }

        assertTrue(
            "a fill modifier under heightIn(min = ...) grows to the window: $offenders. " +
                "Give the container a max, or let the child size on the axis that is actually " +
                "distributed - this is the tab-bar curtain.",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `the tab bar carries a real minimum so its labels cannot be clipped`() {
        val bar = File(ui, "DesignComponents.kt").readText()
            .substringAfter("internal fun TrosicTabBar(")
            .substringBefore("private fun TabButton(")
        assertTrue(
            "the bar must still be able to grow for a large font scale",
            bar.contains("heightIn(min = BottomChrome.TabBar + safeBottom)"),
        )
    }
}
