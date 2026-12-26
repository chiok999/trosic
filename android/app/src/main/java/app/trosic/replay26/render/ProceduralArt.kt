package app.trosic.replay26.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.util.Random

/** Stand-in artwork drawn from the film's palettes when no real image is bundled. */
internal object ProceduralArt {
    private val PALETTES = listOf(
        "#1b1464 #ff5a5f #ffd166 #fff4e0", "#06373a #08a69d #f5c400 #f2eddf",
        "#2a0a3d #d6336c #ff922b #ffe8cc", "#0b132b #2439ed #5bc0be #efb5c8",
        "#3d0c02 #ed2c1b #ff9f1c #fff1d0", "#10240f #54b900 #d9ed92 #f8fbe9",
        "#1d1d2c #7b2cbf #e0aaff #f5f0ff", "#002147 #329bd4 #f5edda #ff6b35",
        "#3b0a2a #df5e91 #f9c5d1 #2439ed", "#111111 #e8e2d0 #f5c400 #ed2c1b",
        "#052f5f #06a77d #f1a208 #d5c67a", "#360568 #00f5d4 #f15bb5 #fee440",
    ).map { line -> line.split(" ").map(Color::parseColor) }

    /** The same [index] always produces the same picture. */
    fun draw(index: Int, size: Int): Bitmap {
        val (background, a, b, c) = PALETTES[index.mod(PALETTES.size)]
        val big = createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(big)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = Random(index * 7919L + 26)
        fun point() = 128f + random.nextInt(768)
        canvas.drawColor(background)
        paint.color = a
        canvas.drawCircle(point(), point(), 260f + random.nextInt(160), paint)
        paint.color = b
        val triangle = Path().apply {
            moveTo(point(), 0f)
            lineTo(1024f, point())
            lineTo(point(), 1024f)
            close()
        }
        if (index % 2 == 0) canvas.drawPath(triangle, paint)
        else canvas.drawRoundRect(point() - 300, point() - 90, point() + 300, point() + 90, 90f, 90f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 34f
        paint.color = c
        val x = point()
        val y = point()
        for (ring in 1..3) canvas.drawCircle(x, y, ring * 90f, paint)
        return big.scale(size, size, true)
    }
}
