package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import java.util.Locale

fun scene06Countdown(t: Double, ctx: SceneContext): Frame {
    val shot = ArtistShot(t, ctx)
    return Frame(shot.tiles, shot.camera, shot.look) {
        brand(shot.ink)
        headline(listOf("Who was in your", "ears the most?"), t, 32.0, shot.ink, 112.0, 195.0, out = 37.8)
        // At 37.95 the tiles already show #1, but scene 7 owns its captions.
        if (shot.index < shot.order.lastIndex) {
            val out = ARTIST_TIMES[shot.index + 1] - .24   // gone before the tiles flip to the next one
            if (shot.artist.name == "Not enough history") {
                rise(390.0, 1430.0, "KEEP LISTENING TO BUILD YOUR COUNTDOWN", 38.0, t, shot.start + .16,
                    shot.ink, Face.BLACK, anchor = Anchor.M, maxWidth = 760.0, out = out)
            } else {
                pop(70.0, 1385.0, "#${shot.order.size - shot.index}", 250.0, t, shot.start + .08, shot.ink,
                    anchor = Anchor.L, out = out)
                rise(390.0, 1430.0, shot.artist.name.uppercase(Locale.US), 84.0, t, shot.start + .16, shot.ink,
                    Face.DISPLAY, maxWidth = 620.0, out = out)
                rise(394.0, 1545.0, "on repeat all year", 32.0, t, shot.start + .24, shot.ink, Face.MEDIUM, out = out)
            }
        }
    }
}
