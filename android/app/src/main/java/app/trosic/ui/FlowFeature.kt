package app.trosic.ui

/**
 * The Flow feature's geometry, from the approved handoff (\u00a710).
 *
 * Everything here is a pure function so it can be asserted on the JVM. The feature is the first
 * thing on the home screen and it is the one place where three pieces of artwork are deliberately
 * allowed to overlap - which means the geometry is exactly where a bug would be invisible until
 * it was a screenshot.
 */

/** The feature's height at the reference width. \u00a710. */
internal const val FLOW_FEATURE_HEIGHT_DP = 180f

/** The text column's reserved width. \u00a710: "Reserve approximately 138 pixels". */
internal const val FLOW_TEXT_COLUMN_DP = 138f

/** The artwork zone's width. \u00a710: "around 188 pixels wide at reference size". */
internal const val FLOW_ART_ZONE_DP = 188f

/** The violet play control's visible diameter. \u00a710. */
internal const val FLOW_PLAY_DISC_DP = 42f

/**
 * One cover in the stack.
 *
 * [widthDp]/[heightDp] are the sizes the handoff gives - front 82x118, middle 80x116, back 73x108.
 * [rotationDegrees] is within the "-5 to +5" the document allows. [rightInsetDp] places the cover's
 * right edge from the feature's right edge; the front cover is furthest from it, which is what puts
 * the front cover nearest the centre of the panel, per \u00a710.
 */
internal data class FlowCover(
    val widthDp: Float,
    val heightDp: Float,
    val rotationDegrees: Float,
    val rightInsetDp: Float,
)

/**
 * The cover stack.
 *
 * "The front cover must overlap the middle, and the middle the back" ( \u00a710 ) - so the list is
 * ordered back-to-front, which is also draw order in Compose: the last item is drawn last and
 * therefore on top.
 *
 * A flat 2D arrangement with rotation, not perspective. The document says "A flat 2D arrangement is
 * preferable to broken perspective", and rotation is the part that can be reproduced exactly.
 *
 * The rotations intentionally differ and are not mirrored: -3 / +2 / -5 reads as three records
 * stacked by hand. A symmetric -5 / 0 / +5 fan was the *earlier hero's* idea and it made the group
 * look like a logo rather than like a pile of sleeves.
 */
internal val flowCoverStack: List<FlowCover> = listOf(
    // back
    FlowCover(widthDp = 73f, heightDp = 108f, rotationDegrees = -5f, rightInsetDp = 6f),
    // middle
    FlowCover(widthDp = 80f, heightDp = 116f, rotationDegrees = 2f, rightInsetDp = 42f),
    // front
    FlowCover(widthDp = 82f, heightDp = 118f, rotationDegrees = -3f, rightInsetDp = 78f),
)

/**
 * How many covers the feature can actually show.
 *
 * The stack is defined for three. With fewer real covers the feature keeps the *large* covers and
 * drops from the back - a single real sleeve shown at the front cover's size looks deliberate,
 * whereas a single sleeve shrunk into the back cover's size looks like a failed load.
 *
 * Returns the last `count` entries, preserving back-to-front order.
 */
internal fun flowCoversFor(count: Int): List<FlowCover> = when {
    count <= 0 -> emptyList()
    count >= flowCoverStack.size -> flowCoverStack
    else -> flowCoverStack.takeLast(count)
}

/**
 * The artwork zone's width for a given inner width.
 *
 * \u00a710 gives 188 dp at the reference and \u00a717 says 360-389 wide keeps "the same overall
 * hierarchy; fluid columns and reduced artwork zone". So the zone is not a constant: it is what is
 * left after the text column and a 12 dp separation, capped at the reference's 188.
 *
 * At 390 (inner 354) this is 188 - the reference exactly.
 * At 360 (inner 324) this is 174, which is the "slightly reduce cover dimensions" the document asks
 * for at that width.
 */
internal fun flowArtZone(innerWidthDp: Float): Float =
    minOf(FLOW_ART_ZONE_DP, innerWidthDp - FLOW_TEXT_COLUMN_DP - FLOW_TEXT_GAP_DP)

/** The separation between the text column and the artwork. */
internal const val FLOW_TEXT_GAP_DP = 12f

/**
 * The smallest artwork zone that can still contain the front cover.
 *
 * The front cover sits 78 dp from the right edge and is 82 dp wide, so the zone has to be at least
 * 160 dp or the arrangement runs off its own left edge. Below that the document's stacked layout is
 * the honest answer rather than three covers crammed into a strip.
 */
internal const val FLOW_ART_ZONE_MIN_DP = 160f

/**
 * Whether the feature is wide enough for the side-by-side arrangement.
 *
 * Arithmetic, not a guessed breakpoint: the artwork zone has to still be usable. At 390 (inner 354)
 * it is 188 and at 360 (inner 324) it is 174 - both side by side. At 320 (inner 288) it would be
 * 138, under the 160 the stack needs, so the layout stacks - which is exactly the width \u00a710
 * names for the stacked layout.
 */
internal fun flowFitsSideBySide(innerWidthDp: Float): Boolean =
    flowArtZone(innerWidthDp) >= FLOW_ART_ZONE_MIN_DP

/**
 * How much to scale the cover stack for a given artwork zone.
 *
 * Capped at 1: the covers never grow beyond the sizes the handoff gives, they only shrink. This is
 * the "slightly reduce cover dimensions" rule, expressed so it cannot be forgotten - the text size
 * is deliberately not part of it, because the document says to reduce the covers instead.
 */
internal fun flowCoverScale(artZoneDp: Float): Float =
    (artZoneDp / FLOW_ART_ZONE_DP).coerceIn(0f, 1f)

/**
 * The two lines of supporting copy, as the handoff writes them.
 *
 * "Keep the Flow subtitle on two intentional lines at the reference width: `Your personal` /
 * `soundtrack.`" - so these are two explicit lines rather than one string allowed to wrap wherever
 * it likes. A single string would break as "Your personal soundtrack." on a wide card and as
 * "Your" / "personal" / "soundtrack." on a narrow one.
 */
internal val FLOW_SUPPORT_LINES = listOf("Your personal", "soundtrack.")
