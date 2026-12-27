package app.trosic.replay26.scenes

import app.trosic.replay26.ReplayCues

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale

fun scene06Countdown(t: Double, ctx: SceneContext): Frame {
    val shot = ArtistShot(t, ctx)
    return Frame(shot.tiles, shot.camera, shot.look) {
        brand(shot.ink)
        headline(listOf(ctx.data.text["artists_1"], ctx.data.text["artists_2"]), t, ReplayCues.ARTIST_HEADLINE, shot.ink, 112.0, 195.0, out = 37.8)
        // At 37.95 the tiles already show #1, but scene 7 owns its captions.
        if (shot.index < shot.order.lastIndex) {
            val out = shot.times[shot.index + 1] - .24   // gone before the tiles flip to the next one
            if (shot.artist.isPlaceholder) {
                rise(390.0, 1430.0, ctx.data.text["artist_unavailable"], 38.0, t, shot.start + .16,
                    shot.ink, Face.BLACK, anchor = Anchor.M, maxWidth = 760.0, out = out)
            } else {
                pop(70.0, 1385.0, "#${shot.order.size - shot.index}", 250.0, t, shot.start + .08, shot.ink,
                    anchor = Anchor.L, out = out)
                rise(390.0, 1430.0, shot.artist.name.uppercase(Locale.getDefault()), 84.0, t, shot.start + .16, shot.ink,
                    Face.DISPLAY, maxWidth = 620.0, out = out)
                rise(394.0, 1545.0, ctx.data.text["repeat"], 32.0, t, shot.start + .24, shot.ink, Face.MEDIUM, out = out)
            }
        }
    }
}
