package app.trosic.ui

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayYearModelTest {
    private fun record(id: String, day: String, artist: String, album: String, genre: Int?, artworkUrl: String? = null) = ReplayListen(
        trackId = id,
        title = "Track $id",
        artistNames = listOf(artist),
        albumId = album,
        albumTitle = album,
        genreId = genre,
        artworkUrl = artworkUrl,
        durationSeconds = 600,
        playedAtEpochMs = LocalDate.parse(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
    )

    @Test
    fun `year button opens in December and remains available in January`() {
        assertNull(replayYearShown(LocalDate.of(2026, 11, 30)))
        assertEquals(2026, replayYearShown(LocalDate.of(2026, 12, 1)))
        assertEquals(2026, replayYearShown(LocalDate.of(2026, 12, 31)))
        assertEquals(2026, replayYearShown(LocalDate.of(2027, 1, 1)))
    }

    @Test
    fun `year story uses only that years plays and adds data-backed slides`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
            record("song-old", "2025-12-31", "Old Artist", "Old Album", 132),
            record("song-future", "2026-12-31", "Future Artist", "Future Album", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC)

        requireNotNull(story)
        assertEquals(30, story.records.size)
        assertEquals(30, story.summary.plays)
        assertEquals("Track song-a", story.summary.topSongs.first().name)
        assertEquals(LocalDate.of(2026, 1, 5), story.busiestDay)
        assertEquals(2, story.busiestDaySong?.plays)
        assertTrue(story.summary.topGenres.isNotEmpty())
        assertTrue(story.summary.topArtists.size >= 3)
        assertTrue(story.monthTops.size >= 2)
    }

    @Test
    fun `month top uses later available cover art when its first play has none`() {
        val coverUrl = "https://art.example/month-top.jpg"
        val history = (0 until 30).map { index ->
            record(
                id = "song-a",
                day = "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}",
                artist = "Artist",
                album = "Album",
                genre = 132,
                artworkUrl = coverUrl.takeIf { index == 1 },
            )
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))

        assertEquals(coverUrl, story.monthTops.single().item.artworkUrl)
    }

    @Test
    fun `one listen on one day is enough to open Replay`() {
        val oneListen = record("song-a", "2026-01-05", "Artist", "Album", 132)
        val story = replayYearStory(listOf(oneListen), 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC)

        requireNotNull(story)
        assertEquals(1, story.records.size)
        assertEquals(1, story.summary.plays)
        assertEquals(1, story.dayMinutes.size)
    }

    @Test
    fun `year story is absent when no current-year plays exist`() {
        val future = record("future", "2027-01-01", "Artist", "Album", 132)
        assertNull(replayYearStory(emptyList(), 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        assertNull(replayYearStory(listOf(future), 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
    }
}
