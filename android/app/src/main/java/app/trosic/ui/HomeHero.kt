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
