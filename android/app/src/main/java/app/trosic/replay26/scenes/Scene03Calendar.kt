package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.time.YearMonth
import java.util.Locale
import kotlin.math.pow

fun scene03Calendar(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val tiles = ArrayList<Tile>()
    val peakMonth = data.biggestDay.month - 1
    val peakDay = data.biggestDay.day - 1
    val exit = easeIn(prog(t, 18.35, .45))
    val focus = easeInOut(prog(t, 15.3, 1.3))
    val px = peakMonth - 5.5
    val pz = (peakDay - 15) * .66
    val maxDailyMinutes = data.dailyMinutes.maxOrNull()?.coerceAtLeast(1) ?: 1
    for (month in 0 until 12) {
        for (day in 0 until YearMonth.of(data.year, month + 1).lengthOfMonth()) {
            val p = prog(t, 12.3 + month * .07 + day * .022, .7)
            if (p <= 0) continue
            val isPeak = month == peakMonth && day == peakDay
            val ordinal = java.time.LocalDate.of(data.year, month + 1, day + 1).dayOfYear - 1
            val minutes = data.dailyMinutes.getOrElse(ordinal) { 0 }
            val activity = (minutes.toDouble() / maxDailyMinutes).coerceIn(0.0, 1.0)
            var h = if (minutes == 0) .06 else .10 + 2.6 * activity.pow(.72)
            var colour = heat(activity)
            var glow = 0.0
            if (isPeak) {
                h += 7.4 * spring(prog(t, 14.3, 1.1))
                colour = blend(colour, GOLD, smooth(prog(t, 14.3, .4)))
                glow = .45 * smooth(prog(t, 14.3, .5))
            } else {
                colour = blend(colour, rgb("#17206b"), focus * .55)
            }
            h = maxOf(.06, h * easeBack(p) * (1 - exit))
            tiles.add(Tile(v(month - 5.5, h / 2, (day - 15) * .66),
                v(if (isPeak) .86 else .76, h, if (isPeak) .7 else .54), tint = colour, radius = .09,
                glow = glow, gloss = .4))
        }
    }
    tiles.add(Tile(v(0.0, -.02, 0.0), v(80.0, 1.0, 80.0), mesh = Mesh.FLOOR))

    val look = backdrop(rgb("#111a70"), ambient = .55, vignette = .3, shadowExtent = 14.0, shadowStrength = .8)
    val sweep = if (ctx.reducedMotion) -.30 else mix(-.62, -.30, easeOut(prog(t, 12.3, 3.2)))
    val target = v(mix(0.0, px, focus), mix(.5, 4.2, focus), mix(0.0, pz, focus))
    val cam = orbit(target, mix(mix(84.0, 72.0, prog(t, 12.3, 3.0)), 44.0, focus), sweep + focus * .62,
        mix(.82, .36, focus), 28.0, shiftY = mix(-.08, -.12, focus))

    return Frame(tiles, cam, look) {
        brand(PAPER)
        if (t < 15.55) {
            headline(listOf(ctx.data.text["biggest_1"], ctx.data.text["biggest_2"]), t, ReplayCues.BIGGEST_DAY_HEADLINE, PAPER, 100.0, 195.0,
                shadow = .7, out = 15.4)
            val fade = smooth(prog(t, 13.2, .4)) * (1 - focus)
            for (month in 0 until 12) {
                val (x, y) = cam.project(v(month - 5.5, 0.0, 16 * .66 + .3))
                text(x, y + 8, data.months[month].abbr.take(1), 30.0, PAPER, Face.BLACK, Anchor.M, fade)
            }
        } else {
            headline(listOf(data.biggestDay.label), t, ReplayCues.BIGGEST_DAY_DATE, PAPER, 210.0, 205.0, shadow = .7, out = ReplayCues.BIGGEST_DAY_HEADLINE_OUT)
            val peakOrdinal = java.time.LocalDate.of(data.year, data.biggestDay.month, data.biggestDay.day).dayOfYear - 1
            val peakHeight = .10 + 2.6 * (data.dailyMinutes.getOrElse(peakOrdinal) { 0 }.toDouble() / maxDailyMinutes).coerceIn(0.0, 1.0).pow(.72)
            val (gx, gy) = cam.project(v(px, (7.4 + peakHeight) * (1 - exit), pz))
            glow(gx, gy, 110.0, argb("#ffe14d"), .45 * smooth(prog(t, 16.0, .5)) * (1 - exit))
            val out = 1 - smooth(prog(t, 18.35, .25))
            if (t > 16.1 && out > 0) {
                val alpha = 225.0 / 255 * out * smooth(prog(t, 16.1, .3))
                rect(110.0, 1390.0, 970.0, 1660.0, argb("#080a2c", alpha), 48.0)
                if (out > .9) {
                    odometer(540.0, 1430.0, data.biggestDayMinutes, 130.0, t, ReplayCues.BIGGEST_DAY_COUNTER, 1.0, argb("#ffe14d"))
                    val times = data.biggestDayMinutes.toDouble() / maxOf(1, data.dailyAverage)
                    val formattedTimes = String.format(Locale.getDefault(), "%.1f", times)
                    rise(540.0, 1590.0, ctx.data.text.format("day_average", formattedTimes), 33.0, t, ReplayCues.BIGGEST_DAY_AVERAGE,
                        PAPER, anchor = Anchor.M, maxWidth = 780.0)
                }
            }
        }
    }
}
