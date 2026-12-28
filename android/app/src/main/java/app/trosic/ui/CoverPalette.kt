package app.trosic.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.core.graphics.scale
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    if (url == null || !url.startsWith("https://") && !url.startsWith("content://") &&
        !url.startsWith("file://") && !url.startsWith("android.resource://")
    ) return null

    val context = LocalContext.current
    // The wash depends on the theme background, so the cache key must too. Keying by URL alone
    // would hand a light-mode wash to dark mode after a theme switch - the same picture, the wrong
    // colour, and nothing on screen to explain it.
    val base = T.c.bg
    val baseRgb = Rgb((base.red * 255).roundToInt(), (base.green * 255).roundToInt(), (base.blue * 255).roundToInt())
    val key = "$url|${baseRgb.r},${baseRgb.g},${baseRgb.b}"

    // A failed load is retried: one network hiccup used to strand a song on the
    // default purple for as long as it stayed on screen, even after its artwork
    // arrived. And while a new cover loads, the previous song's palette is held
    // rather than flashing the theme defaults between tracks.
    var last by remember { mutableStateOf<PaletteEntry?>(null) }
    var loaded by remember(key) { mutableStateOf(CoverPaletteCache.get(key)) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        var attempt = 0
        while (loaded == null && attempt < 3) {
            loaded = loadPalette(context, url, baseRgb)
            if (loaded == null) {
                attempt++
                if (attempt < 3) delay(1_500L * attempt)
            }
        }
        failed = loaded == null
    }
    SideEffect { loaded?.let { last = it } }
    return loaded ?: if (failed) null else last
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
    val result = try {
        loader.execute(request)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }
    val success = result as? SuccessResult ?: return null

    val bitmap = runCatching { success.image.toBitmap() }.getOrNull() ?: return null
    val palette = try {
        withContext(Dispatchers.Default) {
            // Coil may return a larger cached image than requested. Bound extraction work explicitly
            // and recycle only this temporary scaled copy, never the Coil-owned source bitmap.
            val scale = minOf(1f, PALETTE_SAMPLE_PX.toFloat() / maxOf(bitmap.width, bitmap.height))
            val sampled = if (scale < 1f) {
                bitmap.scale(
                    (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                    filter = true,
                )
            } else bitmap
            try {
                paletteFor(pixelsOf(sampled), base)
            } finally {
                if (sampled !== bitmap) sampled.recycle()
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }

    return palette.also { CoverPaletteCache.put(key, it) }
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

/**
 * The mini player's background: the cover colour mixed lightly over its own surface.
 *
 * Brief §2: "a thin tint (12-16% of the cover colour over `s2`) and the progress bar in the cover
 * colour" (:54). 14% is the middle of that range.
 *
 * Deliberately NOT the same mix as the player's wash. The wash is a background for white text and
 * has to be dark; this sits under the mini player's existing `t1`/`t3` ink on a surface that is
 * already a defined colour, so the tint rides on top of it instead of replacing it. Kept at 14% so
 * the row still reads as a surface with a hint of the album, not as a coloured bar.
 */
internal fun tintSurface(surface: Color, accent: Color, fraction: Float = MINI_TINT): Color = Color(
    red = surface.red * (1 - fraction) + accent.red * fraction,
    green = surface.green * (1 - fraction) + accent.green * fraction,
    blue = surface.blue * (1 - fraction) + accent.blue * fraction,
    alpha = 1f,
)

/**
 * The brief's tint range is 12-16% (:54). This takes the bottom of it, and the reason is measured.
 *
 * The mini player's artist line is `t3`, and `t3` on `s2` is only just above 4.5:1 to begin with.
 * Tinting the surface moves it toward the cover, and the artist line loses contrast at every
 * strength in the brief's range: at 14% it is 3.05:1, at 12% 3.28:1, at 4% still 4.25:1. No
 * strength in the range keeps `t3` legal, which is why the artist line moves to `t2` as well - and
 * `t2` only stays above 4.5:1 at 12% or below in both themes.
 *
 * So the tint is 12%, not the 14% midpoint: the midpoint of a range is not a measurement.
 */
internal const val MINI_TINT = 0.12f

/**
 * The mini player's palette for a cover URL, or null until the image is ready.
 *
 * `accentColour()` is the cover's own colour rather than the contrast-safe wash: on the mini player
 * it is a tint and a 2 dp progress bar, neither of which carries text, so the requirement is that
 * it is *recognisably the album's colour*, not that white text reads on it.
 */
@Composable
internal fun rememberCoverTint(url: String?): Color? =
    rememberCoverPalette(url)?.accentColour()

/**
 * The mini player's progress bar.
 *
 * Brief §2 asks for "the progress bar in the cover colour" (:54). Taken literally that fails on
 * real covers: a black sleeve gives a black bar on a dark surface, 1.22:1, and in light mode a
 * white sleeve gives a white bar on a near-white surface, 1.13:1. A progress indicator that is
 * invisible is worse than no tint at all.
 *
 * So the cover colour is used when it actually reads, and the theme's own ink when it does not. The
 * bar still carries the album's colour whenever that is legible, and degrades to a visible bar
 * rather than an invisible one when it is not.
 */
internal fun progressBarColour(accent: Color, surface: Color, ink: Color): Color =
    if (contrastRatio(accent, surface) >= 3.0) accent else ink

/**
 * WCAG contrast ratio between two opaque colours, 1..21.
 *
 * The colour objects are Compose `Color`, so this converts to [Rgb] and reuses the tested
 * arithmetic rather than duplicating the formula. One implementation, one set of tests.
 */
internal fun contrastRatio(a: Color, b: Color): Double {
    fun toRgb(c: Color) = Rgb(
        (c.red * 255f).roundToInt().coerceIn(0, 255),
        (c.green * 255f).roundToInt().coerceIn(0, 255),
        (c.blue * 255f).roundToInt().coerceIn(0, 255),
    )
    val la = toRgb(a).luminance()
    val lb = toRgb(b).luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05) / (lo + 0.05)
}

/**
 * Ink for text drawn on a coloured surface.
 *
 * This exists because the same defect was fixed three times, once per screen, in three different
 * ways. On a cover-coloured background `t3` measures 1.29:1 on the player wash, 3.05:1 on the mini
 * player tint and 1.73:1 on the detail header - and `t2` is not enough either. Light mode is the
 * hard case: its base `#F5F5F8` is nearly white, so a white sleeve washes brighter still and every
 * mid grey loses its headroom.
 *
 * Rather than pick a colour per screen, the colours themselves are remapped for the subtree. Every
 * `T.c.t3`, `T.c.t2` and `T.c.brand` inside the block resolves to ink that is verified against a
 * coloured background, so a surface written next month is correct without anyone measuring again.
 *
 * [TrosicColors.bg] and [TrosicColors.s1]/[s2]/[s3] are left alone: they are surfaces, and a screen
 * inside a wash still uses the real background for anything it fills opaquely.
 */
@Composable
internal fun OnColourSurface(content: @Composable () -> Unit) {
    val base = T.c
    CompositionLocalProvider(
        LocalTrosicColors provides base.copy(
            // Primary ink stays as the theme defines it - it is the colour that already has margin.
            // Secondary and tertiary collapse onto it: a coloured surface has no room for a
            // hierarchy carried by fading grey. Depth comes from size and weight instead, which is
            // what the player and the detail header now do.
            t2 = base.t1,
            t3 = base.t1,
            // The brand purple is 1.27:1 on a bright wash as a stroke. As ink it becomes the primary
            // colour; where an accent is needed as a *fill* behind a glyph the caller keeps
            // `T.c.brand` deliberately outside this block. `brandFill` is that fill — it is not
            // remapped here, so a filled control inside a wash stays the purple.
            brand = base.t1,
            // The hollow button's border is an essential control boundary, so on a wash it takes
            // the same ink as everything else rather than the fixed neutral.
            controlBorder = base.t1,
        ),
        content = content,
    )
}

/** The gradient colour, safe for white text drawn over it. */
internal fun PaletteEntry.backgroundColour(): Color = Color(background.r, background.g, background.b)

/** The cover's own colour, for a tint or a progress bar with no text on it. */
internal fun PaletteEntry.accentColour(): Color = Color(accent.r, accent.g, accent.b)

/** Four album-art swatches, used by the immersive lyrics canvas. */
internal fun PaletteEntry.ambientColors(): List<Color> =
    artworkColors.map { Color(it.r, it.g, it.b) }
