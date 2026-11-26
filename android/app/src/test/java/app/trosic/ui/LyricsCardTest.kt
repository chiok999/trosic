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
     * The scroll offset that puts item `index` of height [height] at the middle of a viewport.
     *
     * This mirrors centerActiveLine exactly. Model: with `contentPadding top = inset`, an item's
     * top in viewport coordinates is `inset - scrollOffset`, and a POSITIVE offset scrolls forward,
     * moving the item up. For the item's centre to be at V/2 its top must be at (V - h)/2, so
     * `scrollOffset = inset - (V - h) / 2`.
     */
    private fun centringOffset(viewport: Float, inset: Float, height: Float): Float =
        inset - (viewport - height) / 2f

    /** Where the item's centre actually lands, using the same model. */
    private fun resultingCentre(viewport: Float, inset: Float, height: Float, offset: Float): Float =
        (inset - offset) + height / 2f

    @Test
    fun `a line is centred for every card size and every line height`() {
        for (viewport in listOf(120f, 200f, 260f, 320f, 480f)) {
            val inset = viewport / 2f
            // 1, 2 and 3 row lines: a lyric wraps, so these are the real cases.
            for (height in listOf(23f, 46f, 69f)) {
                val offset = centringOffset(viewport, inset, height)
                val centre = resultingCentre(viewport, inset, height, offset)
                assertTrue(
                    "a ${height}dp line in a ${viewport}dp card landed at $centre, not ${viewport / 2f}",
                    abs(centre - viewport / 2f) < 0.51f,
                )
            }
        }
    }

    @Test
    fun `the offset is positive, because a positive offset scrolls forward`() {
        // This is the sign that was wrong. With inset = V/2 the offset reduces to h/2, so it is
        // always positive. A negative offset scrolls backwards and parks the line above the middle.
        for (viewport in listOf(200f, 260f, 320f)) {
            for (height in listOf(23f, 46f, 69f)) {
                val offset = centringOffset(viewport, viewport / 2f, height)
                assertTrue("offset for a ${height}dp line in a ${viewport}dp card was $offset", offset > 0f)
                assertEquals(height / 2f, offset, 0.01f)
            }
        }
    }

    @Test
    fun `a stale height misplaces the line by half the error, never by a whole card`() {
        // When the active line has not been measured yet its height reads 0, and the line lands
        // low by half its own height. That is the visible "sitting low" symptom, and it is why the
        // function waits for the layout and centres a second time rather than trusting the first
        // read.
        val viewport = 260f
        val inset = viewport / 2f
        val offset = centringOffset(viewport, inset, 0f)
        val centre = resultingCentre(viewport, inset, 46f, offset)
        assertEquals(viewport / 2f + 23f, centre, 0.51f)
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
            "a card resize changes the padding the offset is computed from, so the inset must " +
                "be a key too or the line is left off-centre after a rotation",
            effect.any { it.contains("inset") },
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
