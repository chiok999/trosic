package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The bottom chrome must be a strip, not a curtain.
 *
 * `heightIn(min = X)` sets a floor and leaves the maximum to whatever the parent offers - which,
 * inside the screen-sized root Box, is the whole window. A child that asks to *fill* then grows to
 * that maximum. That is exactly how the tab bar became a 94%-opaque rectangle over every page,
 * with its icons floating mid-screen and every tap below it swallowed, and it shipped in 1.10.20.
 *
 * The same trap was live one place over: `TrosicMiniPlayer` had the identical shape, so the first
 * track that played would have painted a full-page card. It was never seen because nothing was
 * playing while the tab bar was blocking the screen.
 *
 * A source scan, because the failure needs a real measure pass. What it checks is the rule the two
 * bugs share: inside the bottom chrome, the axis that is not distributed by `weight` must be a
 * `heightIn` with a maximum, or a height - never an unbounded `fillMaxSize` under a bare minimum.
 */
class BottomChromeHeightTest {

    private val components = File("src/main/java/app/trosic/ui/DesignComponents.kt")

    private fun source(): String {
        assertTrue("missing ${components.absolutePath}", components.isFile)
        return components.readText()
    }

    @Test
    fun `no tab button asks to fill its parent's height`() {
        val text = source()
        val tabButton = text.substringAfter("private fun TabButton(")
            .substringBefore("@Composable\ninternal fun TrosicMiniPlayer")
        assertTrue("could not find TabButton", tabButton.isNotBlank())

        assertTrue(
            "a tab button must size its width and let the bar's minimum give it height; " +
                "fillMaxSize here grows it to the window and blacks out the app",
            !tabButton.contains("fillMaxSize()") && !tabButton.contains("fillMaxHeight()"),
        )
        assertTrue(
            "the tab button must be full-width, or the four tabs collapse to their content",
            tabButton.contains("fillMaxWidth()"),
        )
    }

    @Test
    fun `the mini player is capped, not only floored`() {
        val text = source()
        // From the DECLARATION, not the first mention - the floating wrapper calls this
        // composable, so substringAfter caught the call site and ran on to the next function.
        val mini = text.substringAfter("\ninternal fun TrosicMiniPlayer(")
            .substringBefore("\ninternal fun TrosicChip(")
        assertTrue("could not find TrosicMiniPlayer", mini.isNotBlank())
        assertTrue(
            "the slice must start at the composable's own body, or it measures the wrong code",
            mini.contains("val animatedProgress by animateFloatAsState"),
        )

        // A floor alone is the bug: the row inside fills and the card covers the page.
        val floored = Regex("""heightIn\s*\(\s*min\s*=\s*BottomChrome\.MiniPlayer\s*\)""")
        assertTrue(
            "TrosicMiniPlayer's height must carry a max; heightIn(min = ...) alone lets the row " +
                "inside fill the screen as soon as a track plays",
            !floored.containsMatchIn(mini),
        )
        assertTrue(
            "expected a bounded heightIn on the mini player",
            Regex("""heightIn\s*\(\s*min\s*=\s*BottomChrome\.MiniPlayer\s*,[^)]*max\s*=""")
                .containsMatchIn(mini),
        )
    }

    @Test
    fun `the floating wrapper also caps its height`() {
        val text = source()
        val wrapper = text.substringAfter("\ninternal fun BoxScope.TrosicFloatingMiniPlayer(")
            .substringBefore("\ninternal fun TrosicChip(")
        assertTrue("could not find TrosicFloatingMiniPlayer", wrapper.isNotBlank())
        assertTrue(
            "the wrapper is the parent that hands down the maximum; a bare floor here lets the " +
                "mini player inside grow to the window",
            !Regex("""heightIn\s*\(\s*min\s*=\s*BottomChrome\.MiniPlayer\s*\)""")
                .containsMatchIn(wrapper),
        )
    }

    @Test
    fun `the tab bar itself declares a minimum and never a maximum height`() {
        val text = source()
        val bar = text.substringAfter("internal fun TrosicTabBar(")
            .substringBefore("private fun TabButton(")
        assertTrue("could not find TrosicTabBar", bar.isNotBlank())

        // The bar must be able to grow for a large font scale. A hard height would clip the
        // labels, which is the bug the heightIn change was fixing in the first place.
        assertTrue(
            "the tab bar must use heightIn, not a fixed height, so labels are not clipped",
            bar.contains("heightIn(min = BottomChrome.TabBar + safeBottom)"),
        )
    }
}
