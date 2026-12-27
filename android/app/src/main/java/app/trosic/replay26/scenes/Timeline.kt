package app.trosic.replay26.scenes

import app.trosic.replay26.engine.Frame
import app.trosic.replay26.engine.SceneContext
import app.trosic.replay26.engine.argb
import app.trosic.replay26.engine.easeInOut
import app.trosic.replay26.engine.prog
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
    const val DURATION = 72.0

    val SCENES: List<Scene> = listOf(
        Scene("01_every_single_day", "Every single day", 0.0, build = ::scene01Day),
        Scene("02_minutes", "Your minutes", 6.0, build = ::scene02Minutes),
        Scene("03_biggest_day", "Your biggest day", 12.35, build = ::scene03Calendar),
        Scene("04_peak_hour", "Your peak hour", 18.8, build = ::scene04Clock),
        Scene("05_genres", "Your genres", 25.75, build = ::scene05Genres),
        Scene("06_artist_countdown", "Your artist countdown", 31.95, build = ::scene06Countdown),
        Scene("07_top_artist", "Your top artist", 38.0, cut = false, build = ::scene07Winner),
        Scene("08_top_song", "Your top song", 41.75, build = ::scene08Song),
        Scene("09_top_five_songs", "Your top five songs", 48.65, build = ::scene09Chart),
        Scene("10_month_by_month", "Month by month", 53.75, build = ::scene10Months),
        Scene("11_your_library", "Your library", 60.25, build = ::scene11Library),
        Scene("12_summary", "Your summary", 64.0, build = ::scene12Summary),
    )

    fun indexAt(t: Double): Int = SCENES.indexOfLast { t >= it.start }.coerceAtLeast(0)

    fun end(index: Int): Double = SCENES.getOrNull(index + 1)?.start ?: DURATION

    class Wipe(val cut: Double, val main: Int, val accent: Int, val bars: Boolean)

    // 6.00 and 60.25 are punch-only cuts.
    val WIPES = listOf(
        Wipe(12.35, argb("#111a70"), argb("#ff2e93"), true),
        Wipe(18.8, argb("#0b0b30"), argb("#ffe14d"), false),
        Wipe(25.75, argb("#f4b8cf"), argb("#2f5bff"), true),
        Wipe(31.95, argb("#09a85b"), argb("#ffe14d"), false),
        Wipe(41.75, argb("#0d0b2b"), argb("#08a69d"), true),
        Wipe(48.65, argb("#f4efe1"), argb("#b00038"), false),
        Wipe(53.75, argb("#ae0036"), argb("#ffe14d"), true),
        Wipe(64.0, argb("#e8372a"), argb("#fffdf7"), false),
    )

    private fun Overlay.wipe(t: Double) {
        for (w in WIPES) {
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

    private val reducedSettledTimes = doubleArrayOf(5.5, 11.7, 18.3, 25.2, 31.4, 37.8, 40.8, 47.5, 53.4, 60.0, 63.8, 71.0)

    /** Everything needed to draw time [t]. Deterministic. */
    fun frame(t: Double, context: SceneContext): Frame {
        val index = indexAt(t)
        val renderTime = if (context.reducedMotion) reducedSettledTimes[index] else t
        val base = SCENES[index].build(renderTime, context)
        if (context.reducedMotion) {
            base.look.punch = 0.0
            base.look.aberration = 0.0
        } else {
            for (scene in SCENES.drop(1)) {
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
                val age = t - SCENES[index].start
                if (index > 0 && age in 0.0..0.22) {
                    rect(0.0, 0.0, 1080.0, 1920.0, argb("#000000", .72 * (1 - age / .22)))
                }
            } else {
                wipe(t)
            }
        }
    }
}
