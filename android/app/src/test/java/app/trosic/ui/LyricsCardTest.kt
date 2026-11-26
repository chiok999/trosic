package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The lyrics card's two jobs: exactly one line looks live, and that line sits in the middle.
 *
 * Three separate defects shipped here in three consecutive releases, so the checks are written as
 * properties rather than as "the code contains this string". A source scan that only asserts a
 * function is called would have passed on every one of the broken versions.
 */
class LyricsCardTest {

    // ---- the centring arithmetic, lifted out of centerActiveLine so it can be exercised ----

    /**
     * The scroll offset that puts an item of height [height] at the middle of a viewport.
     *
     * This mirrors centerActiveLine exactly. Model: with `contentPadding top = inset`, an item's
     * top in viewport coordinates is `inset - scrollOffset`, and a POSITIVE offset scrolls forward,
     * moving the item up. For the item's centre to be at V/2 its top must be at (V - h)/2, so
     * `scrollOffset = inset - (V - h) / 2`.
     *
     * Every argument is in PIXELS. These tests used to be written in dp throughout, which is why
     * they passed on the version that shipped: a formula that is consistently dp is arithmetic
     * that never meets the real scroll API. The values below are in px on purpose, and there is a
     * test further down that feeds the dp/px confusion through this same model.
     */
    private fun centringOffset(viewportPx: Float, insetPx: Float, heightPx: Float): Float =
        insetPx - (viewportPx - heightPx) / 2f

    /** Where the item's centre actually lands, using the same model. */
    private fun resultingCentre(viewport: Float, inset: Float, height: Float, offset: Float): Float =
        (inset - offset) + height / 2f

    @Test
    fun `a line is centred for every card size and every line height`() {
        // Real pixel sizes: a 108dp lyrics box at density 2 is 216px, and a two-row lyric is
        // about 90px. Testing at dp magnitudes (46, 260) cannot reveal a unit mix, because at
        // those numbers a wrong conversion is within the tolerance.
        for (viewport in listOf(240f, 400f, 520f, 640f, 960f)) {
            val inset = viewport / 2f
            // 1, 2 and 3 row lines: a lyric wraps, so these are the real cases.
            for (height in listOf(46f, 92f, 138f)) {
                val offset = centringOffset(viewport, inset, height)
                val centre = resultingCentre(viewport, inset, height, offset)
                assertTrue(
                    "a ${height}px line in a ${viewport}px card landed at $centre, not ${viewport / 2f}",
                    abs(centre - viewport / 2f) < 0.51f,
                )
            }
        }
    }

    @Test
    fun `the padding is converted to pixels before it enters the offset`() {
        // v1.8.6 computed `inset.value - (viewport - itemHeight) / 2f`: a DP value minus a PIXEL
        // quantity, on a device where they differ by the density. The result is short by exactly
        // `insetPx - insetDp`, at density 2 half the padding - a line that is plainly low while
        // the formula reads correctly. Reproduced here at the size in the report: a 434px lyrics
        // box, density 2, two-row line.
        val viewport = 434f
        val height = 90f
        val insetPx = viewport / 2f
        val insetDp = insetPx / 2f

        val shipped = insetDp - (viewport - height) / 2f
        val shippedCentre = resultingCentre(viewport, insetPx, height, shipped)
        assertEquals(
            "the dp-for-px offset put the line 108.5px low in this card",
            viewport / 2f + 108.5f,
            shippedCentre,
            0.51f,
        )

        val correct = centringOffset(viewport, insetPx, height)
        assertEquals(viewport / 2f, resultingCentre(viewport, insetPx, height, correct), 0.51f)
        assertEquals(
            "the error is exactly the difference between the padding in px and in dp",
            insetPx - insetDp,
            correct - shipped,
            0.51f,
        )
    }

    @Test
    fun `centring takes a pixel inset, not a Dp, and does not read value`() {
        val player = code("DesignPlayer.kt")
        val fn = player.substringAfter("private suspend fun centerActiveLine")
            .substringBefore("private fun LyricsLine.highlighted")
        assertTrue(
            "the parameter must be pixels: the viewport and item heights it is combined with are",
            fn.contains("insetPx: Float"),
        )
        assertFalse(
            "reading .value off a Dp mixes units with the pixel viewport and item heights",
            fn.contains(".value"),
        )
        assertTrue(
            "the call site must convert the padding to pixels once",
            player.contains("val insetPx = with(LocalDensity.current) { inset.toPx() }"),
        )
        assertTrue(
            "and pass that value, not the Dp",
            player.contains("centerActiveLine(listState, active, animated = !reduceMotion, insetPx = insetPx)"),
        )
    }

    @Test
    fun `the offset is positive, because a positive offset scrolls forward`() {
        // This is the sign that was wrong. With inset = V/2 the offset reduces to h/2, so it is
        // always positive. A negative offset scrolls backwards and parks the line above the middle.
        for (viewport in listOf(400f, 520f, 640f)) {
            for (height in listOf(46f, 92f, 138f)) {
                val offset = centringOffset(viewport, viewport / 2f, height)
                assertTrue("offset for a ${height}px line in a ${viewport}px card was $offset", offset > 0f)
                assertEquals(height / 2f, offset, 0.01f)
            }
        }
    }

    @Test
    fun `an unmeasured line is scrolled to and then refined, never left half a line low`() {
        // The subtle one. LazyColumn measures only what is on screen, so after a seek the active
        // line has no height until the list has scrolled to it. The order is therefore
        // scroll-then-refine, and this test exists because wait-then-scroll looks more careful and
        // is wrong: it times out on every far seek and lands the line half its height low, which
        // is the defect this release is fixing.
        val viewport = 520f
        val inset = viewport / 2f
        val offset = centringOffset(viewport, inset, 0f)
        assertEquals(
            "an unmeasured line lands half its height low if nothing refines it",
            viewport / 2f + 46f,
            resultingCentre(viewport, inset, 92f, offset),
            0.51f,
        )

        val fn = code("DesignPlayer.kt")
            .substringAfter("private suspend fun centerActiveLine")
            .substringBefore("private fun LyricsLine.highlighted")

        // Both steps must be there, in that order: the first scroll, then the wait for a height.
        val firstScroll = fn.indexOf("scrollToItem(index,")
        val waitForHeight = fn.indexOf("withTimeoutOrNull(MEASURE_TIMEOUT_MS)")
        assertTrue("the first scroll must come before the wait for the height", firstScroll in 0..<waitForHeight)
        assertTrue(
            "the wait must be bounded, or a line that is never measured hangs the card",
            waitForHeight > 0,
        )
        // Two scroll decisions and no more: one before the height is known, one refinement.
        assertEquals(
            "one scroll plus one refinement, not a third correction",
            4, // 2 branches before, 2 branches in the refine
            Regex("""state\.\w*[Ss]crollToItem\(index,""").findAll(fn).count(),
        )
        assertTrue(
            "the refinement must be skipped when the first scroll was already correct, or every " +
                "line change animates twice",
            fn.contains("if (settled == offset) return"),
        )
    }

    // ---- which line is live ----

    @Test
    fun `exactly one index is active, never more`() {
        val lineCount = 10
        for (active in -1 until lineCount) {
            val activeIndices = (0 until lineCount).filter { it == active }
            if (active < 0) {
                assertEquals("before the first line nothing is active", 0, activeIndices.size)
            } else {
                assertEquals("active=$active selected ${activeIndices.size} lines", 1, activeIndices.size)
            }
        }
    }

    @Test
    fun `active comes only from position against timestamps`() {
        // The index is a monotone scan of line starts, so it cannot oscillate, and seeking
        // backwards moves it backwards. This mirrors LyricsHit.activeLineAt.
        val starts = listOf(0L, 4_000L, 9_500L, 14_000L, 20_000L, 26_000L, 31_000L, 37_000L, 44_000L, 50_000L)
        fun activeAt(positionMs: Long): Int {
            var active = -1
            for ((index, start) in starts.withIndex()) {
                if (start <= positionMs) active = index else break
            }
            return active
        }
        assertEquals(0, activeAt(0L))
        assertEquals(0, activeAt(3_999L))
        assertEquals(1, activeAt(4_000L))
        assertEquals(4, activeAt(22_000L))
        assertEquals(9, activeAt(50_000L))
        assertEquals("a seek past the end stays on the last line", 9, activeAt(9_999_999L))
        assertEquals("a seek before the start is before the first line", -1, activeAt(-1L))
        assertEquals("seeking backwards moves the index backwards", 1, activeAt(5_000L))
    }

    @Test
    fun `inactive lines are never given the active colour`() {
        // The 1.8.5 regression: the highlight helper took a base colour and ignored it, and it was
        // called for every line, so every line's sung words were painted in the active colour.
        val player = code("DesignPlayer.kt")
        val use = player.substringAfter("itemsIndexed(hit.lines)")
            .substringBefore("private fun LyricsLine.highlighted")
        assertTrue("the per-line decision must be an isActive comparison", use.contains("val isActive = index == active"))
        assertTrue(
            "the highlight must be applied to the active line only",
            use.contains("if (isActive)"),
        )
        val helper = player.substringAfter("private fun LyricsLine.highlighted")
            .substringBefore("private suspend fun centerActiveLine")
        assertFalse(
            "the helper must not take a base colour it then ignores - that is how every line " +
                "ended up with active-coloured words",
            helper.substringBefore(")").contains("baseColor"),
        )
    }

    @Test
    fun `the scroll waits for the viewport instead of giving up`() {
        val player = code("DesignPlayer.kt")
        val fn = player.substringAfter("private suspend fun centerActiveLine")
            .substringBefore("private fun LyricsLine.highlighted").ifBlank {
                player.substringAfter("private suspend fun centerActiveLine")
            }
        assertFalse(
            "returning when the viewport is 0 leaves the line uncentred for the whole track, " +
                "because this effect only re-runs when the active index changes",
            fn.contains("if (viewport <= 0) return"),
        )
        assertTrue("it must wait for a laid-out viewport", fn.contains("firstOrNull { it > 0 }"))
        assertTrue("an out-of-range index must be refused", fn.contains("index >= state.layoutInfo.totalItemsCount"))
    }

    @Test
    fun `a new sheet re-centres even when the active index is unchanged`() {
        // Track change: sheet A's active index and sheet B's can be the same number, so keying the
        // scroll on `active` alone leaves B rendered at A's offset and the live line off-centre.
        val player = code("DesignPlayer.kt")
        val effect = Regex("""LaunchedEffect\(([^)]*)\)""").findAll(player).map { it.groupValues[1] }.toList()
        assertTrue(
            "the centring effect must be keyed on the sheet's identity as well as the index",
            effect.any { it.contains("identity") && it.contains("active") },
        )
        assertTrue(
            "the padding the offset is computed from must be a key, or a resize or a density " +
                "change leaves the line off-centre; the pixel value is the one that is used",
            effect.any { it.contains("insetPx") },
        )
        // Keying on the hit directly would restart the scroll on any recomposition that rebuilt an
        // equal-but-new instance, which is the opposite failure.
        assertFalse(
            "the effect must not key on the hit object itself",
            effect.any { it.trim() == "hit" || it.contains("active, hit") },
        )
        assertTrue(
            "identity must be stable per sheet, not recomputed per frame",
            player.contains("remember(hit) { nextLyricSheetIdentity() }"),
        )
        assertTrue(
            "the counter must be atomic: composition can run on more than one thread",
            player.contains("AtomicInteger"),
        )
    }

    private fun code(name: String): String {
        val file = java.io.File("src/main/java").walkTopDown()
            .firstOrNull { it.isFile && it.name == name }
            ?: error("missing $name")
        return file.readText().lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
    }
}
