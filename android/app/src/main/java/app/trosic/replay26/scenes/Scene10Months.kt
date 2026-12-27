package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues
import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale

internal const val MONTHS_START = ReplayCues.MONTHS
internal const val MONTH_LEN = 6.5 / 12

/** A readable 12-cover wall lights up in calendar order instead of rushing through a tunnel. */
fun scene10Months(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val mi = clamp((t - MONTHS_START) / MONTH_LEN, 0.0, 11.999).toInt()
    val month = data.months[mi]
    val monthColour = rgb(month.colour)
    val previous = rgb(data.months[(mi - 1).coerceAtLeast(0)].colour)
    val bg = blend(previous, monthColour, smooth(prog(t, MONTHS_START + mi * MONTH_LEN, .22)))
    val softenedBg = if (ctx.reducedMotion) blend(bg, rgb("#eee8df"), .34) else bg
    val ink = if (luminance(softenedBg) > .42) INK else PAPER
    val tiles = ArrayList<Tile>(12)

    for (index in 0 until 12) {
        val col = index % 4
        val row = index / 4
        val x = 540.0 + (col - 1.5) * 235.0
        val y = 755.0 + (row - 1.0) * 345.0
        val lit = when {
            index < mi -> .78
            index == mi -> easeOut(prog(t, MONTHS_START + index * MONTH_LEN, .32))
            else -> .22
        }
        val side = (if (index == mi) 2.05 else 1.55) * (if (index == mi) .82 + .18 * lit else 1.0)
        val tint = blend(Rgb(.22, .22, .26), WHITE, lit)
        tiles.add(
            Tile(
                at(x, y), v(side, side, .16), tint = tint,
                tex = ctx.textures.album(index), radius = .08, gloss = if (index == mi) .45 else .18,
            ),
        )
    }

    val look = backdrop(softenedBg, ambient = .72, vignette = .22, shadowExtent = 10.0, shadowStrength = .45)
    val song = month.song.ifBlank { ctx.data.text["nothing_played"] }
    return Frame(tiles, front(34.0), look) {
        brand(ink)
        text(540.0, 178.0, ctx.data.text["year_month"], 32.0, ink, Face.BLACK, Anchor.M)
        text(540.0, 246.0, month.full.uppercase(Locale.getDefault()), 108.0, ink, Face.DISPLAY, Anchor.M, maxWidth = 850.0)
        rect(115.0, 1450.0, 965.0, 1595.0, INK, 58.0)
        text(540.0, 1492.0, song, 45.0, PAPER, Face.BLACK, Anchor.M, maxWidth = 790.0)
        for (index in 0 until 12) {
            val x = 138.0 + index * 73
            val alpha = when {
                index < mi -> 190
                index == mi -> 255
                else -> 72
            }
            rect(x - 26, 1642.0, x + 26, 1656.0, (ink and 0x00ffffff) or (alpha shl 24), 7.0)
            text(x, 1677.0, data.months[index].abbr, 19.0, ink, Face.BLACK, Anchor.M,
                if (index == mi) 1.0 else .55)
        }
    }
}
