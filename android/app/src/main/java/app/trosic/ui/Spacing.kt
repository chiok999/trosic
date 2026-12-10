package app.trosic.ui

import androidx.compose.ui.unit.dp

/**
 * The spacing and corner-radius scales, straight from the design brief.
 *
 * Section 15 says: "Grid: 4 dp base. Use only 4, 8, 12, 16, 20, 24, 32, 40 and 56" and "Radius
 * scale: 8 (small), 12 (tiles), 14 (cards), 20 (hero), 28 (floating bar), full circle (artists,
 * play buttons)" (trosic-2026-design-direction.md:261,264).
 *
 * The point is not the numbers, it is that there is one set of them. Before this there were 71
 * distinct `.dp` values across 795 literals in `ui/`, so "the gap under a rail header" was 12 dp on
 * one screen, 13 on another and 14 on a third, and no one could tell which was intended. These are
 * the only spacing values UI code should introduce from here on; the existing call sites are being
 * moved over where they are wrong, not rewritten wholesale, because a 795-literal refactor is a
 * visual regression risk with no matching benefit before the Home and player work in Phases 3-4.
 *
 * Deliberately NOT included: sizes of things. A 58 dp mini player, a 48 dp tap target, a 19 dp icon
 * and a 168 dp card are component dimensions, not steps on a spacing scale, and rounding those to
 * the grid would change what the app looks like for no reason anyone asked for. BottomChrome keeps
 * its own constants for that reason.
 */
object Spacing {
    /** 4 dp: the tightest step. Icon-to-label inside a chip. */
    val xs = 4.dp

    /** 8 dp: the common small gap. Title to subtitle. */
    val sm = 8.dp

    /** 12 dp: rail header to content, per the brief. */
    val md = 12.dp

    /** 16 dp: the reading gutter, and the page margin under 360 dp of width. */
    val lg = 16.dp

    /** 20 dp: the page side margin at normal width. */
    val xl = 20.dp

    /** 24 dp: between blocks inside a section. */
    val xxl = 24.dp

    /** 32 dp: between sections, per the brief. */
    val section = 32.dp

    /** 40 dp: a deliberate breathing gap. */
    val xl40 = 40.dp

    /** 56 dp: the largest step, above the tab bar and around hero moments. */
    val hero = 56.dp
}

/**
 * Corner radii from the brief's scale: 8 small, 12 tiles, 14 cards, 20 hero, 28 floating bar,
 * and a full circle for artists and play buttons.
 */
object Radius {
    /** 8 dp: small tiles, chips, badges. */
    val small = 8.dp

    /** 12 dp: tiles and the player cover. */
    val tile = 12.dp

    /** 14 dp: cards. */
    val card = 14.dp

    /** 20 dp: hero surfaces. */
    val hero = 20.dp

    /** 28 dp: the floating tab bar and mini player. */
    val bar = 28.dp

    /**
     * A full circle. 50 % of the short side; anything at or above half the size renders as a
     * circle under `RoundedCornerShape`, and using a large dp rather than a percentage keeps it
     * working for shapes whose size is decided by layout.
     */
    val full = 1000.dp
}
