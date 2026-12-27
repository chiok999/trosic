package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import app.trosic.replay26.data.Song
import kotlin.math.sin

private class Row(val i: Int, val song: Song, val py: Double, val grow: Double, val width: Double,
                  val start: Double, val push: Double)

fun scene09Chart(t: Double, ctx: SceneContext): Frame {
    val songs = ctx.data.songs
    val tiles = ArrayList<Tile>()
    val top = songs.maxOf { it.plays }
    val exit = easeIn(prog(t, 53.3, .45))
    val yaw = mix(.07, -.02, smooth(prog(t, 48.65, 4.0))) * ctx.motion
    val cam = front(24.0, yaw = yaw, pitch = .03)
    val rows = ArrayList<Row>()
    songs.forEachIndexed { i, song ->
        val start = 48.85 + i * .34
        val py = 560.0 + i * 238
        val p = prog(t, start, .7)
        if (p <= 0) return@forEachIndexed
        val push = exit * (14 + i * 2) * (if (i % 2 == 1) 1 else -1)
        val grow = easeOut(prog(t, start + .15, 1.1))
        val width = (290.0 + 310.0 * song.plays / top) * grow
        if (width > 20) {
            val b = at(292 + width / 2, py)
            tiles.add(Tile(v(b.x + push, b.y, -.35), v(width / 100, 1.86, .7), tint = ctx.accent(song.coverKey),
                radius = .3, gloss = .45))
        }
        val c = at(160.0, py)
        val k = easeBack(p)
        val turn = ((1 - easeOut(p)) * TAU + sin(t * 2 + i) * .13) * ctx.motion
        tiles.add(Tile(v(c.x + push, c.y, .1), v(2.0 * k, 2.0 * k, .45), v(0.0, turn, 0.0),
            ctx.textures.cover(song.coverKey), radius = .09))
        rows.add(Row(i, song, py, grow, width, start, push * 100))
    }
    tiles.motes(t, rgb("#ff5d8f"), 26, 51, .6, .06, .2, -9.0, -5.0)
    val look = backdrop(rgb("#f4efe1"), ambient = .74, vignette = .12, shadowExtent = 12.0, shadowStrength = .5)
    return Frame(tiles, cam, look) {
        brand(INK)
        headline(listOf(ctx.data.text["top_songs_1"], ctx.data.text["top_songs_2"]), t, ReplayCues.TOP_FIVE_HEADLINE, INK, 116.0, 195.0,
            accent = Accent(ctx.data.text["closest"], argb("#b00038"), PAPER), out = ReplayCues.TOP_FIVE_HEADLINE_OUT)
        for (r in rows) {
            val a = smooth(prog(t, r.start + .3, .25))
            if (a <= .5) continue
            val room = maxOf(120.0, r.width - 50)
            text(322 + r.push, r.py - 46, r.song.title, 46.0, PAPER, Face.BLACK, alpha = a, maxWidth = room,
                shadow = .6)
            text(322 + r.push, r.py + 20, r.song.artist, 29.0, PAPER, Face.MEDIUM, alpha = a, maxWidth = room,
                shadow = .6)
            text(292 + r.width + 20 + r.push, r.py - 27, (r.song.plays * r.grow).toInt().toString(), 72.0, INK,
                Face.DISPLAY, alpha = a)
            dot(66 + r.push, r.py - 92, 30.0, INK)
            text(66 + r.push, r.py - 107, (r.i + 1).toString(), 34.0, PAPER, Face.BLACK, Anchor.M)
        }
    }
}
