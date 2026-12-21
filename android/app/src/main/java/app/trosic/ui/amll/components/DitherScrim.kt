package app.trosic.ui.amll.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.random.Random

/**
 * Exact port of AMLL packages/react-full/src/layout/dither-scrim.tsx
 * Vertical darkening scrim starting at 60% height with max alpha 0x1a / 255,
 * using stochastic dithered alpha rounding in a 1px bitmap to eliminate 8-bit banding.
 */
@Composable
fun DitherScrim(modifier: Modifier = Modifier) {
    val scrimBitmap = remember {
        val rows = 256
        val scrimStart = 0.6f
        val scrimMaxAlpha = 0x1a / 255f
        val rng = Random(42)
        val pixels = IntArray(rows) { y ->
            val t = y.toFloat() / (rows - 1).coerceAtLeast(1)
            val base = ((t - scrimStart) / (1f - scrimStart)).coerceAtLeast(0f) * scrimMaxAlpha
            val alphaByte = (base * 255f + rng.nextFloat()).toInt().coerceIn(0, 255)
            AndroidColor.argb(alphaByte, 0, 0, 0)
        }
        Bitmap.createBitmap(pixels, 1, rows, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        drawImage(
            image = scrimBitmap,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
        )
    }
}
