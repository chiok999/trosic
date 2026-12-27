package app.trosic.replay26.player

import app.trosic.replay26.ReplayCues
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.engine.odometerSettleTime
import app.trosic.replay26.scenes.artistTimes
import app.trosic.replay26.scenes.MONTHS_START
import app.trosic.replay26.scenes.MONTH_LEN
import app.trosic.replay26.scenes.Timeline
import java.util.Locale

/** Ordered from weakest to strongest. */
enum class Haptic { TICK, TAP, SLAM }

class Cue(val time: Double, val haptic: Haptic)

/** Where the film should be felt, on the same timeline as the pictures. */
fun hapticCues(data: ReplayData): List<Cue> {
    val cues = ArrayList<Cue>()
    fun add(haptic: Haptic, vararg times: Double) = times.forEach { cues.add(Cue(it, haptic)) }
    fun odometer(value: Int, start: Double, duration: Double) {
        val text = "%,d".format(Locale.getDefault(), value)
        text.forEachIndexed { i, char ->
            if (char.isDigit()) add(Haptic.TICK, start + odometerSettleTime(i, text.length, duration))
        }
    }
    // Scene changes and pill landings.
    Timeline.scenes(data).drop(1).filter { it.cut }.forEach { add(Haptic.TAP, it.start) }
    add(Haptic.TAP, ReplayCues.ARTIST_CARD_TAP, ReplayCues.SONG_COUNT_TAP,
        ReplayCues.SUMMARY_BUTTON_TAP, ReplayCues.SUMMARY_DETAIL_TAP)
    // Headline slams, the record-day spring, the winner pop and the month hits.
    add(Haptic.SLAM, ReplayCues.MINUTES_HEADLINE, ReplayCues.MINUTES_DURATION_LINE, ReplayCues.BIGGEST_DAY_HEADLINE,
        ReplayCues.BIGGEST_DAY_REVEAL, ReplayCues.BIGGEST_DAY_DATE, ReplayCues.PEAK_HOUR_HEADLINE, ReplayCues.PEAK_HOUR_SETTLE,
        ReplayCues.ARTIST_HEADLINE, ReplayCues.WINNER_REVEAL, ReplayCues.SONG_TEASE,
        ReplayCues.SONG_HEADLINE, ReplayCues.TOP_FIVE_HEADLINE, ReplayCues.LIBRARY_HEADLINE)
    if (data.genres.isNotEmpty()) add(Haptic.SLAM, ReplayCues.GENRE_HEADLINE)
    for (month in 0 until 12) add(Haptic.SLAM, MONTHS_START + month * MONTH_LEN)
    // Bubbles, flips, chart rows and odometer digits.
    if (data.genres.isNotEmpty()) add(Haptic.TICK, ReplayCues.GENRE_BUBBLE_FIRST, ReplayCues.GENRE_BUBBLE_SECOND,
        ReplayCues.GENRE_BUBBLE_THIRD, ReplayCues.GENRE_BUBBLE_FOURTH, ReplayCues.GENRE_BUBBLE_FIFTH)
    artistTimes(data.artists.count { !it.isPlaceholder }.coerceAtLeast(1)).drop(1)
        .forEach { add(Haptic.TICK, it) }
    for (row in data.songs.indices) add(Haptic.TICK, ReplayCues.SONG_CHART_ROWS + row * ReplayCues.SONG_CHART_ROW_STEP)
    odometer(data.minutes, ReplayCues.MINUTES_COUNTER, 1.7)
    odometer(data.biggestDayMinutes, ReplayCues.BIGGEST_DAY_COUNTER, 1.0)
    odometer(data.totals.songs, ReplayCues.LIBRARY_SONGS_COUNTER, .95)
    odometer(data.totals.albums, ReplayCues.LIBRARY_ALBUMS_COUNTER, .95)
    odometer(data.totals.artists, ReplayCues.LIBRARY_ARTISTS_COUNTER, .95)
    odometer(data.minutes, ReplayCues.SUMMARY_MINUTES_COUNTER, 1.2)
    return cues.sortedBy { it.time }
}

/** The strongest cue in (from, to], if any. */
fun List<Cue>.between(from: Double, to: Double): Haptic? {
    var strongest: Haptic? = null
    for (cue in this) {
        val current = strongest
        if (cue.time > from && cue.time <= to && (current == null || cue.haptic > current)) {
            strongest = cue.haptic
        }
    }
    return strongest
}
