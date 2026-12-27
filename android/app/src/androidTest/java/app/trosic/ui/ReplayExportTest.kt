package app.trosic.ui

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.trosic.replay26.data.Artist
import app.trosic.replay26.data.BiggestDay
import app.trosic.replay26.data.Genre
import app.trosic.replay26.data.Month
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.data.Song
import app.trosic.replay26.data.Totals
import app.trosic.replay26.render.EglSession
import app.trosic.replay26.ui.ShareExport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReplayExportTest {
    @Test
    fun offscreenSurfaceCannotSilentlyUseTheOnePixelDefault() {
        try {
            EglSession(null)
            fail("A pbuffer must require explicit output dimensions")
        } catch (_: IllegalArgumentException) {
            // The old implicit 1x1 pbuffer caused the blank export.
        }
    }

    @Test
    fun shareExportHasFullResolutionAndVisiblePixels() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val data = ReplayData(
            brand = "Trosic", title = "Replay 26", year = 2026, minutes = 900,
            biggestDay = BiggestDay(4, 12), biggestDayMinutes = 90, peakHour = 20,
            hours = List(24) { if (it == 20) 8 else 1 },
            genres = listOf(Genre("Pop", 100, "#ff5a5f")),
            artists = (0..4).map { Artist("artist$it", "Artist $it", "#08a69d") },
            songs = listOf(Song("Real Song", "Real Artist", 12, "song0")),
            months = (1..12).map { Month("M$it", "Month $it", "Real Song", "#2f5bff") },
            totals = Totals(12, 4, 5), topArtistMinutes = 300,
            listenerType = "Night Owl", topAlbum = "Album",
        )
        val file = ShareExport.render(context, data, reducedMotion = true)
        val bitmap = BitmapFactory.decodeFile(file.path) ?: error("ShareExport did not write a PNG")
        try {
            assertEquals(1080, bitmap.width)
            assertEquals(1920, bitmap.height)
            val colours = buildSet {
                for (y in 0 until bitmap.height step 32) for (x in 0 until bitmap.width step 32) add(bitmap.getPixel(x, y))
            }
            assertTrue("export should contain visible rendered content, got ${colours.size} sampled colors", colours.size > 1)
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }
}
