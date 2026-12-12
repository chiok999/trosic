package app.trosic.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
// `Image.toBitmap(...)` is an extension declared in the `coil3` package
// (coil3.toBitmap(width = this.width, height = this.height)), not a member of Image. Without this
// import the call does not resolve.
import coil3.toBitmap

/**
 * Cover-art colour: the Compose and Coil half.
 *
 * All of the arithmetic lives in `CoverColour.kt`, which imports neither Compose nor Android so it
 * can be tested on the JVM. This file does three things: ask Coil for the decoded image, read its
 * pixels, and convert the result to Compose `Color`s.
 *
 * Why Coil and not `androidx.palette`, settled in the phased plan: the cover is already being
 * decoded to be displayed, and the brief's "cache the palette per cover URL so scrolling never
 * recalculates it" (:62) is a cache problem either way. Reusing Coil's result is one decode and one
 * cache instead of two of each.
 *
 * Every API used here was checked against Coil 3's published documentation rather than written from
 * memory, because the first draft of this file guessed and three details were wrong:
 *
 * - `SingletonImageLoader.get(context)` — the documented way to reach the shared loader
 *   (coil-kt.github.io/coil/image_loaders).
 * - `ImageLoader.execute(ImageRequest)` — suspend, returns `ImageResult`; `SuccessResult.image` is
 *   the loaded `Image` (coil3.request index).
 * - `ImageRequest.Builder.allowHardware(false)` — an extension in `coil3.request`. **Required**, not
 *   defensive: Coil decodes hardware bitmaps by default and `Image.toBitmap()` throws
 *   `IllegalArgumentException: Software rendering doesn't support hardware bitmaps` on one
 *   (coil-kt/coil#2644).
 * - `.size(width, height)` — the two-argument form, as in Coil's own Java-compatibility example.
 */
@Composable
internal fun rememberCoverPalette(url: String?): PaletteEntry? {
    if (url == null || !url.startsWith("https://")) return null

    val context = LocalContext.current
    // The wash depends on the theme background, so the cache key must too. Keying by URL alone
    // would hand a light-mode wash to dark mode after a theme switch - the same picture, the wrong
    // colour, and nothing on screen to explain it.
    val base = T.c.bg
    val baseRgb = Rgb((base.red * 255).roundToInt(), (base.green * 255).roundToInt(), (base.blue * 255).roundToInt())
    val key = "$url|${baseRgb.r},${baseRgb.g},${baseRgb.b}"
    remember(key) { CoverPaletteCache.get(key) }?.let { return it }

    var themed by remember(key) { mutableStateOf<PaletteEntry?>(null) }
    LaunchedEffect(key) {
        themed = loadPalette(context, url, baseRgb)
    }
    return themed
}

/**
 * Reads a cover's pixels through Coil and returns its palette, or null if it cannot be read.
 *
 * Every failure returns null rather than throwing. A cover that will not decode is an ordinary
 * event on a poor connection, and every caller already knows how to draw without a palette - the
 * design tiles were the app's only source of colour before this existed.
 */
internal suspend fun loadPalette(
    context: android.content.Context,
    url: String,
    /** The theme background the wash is mixed into. See [washColour]. */
    base: Rgb,
): PaletteEntry? {
    val key = "$url|${base.r},${base.g},${base.b}"
    CoverPaletteCache.get(key)?.let { return it }

    val request = ImageRequest.Builder(context)
        .data(url)
        // The dominant colour of a 128 px sample is the same colour as the 1000 px original, and a
        // small request is answered from the disk cache after the first load. Without an explicit
        // size Coil decodes at the source resolution.
        .size(PALETTE_SAMPLE_PX, PALETTE_SAMPLE_PX)
        .allowHardware(false)
        .build()

    val loader = SingletonImageLoader.get(context)
    val result = runCatching { loader.execute(request) }.getOrNull()
    val success = result as? SuccessResult ?: return null

    val bitmap = runCatching { success.image.toBitmap() }.getOrNull() ?: return null
    val pixels = runCatching { pixelsOf(bitmap) }.getOrNull() ?: return null

    return paletteFor(pixels, base).also { CoverPaletteCache.put(key, it) }
}

/**
 * The pixel sample the palette is read at.
 *
 * 128 px: large enough that quantising into 16-value buckets still has thousands of pixels per
 * bucket, small enough that the decode costs nothing next to the cover being drawn.
 */
private const val PALETTE_SAMPLE_PX = 128

/** Copies a bitmap's pixels into an ARGB array. */
internal fun pixelsOf(bitmap: Bitmap): IntArray {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels
}

/** The gradient colour, safe for white text drawn over it. */
internal fun PaletteEntry.backgroundColour(): Color = Color(background.r, background.g, background.b)

/** The cover's own colour, for a tint or a progress bar with no text on it. */
internal fun PaletteEntry.accentColour(): Color = Color(accent.r, accent.g, accent.b)
