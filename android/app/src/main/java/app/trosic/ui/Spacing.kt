package app.trosic.ui

import androidx.compose.ui.unit.dp

/**
 * The spacing and corner-radius scales.
 *
 * The supplied deezer.com measurement specifies a 2 px spacing base. This mobile scale expresses
 * that as 2 dp increments, retaining semantic names for the common steps and exact-value aliases
 * for existing gaps so migration does not silently alter layout. The older handoff's 4 dp grid is
 * therefore treated as a subset, not as the spacing base. Its radius scale was superseded in DZ2 by
 * the measured deezer.com set (3 / 9 / 12 / 16 / 20 / pill); see [Radius].
 *
 * Phase 2 migrates spacing arguments to these exact-value tokens without changing their dp values.
 * Remaining odd literals are intentionally left for individually reviewed follow-up; no whole-page
 * rounding is performed. The scale makes the source of a gap explicit while preserving measured
 * geometry.
 *
 * Deliberately NOT included: sizes of things. A 58 dp mini player, a 48 dp tap target, a 19 dp icon
 * and a 168 dp card are component dimensions, not steps on a spacing scale, and rounding those to
 * the grid would change what the app looks like for no reason anyone asked for. BottomChrome keeps
 * its own constants for that reason.
 */
object Spacing {
    /** The measured deezer.com spacing base: 2 dp in the mobile token system. */
    val base = 2.dp

    /** 2 dp multiples for exact, no-layout-change migration of existing screen gutters and gaps. */
    val step6 = 6.dp
    val step10 = 10.dp
    val step14 = 14.dp
    val step18 = 18.dp
    val step22 = 22.dp
    val step26 = 26.dp
    val step28 = 28.dp
    val step30 = 30.dp
    val step34 = 34.dp
    val step36 = 36.dp
    val step38 = 38.dp
    val step42 = 42.dp
    val step44 = 44.dp
    val step46 = 46.dp
    val step48 = 48.dp
    val step50 = 50.dp
    val step52 = 52.dp
    val step54 = 54.dp

    /** 4 dp: the tightest named control step. Icon-to-label inside a chip. */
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
 * Compatibility aliases for the original handoff's radii. New UI should use the measured
 * [Radius] family below; these names remain only for any legacy references.
 */
/**
 * The home screen's spacing, straight from the approved handoff (§6).
 *
 * Kept as semantic aliases for Home-specific geometry from the approved handoff. Their 18 and
 * 14 dp values now also align to the measured 2 dp base; the named roles preserve provenance and
 * avoid scattering page-specific constants through the layout.
 */
object HomeSpacing {
    /** Page gutter. The spec's number at every width down to 360. */
    val gutter = 18.dp

    /** Gutter below 360 dp wide. The spec's narrow-width rule. */
    val gutterNarrow = 16.dp

    /** The eight-pixel unit everything else is a multiple of. */
    val unit = 8.dp

    /** Header bottom to the Flow feature. */
    val headerToFeature = 14.dp

    /** Feature bottom to the mood filter row. */
    val featureToFilters = 10.dp

    /** Filter row to the artists section. */
    val filtersToSection = 24.dp

    /** A section heading to its artwork. */
    val headingToArt = 8.dp

    /** One section to the next. */
    val betweenSections = 24.dp

    /** Last section to the mini player. The spec's 6-8 resting gap. */
    val sectionToPlayer = 8.dp

    /** The two-column grid's gap, horizontal and vertical. */
    val gridGap = 8.dp

    /**
     * The mini player's horizontal padding, from §14.
     *
     * On the eight-step scale this would be 8 or 12; the approved design says 10, and the width
     * budget in the same section is built on it (354 - 20 - 38 - 10 - 132 = 154). Named so it is a
     * decision with an origin rather than an off-grid literal that trips the spacing ratchet.
     */
    val playerPadding = 10.dp

    /** The progress hairline's inset, also 10, per §14. */
    val progressInset = 10.dp

    /** The Flow feature's internal padding, from §10: 16 horizontal, 18 top, 14 bottom. */
    val featureHorizontal = 16.dp
    val featureTop = 18.dp
    val featureBottom = 14.dp

    /** The play control's inset from the feature's right and bottom edges, §10. */
    val featurePlayInset = 12.dp

    /** The gap between the daily-mix glyph and its label, §10. */
    val featureGlyphGap = 6.dp

    /** §12: the gap between a portrait and the artist's name under it. Off the 4 dp grid by design. */
    val captionGap = 6.dp

    /** §13: the mood title's inset from the tile's top and left edges. */
    val moodTitleInset = 14.dp

    /**
     * The leading a 44 dp heading row spends above its 24 dp line of text.
     *
     * §12 asks for a 44 dp action target on the heading row and then says, in the same breath,
     * "avoid letting the invisible target's height add unwanted extra section spacing; account for
     * it deliberately". This is that accounting: the row is (44 - 24) / 2 = 10 dp taller than its
     * text at each end, so the padding *around* a heading is the document's gap minus this.
     */
    val headingRowSlack = 10.dp

    /**
     * The mood filter's visible pill, §11: "Visible filter height: 34 pixels".
     *
     * Fixed rather than `heightIn`: a selected-state change must not alter dimensions, and a
     * minimum would let a longer label in a larger font grow one pill past its neighbours.
     */
    val chipHeight = 34.dp

    /**
     * The extra height that turns the 34 dp pill into a 44 dp target: 34 + 5 + 5 = 44.
     *
     * Spent as padding *outside* the pill rather than by making the pill taller, which is what
     * keeps the selector visually 34 dp while staying a legal touch target (§11 asks for both).
     */
    val chipTargetPad = 5.dp
}

/**
 * One column of the home screen's two-column grid, in dp.
 *
 * §12 of the handoff: `repeat(2, minmax(0, 1fr))` with a [HomeSpacing.gridGap] gap between, inside
 * the page gutters. Written as a function rather than a constant so it tracks the width - a fixed
 * 173 dp column is what puts a 320 dp phone into horizontal overflow.
 */
internal fun homeColumnWidth(pageWidth: Float): Float {
    val gutter = if (pageWidth <= 359f) 16f else 18f
    return (pageWidth - gutter * 2 - 8f) / 2f
}

/** §7: the artist portraits are slightly landscape. */
internal const val HOME_ARTIST_ASPECT = 1.14f

/** §13: the mood tiles are 173 x 94 at the reference width. */
internal const val HOME_MOOD_ASPECT = 1.84f

/**
 * The widest the home screen's content column is allowed to get, §17.
 *
 * "Tablet / desktop: center a restrained mobile-like content column, max-width around 440; no
 * stretched giant artwork." Without it a tablet draws a 700 dp Flow feature with a 188 dp cover
 * stack marooned in the middle of it.
 */
internal val HOME_CONTENT_MAX_WIDTH = 440.dp

/**
 * The corner family.
 *
 * DZ2: the app had 62 hand-written `RoundedCornerShape(...)` calls over 19 distinct values —
 * 1, 2, 3, 4, 6, 8, 9, 10, 11, 12, 13, 14, 15, 17, 19, 20, 22, 23 and 24 dp — and the most-used
 * literal, 19 dp (9 calls), was not a design step at all: it was `height / 2` on a 38 dp row, an
 * accidental pill. Three tokens here (`tile`, `hero`, `bar`) had zero call sites.
 *
 * The measured deezer.com corner set (designlang, 4 Nov 2026) is **3 / 9 / 12 / 16 / 20 / 256**.
 * This object is that set, plus [full] for circles, and every role the app actually has is mapped
 * onto it:
 *
 *   3   micro — the explicit `E` badge and the 2.5 dp equaliser bars
 *   9   small artwork — art tiles, portrait crops, search thumbnails
 *   12  controls — buttons, text fields, search pills, chips, list rows, the mini player card
 *   16  cards — cards, tiles, sheets, dialogs
 *   20  hero surfaces — the Flow feature, the detail summary, large covers, toasts
 *   1000 (pill) — anything that was written as half its own height: filter chips, the profile disc,
 *                  the player's format badge
 *
 * Why the mini player is 12 and not a 28 dp capsule: a Deezer screenshot of the Nov 2025 home
 * (140 px frame, screenshot pixels scanned) shows a **rounded card** whose corner turns over ~4 px
 * of a 140 px width — about 11 dp at 390 dp — not an oval. The capsule was the plan's assumption
 * and the pixels contradict it, so the card takes the 12 dp control step.
 *
 * Not changed on purpose: the player cover stays at 20 (not 24 — the measured set has no 24), the
 * Flow feature stays at 20 (its own §10 value), and the 1 dp equaliser bar / 2 dp sheet handle are
 * half-to-their-height shapes and use the pill.
 */
object Radius {
    /** 3 dp: the explicit badge and the equaliser bars. */
    val micro = 3.dp

    /** 9 dp: small artwork — art tiles, portraits, list thumbnails. */
    val small = 9.dp

    /** 12 dp: controls — buttons, fields, chips, list rows, the mini player card. */
    val control = 12.dp

    /** 16 dp: cards, tiles, sheets, dialogs. */
    val card = 16.dp

    /** 20 dp: hero surfaces — the Flow feature, the detail summary, large covers, toasts. */
    val hero = 20.dp

    /**
     * A full circle / pill. 50 % of the short side; anything at or above half the size renders as a
     * circle under `RoundedCornerShape`, and using a large dp rather than a percentage keeps it
     * working for shapes whose size is decided by layout.
     */
    val full = 1000.dp

    // The pre-DZ2 names, kept as aliases so the migration is one commit and nothing silently
    // changes meaning: `feature` was the Flow feature's 10 (now the 20 dp hero step), `player`
    // was the mini player's 10 (now the 12 dp control step — the measured Deezer mini player card),
    // `artwork` was 6 (now the 9 dp small-artwork step), `logoBox` was 8 (now 9),
    // `tile`/`bar` had no call sites and both resolve to the control step.
    val feature = hero
    val player = control
    val artwork = small
    val logoBox = small
    val tile = control
}
