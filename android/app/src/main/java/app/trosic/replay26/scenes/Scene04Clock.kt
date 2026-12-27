package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import app.trosic.replay26.data.hourLabel
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

private val SKY = listOf(18.8 to "#0b0b30", 20.0 to "#2b1c55", 20.8 to "#f29a7a", 21.6 to "#ffe9bd",
    22.3 to "#ffc56b", 22.9 to "#e8653f", 23.35 to "#7d1650", 23.85 to "#0a0826", 99.0 to "#0a0826")
    .map { (time, colour) -> time to rgb(colour) }

private fun sky(t: Double): Rgb {
    for (i in 0 until SKY.size - 1) {
        val (a, ca) = SKY[i]
        val (b, cb) = SKY[i + 1]
        if (t <= b) return blend(ca, cb, (t - a) / (b - a))
    }
    return SKY.last().second
}

fun scene04Clock(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val tiles = ArrayList<Tile>()
    val hourF = clamp((t - 19.55) / 3.9) * 24
    val settled = easeInOut(prog(t, 23.45, .4))
    val hour = if (t >= 23.55) data.peakHour else minOf(23, hourF.toInt())
    // With no genre chapter the next scene is not at 25.75s but at 31.95s; exiting
    // on the usual cue would leave ~6s of empty sky. Hold the settled pose instead.
    val holdPose = ctx.data.genres.isEmpty()
    val exit = if (holdPose) 0.0 else easeIn(prog(t, 25.3, .45))
    val busiest = data.hours.max()
    for (i in 0 until 24) {
        val a = i / 24.0 * TAU
        val p = easeBack(prog(t, 18.8 + i * .028, .6))
        if (p <= 0) continue
        val active = i == hour
        val level = data.hours[i].toDouble() / busiest
        val seen = clamp(hourF - i + 1)
        var h = (.3 + 2.7 * level.pow(1.6) * seen) * p * (1 - exit)
        var colour = blend(rgb("#7a78b8"), heat(level), seen)
        if (active) {
            h += .7 * (1 - exit)
            colour = GOLD
        }
        val r = 4.25 * (1 + exit * .9)
        tiles.add(Tile(v(sin(a) * r, h / 2, -cos(a) * r), v(.82, maxOf(.05, h), .82), v(0.0, -a, 0.0),
            tint = colour, radius = .2, glow = if (active) .5 else 0.0, gloss = .5))
    }
    // A shorter hand further out, so it never crosses the hour names (README, deviation D4).
    val a = mix(hourF, data.peakHour.toDouble(), settled) / 24 * TAU
    val gone = 1 - exit
    tiles.add(Tile(v(sin(a) * 3.35, .12, -cos(a) * 3.35), v(.13 * gone, .16 * gone, .72 * gone), v(0.0, -a, 0.0),
        tint = GOLD, radius = .06, glow = .6))
    val dayTime = (a / TAU * 24).mod(24.0).let { it >= 6 && it < 19 }
    val orbAt = v(sin(a) * 5.55, .65 + .25 * sin(t * 3), -cos(a) * 5.55)
    tiles.add(Tile(orbAt, v(.85 * gone, .85 * gone, .85 * gone), tint = rgb(if (dayTime) "#ffcf33" else "#dfe6ff"),
        mesh = Mesh.SPHERE, glow = .75, gloss = .8))
    tiles.add(Tile(v(0.0, -.02, 0.0), v(60.0, 1.0, 60.0), mesh = Mesh.FLOOR))

    val sky = sky(t)
    val dark = luminance(sky) < .5
    if (dark) tiles.motes(t, Rgb(1.0, .95, .8), 60, 12, 1.0, .02, .08, -9.0, -6.0, 9.0, 15.0)
    val look = backdrop(sky, ambient = if (dark) .6 else .66, vignette = .22, shadowExtent = 10.0)
    val yaw = if (ctx.reducedMotion) .20 else mix(-.35, .2, smooth(prog(t, 18.8, 6.8)))
    val cam = orbit(v(0.0, 0.0, 0.0), mix(46.0, 43.0, smooth(prog(t, 18.8, 6.0))), yaw,
        mix(1.15, .92, easeInOut(prog(t, 18.8, 2.0))), 29.0, shiftY = -.14)

    val ink = if (dark) PAPER else INK
    return Frame(tiles, cam, look) {
        brand(ink)
        if (t < 23.75) {
            headline(listOf(ctx.data.text["sun_1"], ctx.data.text["sun_2"]), t, ReplayCues.PEAK_HOUR_HEADLINE, ink, 112.0, 195.0, out = 23.6)
        } else {
            headline(listOf(data.listenerTypeSentence), t, ReplayCues.PEAK_HOUR_REVEAL, PAPER, 112.0, 195.0,
                accent = Accent(data.listenerType, argb("#ffe14d"), INK), out = if (holdPose) null else 25.45)
        }
        val (cx, cy) = cam.project(v(0.0, .4, 0.0))
        val shown = if (holdPose) 1.0 else 1 - smooth(prog(t, 25.3, .25))
        val scale = 1 + if (t >= 23.55) .18 * exp(-(t - 23.55) * 7) else 0.0
        text(cx, cy - 75, hourLabel(hour), 140.0, if (t < 23.55) ink else argb("#ffe14d"), Face.DISPLAY, Anchor.M,
            smooth(prog(t, 19.3, .3)) * shown, scale)
        text(cx, cy + 75, if (t >= 23.55) ctx.data.text["peak_hour"] else ctx.data.text["through_day"], 26.0, ink, Face.BLACK, Anchor.M,
            smooth(prog(t, 19.5, .3)) * shown)
        for ((label, h) in listOf(ctx.data.text["midnight"] to 0, ctx.data.text["six_am"] to 6,
            ctx.data.text["noon"] to 12, ctx.data.text["six_pm"] to 18)) {
            val la = h / 24.0 * TAU
            val (x, y) = cam.project(v(sin(la) * 2.45, 0.0, -cos(la) * 2.45))
            text(x, y - 10, label, 21.0, ink, Face.BOLD, Anchor.M, .75 * smooth(prog(t, 19.4, .4)) * shown)
        }
    }
}
