package app.trosic.replay26.engine

import kotlin.math.floor
import kotlin.math.sin

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/** Shared easing curves and colour helpers. */
fun clamp(x: Double, a: Double = 0.0, b: Double = 1.0) = maxOf(a, minOf(b, x))
fun mix(a: Double, b: Double, p: Double) = a + (b - a) * p

/** Linear 0..1 progress of [t] through a time window. */
fun prog(t: Double, start: Double, duration: Double) = clamp((t - start) / duration)
fun smooth(x: Double) = clamp(x).let { it * it * (3 - 2 * it) }
fun easeIn(x: Double) = clamp(x).pow(3)
fun easeOut(x: Double) = 1 - (1 - clamp(x)).pow(3)
fun easeInOut(x: Double): Double {
    val v = clamp(x)
    return if (v < .5) 4 * v * v * v else 1 - (-2 * v + 2).pow(3) / 2
}

fun easeBack(x: Double, overshoot: Double = 1.7): Double {
    val v = clamp(x)
    return 1 + (overshoot + 1) * (v - 1).pow(3) + overshoot * (v - 1).pow(2)
}

/** Settles at 1 with a couple of soft bounces. */
fun spring(x: Double): Double {
    val v = clamp(x)
    return if (v >= 1) 1.0 else 1 - exp(-6 * v) * cos(11 * v) * (1 - v)
}

/** Colour as floats in 0..1. */
data class Rgb(val r: Double, val g: Double, val b: Double) {
    fun argb(alpha: Double = 1.0): Int =
        ((255 * clamp(alpha)).toInt() shl 24) or ((r * 255 + .5).toInt() shl 16) or
            ((g * 255 + .5).toInt() shl 8) or (b * 255 + .5).toInt()
}

fun rgb(value: String): Rgb {
    val v = value.removePrefix("#").toInt(16)
    return Rgb((v shr 16 and 255) / 255.0, (v shr 8 and 255) / 255.0, (v and 255) / 255.0)
}

fun argb(value: String, alpha: Double = 1.0) = rgb(value).argb(alpha)

fun blend(a: Rgb, b: Rgb, p: Double): Rgb {
    val k = clamp(p)
    return Rgb(mix(a.r, b.r, k), mix(a.g, b.g, k), mix(a.b, b.b, k))
}

/** k > 0 lightens towards white, k < 0 darkens towards black. */
fun shade(c: Rgb, k: Double): Rgb {
    val target = if (k > 0) 1.0 else 0.0
    return Rgb(mix(c.r, target, abs(k)), mix(c.g, target, abs(k)), mix(c.b, target, abs(k)))
}

fun luminance(c: Rgb) = .2126 * c.r + .7152 * c.g + .0722 * c.b

/** Stable 0..1 noise. Independent of time and of draw order. */
fun rnd(index: Int, salt: Int = 0): Double {
    val x = sin(index * 12.9898 + salt * 78.233 + .5) * 43758.5453
    return x - floor(x)
}

fun span(index: Int, salt: Int, low: Double, high: Double) = mix(low, high, rnd(index, salt))
