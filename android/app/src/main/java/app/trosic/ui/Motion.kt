package app.trosic.ui

/**
 * DZ4 — the app's motion vocabulary, as pure numbers and functions.
 *
 * Three motifs, all of them the Deezer brand's "beating heart" idea reduced to what a music app
 * actually needs: an equaliser that shows something is playing, a cover that breathes while it
 * plays, and a skeleton that pulses while a section loads. They are gathered here as constants
 * and pure functions rather than buried in three composables so they can be asserted on the JVM,
 * the way [designMotionDuration] already is: `MotionLanguageTest` checks every range and the
 * reduce-motion fallback without a device.
 *
 * Every animated value built from these goes through `designMotionDuration`, and every composable
 * that uses them reads `LocalReduceMotion` — when motion is off they draw their still state:
 *
 * - equaliser: the rest heights 5 / 9 / 6 dp (the old static bars),
 * - cover: scale 1.0 (no breathing, no 0.92 pause shrink),
 * - skeleton: the old fixed 0.8 alpha.
 */

// ---------------------------------------------------------------------------------- equaliser

/** Bars in the motif, left to right. Three, as the track row has always drawn it. */
internal const val EQUALIZER_BAR_COUNT = 3

/** Bar geometry at the 12 dp reference height: 2.5 dp wide, 2 dp apart, 12 dp tall. */
internal const val EQUALIZER_BAR_WIDTH_DP = 2.5f
internal const val EQUALIZER_GAP_DP = 2f
internal const val EQUALIZER_HEIGHT_DP = 12f

/** While playing, a bar sweeps between these heights; the period is each bar's up-stroke. */
internal const val EQUALIZER_MIN_BAR_DP = 4f
internal const val EQUALIZER_MAX_BAR_DP = 12f
internal const val EQUALIZER_PERIOD_MS = 350

/** Each bar starts this much later than the one before it, so the three read as a wave. */
internal const val EQUALIZER_STAGGER_MS = 180

/** The still bars (paused, or reduce-motion on) at the 12 dp reference height. */
internal val EQUALIZER_REST_BARS_DP = listOf(5f, 9f, 6f)

/** A bar's width for a given overall height, so a tall motif keeps the same proportions. */
internal fun equalizerBarWidthDp(heightDp: Float): Float =
    EQUALIZER_BAR_WIDTH_DP * (heightDp / EQUALIZER_HEIGHT_DP)

/**
 * One bar's height in dp.
 *
 * [phase] runs 0..1 across the up-stroke. When [active] is false the bar is drawn at its still
 * height — the same three values the old reduce-motion branch used — so a paused row looks like
 * the motif rather than like a frozen frame of it.
 */
internal fun equalizerBarHeightDp(
    index: Int,
    phase: Float,
    active: Boolean,
    heightDp: Float = EQUALIZER_HEIGHT_DP,
): Float {
    val scale = heightDp / EQUALIZER_HEIGHT_DP
    return if (!active) {
        EQUALIZER_REST_BARS_DP[index % EQUALIZER_BAR_COUNT] * scale
    } else {
        val p = phase.coerceIn(0f, 1f)
        (EQUALIZER_MIN_BAR_DP + (EQUALIZER_MAX_BAR_DP - EQUALIZER_MIN_BAR_DP) * p) * scale
    }
}

// ---------------------------------------------------------------------------------- breathing

/** The cover's scale while playing: 1.0 ↔ 1.02 on a 1.8 s breath. */
internal const val BREATH_MIN = 1.0f
internal const val BREATH_MAX = 1.02f

/** The cover's resting scale while paused. */
internal const val BREATH_PAUSED = 0.92f

/** One breath (in or out). */
internal const val BREATH_PERIOD_MS = 1800

/** How long the scale takes to move between playing and paused. */
internal const val BREATH_TRANSITION_MS = 420

/**
 * The cover's scale for a given phase.
 *
 * Reduce-motion is scale 1.0 with no exception: a 0.92 still-frame is a layout change the user
 * did not ask for, and the pause is already said by the transport control.
 */
internal fun breathScale(playing: Boolean, reduceMotion: Boolean, phase: Float): Float = when {
    reduceMotion -> 1f
    playing -> BREATH_MIN + (BREATH_MAX - BREATH_MIN) * phase.coerceIn(0f, 1f)
    else -> BREATH_PAUSED
}

// ---------------------------------------------------------------------------------- skeleton

/** The loading skeleton's alpha range while pulsing, and one half-pulse in ms. */
internal const val SKELETON_ALPHA_LOW = 0.45f
internal const val SKELETON_ALPHA_HIGH = 0.8f
internal const val SKELETON_PULSE_MS = 900

/** Skeleton alpha for a phase 0..1; reduce-motion holds the old fixed 0.8. */
internal fun skeletonAlpha(phase: Float, reduceMotion: Boolean): Float =
    if (reduceMotion) {
        SKELETON_ALPHA_HIGH
    } else {
        val p = phase.coerceIn(0f, 1f)
        SKELETON_ALPHA_LOW + (SKELETON_ALPHA_HIGH - SKELETON_ALPHA_LOW) * p
    }
