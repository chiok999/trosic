package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale

fun scene07Winner(t: Double, ctx: SceneContext): Frame {
    val data = ctx.data
    val shot = ArtistShot(t, ctx)
    shot.tiles.confetti(ctx, t, 38.15, v(0.0, .8, .6), listOf("#ffe14d", "#ffffff", "#19c3ff", "#ff2e93"),
        150, 5, 1.05, 3.0)
    val ink = shot.ink
    val hasArtist = data.artists.firstOrNull()?.isPlaceholder != true
    val fade = 1 - smooth(prog(t, 41.3, .2))
    return Frame(shot.tiles, shot.camera, shot.look) {
        brand(ink)
        headline(listOf(if (hasArtist) data.text["number_one"] else data.text["your_replay"]), t, ReplayCues.WINNER_HEADLINE, ink, 124.0, 230.0, 540.0, Anchor.M, out = ReplayCues.WINNER_HEADLINE_OUT)
        if (hasArtist) pill(540.0, 405.0, data.text["artist_number_one"], 34.0, t, ReplayCues.WINNER_BADGE, PAPER, INK, Face.BLACK, alpha = fade)
        pop(540.0, 1365.0, if (hasArtist) data.artists[0].name.uppercase(Locale.getDefault()) else data.text["no_history"],
            if (hasArtist) 176.0 else 84.0, t, 38.2, ink, shadow = .35, out = ReplayCues.WINNER_HEADLINE_OUT)
        if (hasArtist) {
            val minutes = (data.topArtistMinutes * easeOut(prog(t, 38.5, 1.3))).toInt()
            rise(540.0, 1545.0, data.text.format("minutes_together", minutes), 40.0, t, ReplayCues.WINNER_MINUTES, ink,
                anchor = Anchor.M, out = ReplayCues.WINNER_HEADLINE_OUT)
        }
        data.artists.drop(1).filter { !it.isPlaceholder }.forEachIndexed { j, other ->
            val p = easeBack(prog(t, 39.2 + j * .12, .45))
            if (p > 0 && fade > 0) {
                val x = 180.0 + j * 240
                val s = 140 * p
                image("artist_${other.key}", x - s / 2, 1710 - s / 2, x + s / 2, 1710 + s / 2, 28.0, fade)
                text(x, 1795.0, "#${j + 2} ${other.name}", 23.0, ink, Face.BOLD, Anchor.M,
                    smooth(prog(t, 39.35 + j * .12, .2)) * fade, maxWidth = 225.0)
            }
        }
    }
}
