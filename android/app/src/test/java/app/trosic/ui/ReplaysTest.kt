package app.trosic.ui

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaysTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2025, 6, 11)

    private fun listen(
        day: LocalDate,
        trackId: String,
        title: String,
        artists: List<String> = listOf("Aster"),
        albumId: String? = "album-1",
        albumTitle: String? = "First Album",
        genreId: Int? = 132,
        durationSeconds: Int = 180,
        artworkUrl: String? = null,
    ) = ReplayListen(
        trackId = trackId,
        title = title,
        artistNames = artists,
        albumId = albumId,
        albumTitle = albumTitle,
        genreId = genreId,
        artworkUrl = artworkUrl,
        durationSeconds = durationSeconds,
        playedAtEpochMs = day.atStartOfDay(utc).toInstant().toEpochMilli(),
    )

    @Test
    fun weekMonthYearAndAllTimeUseLocalCalendarBoundaries() {
        val records = listOf(
            listen(LocalDate.of(2025, 6, 9), "one", "Monday"),
            listen(LocalDate.of(2025, 6, 8), "two", "Prior Sunday"),
            listen(LocalDate.of(2025, 5, 31), "three", "Prior month"),
            listen(LocalDate.of(2024, 12, 31), "four", "Prior year"),
            listen(LocalDate.of(2025, 6, 12), "future", "Future"),
        )

        assertEquals(1, replaySummary(records, ReplayRange.THIS_WEEK, today, utc, DayOfWeek.MONDAY).plays)
        assertEquals(2, replaySummary(records, ReplayRange.THIS_MONTH, today, utc, DayOfWeek.MONDAY).plays)
        assertEquals(3, replaySummary(records, ReplayRange.THIS_YEAR, today, utc, DayOfWeek.MONDAY).plays)
        assertEquals(4, replaySummary(records, ReplayRange.ALL_TIME, today, utc, DayOfWeek.MONDAY).plays)
    }

    @Test
    fun statsAndTopListsComeOnlyFromIncludedSavedPlays() {
        val records = listOf(
            listen(today, "one", "Morning Light", artists = listOf("Aster", "Nova"), durationSeconds = 200),
            listen(today, "one", "Morning Light", artists = listOf("Aster", "Nova"), durationSeconds = 200),
            listen(today, "two", "Night Drive", artists = listOf("Aster"), albumId = "album-2", albumTitle = "Second Album", genreId = 152, durationSeconds = 90),
            listen(today.minusDays(8), "old", "Older Track", artists = listOf("Else"), durationSeconds = 900),
        )

        val summary = replaySummary(records, ReplayRange.THIS_WEEK, today, utc, DayOfWeek.MONDAY)
        assertEquals(8L, summary.minutesListened)
        assertEquals(3, summary.plays)
        assertEquals(2, summary.songs)
        assertEquals(2, summary.artists)
        assertEquals("Morning Light", summary.topSongs.first().name)
        assertEquals(2, summary.topSongs.first().plays)
        assertEquals("Aster", summary.topArtists.first().name)
        assertEquals("First Album", summary.topAlbums.first().name)
        assertEquals(2, summary.topAlbums.first().plays)
        assertEquals("Pop", summary.topGenres.first().name)
        assertEquals(2, summary.topGenres.first().plays)
    }

    @Test
    fun artistArtworkUsesTheMostRepresentativeTrackCoverAndLabelsItHonestly() {
        val records = listOf(
            listen(today, "one", "First Track", artists = listOf("Aster"), artworkUrl = "https://img/a.jpg"),
            listen(today, "one", "First Track", artists = listOf("Aster"), artworkUrl = "https://img/a.jpg"),
            listen(today, "two", "Second Track", artists = listOf("Aster"), artworkUrl = "https://img/b.jpg"),
            listen(today, "three", "No Art", artists = listOf("Nova")),
        )

        val artists = replaySummary(records, ReplayRange.ALL_TIME, today, utc).topArtists
        val aster = artists.first { it.name == "Aster" }
        val nova = artists.first { it.name == "Nova" }
        assertEquals("https://img/a.jpg", aster.artworkUrl)
        assertEquals("Track cover for First Track, representing artist Aster", aster.artworkDescription)
        assertEquals(null, nova.artworkUrl)
        assertEquals("Monogram avatar for artist Nova", nova.artworkDescription)
        assertEquals("AJ", replayArtistMonogram("Aster Jones"))
    }

    @Test
    fun unknownGenreIdsRemainVisibleAndMissingMetadataIsNotInvented() {
        val record = listen(today, "one", "Track", artists = emptyList(), albumId = null, albumTitle = null, genreId = 9999)
        val summary = replaySummary(listOf(record), ReplayRange.ALL_TIME, today, utc)
        assertEquals(0, summary.artists)
        assertTrue(summary.topAlbums.isEmpty())
        assertEquals("Genre 9999", summary.topGenres.single().name)
        assertEquals(1, summary.topGenres.single().plays)
    }

    @Test
    fun invalidAndFutureTimestampsDoNotInflateStats() {
        val invalid = listen(today, "one", "Invalid").copy(playedAtEpochMs = -1L)
        val future = listen(today.plusDays(1), "two", "Future")
        val summary = replaySummary(listOf(invalid, future), ReplayRange.ALL_TIME, today, utc)
        assertEquals(0, summary.plays)
        assertEquals(0L, summary.minutesListened)
    }
}
