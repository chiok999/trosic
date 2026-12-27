package app.trosic.replay26.scenes

import app.trosic.replay26.data.Artist
import app.trosic.replay26.data.BiggestDay
import app.trosic.replay26.data.Month
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.data.Song
import app.trosic.replay26.data.Totals
import app.trosic.replay26.engine.SceneContext
import org.junit.Assert.assertEquals
import org.junit.Test

class Scene08RevealTest {
    @Test
    fun topSongCoverIsHiddenUntilTheRevealCue() {
        val data = ReplayData(
            brand = "Trosic", title = "Replay", year = 2026, minutes = 120,
            biggestDay = BiggestDay(1, 1), biggestDayMinutes = 30, peakHour = 20,
            hours = List(24) { if (it == 20) 2 else 1 }, genres = emptyList(),
            artists = (0..4).map { Artist("artist$it", "Artist $it", "#08a69d") },
            songs = listOf(Song("Track", "Artist", 5, "cover0")),
            months = (1..12).map { Month("M$it", "Month $it", "Track", "#2f5bff") },
            totals = Totals(1, 1, 1), topArtistMinutes = 30, listenerType = "Night Owl",
            topAlbum = "Album",
        )
        val context = SceneContext(data)
        val mystery = scene08Song(43.999, context).tiles.first().tex
        val revealed = scene08Song(44.0, context).tiles.first().tex

        assertEquals(context.textures.mysterySleeve(), mystery)
        assertEquals(context.textures.cover("cover0"), revealed)
    }
}
