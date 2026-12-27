package app.trosic.replay26

/** Cue sheet for the Replay film; scene, transition, soundtrack-source, and haptic times share it. */
internal object ReplayCues {
    const val DURATION = 72.0
    const val DAY = 0.0
    const val MINUTES = 6.0
    const val BIGGEST_DAY = 12.35
    const val PEAK_HOUR = 18.8
    const val GENRES = 25.75
    const val ARTIST_COUNTDOWN = 31.95
    const val TOP_ARTIST = 38.0
    const val TOP_SONG = 41.75
    const val TOP_FIVE_SONGS = 48.65
    const val MONTHS = 53.75
    const val LIBRARY = 60.25
    const val SUMMARY = 64.0
    const val SONG_REVEAL = 44.0
    const val SONG_HEADLINE = SONG_REVEAL

    const val MINUTES_HEADLINE = 6.25
    const val MINUTES_HEADLINE_OUT = 10.02
    const val MINUTES_DURATION_LINE = 10.2
    const val MINUTES_COUNTER = 8.3
    const val BIGGEST_DAY_HEADLINE = 12.75
    const val BIGGEST_DAY_REVEAL = 14.3
    const val BIGGEST_DAY_DATE = 15.6
    const val BIGGEST_DAY_COUNTER = 16.2
    const val BIGGEST_DAY_AVERAGE = 16.7
    const val BIGGEST_DAY_HEADLINE_OUT = 18.45
    const val PEAK_HOUR_HEADLINE = 19.0
    const val PEAK_HOUR_REVEAL = 23.55
    const val PEAK_HOUR_SETTLE = 23.8
    const val GENRE_HEADLINE = 25.95
    const val GENRE_MORE_HISTORY = 27.3
    const val GENRE_BURST = 31.45
    const val ARTIST_HEADLINE = 32.0
    const val WINNER_REVEAL = 38.0
    const val WINNER_HEADLINE = 38.05
    const val WINNER_BADGE = 38.3
    const val WINNER_MINUTES = 38.5
    const val WINNER_HEADLINE_OUT = 41.3
    const val SONG_TEASE = 41.9
    const val SONG_TEASE_OUT = 43.75
    const val SONG_ARTIST = 44.55
    const val SONG_ARTIST_OUT = 48.2
    const val SONG_HEADLINE_OUT = 48.25
    const val TOP_FIVE_HEADLINE_OUT = 53.35
    const val SONG_COUNT = 44.8
    const val TOP_FIVE_HEADLINE = 48.75
    const val LIBRARY_HEADLINE = 60.35
    const val SUMMARY_HEADLINE = 64.1
    const val ARTIST_CARD_TAP = 38.3
    const val SONG_COUNT_TAP = 44.8
    const val SUMMARY_BUTTON_TAP = 65.11
    const val SUMMARY_DETAIL_TAP = 68.0
    const val GENRE_BUBBLE_FIRST = 26.15
    const val GENRE_BUBBLE_SECOND = 26.65
    const val GENRE_BUBBLE_THIRD = 27.3
    const val GENRE_BUBBLE_FOURTH = 28.0
    const val GENRE_BUBBLE_FIFTH = 28.7
    const val SONG_CHART_ROWS = 48.85
    const val SONG_CHART_ROW_STEP = .34
    const val LIBRARY_SONGS_COUNTER = 60.45
    const val LIBRARY_ALBUMS_COUNTER = 61.25
    const val LIBRARY_ARTISTS_COUNTER = 62.05
    const val SUMMARY_MINUTES_COUNTER = 64.83
    const val OPENING_IMPACT = .05
    const val FINAL_IMPACT = 65.0

    /** Exact impacts and whooshes used by the bundled soundtrack generator. */
    val soundtrackImpacts = listOf(OPENING_IMPACT, BIGGEST_DAY_REVEAL, PEAK_HOUR_REVEAL,
        TOP_ARTIST, SONG_REVEAL, FINAL_IMPACT)
    val soundtrackWhooshes = listOf(MINUTES, BIGGEST_DAY, PEAK_HOUR, ARTIST_COUNTDOWN,
        TOP_SONG, TOP_FIVE_SONGS, MONTHS, LIBRARY, SUMMARY)
}
