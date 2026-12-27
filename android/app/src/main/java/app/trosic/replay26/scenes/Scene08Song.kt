package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import app.trosic.replay26.ReplayCues
import app.trosic.replay26.render.*
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private const val REVEAL = ReplayCues.SONG_REVEAL

fun scene08Song(t: Double, ctx: SceneContext): Frame {
    val songs = ctx.data.songs
    val song = songs[0]
    val tiles = ArrayList<Tile>()
    val cover = ctx.textures.cover(song.coverKey)
    val lift = easeBack(prog(t, 41.75, .8))
    val exit = easeIn(prog(t, 48.2, .45))
    val cy = at(540.0, 790.0).y
    // A blank-question sleeve spins 3.5 turns and lands face-on exactly at the reveal.
    val spin = PI + if (ctx.reducedMotion) PI * smooth(prog(t, 42.0, 2.0))
    else PI * 7 * easeInOut(prog(t, 42.0, 2.0))
    val sway = sin((t - REVEAL) * 1.4) * .22 * smooth(prog(t, REVEAL, .5)) * ctx.motion
    val angle = spin + sway
    val showCover = t >= REVEAL
    val slide = easeBack(prog(t, 44.35, .9), 1.1)
    val size = 5.6 * lift * (1 + if (t > 44.2) .12 * exp(-(t - 44.2) * 6) else 0.0)
    val x = -1.15 * slide
    val y = cy + sin(t * 1.7) * .12 + exit * 16
    tiles.add(Tile(v(x, y, 0.0), v(size, size, .34), v(0.0, angle, 0.0),
        if (showCover) cover else ctx.textures.mysterySleeve(),
        if (showCover) WHITE else rgb("#3d3a86"), radius = .1, gloss = .2))
    if (slide > 0) {
        tiles.add(Tile(v(x + 3.05 * slide, y, -.35), v(5.15, 5.15, .12),
            v(0.0, 0.0, -(t - REVEAL) * 3.1 * ctx.motion), cover, Rgb(.05, .05, .065), mesh = Mesh.VINYL, gloss = .6))
    }
    val orbit = easeOut(prog(t, 44.2, 1.2))
    if (orbit > 0) {
        for (ring in 0 until 2) for (i in 0 until 26) {
            val a = i / 26.0 * TAU + t * ctx.motion * (if (ring == 0) .55 else -.38)
            // Tighter rings than the spec's 4.7 / 5.95, which leave the 10.8 unit wide frame (README, D5).
            val r = (4.0 + ring * .85) * orbit * (1 + exit)
            val s = (if (ring == 0) .42 else .28) * orbit
            tiles.add(Tile(v(cos(a) * r, cy + sin(a) * r * .34 + cos(a) * r * .1 + exit * 16, sin(a) * r * .85),
                v(s, s, .1), v(a * .5, -a, a), ctx.textures.cover(songs[(i + ring) % songs.size].coverKey),
                radius = .04))
        }
    }
    tiles.confetti(ctx, t, 44.22, v(0.0, cy, .5), listOf("#ffe14d", "#ff2e93", "#ffffff", "#19c3ff"), 140, 61, 1.0)
    val fallColours = listOf("#ffe14d", "#ff2e93", "#f2eddf", "#0b4f6c").map { rgb(it) }
    for (i in 0 until if (ctx.reducedMotion) 12 else 90) {   // steady confetti fall
        val fall = (span(i, 70, -11.0, 11.0) - maxOf(0.0, t - 42) * span(i, 71, .8, 2.4) + 11).mod(22.0) - 11
        val s = span(i, 72, .1, .2) * smooth(prog(t, REVEAL, .6)) * (1 - exit)
        tiles.add(Tile(v(span(i, 73, -7.0, 7.0), fall, span(i, 74, -7.0, -2.0)), v(s, s * 1.8, .04),
            v(t * span(i, 75, -4.0, 4.0), t * span(i, 76, -4.0, 4.0), 0.0), tint = fallColours[i % 4], radius = .02))
    }

    val look = backdrop(blend(rgb("#0d0b2b"), rgb("#08a69d"), smooth(prog(t, 43.95, .35))), ambient = .68,
        vignette = .3, shadowExtent = 10.0, shadowStrength = .55)
    val cam = front(30.0, yaw = sin(t * .7) * .12 * ctx.motion, zoom = mix(1.0, 1.04, prog(t, 44.0, 4.0)))
    val ink = if (t > 44.1) INK else PAPER
    return Frame(tiles, cam, look) {
        brand(ink)
        if (t < REVEAL) {
            headline(listOf(ctx.data.text["song_intro_1"], ctx.data.text["song_intro_2"]), t, ReplayCues.SONG_TEASE, PAPER, 124.0, 195.0, out = ReplayCues.SONG_TEASE_OUT)
        } else {
            headline(listOf(ctx.data.text["song_reveal_1"], ctx.data.text["song_reveal_2"]), t, ReplayCues.SONG_HEADLINE, INK, 124.0, 195.0, out = ReplayCues.SONG_HEADLINE_OUT)
            pop(540.0, 1270.0, song.title.uppercase(Locale.getDefault()), 196.0, t, 44.3, PAPER, shadow = .5, out = ReplayCues.SONG_ARTIST_OUT)
            rise(540.0, 1500.0, song.artist, 50.0, t, ReplayCues.SONG_ARTIST, INK, anchor = Anchor.M, out = ReplayCues.SONG_ARTIST_OUT)
            val plays = (song.plays * easeOut(prog(t, 44.8, 1.4))).toInt()
            pill(540.0, 1630.0, "$plays ${ctx.data.text[if (plays == 1) "play" else "plays"]}", 40.0, t, ReplayCues.SONG_COUNT, INK, PAPER, Face.BLACK,
                alpha = 1 - smooth(prog(t, 48.2, .2)))
        }
    }
}
