package app.trosic.ui

import app.trosic.replay26.engine.SceneContext
import app.trosic.replay26.scenes.Timeline
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Replay26AdapterTest {
    private fun record(id: String, day: String, artist: String, album: String, genre: Int?) = ReplayListen(
        trackId = id,
        title = "Track $id",
        artistNames = listOf(artist),
        albumId = album,
        albumTitle = album,
        genreId = genre,
        artworkUrl = null,
        durationSeconds = 600,
        playedAtEpochMs = LocalDate.parse(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
    )

    @Test
    fun `adapts real year data without inventing missing ranks`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story)

        assertEquals(2026, data.year)
        assertEquals(300, data.minutes)
        assertEquals("Track song-a", data.songs.first().title)
        assertEquals(2, data.genres.size)
        assertEquals(5, data.artists.size) // the 3 actual artists plus explicit “not enough history” slots
        assertEquals(2, data.artists.count { it.name == "Not enough history" })
        assertEquals(12, data.months.size)
        assertEquals(24, data.hours.size)
        assertEquals(3, data.totals.artists)
        assertEquals(30, data.dailyMinutes[LocalDate.of(2026, 1, 5).dayOfYear - 1])
        assertEquals(0, data.dailyMinutes[LocalDate.of(2026, 1, 8).dayOfYear - 1])
        assertEquals(0, data.dailyMinutes.last()) // the future December 31 record is excluded
        assertEquals(280, data.monthlyMinutes[0])
        assertEquals(10, data.monthlyMinutes[1])
        assertEquals(10, data.monthlyMinutes[2])
        assertEquals(100, data.genres.sumOf { it.percent })
        assertTrue(data.months.drop(3).all { it.song == "Nothing played" })
    }

    @Test
    fun `all twelve 3d scenes build from the adapted Trosic history`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val context = SceneContext(replay26Data(story))

        val frames = (Timeline.SCENES.map { it.start } + 71.0).map { Timeline.frame(it, context) }
        assertEquals(13, frames.size)
        assertTrue(frames.all { frame -> frame.tiles.all { it.p.x.isFinite() && it.s.x.isFinite() && it.r.y.isFinite() } })
        assertFalse(context.data.songs.isEmpty())
    }
}
