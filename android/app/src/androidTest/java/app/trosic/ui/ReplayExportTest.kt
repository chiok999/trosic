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
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun data() = ReplayData(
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

    private fun assertImage(filePath: String, width: Int, height: Int) {
        val bitmap = BitmapFactory.decodeFile(filePath) ?: error("Replay export did not write a PNG")
        try {
            assertEquals(width, bitmap.width)
            assertEquals(height, bitmap.height)
            val colours = buildSet {
                for (y in 0 until bitmap.height step 32) for (x in 0 until bitmap.width step 32) add(bitmap.getPixel(x, y))
            }
            assertTrue("export should contain visible rendered content, got ${colours.size} sampled colors", colours.size > 1)
        } finally {
            bitmap.recycle()
        }
    }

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
        val file = ShareExport.render(context, data(), reducedMotion = true)
        try {
            assertImage(file.path, 1080, 1920)
        } finally {
            file.delete()
        }
    }

    @Test
    fun squareSummaryExportIsExactlySquareAndVisible() = runBlocking {
        val file = ShareExport.renderSquareSummary(context, data())
        try {
            assertImage(file.path, 1080, 1080)
        } finally {
            file.delete()
        }
    }

    @Test
    fun selectedSceneExportRendersTheRequestedFilmMoment() = runBlocking {
        val file = ShareExport.renderScene(context, data(), time = 45.0, reducedMotion = true, sceneNumber = 8)
        try {
            assertImage(file.path, 1080, 1920)
            assertTrue(file.name.contains("scene-8"))
        } finally {
            file.delete()
        }
    }
}
