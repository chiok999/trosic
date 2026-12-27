package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Countdown #5 -> #1: the moment each portrait arrives. */
internal fun artistTimes(count: Int): DoubleArray {
    val slots = count.coerceIn(1, 5)
    return DoubleArray(slots) { index -> if (slots == 1) 32.0 else 32.0 + 6.0 * index / (slots - 1) }
}

/**
 * The shot shared by scenes 6 and 7: a portrait of 8 x 8 tiles that flip to the next artist,
 * on a background washing to that artist's colour.
 */
internal class ArtistShot(t: Double, ctx: SceneContext) {
    /** Only actual ranked artists appear; no filler countdown slots. */
    val order = ctx.data.artists.filterNot { it.name == "Not enough history" }.reversed()
        .ifEmpty { listOf(ctx.data.artists.first()) }
    val times = artistTimes(order.size)
    /** Index into [order] of the artist currently on screen. */
    val index = times.indices.filter { it == 0 || t >= times[it] - .05 }.max()
    val artist = order[index]
    val start = times[index]

    private val background = blend(rgb(order[maxOf(0, index - 1)].colour), rgb(artist.colour),
        prog(t, start - .15, .3))
    val ink = if (luminance(rgb(artist.colour)) > .42) app.trosic.replay26.render.INK else app.trosic.replay26.render.PAPER
    val tiles = ArrayList<Tile>().apply {
        splitFlap(t, ctx)
        motes(t, shade(background, .45), 30, 33, 1.0, .05, .2, -9.0, -4.0)
    }
    val camera = front(26.0, yaw = sin((t - 32) * 1.25) * .10 * ctx.motion, pitch = .02,
        zoom = 1 + .035 * exp(-maxOf(0.0, t - start) * 5) * ctx.motion)
    val look = backdrop(background, ambient = .7, vignette = .24, shadowExtent = 10.0, shadowStrength = .6)

    private fun MutableList<Tile>.splitFlap(t: Double, ctx: SceneContext) {
        val grid = 8
        val cell = 8.6 / grid
        val c = at(540.0, 910.0)
        val scatter = easeIn(prog(t, 41.3, .45))
        for (row in 0 until grid) for (col in 0 until grid) {
            val i = row * grid + col
            val delay = (col + (grid - 1 - row)).toDouble() / (2 * grid - 2) * .28
            var shown = 0
            var angle = 0.0
            var lift = 0.0
            for (k in 1 until order.size) {
                val p = easeInOut(prog(t, times[k] - .22 + delay, .36))
                if (p > 0) {
                    if (p > .5) { shown = k; angle = p * PI - PI } else { shown = k - 1; angle = p * PI }
                    lift = sin(p * PI) * 1.3
                    if (p >= 1) { angle = 0.0; lift = 0.0 }
                }
            }
            val intro = prog(t, times[0] - .15 + delay, .6)
            if (intro <= 0) continue
            val kIn = easeBack(intro)
            var x = c.x + (col - (grid - 1) / 2.0) * cell
            var y = c.y + (row - (grid - 1) / 2.0) * cell
            var z = lift + (1 - easeOut(intro)) * 9
            if (scatter > 0) {
                x += (x - c.x) * scatter * 1.6 + span(i, 41, -2.0, 2.0) * scatter
                y += (y - c.y) * scatter * 1.6 + span(i, 42, -2.0, 2.0) * scatter
                z += scatter * span(i, 43, 3.0, 14.0)
                angle += scatter * span(i, 44, -5.0, 5.0) * ctx.motion
            }
            val gap = if (angle == 0.0) .985 else .93
            val side = cell * gap * kIn
            add(Tile(v(x, y, z), v(side, side, .2), v(scatter * span(i, 45, -5.0, 5.0) * ctx.motion, angle, 0.0),
                ctx.textures.artist(order[shown].key), radius = .025, gloss = .15,
                uvOffsetX = col.toDouble() / grid, uvOffsetY = row.toDouble() / grid, uvScale = 1.0 / grid))
        }
    }
}
