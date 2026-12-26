package app.trosic.replay26.scenes

import app.trosic.replay26.engine.Rgb
import app.trosic.replay26.engine.blend
import app.trosic.replay26.engine.clamp
import app.trosic.replay26.engine.rgb

private val HEAT = listOf("#2b4cff", "#19c3ff", "#2ee6a6", "#ffd23f", "#ff6b4a", "#ff2e93").map { rgb(it) }
internal val GOLD = rgb("#ffe14d")

/** The calendar and clock heat ramp, 0..1. */
internal fun heat(value: Double): Rgb {
    val x = clamp(value) * (HEAT.size - 1)
    val i = minOf(x.toInt(), HEAT.size - 2)
    return blend(HEAT[i], HEAT[i + 1], x - i)
}
