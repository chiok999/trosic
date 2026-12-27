package app.trosic.replay26.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import androidx.core.graphics.withClip
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import app.trosic.replay26.engine.clamp
import app.trosic.replay26.engine.easeBack
import app.trosic.replay26.engine.easeOut
import app.trosic.replay26.engine.odometerRoll
import app.trosic.replay26.engine.odometerSettleTime
import app.trosic.replay26.engine.prog
import app.trosic.replay26.engine.spring
import java.util.Locale
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor

const val INK: Int = 0xFF0E0D14.toInt()
const val PAPER: Int = 0xFFFFFDF7.toInt()

enum class Face { DISPLAY, MEDIUM, BOLD, BLACK }
enum class Anchor { L, M, R }

/** A headline marker block behind the given words. */
class Accent(val words: String, val block: Int, val ink: Int)

class Fonts(private val display: Typeface, private val medium: Typeface, private val bold: Typeface, private val black: Typeface) {
    operator fun get(face: Face) = when (face) {
        Face.DISPLAY -> display
        Face.MEDIUM -> medium
        Face.BOLD -> bold
        Face.BLACK -> black
    }
}

private fun Int.withAlpha(k: Double) =
    (this and 0x00ffffff) or (((this ushr 24) * clamp(k)).toInt() shl 24)

/**
 * Animated 2D typography on the 1080 x 1920 design canvas. Text is positioned by its cap
 * height, so `y` is where the letters visibly start whatever the font.
 */
class Overlay(
    private val canvas: Canvas, private val fonts: Fonts, private val art: (String) -> Bitmap,
    private val title: String, private val brandName: String,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ellipsizePaint = TextPaint(paint)
    private val bounds = Rect()
    private val reusableRect = RectF()
    private val reusableMatrix = Matrix()
    private val imageShaders = IdentityHashMap<Bitmap, BitmapShader>()

    private fun setFont(size: Double, face: Face) {
        paint.typeface = fonts[face]
        paint.textSize = size.toInt().coerceAtLeast(4).toFloat()
    }

    fun widthOf(text: String, size: Double, face: Face = Face.BOLD): Double {
        setFont(size, face)
        return paint.measureText(text).toDouble()
    }

    private fun capHeight(size: Double, face: Face): Double {
        setFont(size, face)
        paint.getTextBounds("H", 0, 1, bounds)
        return -bounds.top.toDouble()
    }

    fun fit(text: String, size: Double, face: Face, maxWidth: Double?): Double {
        val w = widthOf(text, size, face)
        return if (maxWidth == null || w <= maxWidth) size else maxOf(24.0, floor(size * maxWidth / w))
    }

    private fun fitLine(text: String, size: Double, face: Face, maxWidth: Double): String {
        setFont(size, face)
        ellipsizePaint.set(paint)
        return TextUtils.ellipsize(text, ellipsizePaint, maxWidth.toFloat(), TextUtils.TruncateAt.END).toString()
    }

    fun text(
        x: Double, y: Double, text: String, size: Double, fill: Int = PAPER, face: Face = Face.BOLD,
        anchor: Anchor = Anchor.L, alpha: Double = 1.0, scale: Double = 1.0, maxWidth: Double? = null,
        shadow: Double = 0.0,
    ) {
        if (alpha <= .004 || scale <= .02 || text.isEmpty()) return
        val s = fit(text, floor(size), face, maxWidth)
        val displayText = if (maxWidth == null) text else fitLine(text, s, face, maxWidth)
        val cap = capHeight(s, face)
        val w = widthOf(displayText, s, face)
        val left = x - when (anchor) { Anchor.L -> 0.0; Anchor.M -> w / 2; Anchor.R -> w }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = fill.withAlpha(alpha)
        if (shadow > 0) {
            val sigma = maxOf(2.0, s * .09)
            paint.setShadowLayer(((sigma - .5) / .57735).toFloat(), 0f, maxOf(2, s.toInt() / 22).toFloat(),
                Color.argb((255 * clamp(shadow * alpha)).toInt(), 8, 6, 16))
        }
        canvas.withScale(scale.toFloat(), scale.toFloat(), (left + w / 2).toFloat(), (y + cap / 2).toFloat()) {
            drawText(displayText, left.toFloat(), (y + cap).toFloat(), paint)
        }
        paint.clearShadowLayer()
    }

    /** Word-by-word pop-in. Words listed in [accent] get a marker block. */
    fun headline(
        lines: List<String>, t: Double, start: Double, fill: Int = PAPER, size: Double = 108.0, y: Double = 200.0,
        x: Double = 64.0, anchor: Anchor = Anchor.L, accent: Accent? = null, shadow: Double = 0.0,
        maxWidth: Double = 920.0, out: Double? = null,
    ) {
        val s = lines.minOf { fit(it.uppercase(Locale.getDefault()), size, Face.DISPLAY, maxWidth) }
        val fittedLines = lines.map { fitLine(it.uppercase(Locale.getDefault()), s, Face.DISPLAY, maxWidth) }
        val space = widthOf(" ", s, Face.DISPLAY) * 1.1
        val marked = accent?.words?.uppercase(Locale.getDefault())?.split(" ").orEmpty()
        val leave = if (out != null) 1 - easeOut(prog(t, out, .18)) else 1.0
        var index = 0
        fittedLines.forEachIndexed { row, line ->
            val words = line.split(" ")
            val widths = words.map { widthOf(it, s, Face.DISPLAY) }
            val total = widths.sum() + space * (words.size - 1)
            var wx = x - when (anchor) { Anchor.L -> 0.0; Anchor.M -> total / 2; Anchor.R -> total }
            val wy = y + row * s * 1.17
            for ((word, w) in words.zip(widths)) {
                val p = prog(t, start + index * .065, .34)
                index++
                if (p > 0) {
                    val lift = (1 - easeBack(p)) * s * .6
                    val a = minOf(1.0, p * 2.5) * leave
                    val word2 = { colour: Int ->
                        text(wx + w / 2, wy + lift, word, s, colour, Face.DISPLAY, Anchor.M, a, shadow = shadow)
                    }
                    word2(fill)
                    if (accent != null && word.trim('.', ',', '?', '!') in marked) {
                        val grow = easeOut(prog(t, start + index * .065 + .1, .3))
                        if (grow > 0) {
                            val left = wx - 10
                            val right = wx - 10 + (w + 20) * grow
                            val top = wy + lift - s * .14
                            val bottom = wy + lift + s * 1.02
                            rect(left, top, right, bottom, accent.block.withAlpha(leave), 10.0)
                            // Marker ink only where the block already is, so no letter is ever invisible.
                            canvas.withClip(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()) {
                                word2(accent.ink)
                            }
                        }
                    }
                }
                wx += w + space
            }
        }
    }

    fun pop(
        x: Double, y: Double, text: String, size: Double, t: Double, start: Double, fill: Int = PAPER,
        face: Face = Face.DISPLAY, anchor: Anchor = Anchor.M, maxWidth: Double = 940.0, shadow: Double = 0.0,
        out: Double? = null,
    ) {
        val p = prog(t, start, .55)
        if (p <= 0) return
        val leave = if (out != null) 1 - easeOut(prog(t, out, .18)) else 1.0
        text(x, y, text, size, fill, face, anchor, minOf(1.0, p * 5) * leave, .55 + .45 * spring(p), maxWidth, shadow)
    }

    fun rise(
        x: Double, y: Double, text: String, size: Double, t: Double, start: Double, fill: Int = PAPER,
        face: Face = Face.BOLD, anchor: Anchor = Anchor.L, maxWidth: Double = 940.0, shadow: Double = 0.0,
        out: Double? = null,
    ) {
        val p = prog(t, start, .4)
        if (p <= 0) return
        val leave = if (out != null) 1 - easeOut(prog(t, out, .18)) else 1.0
        text(x, y + (1 - easeOut(p)) * size * .7, text, size, fill, face, anchor, easeOut(p) * leave,
            maxWidth = maxWidth, shadow = shadow)
    }

    /** Slot-machine digits that lock in from left to right. */
    fun odometer(
        x: Double, y: Double, value: Int, size: Double, t: Double, start: Double, duration: Double,
        fill: Int = PAPER, anchor: Anchor = Anchor.M, alpha: Double = 1.0,
    ) {
        if (t < start || alpha <= .004) return
        val final = String.format(Locale.getDefault(), "%,d", value)
        val digitW = (0..9).maxOf { widthOf(it.toString(), size, Face.DISPLAY) }
        val widths = final.map { if (it.isDigit()) digitW else widthOf(it.toString(), size, Face.DISPLAY) }
        var cx = x - when (anchor) { Anchor.L -> 0.0; Anchor.M -> widths.sum() / 2; Anchor.R -> widths.sum() }
        val cap = capHeight(size, Face.DISPLAY)
        val window = floor(cap * 1.22)
        val top = floor(y - (window - cap) / 2)
        val rolling = prog(t, start, duration) < 1
        val save = canvas.saveLayer(0f, top.toFloat(), 1080f, (top + window).toFloat(), null)
        canvas.withClip(0f, top.toFloat(), 1080f, (top + window).toFloat()) {
        for ((i, char) in final.withIndex()) {
            val w = widths[i]
            if (char.isDigit() && t - start < odometerSettleTime(i, final.length, duration)) {
                val roll = odometerRoll(t - start, i, final.length, duration, char.digitToInt())
                val whole = roll.toInt()
                for (k in 0..1) {
                    text(cx + w / 2, y + (k - (roll - whole)) * window * 1.15, ((whole + k) % 10).toString(), size,
                        fill, Face.DISPLAY, Anchor.M, alpha)
                }
            } else {
                text(cx + w / 2, y, char.toString(), size, fill, Face.DISPLAY, Anchor.M, alpha)
            }
            cx += w
        }
        if (rolling) {                           // soft edges while the digits roll
            val mask = Paint()
            mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            mask.shader = LinearGradient(0f, top.toFloat(), 0f, (top + window).toFloat(),
                intArrayOf(0, Color.BLACK, Color.BLACK, 0), floatArrayOf(0f, .16f, .84f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, top.toFloat(), 1080f, (top + window).toFloat(), mask)
        }
        }
        canvas.restoreToCount(save)
    }

    fun rect(x0: Double, y0: Double, x1: Double, y1: Double, fill: Int, radius: Double = 0.0, outline: Int = 0, width: Double = 0.0) {
        if (x1 - x0 < 1 || y1 - y0 < 1 || fill ushr 24 == 0) return
        val r = minOf(radius, (x1 - x0) / 2, (y1 - y0) / 2).toFloat()
        val box = reusableRect.apply { set(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat()) }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(box, r, r, paint)
        if (width > 0 && outline ushr 24 != 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width.toFloat()
            paint.color = outline
            box.inset((width / 2).toFloat(), (width / 2).toFloat())
            canvas.drawRoundRect(box, r, r, paint)
            paint.style = Paint.Style.FILL
        }
    }

    fun pill(
        x: Double, y: Double, text: String, size: Double, t: Double, start: Double, fill: Int = PAPER, ink: Int = INK,
        face: Face = Face.BOLD, alpha: Double = 1.0,
    ) {
        val p = prog(t, start, .45)
        if (p <= 0 || alpha <= .004) return
        val k = easeBack(p)
        val w = (widthOf(text, size, face) + size * 1.5) * k
        val h = size * 1.85 * k
        rect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, fill.withAlpha(alpha), h / 2)
        text(x, y - size * .36 * k, text, size, ink, face, Anchor.M, minOf(1.0, p * 3) * alpha, k)
    }

    /** Brand mark: feature title left, Trosic right. */
    fun brand(ink: Int = PAPER) {
        dot(76.0, 102.0, 11.0, ink)
        text(100.0, 90.0, title.uppercase(Locale.getDefault()), 27.0, ink, Face.BLACK)
        text(1016.0, 90.0, brandName.uppercase(Locale.getDefault()), 27.0, ink, Face.BLACK, Anchor.R)
    }

    /** Draw a picture into a box with rounded corners. */
    fun image(name: String, x0: Double, y0: Double, x1: Double, y1: Double, radius: Double = 0.0, alpha: Double = 1.0) {
        if (x1 - x0 < 2 || y1 - y0 < 2 || alpha <= .004) return
        val bitmap = art(name)
        val shader = imageShaders[bitmap] ?: BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .also { imageShaders[bitmap] = it }
        reusableMatrix.reset()
        reusableMatrix.setScale(((x1 - x0) / bitmap.width).toFloat(), ((y1 - y0) / bitmap.height).toFloat())
        reusableMatrix.postTranslate(x0.toFloat(), y0.toFloat())
        shader.setLocalMatrix(reusableMatrix)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((255 * clamp(alpha)).toInt(), 255, 255, 255)
        paint.shader = shader
        canvas.drawRoundRect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), radius.toFloat(), radius.toFloat(), paint)
        paint.shader = null
    }

    /** Draw [block] scaled about a pivot and then offset. */
    fun layer(scale: Double, offsetX: Double, offsetY: Double, pivotX: Double, pivotY: Double, block: Overlay.() -> Unit) {
        canvas.withTranslation(offsetX.toFloat(), offsetY.toFloat()) {
            withScale(scale.toFloat(), scale.toFloat(), pivotX.toFloat(), pivotY.toFloat()) {
                block()
            }
        }
    }

    fun glow(x: Double, y: Double, radius: Double, colour: Int, strength: Double = 1.0) {
        if (radius < 1 || strength <= 0) return
        val a = clamp(strength)
        val r = ceil(radius * 2).toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        paint.shader = RadialGradient(x.toFloat(), y.toFloat(), r,
            intArrayOf(colour.withAlpha(.62 * a), colour.withAlpha(.5 * a), colour.withAlpha(.27 * a),
                colour.withAlpha(.08 * a), colour.withAlpha(0.0)),
            floatArrayOf(0f, .25f, .5f, .75f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x.toFloat(), y.toFloat(), r, paint)
        paint.shader = null
    }

    fun dot(x: Double, y: Double, radius: Double, fill: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawCircle(x.toFloat(), y.toFloat(), radius.toFloat(), paint)
    }
}
