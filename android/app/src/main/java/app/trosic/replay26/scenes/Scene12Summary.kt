package app.trosic.replay26.scenes

import app.trosic.replay26.engine.*
import app.trosic.replay26.render.*
import app.trosic.replay26.data.ReplayData
import kotlin.math.pow
import kotlin.math.sin

private const val CARD_X0 = 80.0
private const val CARD_Y0 = 130.0
private const val CARD_X1 = 1000.0
private const val CARD_Y1 = 1605.0

/** The full share card. [t] staggers the entrance of each block. */
private fun Overlay.summaryCard(t: Double, data: ReplayData) {
    val red = argb("#e02d1e")
    val grey = argb("#6c675c")
    rect(CARD_X0 + 10, CARD_Y0 + 22, CARD_X1 + 10, CARD_Y1 + 22, 90 shl 24, 56.0)
    rect(CARD_X0, CARD_Y0, CARD_X1, CARD_Y1, argb("#f7f3e8"), 56.0)

    fun row(n: Double) = 64.55 + n * .14

    rise(140.0, 185.0, "${data.text["my_year"]} ${data.year}", 150.0, t, row(0.0), INK, Face.DISPLAY)
    rise(143.0, 362.0, data.text["in_sound"], 66.0, t, row(1.0), red, Face.BLACK)
    val p = easeBack(prog(t, row(1.0), .5))
    if (p > 0 && data.artists.firstOrNull()?.isPlaceholder != true) {
        val s = 250 * p
        image("artist_${data.artists[0].key}", 815 - s / 2, 312 - s / 2, 815 + s / 2, 312 + s / 2, 36.0)
    }
    rect(140.0, 468.0, 940.0, 472.0, INK)
    rise(143.0, 500.0, data.text["minutes_listened"], 27.0, t, row(2.0), grey)
    rise(540.0, 438.0, String.format(java.util.Locale.getDefault(), data.text["history_since"], data.dataStartLabel ?: data.year),
        22.0, t, row(1.5), grey, Face.BLACK, anchor = Anchor.M)
    odometer(140.0, 548.0, data.minutes, 140.0, t, row(2.0), 1.2, INK, Anchor.L)
    pill(810.0, 612.0, data.listenDurationShortLabel, 27.0, t, row(4.0), INK, PAPER, Face.BLACK)
    rect(140.0, 725.0, 940.0, 729.0, INK)
    val realArtists = data.artists.filterNot { it.isPlaceholder }
    val columns = listOf(
        Triple(data.text["top_artists"], realArtists.map { it.name },
            realArtists.map { "artist_${it.key}" }),
        Triple(data.text["top_songs"], data.songs.map { it.title }, data.songs.map { "cover_${it.coverKey}" }))
    columns.forEachIndexed { col, (head, names, keys) ->
        val x = 143.0 + col * 420
        rise(x, 757.0, head, 27.0, t, row(3.0), grey)
        for (i in 0 until minOf(5, names.size)) {
            val y = 808.0 + i * 70
            val a = prog(t, row(4 + i * .5), .35)
            if (a <= 0) continue
            val dx = (1 - easeOut(a)) * 60
            image(keys[i], x + dx, y, x + 54 + dx, y + 54, 12.0, easeOut(a))
            text(x + 70 + dx, y + 17, "${i + 1}", 27.0, red, Face.BLACK, alpha = easeOut(a))
            text(x + 106 + dx, y + 17, names[i], 29.0, INK, Face.BOLD, alpha = easeOut(a), maxWidth = 270.0)
        }
    }
    rect(140.0, 1177.0, 940.0, 1181.0, INK)
    val facts = listOf(data.text["top_genre"] to (data.genres.firstOrNull()?.name ?: data.text["genre_unavailable"]),
        data.text["biggest_day"] to data.biggestDay.label,
        data.text["peak_hour_label"] to data.peakHourLabel, data.text["top_album"] to data.topAlbum)
    facts.forEachIndexed { i, (head, value) ->
        val x = 143.0 + (i % 2) * 420
        val y = 1210.0 + (i / 2) * 105
        rise(x, y, head, 25.0, t, row(7 + i * .5), grey)
        rise(x, y + 38, value, 43.0, t, row(7 + i * .5) + .06, INK, Face.BLACK, maxWidth = 380.0)
    }
    val monthly = data.monthlyMinutes
    val maxMonth = monthly.maxOrNull()?.coerceAtLeast(1) ?: 1
    for (i in 0 until 12) {
        val minutes = monthly.getOrElse(i) { 0 }
        val isPeak = minutes > 0 && minutes == monthly.maxOrNull()
        val targetHeight = if (minutes == 0) 2.0 else 8.0 + 104.0 * (minutes.toDouble() / maxMonth).coerceIn(0.0, 1.0)
        val h = targetHeight * easeOut(prog(t, row(9.0) + i * .035, .4))
        val x = 156 + i * 64.5
        rect(x, 1520 - h, x + 28, 1520.0, if (isPeak) red else grey, 4.0)
        text(x + 14, 1526.0, java.time.Month.of(i + 1)
            .getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()), 16.0, grey, Face.BOLD, Anchor.M)
    }
    rise(143.0, 1548.0, data.listenerTypeLabel, 30.0, t, row(11.0), INK, Face.BLACK)
    rise(937.0, 1548.0, "${data.brand} ${data.title}", 27.0, t, row(11.0), grey, anchor = Anchor.R)
}

fun scene12Summary(t: Double, ctx: SceneContext): Frame {
    val tiles = ArrayList<Tile>()
    tiles.floatingLibrary(ctx, t, 110, 64.0, 140, 1.0)
    tiles.confetti(ctx, t, 65.0, v(0.0, 5.5, 1.0), listOf("#ffe14d", "#ff2e93", "#19c3ff", "#ffffff"), 160, 90, 1.1, 3.2)
    val look = backdrop(rgb("#e8372a"), ambient = .68, vignette = .3, fogStart = 36.0, fogEnd = 60.0,
        shadowExtent = 14.0, shadowStrength = .4)
    val cam = front(32.0, yaw = sin((t - 64) * .45) * .07 * ctx.motion)
    return Frame(tiles, cam, look) {
        // No brand row here: the card would cover half of it (README, D6).
        val p = easeBack(prog(t, 64.1, .75), 1.1)
        if (p > 0) {
            val breathe = 1 + .006 * sin((t - 66) * 2.1) * smooth(prog(t, 67.0, 1.0)) * ctx.motion
            layer(mix(.86, 1.0, p) * breathe, 0.0, (1 - p) * 1500 - 35, 540.0, (CARD_Y0 + CARD_Y1) / 2) {
                summaryCard(t, ctx.data)
            }
        }
    }
}
