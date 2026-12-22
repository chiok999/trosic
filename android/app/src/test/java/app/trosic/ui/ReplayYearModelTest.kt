package app.trosic.ui

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayYearModelTest {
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
    fun `year button only opens in December`() {
        assertNull(replayYearShown(LocalDate.of(2026, 11, 30)))
        assertEquals(2026, replayYearShown(LocalDate.of(2026, 12, 1)))
        assertEquals(2026, replayYearShown(LocalDate.of(2026, 12, 31)))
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
        )
        val story = replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC)

        requireNotNull(story)
        assertEquals(4, story.records.size)
        assertEquals(4, story.summary.plays)
        assertEquals("Track song-a", story.summary.topSongs.first().name)
        assertEquals(LocalDate.of(2026, 1, 5), story.busiestDay)
        assertEquals(2, story.busiestDaySong?.plays)
        assertEquals(13, story.slides.size)
        assertEquals(ReplayYearSlide.OPENER, story.slides.first())
        assertEquals(ReplayYearSlide.SUMMARY, story.slides.last())
        assertTrue(story.slides.containsAll(listOf(ReplayYearSlide.TOP_GENRE, ReplayYearSlide.TOP_ARTISTS, ReplayYearSlide.MONTHS)))
    }

    @Test
    fun `year story is absent when no qualifying records exist`() {
        val future = record("future", "2027-01-01", "Artist", "Album", 132)
        assertNull(replayYearStory(listOf(future), 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
    }
}
