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
    Timeline.SCENES.drop(1).filter { it.cut }.forEach { add(Haptic.TAP, it.start) }
    add(Haptic.TAP, 38.3, 44.8, 65.11, 68.0)
    // Headline slams, the record-day spring, the winner pop and the month hits.
    add(Haptic.SLAM, 6.25, 10.2, 12.75, 14.3, 15.6, 19.0, 23.8, 25.95, 32.0, 38.2, 41.9, ReplayCues.SONG_HEADLINE, 48.75, 60.35)
    for (month in 0 until 12) add(Haptic.SLAM, MONTHS_START + month * MONTH_LEN)
    // Bubbles, flips, chart rows and odometer digits.
    add(Haptic.TICK, 26.15, 26.65, 27.3, 28.0, 28.7)
    artistTimes(data.artists.count { it.name != "Not enough history" }.coerceAtLeast(1)).drop(1)
        .forEach { add(Haptic.TICK, it) }
    for (row in data.songs.indices) add(Haptic.TICK, 48.85 + row * .34)
    odometer(data.minutes, 8.3, 1.7)
    odometer(data.biggestDayMinutes, 16.2, 1.0)
    odometer(data.totals.songs, 60.45, .95)
    odometer(data.totals.albums, 61.25, .95)
    odometer(data.totals.artists, 62.05, .95)
    odometer(data.minutes, 64.83, 1.2)
    return cues.sortedBy { it.time }
}

/** The strongest cue in (from, to], if any. */
fun List<Cue>.between(from: Double, to: Double): Haptic? =
    filter { it.time > from && it.time <= to }.maxOfOrNull { it.haptic }
