package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

internal const val MONTHS_START = 53.75
internal const val MONTH_LEN = 6.5 / 12

fun scene10Months(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val mi = clamp((t - MONTHS_START) / MONTH_LEN, 0.0, 11.999).toInt()
    val local = t - MONTHS_START - mi * MONTH_LEN
    val month = data.months[mi]
    val bg = rgb(month.colour)
    val ink = if (luminance(bg) > .42) INK else PAPER
    val tiles = ArrayList<Tile>()
    // Endless tunnel of square frames rushing at the viewer.
    val travel = (t - MONTHS_START) / MONTH_LEN * 3.4
    val halfW = 6.4
    val halfH = 10.4
    val pieces = listOf(
        doubleArrayOf(0.0, halfH, 2 * halfW, .42), doubleArrayOf(0.0, -halfH, 2 * halfW, .42),
        doubleArrayOf(halfW, 0.0, .42, 2 * halfH), doubleArrayOf(-halfW, 0.0, .42, 2 * halfH))
    val corners = listOf(halfW to halfH, -halfW to halfH, halfW to -halfH, -halfW to -halfH)
    for (k in 0 until 9) {
        val z = -28 + (k * 3.4 + travel).mod(30.6)
        val twist = (z + 28) * .018 * (if (mi % 2 == 1) 1 else -1) * ctx.motion
        val frame = shade(bg, if (k % 2 == 1) .28 else -.30)
        val ct = cos(twist)
        val st = sin(twist)
        for ((x, y, w, h) in pieces) {
            tiles.add(Tile(v(x * ct - y * st, x * st + y * ct, z), v(w, h, .5), v(0.0, 0.0, twist),
                tint = frame, radius = .2, gloss = .35))
        }
        corners.forEachIndexed { j, (x, y) ->
            tiles.add(Tile(v(x * ct - y * st, x * st + y * ct, z + .2), v(1.25, 1.25, .6),
                v(0.0, 0.0, twist + t * 1.5 * ctx.motion), ctx.textures.album(mi + j + k), radius = .1))
        }
    }
    val hit = exp(-local * 13)
    val k = easeBack(prog(local, 0.0, .28), 2.2)
    val named = data.songs.firstOrNull { it.title == month.song }
    val card = if (named != null) ctx.textures.cover(named.coverKey) else ctx.textures.album(mi)
    val c = at(540.0, 940.0)
    val turn = (1 - easeOut(prog(local, 0.0, .3))) * 1.1 * ctx.motion + .1
    tiles.add(Tile(c, v(5.4 * k, 5.4 * k, .5), v(0.0, turn, (mi % 2 * 2 - 1) * .07), card, radius = .11, gloss = .2))
    val look = backdrop(bg, ambient = .68, vignette = .3, shadowExtent = 12.0, fogStart = 34.0, fogEnd = 58.0)
    look.punch = .05 * hit
    look.aberration = .012 * hit
    return Frame(tiles, front(34.0), look) {
        brand(ink)
        text(540.0, 200.0, "ON REPEAT IN", 36.0, ink, Face.BLACK, Anchor.M)
        text(540.0, 265.0, month.full.uppercase(Locale.US), 190.0, ink, Face.DISPLAY, Anchor.M,
            scale = 1 + .22 * hit * ctx.motion, maxWidth = 800.0, shadow = .3)
        rect(90.0, 1290.0, 990.0, 1440.0, INK, 75.0)
        text(540.0, 1340.0, month.song, 62.0, PAPER, Face.BLACK, Anchor.M, maxWidth = 800.0)
        for (i in 0 until 12) {
            val x = 138.0 + i * 73
            val alpha = if (i <= mi) 255 else 70
            rect(x - 26, 1540.0, x + 26, 1554.0, (ink and 0x00ffffff) or (alpha shl 24), 7.0)
            text(x, 1575.0, data.months[i].abbr, 19.0, ink, Face.BLACK, Anchor.M, if (i == mi) 1.0 else .5)
        }
    }
}
