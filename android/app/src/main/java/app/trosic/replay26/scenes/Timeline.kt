package app.trosic.replay26.scenes

import app.trosic.replay26.engine.Frame
import app.trosic.replay26.engine.SceneContext
import app.trosic.replay26.engine.argb
import app.trosic.replay26.engine.easeInOut
import app.trosic.replay26.engine.prog
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.ReplayCues
import app.trosic.replay26.render.Overlay
import kotlin.math.exp

/**
 * @param cut false when the scene continues the previous shot (no punch at its start)
 * @param build draws the scene at absolute film time t
 */
class Scene(val id: String, val title: String, val start: Double, val cut: Boolean = true,
            val build: (Double, SceneContext) -> Frame)

/** Timeline and transitions of the 72 second film. */
object Timeline {
    const val DURATION = ReplayCues.DURATION

    val SCENES: List<Scene> = listOf(
        Scene("01_every_single_day", "Every single day", ReplayCues.DAY, build = ::scene01Day),
        Scene("02_minutes", "Your minutes", ReplayCues.MINUTES, build = ::scene02Minutes),
        Scene("03_biggest_day", "Your biggest day", ReplayCues.BIGGEST_DAY, build = ::scene03Calendar),
        Scene("04_peak_hour", "Your peak hour", ReplayCues.PEAK_HOUR, build = ::scene04Clock),
        Scene("05_genres", "Your genres", ReplayCues.GENRES, build = ::scene05Genres),
        Scene("06_artist_countdown", "Your artist countdown", ReplayCues.ARTIST_COUNTDOWN, build = ::scene06Countdown),
        Scene("07_top_artist", "Your top artist", ReplayCues.TOP_ARTIST, cut = false, build = ::scene07Winner),
        Scene("08_top_song", "Your top song", ReplayCues.TOP_SONG, build = ::scene08Song),
        Scene("09_top_five_songs", "Your top five songs", ReplayCues.TOP_FIVE_SONGS, build = ::scene09Chart),
        Scene("10_month_by_month", "Month by month", ReplayCues.MONTHS, build = ::scene10Months),
        Scene("11_your_library", "Your library", ReplayCues.LIBRARY, build = ::scene11Library),
        Scene("12_summary", "Your summary", ReplayCues.SUMMARY, build = ::scene12Summary),
    )

    /** The genre chapter is omitted rather than showing an empty-data placeholder. */
    fun scenes(data: ReplayData): List<Scene> =
        if (data.genres.isEmpty()) SCENES.filterNot { it.id == "05_genres" } else SCENES

    fun indexAt(t: Double): Int = indexAt(t, SCENES)

    fun indexAt(t: Double, scenes: List<Scene>): Int = scenes.indexOfLast { t >= it.start }.coerceAtLeast(0)

    fun end(index: Int): Double = end(index, SCENES)

    fun end(index: Int, scenes: List<Scene>): Double = scenes.getOrNull(index + 1)?.start ?: DURATION

    class Wipe(val cut: Double, val main: Int, val accent: Int, val bars: Boolean)

    // 6.00 and 60.25 are punch-only cuts.
    val WIPES = listOf(
        Wipe(ReplayCues.BIGGEST_DAY, argb("#111a70"), argb("#ff2e93"), true),
        Wipe(ReplayCues.PEAK_HOUR, argb("#0b0b30"), argb("#ffe14d"), false),
        Wipe(ReplayCues.GENRES, argb("#f4b8cf"), argb("#2f5bff"), true),
        Wipe(ReplayCues.ARTIST_COUNTDOWN, argb("#09a85b"), argb("#ffe14d"), false),
        Wipe(ReplayCues.TOP_SONG, argb("#0d0b2b"), argb("#08a69d"), true),
        Wipe(ReplayCues.TOP_FIVE_SONGS, argb("#f4efe1"), argb("#b00038"), false),
        Wipe(ReplayCues.MONTHS, argb("#ae0036"), argb("#ffe14d"), true),
        Wipe(ReplayCues.SUMMARY, argb("#e8372a"), argb("#fffdf7"), false),
    )

    fun wipeCues(data: ReplayData): List<Wipe> =
        if (data.genres.isEmpty()) WIPES.filterNot { it.cut == ReplayCues.GENRES } else WIPES

    private fun Overlay.wipe(t: Double, data: ReplayData) {
        for (w in wipeCues(data)) {
            if (!(w.cut - .24 < t && t < w.cut + .28)) continue
            for (i in 0 until 6) {
                val enter = easeInOut(prog(t, w.cut - .24 + i * .016, .16))
                val leave = easeInOut(prog(t, w.cut + i * .016, .19))
                if (enter - leave <= .001) continue          // covered fraction is [leave, enter]
                if (w.bars) {                                // rise from the bottom
                    val x0 = i * 180.0
                    val y0 = 1920 * (1 - enter)
                    rect(x0, y0, x0 + 181, 1920 * (1 - leave), w.main)
                    if (enter < 1) rect(x0, y0 - 26, x0 + 180, y0, w.accent)
                } else {                                     // sweep left to right
                    val y0 = i * 320.0
                    val x1 = 1080 * enter
                    rect(1080 * leave, y0, x1, y0 + 321, w.main)
                    if (enter < 1) rect(x1, y0, x1 + 26, y0 + 320, w.accent)
                }
            }
        }
    }

    private val reducedSettledTimes = mapOf(
        "01_every_single_day" to 5.5,
        "02_minutes" to 11.7,
        "03_biggest_day" to 18.3,
        "04_peak_hour" to 25.2,
        "05_genres" to 31.4,
        "06_artist_countdown" to 37.8,
        "07_top_artist" to 40.8,
        "08_top_song" to 47.5,
        "09_top_five_songs" to 53.4,
        "10_month_by_month" to 60.0,
        "11_your_library" to 63.8,
        "12_summary" to 71.0,
    )

    /** Everything needed to draw time [t]. Deterministic. */
    fun frame(t: Double, context: SceneContext): Frame {
        val scenes = scenes(context.data)
        val index = indexAt(t, scenes)
        val scene = scenes[index]
        val renderTime = if (context.reducedMotion) reducedSettledTimes[scene.id] ?: (end(index, scenes) - .5) else t
        val base = scene.build(renderTime, context)
        if (context.reducedMotion) {
            base.look.punch = 0.0
            base.look.aberration = 0.0
        } else {
            for (scene in scenes.drop(1)) {
                val age = t - scene.start
                if (scene.cut && age >= 0 && age < .5) {
                    base.look.punch += .045 * exp(-age * 10)
                    base.look.aberration += .010 * exp(-age * 12)
                }
            }
        }
        return Frame(base.tiles, base.camera, base.look) {
            base.overlay(this)
            if (context.reducedMotion) {
                val age = t - scene.start
                if (index > 0 && age in 0.0..0.22) {
                    rect(0.0, 0.0, 1080.0, 1920.0, argb("#000000", .72 * (1 - age / .22)))
                }
            } else {
                wipe(t, context.data)
            }
        }
    }
}
