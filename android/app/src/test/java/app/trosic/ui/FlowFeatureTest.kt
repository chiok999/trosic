package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Flow feature's geometry (\u00a710) and its responsive rules (\u00a710, \u00a717).
 *
 * The feature is the first thing on the home screen and the only place where artwork is allowed to
 * overlap. Both of those make the arithmetic worth pinning down: a stack that overlaps the text, or
 * a layout that stacks on a 360 dp phone when the document says it should not, are failures that
 * only a screenshot would catch.
 */
class FlowFeatureTest {

    // Inner width = page width - 2 * gutter. §6: gutter 18, or 16 below 360.
    private fun inner(pageWidth: Int) = pageWidth - 2 * (if (pageWidth <= 359) 16 else 18)

    // ------------------------------------------------------------------ the stack

    @Test
    fun `the cover sizes are the document's`() {
        // §10: "front 82 x 118; middle 80 x 116; back 73 x 108".
        val stack = flowCoverStack
        assertEquals(3, stack.size)
        assertEquals(73f, stack[0].widthDp, 0.01f); assertEquals(108f, stack[0].heightDp, 0.01f)
        assertEquals(80f, stack[1].widthDp, 0.01f); assertEquals(116f, stack[1].heightDp, 0.01f)
        assertEquals(82f, stack[2].widthDp, 0.01f); assertEquals(118f, stack[2].heightDp, 0.01f)
    }

    @Test
    fun `the stack is ordered back to front`() {
        // Draw order in Compose is list order, and §10 requires the front cover to end up on top.
        // So the widths must increase: back is smallest, front is largest.
        val widths = flowCoverStack.map { it.widthDp }
        assertEquals("the list must be back-to-front so the front cover draws last", widths.sorted(), widths)
    }

    @Test
    fun `rotation stays inside the document's range`() {
        // §10: "Relative angle range: approximately -5 to +5 degrees."
        for (cover in flowCoverStack) {
            assertTrue("${cover.rotationDegrees} is outside -5..+5", cover.rotationDegrees in -5f..5f)
        }
    }

    @Test
    fun `the front cover sits nearest the panel's centre`() {
        // §10: "the front cover nearest the center of the panel and the back cover nearest the
        // right edge". Insetting from the right, that means the front has the largest inset.
        val insets = flowCoverStack.map { it.rightInsetDp }
        assertEquals("right insets must increase toward the front", insets.sorted(), insets)
        assertTrue("the front cover must sit further in than the back", insets.last() > insets.first())
    }

    @Test
    fun `the covers actually overlap, front over middle over back`() {
        // §10: "the front cover must overlap the middle, and the middle the back". Measured on the
        // right-edge insets rather than assumed from the numbers looking close together.
        fun span(cover: FlowCover): ClosedFloatingPointRange<Float> {
            val right = -cover.rightInsetDp
            return (right - cover.widthDp)..right
        }
        val back = span(flowCoverStack[0])
        val middle = span(flowCoverStack[1])
        val front = span(flowCoverStack[2])
        assertTrue("front must overlap middle", front.start < middle.endInclusive)
        assertTrue("middle must overlap back", middle.start < back.endInclusive)
    }

    @Test
    fun `fewer covers drop from the back, never the front`() {
        // A single real sleeve belongs at the front cover's size. Shrinking it into the back
        // cover's size would read as a failed load rather than as a deliberate layout.
        assertEquals(flowCoverStack, flowCoversFor(3))
        assertEquals(flowCoverStack, flowCoversFor(9))
        assertEquals(listOf(flowCoverStack[2]), flowCoversFor(1))
        assertEquals(listOf(flowCoverStack[1], flowCoverStack[2]), flowCoversFor(2))
        assertEquals(emptyList<FlowCover>(), flowCoversFor(0))
        // Whatever the count, the front cover is always the largest one present.
        for (count in 1..3) {
            val front = flowCoversFor(count).last()
            assertEquals("front cover for $count", 82f, front.widthDp, 0.01f)
        }
    }

    // ------------------------------------------------------------------ responsive

    @Test
    fun `the reference width gets the document's exact artwork zone`() {
        // 390 - 36 = 354 inner; 354 - 138 text - 12 gap = 204, capped at the document's 188.
        assertEquals(354f, inner(390).toFloat(), 0.01f)
        assertEquals(188f, flowArtZone(inner(390).toFloat()), 0.01f)
        assertEquals(1f, flowCoverScale(flowArtZone(inner(390).toFloat())), 0.001f)
    }

    @Test
    fun `a 360 wide phone keeps the side by side arrangement`() {
        // The first version of this returned false here, because it compared a fixed 188 dp zone
        // against 324 dp of inner width. §17 says 360-389 keeps the same hierarchy with a reduced
        // artwork zone, so the zone has to be fluid - that is the bug this test exists for.
        val zone = flowArtZone(inner(360).toFloat())
        assertEquals(174f, zone, 0.01f)
        assertTrue("360 must stay side by side", flowFitsSideBySide(inner(360).toFloat()))
        // And the covers shrink rather than the type, per §10.
        assertTrue(flowCoverScale(zone) < 1f)
        assertTrue("the shrink must be slight", flowCoverScale(zone) > 0.9f)
    }

    @Test
    fun `a 320 wide phone stacks`() {
        // §10 names 320 as the width where the feature becomes a text band above an artwork band.
        assertFalse(flowFitsSideBySide(inner(320).toFloat()))
    }

    @Test
    fun `the arrangement flips exactly where the artwork stops fitting`() {
        // The threshold is arithmetic, so it must be monotonic and land in the band the document
        // describes (somewhere between 320 and 360).
        var previous = false
        var flipWidth = -1
        for (width in 300..430) {
            val fits = flowFitsSideBySide(inner(width).toFloat())
            if (fits && !previous) flipWidth = width
            assertFalse("fits must not go false again at $width", previous && !fits)
            previous = fits
        }
        assertTrue("the flip happens between 320 and 360, was $flipWidth", flipWidth in 321..359)
    }

    @Test
    fun `the covers never grow beyond the document's sizes`() {
        // The scale is a shrink-only factor. Growing would break the reserved text column.
        for (width in 300..500) {
            assertTrue(flowCoverScale(flowArtZone(inner(width).toFloat())) <= 1f)
        }
    }

    @Test
    fun `the reserved text column is wide enough for the two support lines`() {
        // §10 reserves ~138 for the text. The widest support line must fit at the 16 sp body size
        // without being clipped, which is why the copy is two explicit lines rather than one
        // wrapping string.
        assertEquals(138f, FLOW_TEXT_COLUMN_DP, 0.01f)
        assertEquals(listOf("Your personal", "soundtrack."), FLOW_SUPPORT_LINES)
    }

    @Test
    fun `the feature height is the document's 180`() {
        assertEquals(180f, FLOW_FEATURE_HEIGHT_DP, 0.01f)
    }
}
