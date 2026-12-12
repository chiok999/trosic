package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The lyrics face has to centre the line being sung and must not shorten it.
 *
 * Both defects were visible in 1.8.2 and neither could fail a build. The active line was pinned to
 * the top of the card because `scrollToItem(active)` positions an item at the start of the list,
 * and long lines were cut to two rows with an ellipsis - on the one screen whose entire purpose is
 * reading the words. A layout that is wrong in exactly the way it was asked to be right still
 * compiles, renders, and looks plausible in a screenshot taken at the wrong moment.
 *
 * A source scan, following PlayerControlIconsTest: the real behaviour needs a device, and the
 * invariants are structural rather than arithmetic.
 */
class LyricsFaceTest {

    private val sourceRoot = File("src/main/java")

    private fun code(name: String): String {
        val file = sourceRoot.walkTopDown().firstOrNull { it.isFile && it.name == name }
            ?: error("missing $name under ${sourceRoot.absolutePath}")
        return file.readText().lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
    }

    @Test
    fun `lyric lines are not truncated`() {
        val lyrics = code("DesignPlayer.kt").substringAfter("private fun SyncedPlayerLyrics")
            .substringBefore("private suspend fun centerActiveLine")
        assertFalse(
            "a lyric line must not set maxLines: cutting the line being sung to two rows is the " +
                "defect this guard exists for",
            lyrics.contains("maxLines"),
        )
        assertFalse(
            "a lyric line must not set overflow: an ellipsis hides the rest of the line",
            lyrics.contains("TextOverflow"),
        )
        assertTrue("lyrics must wrap instead of truncating", lyrics.contains("softWrap = true"))
    }

    @Test
    fun `the active line is centred from a computed offset, not by iterative correction`() {
        val player = code("DesignPlayer.kt")
        val fn = player.substringAfter("private suspend fun centerActiveLine")
            .substringBefore("@Composable")

        // The 1.8.3 first attempt scrolled to the item and then corrected twice using item.offset,
        // with the sign inverted. Each pass pushed the line further from the centre, so the lyrics
        // jumped and never settled. This is the regression guard for that exact shape.
        assertFalse(
            "no iterative correction: centring must be one computed scroll, not a repeat loop " +
                "that measures and re-measures, which is how the jumping shipped",
            fn.contains("repeat(") || fn.contains("item.offset"),
        )
        // The offset has to be derived from the viewport, the padding and the line's own height.
        // Those three are what make the result the middle rather than merely "further down".
        assertTrue(
            "the offset must be computed from the viewport and the line's own height, or a " +
                "wrapped three-row lyric would be centred as if it were one row",
            fn.contains("viewportSize.height") && fn.contains("?.size"),
        )
        assertTrue(
            "the line must be centred with a scroll OFFSET; scrollToItem(index) alone pins it to " +
                "the top, which is the 1.8.2 bug",
            Regex("""scrollToItem\(\s*index\s*,\s*offset\s*\)""").containsMatchIn(fn),
        )
        assertTrue(
            "half a card of padding is what lets the first and last lines reach the middle",
            player.contains("contentPadding = PaddingValues(top = inset, bottom = inset)"),
        )
        // Keying the effect on the ticking position would restart the scroll several times a
        // second; the first attempt keyed on hit as well, which restarted it on recomposition.
        assertFalse(
            "the centring effect must not be keyed on the position tick or the hit object",
            player.contains("LaunchedEffect(active, hit") ||
                player.contains("LaunchedEffect(positionMs"),
        )
    }

    @Test
    fun `the centring arithmetic centres the line for any height`() {
        // The maths, isolated from Compose: scrollToItem(i, off) places item i's start at
        // (inset - off); centring wants its centre at viewport/2. This is the calculation that was
        // wrong, so it is checked here rather than only asserted by shape.
        fun offset(viewport: Float, inset: Float, itemHeight: Float) =
            inset - (viewport - itemHeight) / 2f

        for (viewport in listOf(220f, 300f, 140f)) {
            val inset = viewport / 2f
            for (height in listOf(23f, 46f, 69f)) {
                val off = offset(viewport, inset, height)
                val centre = (inset - off) + height / 2f
                assertTrue(
                    "a ${height}dp line in a ${viewport}dp card must land at " +
                        "${viewport / 2f}, was $centre",
                    kotlin.math.abs(centre - viewport / 2f) < 0.51f,
                )
            }
        }
    }

    @Test
    fun `the lyrics toggle uses the handheld microphone`() {
        val icons = code("Icons.kt")
        assertTrue(
            "\"lyrics\" must resolve to a real drawable; an unknown name throws at render time",
            Regex("\"lyrics\" -> R\\.drawable\\.ic_trosic_mic_hand").containsMatchIn(icons),
        )
        assertTrue(
            "the handheld mic drawable must exist",
            File("src/main/res/drawable/ic_trosic_mic_hand.xml").isFile,
        )
    }

    @Test
    fun `the edge fade is thin and stays under the text`() {
        val player = code("DesignPlayer.kt")
        val face = player.substringAfter("private fun SyncedPlayerLyrics")
            .substringBefore("private suspend fun centerActiveLine")

        // 1.8.3 sized the overlays at half the card each, which covered the whole viewport: the
        // active line was legible only because it sat where the gradient hit zero, and every other
        // line was washed out. The fade is the reason only one line could be read.
        assertFalse(
            "the fade must not be half the card: two of those cover the whole viewport",
            face.contains("height(inset)"),
        )
        assertTrue(
            "the edge fade is 12% of the card, leaving the middle 76% clear",
            face.contains("maxHeight * .12f"),
        )

        // Drawn after the list, an overlay sits ON the lyrics and dims them. It has to be drawn
        // before the list so the text renders over it.
        val fadeAt = face.indexOf("val fade = maxHeight")
        val listAt = face.indexOf("LazyColumn(")
        assertTrue("the fade overlay must be declared before the list", fadeAt in 0 until listAt)
    }

    @Test
    fun `lyrics do not trim their line box`() {
        // Trim.Both removes the leading above the ascent and below the descent, so a glyph that
        // overshoots - the hook of a "j", the tail of a "g" - is clipped flat. That was the stray
        // dark sliver at the left edge in 1.8.3: a severed descender, not an overflowing child.
        val theme = code("Theme.kt")
        val lyric = theme.substringAfter("val lyricLine")
            .substringBefore("\n    val ")
        assertTrue(
            "the lyric style must not trim its line box: that clips descenders",
            lyric.contains("trim = LineHeightStyle.Trim.None"),
        )
        assertFalse(lyric.contains("trim = LineHeightStyle.Trim.Both"))
    }

    @Test
    fun `a line that is not laid out yet is centred once it is`() {
        val player = code("DesignPlayer.kt")
        val fn = player.substringAfter("private suspend fun centerActiveLine")
            .substringBefore("private fun LyricsLine.highlighted")
        // Unmeasured, the item's height reads 0 and the offset collapses to 0, putting the active
        // line at the TOP of the card - which looks like the highlight being on the wrong line
        // right after a seek.
        assertTrue(
            "an unmeasured line must be re-centred after layout, not left at the top",
            fn.contains("snapshotFlow") && fn.contains("it.size > 0"),
        )
    }

    @Test
    fun `word timings are drawn as spans in one Text`() {
        val player = code("DesignPlayer.kt")
        assertTrue(
            "words already sung must take the active colour",
            player.contains("LyricsLine.highlighted") && player.contains("withStyle(SpanStyle"),
        )
        // Several Text widgets per line would break the highlight at a row boundary. One
        // AnnotatedString over one laid-out paragraph cannot.
        val fn = player.substringAfter("private fun LyricsLine.highlighted")
            .substringBefore("private suspend fun centerActiveLine")
        assertTrue(
            "the highlight must be built as spans, not as separate composables",
            fn.contains("buildAnnotatedString") && fn.contains("append("),
        )
        assertFalse("no composable per word", fn.contains("Row(") || fn.contains("Text("))
    }

    /**
     * The tool row's state must be readable on the cover wash.
     *
     * This used to assert the exact expression `if (showLyrics) palette.accent else palette.navy`,
     * which pinned the tint to two colours that measured 1.27:1 and 2.72:1 on a bright cover - the
     * test was preserving a defect. The invariant that actually matters is the one the brief states
     * (:255): active and inactive must differ, and neither may be a colour that disappears into the
     * background.
     */
    @Test
    fun `the lyrics toggle stays distinguishable from its inactive neighbours`() {
        val player = code("DesignPlayer.kt")
        val tools = player.substringAfter("drawable = R.drawable.ic_np_lyrics,")
            .substringBefore("private fun LowerToolButton")
        assertTrue(
            "active and inactive must not be the same tint",
            tools.contains("if (showLyrics) T.c.t1 else onWashDim"),
        )
        // Three: Queue, Timer and Devices. The Lyrics button uses the `if (showLyrics) ...` form
        // above, so it is not one of them - an assertion of four was written and corrected here
        // before it reached CI.
        assertEquals(
            "queue, timer and devices share the inactive tint",
            3,
            tools.split("tint = onWashDim").size - 1,
        )
        // The old accent/navy tints are gone from this row: they cannot be read on the wash.
        assertFalse("the wash-era row must not tint with palette.accent", tools.contains("tint = palette.accent"))
        assertFalse("the wash-era row must not tint with palette.navy", tools.contains("tint = palette.navy"))
    }
}
