package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Layout centre (px), radius (px) and arrival time, largest genre first. */
private class Bubble(val x: Double, val y: Double, val radius: Double, val start: Double)

private val BUBBLES = listOf(Bubble(540.0, 735.0, 275.0, ReplayCues.GENRE_BUBBLE_FIFTH), Bubble(300.0, 1180.0, 222.0, ReplayCues.GENRE_BUBBLE_FOURTH),
    Bubble(795.0, 1155.0, 196.0, ReplayCues.GENRE_BUBBLE_THIRD), Bubble(370.0, 1550.0, 160.0, ReplayCues.GENRE_BUBBLE_SECOND), Bubble(735.0, 1500.0, 140.0, ReplayCues.GENRE_BUBBLE_FIRST))

private class Label(val name: String, val percent: Int, val colour: Rgb, val x: Double, val y: Double,
                    val radius: Double, val start: Double)

fun scene05Genres(t: Double, ctx: SceneContext): Frame {
    val tiles = ArrayList<Tile>()
    val burst = easeIn(prog(t, ReplayCues.GENRE_BURST, .55))
    val labels = ArrayList<Label>()
    ctx.data.genres.zip(BUBBLES).forEachIndexed { i, (genre, b) ->
        val p = prog(t, b.start, .9)
        if (p <= 0) return@forEachIndexed
        val k = spring(p)
        val px = b.x + sin(t * 1.9 + i * 2.1) * 12 + (b.x - 540) * burst * 2.4
        val py = b.y + cos(t * 1.6 + i * 1.3) * 15 + (b.y - 1100) * burst * 2.0 - (1 - easeOut(p)) * 260
        val d = b.radius * 2 / 100 * k
        val pos = at(px, py)
        val colour = rgb(genre.colour)
        tiles.add(Tile(pos, v(d, d, d), tint = colour, mesh = Mesh.SPHERE, gloss = .75))
        for (j in 0 until 7) {                   // little satellites
            val a = t * ctx.motion * (.9 + .15 * i) * (if (i % 2 == 0) 1 else -1) + j / 7.0 * TAU
            val r = d / 2 * 1.16
            val s = .17 * k * (1 - burst)
            tiles.add(Tile(v(pos.x + cos(a) * r, pos.y + sin(a) * r * .32, sin(a) * r), v(s, s, s),
                v(a, a * 1.3, 0.0), ctx.textures.album(i * 2 + j), radius = .03))
        }
        labels.add(Label(genre.name, genre.percent, colour, px, py, b.radius * k, b.start))
    }
    tiles.motes(t, WHITE, 34, 21, 1.0, .04, .14, -9.0, -5.0)
    val look = backdrop(rgb("#f4b8cf"), ambient = .56, vignette = .16, shadowExtent = 12.0, shadowStrength = .5,
        light = v(-.5, -.75, -.65))

    return Frame(tiles, front(24.0), look) {
        brand(INK)
        headline(
            if (ctx.data.genres.isEmpty()) listOf(ctx.data.text["genre_details"], ctx.data.text["genre_unavailable_title"]) else
                listOf(ctx.data.text["genres_1"], ctx.data.text["genres_2"]),
            t, 25.95, INK, 122.0, 195.0,
            accent = if (ctx.data.genres.isEmpty()) null else Accent(ctx.data.text["genres_accent"], INK, PAPER), out = ReplayCues.GENRE_BURST,
        )
        if (ctx.data.genres.isEmpty()) {
            rise(540.0, 1120.0, ctx.data.text["more_history"], 54.0, t, ReplayCues.GENRE_MORE_HISTORY, INK,
                anchor = Anchor.M, maxWidth = 820.0)
        }
        for (l in labels) {
            val alpha = smooth(prog(t, l.start + .22, .25)) * (1 - smooth(prog(t, 31.4, .15)))
            val ink = if (luminance(l.colour) > .55) INK else PAPER
            val value = (l.percent * easeOut(prog(t, l.start + .2, .9))).roundToInt()
            text(l.x, l.y - l.radius * .34, "$value%", l.radius * .55, ink, Face.DISPLAY, Anchor.M, alpha, shadow = .3)
            text(l.x, l.y + l.radius * .24, l.name.uppercase(Locale.getDefault()), maxOf(36.0, l.radius * .15), ink, Face.BLACK, Anchor.M,
                alpha, maxWidth = l.radius * 1.65, shadow = .3)
        }
    }
}
