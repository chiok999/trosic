package app.trosic.replay26.scenes

import app.trosic.replay26.data.Artist
import app.trosic.replay26.data.BiggestDay
import app.trosic.replay26.data.Month
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.data.Song
import app.trosic.replay26.data.Totals
import app.trosic.replay26.ReplayCues
import app.trosic.replay26.engine.SceneContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class Scene08RevealTest {
    private fun context(reducedMotion: Boolean = false) = SceneContext(
        ReplayData(
            brand = "Trosic", title = "Replay", year = 2026, minutes = 120,
            biggestDay = BiggestDay(1, 1), biggestDayMinutes = 30, peakHour = 20,
            hours = List(24) { if (it == 20) 2 else 1 }, genres = emptyList(),
            artists = (0..4).map { Artist("artist$it", "Artist $it", "#08a69d") },
            songs = listOf(Song("Track", "Artist", 5, "cover0")),
            months = (1..12).map { Month("M$it", "Month $it", "Track", "#2f5bff") },
            totals = Totals(1, 1, 1), topArtistMinutes = 30, listenerType = "Night Owl",
            topAlbum = "Album",
        ),
        reducedMotion = reducedMotion,
    )

    @Test
    fun topSongCoverStaysHiddenAtEveryPreviouslySpoilingSpinAngle() {
        val context = context()
        val cover = context.textures.cover("cover0")

        // These are points where the old rotating sleeve turned its cover toward the camera.
        for (time in listOf(42.59, 43.01, 43.24, 43.66, 43.999)) {
            val frame = scene08Song(time, context)
            assertTrue("Cover leaked at $time seconds", frame.tiles.none { it.tex == cover })
            assertEquals(context.textures.mysterySleeve(), frame.tiles.first().tex)
        }

        val revealed = scene08Song(ReplayCues.SONG_REVEAL, context)
        assertEquals(cover, revealed.tiles.first().tex)
    }

    @Test
    fun revealSpinLandsFaceOnAtTheCueWithOrWithoutReducedMotion() {
        for (context in listOf(context(), context(reducedMotion = true))) {
            val angle = scene08Song(ReplayCues.SONG_REVEAL, context).tiles.first().r.y
            assertEquals(1.0, cos(angle), 1e-10)
            assertEquals(0.0, sin(angle), 1e-10)
        }
    }
}
