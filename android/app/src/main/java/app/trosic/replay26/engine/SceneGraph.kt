package app.trosic.replay26.engine

import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.render.Overlay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

const val TAU = 2 * PI

val WHITE = Rgb(1.0, 1.0, 1.0)

enum class Mesh { BOX, SPHERE, VINYL, FLOOR }

/** One instance of the small mesh library. */
class Tile(
    val p: V3,                                   // centre
    val s: V3 = V3(1.0, 1.0, .2),                // full size
    val r: V3 = V3(0.0, 0.0, 0.0),               // Euler radians, applied X then Y then Z
    val tex: Int = -1,                           // texture layer, -1 = solid colour
    val tint: Rgb = WHITE,                       // multiplies the texture, or IS the colour
    val radius: Double = .06,                    // corner rounding in world units
    val glow: Double = 0.0,                      // 0 = lit, 1 = fully emissive
    val gloss: Double = .25,
    val mesh: Mesh = Mesh.BOX,
    val uvOffsetX: Double = 0.0,
    val uvOffsetY: Double = 0.0,
    val uvScale: Double = 1.0,
)

class Look(
    val top: Rgb = Rgb(0.0, 0.0, 0.0),           // background gradient
    val bottom: Rgb = Rgb(0.0, 0.0, 0.0),
    val light: V3 = V3(-.45, -.8, -.55),
    val ambient: Double = .62,
    val shadowExtent: Double = 16.0,
    val shadowStrength: Double = .75,
    val fogStart: Double = 1000.0,
    val fogEnd: Double = 1001.0,
    val vignette: Double = .22,
    var punch: Double = 0.0,                     // beat zoom in post
    var aberration: Double = 0.0,                // RGB split in post
)

/** Everything needed to draw one instant: 3D tiles, camera, look and the 2D overlay. */
class Frame(val tiles: List<Tile>, val camera: Camera, val look: Look, val overlay: Overlay.() -> Unit)

/** Texture layers, in upload order: 12 albums, then the artists and covers named by the data. */
class TextureCatalog(data: ReplayData) {
    val names: List<String> =
        (0 until 12).map { "album_" + it.toString().padStart(2, '0') } +
            listOf("mystery_sleeve") +
            data.artists.reversed().map { "artist_${it.key}" }.distinct() +
            data.songs.map { "cover_${it.coverKey}" }.distinct()

    fun album(index: Int) = index.mod(12)
    fun mysterySleeve() = names.indexOf("mystery_sleeve")
    fun artist(key: String) = names.indexOf("artist_$key")
    fun cover(key: String) = names.indexOf("cover_$key")
}

/** What a scene may read while building a frame. [accent] is the chart bar colour of a cover. */
class SceneContext(
    val data: ReplayData,
    val reducedMotion: Boolean = false,
    val accent: (String) -> Rgb = { Rgb(.2, .2, .3) },
) {
    val textures = TextureCatalog(data)

    /** 1 normally, 0 with Reduce motion: multiply decorative spins, sways and orbits by it. */
    val motion = if (reducedMotion) 0.0 else 1.0
}

/** A gentle vertical gradient built from one colour. */
fun backdrop(
    colour: Rgb, ambient: Double = .62, vignette: Double = .22, shadowExtent: Double = 16.0,
    shadowStrength: Double = .75, fogStart: Double = 1000.0, fogEnd: Double = 1001.0,
    light: V3 = v(-.45, -.8, -.55),
) = Look(top = shade(colour, .08), bottom = shade(colour, -.14), light = light, ambient = ambient,
    shadowExtent = shadowExtent, shadowStrength = shadowStrength, fogStart = fogStart, fogEnd = fogEnd,
    vignette = vignette)

/** A ballistic burst of small glossy chips. Reduce motion keeps one chip in eight. */
fun MutableList<Tile>.confetti(
    ctx: SceneContext, t: Double, start: Double, origin: V3, colours: List<String>, n: Int = 120, seed: Int = 3,
    power: Double = 1.0, life: Double = 2.6,
) {
    val age = t - start
    if (age <= 0 || age > life) return
    val drag = (1 - exp(-2.2 * age)) / 2.2
    val fade = clamp((life - age) / .5)
    val palette = colours.map { rgb(it) }
    for (i in 0 until if (ctx.reducedMotion) n / 8 else n) {
        val a = span(i, seed, 0.0, TAU)
        val lift = span(i, seed + 1, -.2, 1.0)
        val speed = span(i, seed + 2, 7.0, 19.0) * power
        val x = origin.x + cos(a) * speed * drag
        val y = origin.y + (sin(a) * .6 + lift) * speed * drag - 2.4 * age * age
        val z = origin.z + span(i, seed + 3, -.4, .9) * speed * drag
        val s = span(i, seed + 4, .13, .27) * fade
        add(Tile(v(x, y, z), v(s, s * 1.7, .045),
            v(age * span(i, seed + 5, -9.0, 9.0), age * span(i, seed + 6, -9.0, 9.0), a),
            tint = palette[i % palette.size], radius = .02, gloss = .6))
    }
}

/** Slowly rising bokeh / stars behind the action. */
fun MutableList<Tile>.motes(
    t: Double, colour: Rgb, n: Int = 40, seed: Int = 9, glow: Double = 1.0,
    sizeLow: Double = .03, sizeHigh: Double = .09, depthLow: Double = -8.0, depthHigh: Double = -2.0,
    areaX: Double = 8.0, areaY: Double = 12.0,
) {
    for (i in 0 until n) {
        val x = span(i, seed, -areaX, areaX) + sin(t * .4 + i) * .25
        val y = (span(i, seed + 1, -areaY, areaY) + t * span(i, seed + 2, .15, .6) + areaY).mod(2 * areaY) - areaY
        val s = span(i, seed + 3, sizeLow, sizeHigh) * (.75 + .25 * sin(t * 3 + i * 1.7))
        add(Tile(v(x, y, span(i, seed + 4, depthLow, depthHigh)), v(s, s, s), tint = colour,
            mesh = Mesh.SPHERE, glow = glow))
    }
}

/** Album cubes drifting around the edges, leaving the centre clear (scenes 11 and 12). */
fun MutableList<Tile>.floatingLibrary(
    ctx: SceneContext, t: Double, n: Int, start: Double, seed: Int, dim: Double = 1.0,
) {
    val p = easeOut(prog(t, start, 1.1))
    val spin = t * ctx.motion
    for (i in 0 until n) {
        val side = if (i % 2 == 1) -1 else 1
        val z = span(i, seed, -16.0, 2.0)
        val x = side * span(i, seed + 1, 4.3, 7.5) * (1 - z * .035) * (.15 + .85 * p)
        val y = ((span(i, seed + 2, -14.0, 14.0) + t * span(i, seed + 3, .3, 1.1) + 14).mod(28.0) - 14) * p
        val s = span(i, seed + 4, .55, 1.25)
        add(Tile(v(x, y, z), v(s, s, s * .24),
            v(spin * span(i, seed + 5, -.7, .7), spin * span(i, seed + 6, -.9, .9), span(i, seed + 7, -1.0, 1.0)),
            ctx.textures.album(i), Rgb(dim, dim, dim), radius = .08))
    }
}
