package app.trosic.replay26.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withScale
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.engine.Rgb
import app.trosic.replay26.engine.SceneContext
import app.trosic.replay26.engine.TextureCatalog
import app.trosic.replay26.engine.luminance
import app.trosic.replay26.engine.shade
import app.trosic.replay26.scenes.Timeline
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.abs

/** Fonts and artwork. A PNG in assets/replay26/tex wins over the generated stand-in of the same name. */
class Assets(
    context: Context,
    val data: ReplayData,
    artwork: Map<String, Bitmap> = emptyMap(),
    private val textureSize: Int = HIGH_TEXTURE_SIZE,
) {
    private val files = context.applicationContext.assets
    private val catalog = TextureCatalog(data)
    private val bitmaps: Map<String, Bitmap> = catalog.names.withIndex().associate { (index, name) ->
        val raw = artwork[name] ?: try {
            files.open("replay26/tex/$name.png").use { BitmapFactory.decodeStream(it) }
        } catch (_: FileNotFoundException) {
            null
        } ?: if (name == "mystery_sleeve") ProceduralArt.drawMystery(textureSize) else ProceduralArt.draw(index, textureSize)
        name to raw.scale(textureSize, textureSize, true).copy(Bitmap.Config.ARGB_8888, false)
    }

    val fonts = Fonts(
        display = Typeface.createFromAsset(files, "replay26/fonts/Anton-Regular.ttf"),
        medium = montserrat(500), bold = montserrat(700), black = montserrat(800),
    )

    private val accents = data.songs.associate { it.coverKey to sampleAccent(art("cover_${it.coverKey}")) }

    fun sceneContext(reducedMotion: Boolean) = SceneContext(data, reducedMotion) { accents.getValue(it) }

    private fun montserrat(weight: Int): Typeface =
        Typeface.Builder(files, "replay26/fonts/Montserrat.ttf").setFontVariationSettings("'wght' $weight").build()

    fun art(name: String): Bitmap = bitmaps.getValue(name)

    /** A saturated, dark-enough bar colour sampled from the cover art. */
    private fun sampleAccent(cover: Bitmap): Rgb {
        val small = cover.scale(24, 24, true)
        val pixels = IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
        fun channels(c: Int) = intArrayOf(c shr 16 and 255, c shr 8 and 255, c and 255)
        val best = channels(pixels.maxBy { c ->
            val v = channels(c)
            (v.max() - v.min()) * (1 - abs(v.sum() / 765.0 - .45))
        })
        var colour = Rgb(best[0] / 255.0, best[1] / 255.0, best[2] / 255.0)
        while (luminance(colour) > .33) colour = shade(colour, -.12)
        return colour
    }

    /** GL upload format: RGBA bytes, rows bottom-up. */
    @SuppressLint("UseKtx")
    private fun texturePixels(): List<ByteBuffer> {
        val flip = Matrix().apply { preScale(1f, -1f) }
        return catalog.names.map { name ->
            val flipped = Bitmap.createBitmap(art(name), 0, 0, textureSize, textureSize, flip, false)
            ByteBuffer.allocateDirect(textureSize * textureSize * 4).order(ByteOrder.nativeOrder())
                .also { flipped.copyPixelsToBuffer(it); it.position(0) }
        }
    }

    fun createRenderer(width: Int, height: Int, shadowSize: Int) =
        GlRenderer(width, height, shadowSize, textureSize, texturePixels())

    companion object {
        const val HIGH_TEXTURE_SIZE = 512
    }
}

/** Draws the 2D layer and the 3D scene of one instant. Use on the GL thread only. */
class FilmPainter(private val assets: Assets, private val renderer: GlRenderer) {
    private val layer = createBitmap(renderer.width, renderer.height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(layer)
    private val pixels = ByteBuffer.allocateDirect(renderer.width * renderer.height * 4).order(ByteOrder.nativeOrder())
    private val overlayCrc = CRC32()
    private var lastOverlayFingerprint: Long? = null
    private val overlay = Overlay(canvas, assets.fonts, assets::art, assets.data.title, assets.data.brand)
    private val contexts = listOf(false, true).associateWith { assets.sceneContext(it) }

    fun paint(t: Double, reducedMotion: Boolean = false) {
        val frame = Timeline.frame(t, contexts.getValue(reducedMotion))
        layer.eraseColor(0)
        canvas.withScale(renderer.width / 1080f, renderer.height / 1920f) {
            frame.overlay(overlay)
        }
        pixels.position(0)
        layer.copyPixelsToBuffer(pixels)
        overlayCrc.reset()
        overlayCrc.update(pixels.duplicate())
        val fingerprint = overlayCrc.value
        val uploadOverlay = fingerprint != lastOverlayFingerprint
        lastOverlayFingerprint = fingerprint
        pixels.position(0)
        renderer.render(frame.tiles, frame.camera, frame.look, pixels, uploadOverlay = uploadOverlay)
    }
}
