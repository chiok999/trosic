package app.trosic.ui.lyricsshare

import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.trosic.ui.amll.model.PaletteColors
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The share exits on a real Android: the FileProvider root the exports write
 * into (missing for two shipped releases, which failed every Share tap), the
 * intents built from it, the painter's frame promise under an abusive pick,
 * and ink contrast on the lightest and darkest palettes. These run in the
 * device-smoke job's connected test suite, against the very APK CI built.
 */
class LyricsShareDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun fileProviderServesTheLyricsShareCache() {
        val file = cacheFile("probe.png")
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            assertTrue("uri must be content: $uri", uri.scheme == "content")
            // The served path segment is the declared root's name (lyrics_share),
            // under which the lyrics-share/ folder is exposed.
            assertTrue("uri must live under the lyrics_share root: $uri", uri.path?.contains("lyrics_share") == true)
        } finally {
            file.delete()
        }
    }

    @Test fun shareIntentsCarryContentUrisAndClipData() {
        val png = cacheFile("probe.png")
        val mp4 = cacheFile("probe.mp4")
        try {
            val image = shareCardIntent(context, png).getOrThrow()
            assertStreamUri(image)
            assertEquals("image/png", image.type)
            val video = shareCardIntent(context, mp4, "video/mp4").getOrThrow()
            assertStreamUri(video)
            assertEquals("video/mp4", video.type)
        } finally {
            png.delete()
            mp4.delete()
        }
    }

    @Test fun thirtyFiveShortLinesStayInsideTheStoryFrame() = runBlocking {
        val request = request(palette = darkPalette, lines = shortLines(35))
        val bitmap = lyricsCardPainter(context, request, story = true, cardWidthPx = 360)
            .render(null)
        assertEquals(360, bitmap.width)
        assertEquals(640, bitmap.height)
        bitmap.recycle()
    }

    @Test fun thirtyFiveShortLinesStayInsideTheCardFrame() = runBlocking {
        val request = request(palette = darkPalette, lines = shortLines(35))
        val bitmap = lyricsCardPainter(context, request, story = false, cardWidthPx = 360)
            .render(null)
        assertEquals(360, bitmap.width)
        assertTrue("card ${bitmap.height} taller than the 9:16 ceiling", bitmap.height <= 640)
        bitmap.recycle()
    }

    @Test fun storyRowsStayInsideThePanel() = runBlocking {
        // Every placed row's ink box — baseline ± its paint's ascent/descent,
        // measured width from its x — must sit inside the panel the painter
        // reports. The screenshot tests crop to the frame, which could hide
        // a row painted past the panel edge; this asserts the geometry
        // itself, at both ends of the line scale.
        for (count in listOf(1, 6)) {
            val lines = (1..count).map { i ->
                LyricsShareLine(
                    text = "A deliberately long line of lyric words number $i that should stress the panel edge",
                    subText = "echo $i",
                    startMs = i * 9_000L,
                    endMs = i * 9_000L + 4_000L,
                )
            }
            val painter = lyricsCardPainter(
                context,
                request(palette = null, lines = lines),
                story = true,
                cardWidthPx = 360,
            )
            // Each painter is checked against its own panel: the panel
            // grows with the verse, so one painter's frame proves nothing
            // about another's rows.
            val rect = painter.panelRect ?: error("story painter reports its panel")
            assertTrue("rows placed for $count lines", painter.placedRows.isNotEmpty())
            for (placed in painter.placedRows) {
                val paint = placed.row.paint
                val top = placed.baseline + paint.ascent()
                val bottom = placed.baseline + paint.descent()
                val right = placed.x + paint.measureText(placed.row.text)
                assertTrue(
                    "row '${placed.row.text.take(24)}…' ($count lines) inside panel " +
                        "(top $top, bottom $bottom, x ${placed.x}, right $right; panel $rect)",
                    top >= rect.top - 1f && bottom <= rect.bottom + 1f &&
                        placed.x >= rect.left - 1f && right <= rect.right + 1f,
                )
            }
        }
    }

    @Test fun aLightPaletteIsDrawnWithDarkInk() = runBlocking {
        val bitmap = lyricsCardPainter(
            context,
            request(palette = paperPalette, lines = listOf(line("hello world hello"))),
            story = true,
            cardWidthPx = 360,
        ).render(null)
        // The backdrop stays the palette's own light…
        val corner = relativeLuminance(bitmap.getPixel(4, 4))
        assertTrue("corner luminance $corner should stay light", corner > 0.45f)
        // …and the words are dark against it, not white-on-paper.
        val darkest = extremumLuminance(bitmap, darkest = true)
        assertTrue("darkest text luminance $darkest should be near ink", darkest < 0.05f)
        bitmap.recycle()
    }

    @Test fun aDarkPaletteKeepsWhiteInk() = runBlocking {
        val bitmap = lyricsCardPainter(
            context,
            request(palette = darkPalette, lines = listOf(line("hello world hello"))),
            story = true,
            cardWidthPx = 360,
        ).render(null)
        val brightest = extremumLuminance(bitmap, darkest = false)
        assertTrue("brightest text luminance $brightest should be near white", brightest > 0.8f)
        bitmap.recycle()
    }

    @Test fun savingAPictureReachesTheGallery() = runBlocking {
        val bitmap = createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            val result = saveCardToGallery(context, bitmap, "Test Title 你好世界")
            assertTrue("gallery save failed: ${result.exceptionOrNull()}", result.isSuccess)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun savingAVideoReachesTheGallery() = runBlocking {
        val file = cacheFile("probe.mp4")
        try {
            file.writeBytes(ByteArray(2048) { 7 })
            val result = saveVideoToGallery(context, file, "Test Clip")
            assertTrue("gallery save failed: ${result.exceptionOrNull()}", result.isSuccess)
        } finally {
            file.delete()
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private fun cacheFile(name: String): File {
        val dir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
        return File(dir, name).apply { writeBytes(ByteArray(64) { 1 }) }
    }

    private fun assertStreamUri(intent: Intent) {
        val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        assertNotNull("no stream uri on the intent", uri)
        assertEquals("content", uri?.scheme)
        assertEquals(1, intent.clipData?.itemCount)
    }

    private fun request(palette: PaletteColors?, lines: List<LyricsShareLine>) = LyricsShareRequest(
        title = "A Song",
        artist = "An Artist",
        artworkUrl = null,
        palette = palette,
        lines = lines,
    )

    private fun line(text: String) = LyricsShareLine(text = text, startMs = 0L, endMs = 3_000L)

    private fun shortLines(count: Int): List<LyricsShareLine> =
        (0 until count).map { i ->
            LyricsShareLine(
                text = "yeah oh",
                startMs = i * 4_000L,
                endMs = i * 4_000L + 3_000L,
            )
        }

    /** Darkest (or brightest) pixel luminance in the card's middle band, where the words sit. */
    private fun extremumLuminance(bitmap: Bitmap, darkest: Boolean): Float {
        var best = if (darkest) Float.MAX_VALUE else -1f
        val y0 = (bitmap.height * 0.22).toInt()
        val y1 = (bitmap.height * 0.78).toInt()
        for (y in y0 until y1 step 3) {
            for (x in 0 until bitmap.width step 3) {
                val lum = relativeLuminance(bitmap.getPixel(x, y))
                best = if (darkest) minOf(best, lum) else maxOf(best, lum)
            }
        }
        return best
    }

    private companion object {
        val darkPalette = PaletteColors(0xFF17141F.toInt(), 0xFF241E33.toInt(), 0xFF2E2440.toInt(), 0xFF1B2836.toInt())
        val paperPalette = PaletteColors(0xFFF5F0E6.toInt(), 0xFFEFE6D4.toInt(), 0xFFF8F3EA.toInt(), 0xFFE9DFC9.toInt())
    }
}
