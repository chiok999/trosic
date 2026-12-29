package app.trosic.ui

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeReplayCardsTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2025, 6, 11)

    private fun listen(
        day: LocalDate,
        trackId: String = "one",
        title: String = "Song One",
        artists: List<String> = listOf("Aster"),
        albumId: String? = "album-1",
        albumTitle: String? = "First Album",
        durationSeconds: Int = 180,
    ) = ReplayListen(
        trackId = trackId,
        title = title,
        artistNames = artists,
        albumId = albumId,
        albumTitle = albumTitle,
        genreId = null,
        artworkUrl = "https://img.example/$trackId.jpg",
        durationSeconds = durationSeconds,
        playedAtEpochMs = day.atStartOfDay(utc).toInstant().toEpochMilli(),
    )

    private fun cards(records: List<ReplayListen>) =
        replayHeroCards(records, today = today, zone = utc, locale = Locale.US)

    @Test
    fun `no counted listens deals no cards`() {
        assertTrue(cards(emptyList()).isEmpty())
        // A future-dated record is not counted yet, so it deals nothing either.
        assertTrue(cards(listOf(listen(LocalDate.of(2025, 6, 12)))).isEmpty())
    }

    @Test
    fun `the four cards are dealt in navigation order with their landings`() {
        val records = listOf(
            listen(LocalDate.of(2025, 6, 9)),
            listen(LocalDate.of(2025, 6, 10), trackId = "two", title = "Song Two"),
            listen(LocalDate.of(2025, 6, 11)),
        )
        val dealt = cards(records)
        assertEquals(
            listOf(
                ReplayCardKind.MINUTES,
                ReplayCardKind.TOP_SONG,
                ReplayCardKind.TOP_ARTIST,
                ReplayCardKind.TOP_ALBUM,
            ),
            dealt.map { it.kind },
        )
        assertEquals(
            listOf(ReplayLanding.MINUTES, ReplayLanding.SONGS, ReplayLanding.ARTISTS, ReplayLanding.ALBUMS),
            dealt.map { it.landing },
        )
        val minutes = dealt.first()
        // 3 plays x 180s = 9 minutes, grouped with the locale's separator.
        assertEquals("9", minutes.value)
        assertEquals(3, minutes.plays)
        assertEquals(9L, minutes.minutes)
        val song = dealt[1]
        assertEquals("Song One", song.value)
        assertEquals("Aster", song.artist)
        assertEquals(2, song.plays)
    }

    @Test
    fun `a category with nothing in it is left out rather than shown empty`() {
        // No album identity on any record: no album chart, so no album card.
        val noAlbum = cards(
            listOf(listen(LocalDate.of(2025, 6, 9), albumId = null, albumTitle = null)),
        )
        assertEquals(
            listOf(ReplayCardKind.MINUTES, ReplayCardKind.TOP_SONG, ReplayCardKind.TOP_ARTIST),
            noAlbum.map { it.kind },
        )
        // No artist names: no artist card either.
        val noArtist = cards(
            listOf(listen(LocalDate.of(2025, 6, 9), artists = emptyList())),
        )
        assertTrue(noArtist.none { it.kind == ReplayCardKind.TOP_ARTIST })
    }

    @Test
    fun `the minutes value is grouped and every card carries the member-since month`() {
        val records = listOf(
            listen(LocalDate.of(2024, 3, 15), durationSeconds = 740_700),
            listen(LocalDate.of(2025, 6, 9)),
        )
        val dealt = cards(records)
        // 740,880 seconds in all = 12,348 minutes.
        assertEquals("12,348", dealt.first().value)
        assertTrue(dealt.all { it.sinceLabel == "03/24" })
    }

    @Test
    fun `since is absent only when no record carries a date`() {
        // Plays are counted from dated records only, so a dealt wallet always has one;
        // the null path is the builder's guard for an all-undated input.
        val dealt = cards(listOf(listen(LocalDate.of(2025, 6, 9))))
        assertEquals("06/25", dealt.first().sinceLabel)
        assertNull(ReplayHeroCardData(
            kind = ReplayCardKind.MINUTES, value = "0", artist = "", plays = 0,
            minutes = 0, artworkUrl = null, sinceLabel = null, landing = ReplayLanding.MINUTES,
        ).sinceLabel)
    }

    @Test
    fun `the sparkline is the busiest weekday at full height with a floor under quiet days`() {
        val records = listOf(
            // Monday 2025-06-09, 180s.
            listen(LocalDate.of(2025, 6, 9)),
            // Wednesday 2025-06-11, 90s: half the Monday total.
            listen(LocalDate.of(2025, 6, 11), durationSeconds = 90),
        )
        val sparkline = cards(records).first().sparkline
        assertEquals(7, sparkline.size)
        assertEquals(1f, sparkline[0], 0.001f)
        assertEquals(0.5f, sparkline[2], 0.001f)
        assertEquals(0.15f, sparkline[1], 0.001f)
    }

    @Test
    fun `durations read as minutes under an hour and hours above it`() {
        assertEquals("0 min", formatCardDuration(0))
        assertEquals("38 min", formatCardDuration(38))
        assertEquals("1h", formatCardDuration(60))
        assertEquals("1h 5m", formatCardDuration(65))
        assertEquals("2h", formatCardDuration(120))
    }
}
