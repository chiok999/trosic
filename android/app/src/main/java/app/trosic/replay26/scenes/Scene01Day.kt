package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import kotlin.math.cos
import kotlin.math.sin

private val GLYPHS = listOf(
    "01110 11011 11011 11011 11011 11011 01110", "00110 01110 00110 00110 00110 00110 01111",
    "01110 11011 00011 00110 01100 11000 11111", "11110 00011 00011 01110 00011 00011 11110",
    "00111 01111 11011 11011 11111 00011 00011", "11111 11000 11110 00011 00011 11011 01110",
    "01110 11000 11000 11110 11011 11011 01110", "11111 00011 00110 00110 01100 01100 01100",
    "01110 11011 11011 01110 11011 11011 01110", "01110 11011 11011 01111 00011 00011 01110",
).map { it.split(" ") }

private class Cell(val x: Double, val y: Double, val glyph: Int)

/*
 * The spec's step 0.415 and centres +2.0 / -4.25 put the lower digits underneath the day pill,
 * so the wall is scaled down to sit between headline and pill (README, deviation D2).
 */
private fun yearCells(year: Int): List<Cell> {
    val cells = ArrayList<Cell>()
    val step = .345                              // each glyph cell is 2 x 2 tiles
    year.toString().forEachIndexed { g, digit ->
        val cx = if (g % 2 == 0) -2.15 else 2.15
        val cy = if (g < 2) 2.18 else -3.18
        GLYPHS[digit.digitToInt()].forEachIndexed { row, line ->
            line.forEachIndexed { col, bit ->
                if (bit == '1') {
                    // One larger cube per bitmap cell replaces the old 2x2 group of cubes.
                    // The 0.025-unit gutters between glyph cells preserve the block lettering
                    // while cutting first-scene instances, CPU scene work, and shadow casters by 4x.
                    cells.add(Cell(cx + (col * 2 - 4.0) * step, cy + (6.0 - row * 2) * step, g))
                }
            }
        }
    }
    return cells.sortedBy { it.x * .55 - it.y }  // diagonal build order
}

private val cellCache = java.util.concurrent.ConcurrentHashMap<Int, List<Cell>>()

fun scene01Day(t: Double, ctx: SceneContext): Frame {
    val cells = cellCache.getOrPut(ctx.data.year) { yearCells(ctx.data.year) }
    val tiles = ArrayList<Tile>()
    val n = cells.size
    val burst = easeIn(prog(t, 5.3, .7))
    cells.forEachIndexed { i, cell ->
        val order = i.toDouble() / n
        val p = prog(t, -1.05 + order * 3.8, .75)
        if (p > 0) {
            val k = easeOut(p)
            val swirl = (1 - k) * 4.5 * ctx.motion
            var sx = cell.x * k + cos(order * 14 + swirl) * 7 * (1 - k)
            var sy = cell.y * k + sin(order * 14 + swirl) * 9 * (1 - k)
            var sz = (1 - k) * span(i, 1, 5.0, 16.0)
            sz += sin(t * 3.6 - (cell.x + cell.y) * .55) * .16 * smooth(prog(t, 3.4, .6))
            sz += burst * span(i, 2, 4.0, 30.0)
            sx += burst * cell.x * span(i, 3, .6, 2.2)
            sy += burst * cell.y * span(i, 4, .4, 1.6)
            val rx = ((1 - k) * span(i, 5, -4.0, 4.0) + burst * span(i, 6, -5.0, 5.0)) * ctx.motion
            val ry = ((1 - k) * span(i, 7, -4.0, 4.0) + burst * span(i, 8, -5.0, 5.0)) * ctx.motion
            val size = .665 * easeBack(minOf(1.0, p * 1.6))
            tiles.add(Tile(v(sx, sy, sz), v(size, size, .25), v(rx, ry, 0.0),
                ctx.textures.album(cell.glyph * 3 + i / 3 % 3), radius = .04))
        }
    }
    tiles.motes(t, rgb("#f0a202"), 26, 2, 0.0, .08, .24, -7.0, -3.0)

    val look = backdrop(blend(rgb("#f4efe1"), rgb("#ffc61a"), smooth(prog(t, 4.7, .9))), ambient = .72,
        vignette = .14, shadowExtent = 13.0)
    val yaw = mix(-.30, .10, easeInOut(prog(t, 0.0, 5.4))) * ctx.motion
    val cam = front(30.0, yaw = yaw, pitch = .04, zoom = mix(1.08, .98, easeOut(prog(t, 0.0, 4.0))))

    return Frame(tiles, cam, look) {
        brand(INK)
        val intro = when {
            ctx.data.activeDays >= java.time.Year.of(ctx.data.year).length() -> listOf(ctx.data.text["daily_full_1"], ctx.data.text["daily_full_2"])
            ctx.data.activeDays >= 250 -> listOf(ctx.data.text["daily_often_1"], ctx.data.text["daily_often_2"])
            else -> listOf(ctx.data.text["daily_some_1"], ctx.data.text["daily_some_2"])
        }
        val accentWord = if (ctx.data.activeDays >= java.time.Year.of(ctx.data.year).length()) ctx.data.text["day"] else if (ctx.data.activeDays >= 250) ctx.data.text["days"] else ctx.data.text["music"]
        headline(intro, t, -1.2, INK, 112.0, 195.0,
            accent = Accent(accentWord, argb("#ff3d2e"), PAPER), out = 5.55)
        val day = (ctx.data.activeDays * clamp(t / 3.4)).toInt().coerceIn(1, ctx.data.activeDays.coerceAtLeast(1))
        rect(300.0, 1560.0, 780.0, 1690.0, INK, 65.0)
        text(540.0, 1596.0, "$day ${ctx.data.text[if (day == 1) "listening_day" else "listening_days"]}", 48.0, PAPER, Face.DISPLAY, Anchor.M)
    }
}
