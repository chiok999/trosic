package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.audio.BeatGrid
import app.trosic.replay26.render.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

fun scene02Minutes(t: Double, ctx: SceneContext): Frame {
    val tiles = ArrayList<Tile>()
    val drop = easeBack(prog(t, 6.0, .9), 1.2)
    val leave = easeIn(prog(t, 11.85, .5))
    val reveal = easeInOut(prog(t, 6.1, 2.6))
    val spin = -t * 2.3 * ctx.motion
    // The record lies flat (facing +Y) like a turntable platter.
    tiles.add(Tile(v(0.0, .25 + (1 - drop) * 9 + leave * 9, 0.0), v(8.2, 8.2, .22), v(-PI / 2, spin, 0.0),
        ctx.textures.album(0), Rgb(.055, .05, .07), mesh = Mesh.VINYL, gloss = .55))
    tiles.add(Tile(v(0.0, .40 + (1 - drop) * 9 + leave * 9, 0.0), v(.16, .34, .16), tint = Rgb(.86, .86, .9),
        radius = .08, gloss = 1.0))
    for (i in 0 until 72) {                      // halo of equaliser bars
        val a = i / 72.0 * TAU
        val arrive = easeBack(prog(t, 6.45 + i * .011, .5))
        if (arrive <= 0) continue
        val wave = (.55 + .45 * sin(i * .7 + t * 9.0)) * (.55 + .45 * sin(i * .23 - t * 4.1))
        val beat = exp(-BeatGrid.phase(t) * 4)
        val h = (.25 + 2.0 * wave * wave * (.55 + .45 * beat)) * arrive * (1 - leave)
        val r = 4.75 + leave * 6
        val colour = blend(rgb("#ff2e63"), rgb("#2439ed"), .5 + .5 * sin(a + t * .6))
        tiles.add(Tile(v(sin(a) * r, h / 2, cos(a) * r), v(.25, maxOf(.05, h), .25), v(0.0, a, 0.0),
            tint = colour, radius = .10, gloss = .55))
    }
    tiles.add(Tile(v(0.0, -.05, 0.0), v(60.0, 1.0, 60.0), mesh = Mesh.FLOOR))

    val look = backdrop(rgb("#ffc61a"), ambient = .62, vignette = .18, shadowExtent = 10.0, shadowStrength = .85)
    // Wider opening and lens shift keep the record and bars below the headline (README, deviation D3).
    val yaw = if (ctx.reducedMotion) .12 else mix(-.9, .12, reveal) + (t - 8) * .025
    val cam = orbit(v(0.0, 0.0, mix(2.6, 0.0, reveal)), mix(24.0, 39.0, reveal), yaw, mix(.62, .92, reveal),
        32.0, shiftY = mix(-.34, -.03, reveal))

    return Frame(tiles, cam, look) {
        brand(INK)
        if (t < ReplayCues.MINUTES_DURATION_LINE) {
            headline(listOf(ctx.data.text["minutes_1"], ctx.data.text["minutes_2"]), t, ReplayCues.MINUTES_HEADLINE, INK, 118.0, 195.0, out = ReplayCues.MINUTES_HEADLINE_OUT)
        } else {
            headline(listOf(ctx.data.text["thats"], ctx.data.listenDurationLabel + "."), t, ReplayCues.MINUTES_DURATION_LINE, INK, 118.0,
                195.0, accent = Accent(ctx.data.listenDurationLabel.substringBefore(' '), INK, PAPER), out = 12.05)
        }
        if (t >= 8.2) {
            val y = mix(2000.0, 1420.0, easeBack(prog(t, 8.2, .5)))
            rect(100.0, y - 45, 980.0, y + 285, INK, 56.0)
            odometer(540.0, y + 2, ctx.data.minutes, 172.0, t, ReplayCues.MINUTES_COUNTER, 1.7, PAPER)
            text(540.0, y + 205, ctx.data.text["minutes_of_music"], 34.0, argb("#ffc61a"), Face.BLACK, Anchor.M)
        }
    }
}
