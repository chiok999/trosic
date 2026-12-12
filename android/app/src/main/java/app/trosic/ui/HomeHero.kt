package app.trosic.ui

/*
 * Ink for the hero's card.
 *
 * The old hero was a flat `T.c.brand` box and its ink was written as a literal `Color.White`,
 * which measured well on purple. The hero is now painted from its own cover (brief §4B) and that
 * literal stops being correct: a white sleeve in light mode washes to nearly white, and white ink
 * on it is not dim, it is gone. The inverse holds in dark mode for near-black.
 *
 * So the ink is `T.c.t1` and the play disc is `T.c.bg` - the theme's own primary ink and the colour
 * that is its inverse in both themes. Both are exactly what `OnColourSurface` was verified against
 * in 1.10.29. `HomeHeroTest` scans that composable for colour literals, because this comment is
 * not what stops the next person from writing `Color.White` again.
 */

/**
 * Cover art for the hero's fan.
 *
 * Three sources, in the order the app can trust them:
 *
 * 1. The active mode's own items. For "Favourites" and "Recently played" these are the covers of
 *    tracks the account actually has, which is the most personal thing on the screen.
 * 2. The Flow card the active chip was built from. A Flow batch is not loaded until it is played,
 *    so this is usually the only cover a Flow hero has - and it is one real cover rather than
 *    three invented ones.
 * 3. Nothing. The caller then draws the plain brand hero, exactly as it does today.
 *
 * Never padded with placeholders to reach three: a fan of two real covers is honest, a fan of two
 * real covers and one grey square looks like a cover failed to load.
 */
internal fun heroCovers(candidates: List<String?>, limit: Int = 3): List<String> =
    candidates.asSequence()
        .filterNotNull()
        .filter { it.startsWith("https://") }
        .distinct()
        .take(limit)
        .toList()

/**
 * The fan: one rotation and one horizontal offset per cover.
 *
 * The brief (§4B) asks for -6°, 0°, +6°. With two covers it asks for the same fan without a centre
 * piece, and with one it asks for the cover straight on - a single cover rotated 6° for no reason
 * reads as a rendering fault.
 *
 * Offsets are in dp and grow outward, so the fan opens away from the centre. Returned as a list of
 * pairs so the geometry is testable without Compose.
 */
internal fun heroFan(count: Int): List<Pair<Float, Float>> = when (count) {
    // rotationDegrees to offsetDp
    1 -> listOf(0f to 0f)
    2 -> listOf(-5f to -26f, 5f to 26f)
    3 -> listOf(-6f to -38f, 0f to 0f, 6f to 38f)
    else -> (0 until count).map { index ->
        val spread = count - 1
        val t = if (spread == 0) 0f else index / spread.toFloat() - 0.5f
        (t * 12f) to (t * 76f)
    }
}

/**
 * How far the hero's gradient has drifted, 0..1.
 *
 * The brief asks for a 20 s loop that is "very subtle". Reduced motion gets a fixed mid value
 * rather than zero: zero is the gradient's resting state, which is a *different picture*, so
 * respecting the setting would otherwise change the hero's appearance rather than still it.
 */
internal fun heroDrift(reduced: Boolean, fraction: Float): Float =
    if (reduced) 0.5f else fraction.coerceIn(0f, 1f)

/** The brief's §4B play button. 64 dp, up from the 56 dp the flat hero used. */
internal const val HERO_PLAY_DISC_DP = 64

/** The drift cycle, in milliseconds. Brief §4B: "20 s cycle". */
internal const val HERO_DRIFT_MS = 20_000
