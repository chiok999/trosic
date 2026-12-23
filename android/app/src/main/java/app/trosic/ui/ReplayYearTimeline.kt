package app.trosic.ui

/** One source of timing truth for Replay cards. Times are relative to card arrival. */
internal data class ReplayCardTimeline(
    val introMs: Long,
    val revealMs: Long,
    val supportingCopyMs: Long,
    val readableByMs: Long,
    val minimumHoldMs: Long = 900L,
    val exitMs: Long = 600L,
    val carouselStartMs: Long = 1_500L,
    val carouselDurationMs: Long = 4_400L,
) {
    val pageDurationMs: Long = maxOf(
        REPLAY_BASE_PAGE_MS,
        readableByMs + minimumHoldMs + exitMs,
    )
}

/** Palette shifts belong to presentation, not the story's data model. */
internal data class ReplayCardVisualSpec(
    val hueShiftDegrees: Float,
    val fallbackArgb: LongArray,
)

internal val ReplayYearSlide.timeline: ReplayCardTimeline
    get() = ReplayCardSpecs.timeline(this)

internal val ReplayYearSlide.visualSpec: ReplayCardVisualSpec
    get() = ReplayCardSpecs.visual(this)

internal object ReplayCardSpecs {
    fun timeline(slide: ReplayYearSlide): ReplayCardTimeline = when (slide) {
        ReplayYearSlide.OPENER -> ReplayCardTimeline(120, 1_200, 1_700, 2_700)
        ReplayYearSlide.MINUTES -> ReplayCardTimeline(120, 1_600, 3_900, 4_700)
        ReplayYearSlide.BUSIEST_DAY -> ReplayCardTimeline(120, 1_600, 2_300, 3_400)
        ReplayYearSlide.LISTENING_HOURS -> ReplayCardTimeline(120, 1_600, 2_600, 3_600)
        ReplayYearSlide.TOP_GENRE -> ReplayCardTimeline(120, 1_600, 1_600, 3_600)
        ReplayYearSlide.TOP_ARTIST -> ReplayCardTimeline(120, 3_400, 4_300, 5_200)
        ReplayYearSlide.TOP_ARTISTS -> ReplayCardTimeline(120, 1_600, 900, 3_000)
        ReplayYearSlide.SONG_OF_YEAR -> ReplayCardTimeline(120, 3_000, 4_100, 5_100)
        ReplayYearSlide.TOP_SONGS -> ReplayCardTimeline(120, 1_600, 900, 2_600)
        ReplayYearSlide.TOP_ALBUMS -> ReplayCardTimeline(120, 1_600, 900, 3_000)
        ReplayYearSlide.MONTHS -> ReplayCardTimeline(120, 1_600, 1_500, 6_200)
        ReplayYearSlide.DISCOVERY -> ReplayCardTimeline(120, 1_600, 2_700, 4_500)
        ReplayYearSlide.SUMMARY -> ReplayCardTimeline(120, 1_600, 2_100, 3_400)
    }

    fun visual(slide: ReplayYearSlide): ReplayCardVisualSpec = when (slide) {
        ReplayYearSlide.OPENER -> ReplayCardVisualSpec(0f, longArrayOf(0xFF3A167B, 0xFFC12772, 0xFF071B45, 0xFF201339))
        ReplayYearSlide.MINUTES -> ReplayCardVisualSpec(40f, longArrayOf(0xFFBA283D, 0xFFFF8B42, 0xFF36124C, 0xFF25152E))
        ReplayYearSlide.BUSIEST_DAY -> ReplayCardVisualSpec(75f, longArrayOf(0xFF0B6A81, 0xFF2359A8, 0xFF101534, 0xFF12172E))
        ReplayYearSlide.LISTENING_HOURS -> ReplayCardVisualSpec(120f, longArrayOf(0xFF0E8065, 0xFF17A6B7, 0xFF36166C, 0xFF141B33))
        ReplayYearSlide.TOP_GENRE -> ReplayCardVisualSpec(160f, longArrayOf(0xFF8026B1, 0xFFE34686, 0xFF28154C, 0xFF1B1436))
        ReplayYearSlide.TOP_ARTIST -> ReplayCardVisualSpec(205f, longArrayOf(0xFFB97516, 0xFFD7414B, 0xFF3B234D, 0xFF1D1937))
        ReplayYearSlide.TOP_ARTISTS -> ReplayCardVisualSpec(235f, longArrayOf(0xFF3A167B, 0xFFC12772, 0xFF071B45, 0xFF201339))
        ReplayYearSlide.SONG_OF_YEAR -> ReplayCardVisualSpec(270f, longArrayOf(0xFFBA283D, 0xFFFF8B42, 0xFF36124C, 0xFF25152E))
        ReplayYearSlide.TOP_SONGS -> ReplayCardVisualSpec(300f, longArrayOf(0xFF0B6A81, 0xFF2359A8, 0xFF101534, 0xFF12172E))
        ReplayYearSlide.TOP_ALBUMS -> ReplayCardVisualSpec(330f, longArrayOf(0xFF0E8065, 0xFF17A6B7, 0xFF36166C, 0xFF141B33))
        ReplayYearSlide.MONTHS -> ReplayCardVisualSpec(20f, longArrayOf(0xFF8026B1, 0xFFE34686, 0xFF28154C, 0xFF1B1436))
        ReplayYearSlide.DISCOVERY -> ReplayCardVisualSpec(100f, longArrayOf(0xFFB97516, 0xFFD7414B, 0xFF3B234D, 0xFF1D1937))
        ReplayYearSlide.SUMMARY -> ReplayCardVisualSpec(180f, longArrayOf(0xFF3A167B, 0xFFC12772, 0xFF071B45, 0xFF201339))
    }
}

internal const val REPLAY_BASE_PAGE_MS = 5_400L
