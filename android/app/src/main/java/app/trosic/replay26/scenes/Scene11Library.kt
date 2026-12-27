package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import kotlin.math.sin

private class Stat(val value: Int, val label: String, val colour: String, val start: Double)

fun scene11Library(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val totals = data.totals
    val stats = listOf(Stat(totals.songs, data.text["different_songs"], "#ffd21f", ReplayCues.LIBRARY_SONGS_COUNTER),
        Stat(totals.albums, data.text["albums"], "#19d3c5", ReplayCues.LIBRARY_ALBUMS_COUNTER), Stat(totals.artists, data.text["artists"], "#ff5b7f", ReplayCues.LIBRARY_ARTISTS_COUNTER))
    val tiles = ArrayList<Tile>()
    tiles.floatingLibrary(ctx, t, 96, 60.2, 80, .85)
    val look = backdrop(rgb("#14102e"), ambient = .66, vignette = .35, fogStart = 34.0, fogEnd = 54.0,
        shadowExtent = 14.0, shadowStrength = .4)
    val cam = front(32.0, yaw = sin((t - 60) * .5) * .08 * ctx.motion)
    return Frame(tiles, cam, look) {
        brand(PAPER)
        headline(listOf(data.text["your_year"], data.text["in_music"]), t, ReplayCues.LIBRARY_HEADLINE, PAPER, 112.0, 195.0, 540.0, Anchor.M,
            out = 63.75)
        stats.forEachIndexed { i, stat ->
            val y = 590.0 + i * 350
            val p = easeBack(prog(t, stat.start - .15, .45))
            if (p > 0) {
                val half = 390 * p * (1 - easeIn(prog(t, 63.7, .25)))
                rect(540 - half, y - 45, 540 + half, y + 270, argb("#0a081c", 222.0 / 255), 52.0,
                    argb(stat.colour), 4.0)
                if (half > 385) {
                    odometer(540.0, y - 2, stat.value, 170.0, t, stat.start, .95, argb(stat.colour))
                    text(540.0, y + 208, stat.label, 34.0, PAPER, Face.BLACK, Anchor.M)
                }
            }
        }
    }
}
