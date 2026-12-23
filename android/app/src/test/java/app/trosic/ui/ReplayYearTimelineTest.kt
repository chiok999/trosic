package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayYearTimelineTest {
    @Test
    fun `every slide has a timeline with a full readable hold and exit`() {
        ReplayYearSlide.entries.forEach { slide ->
            val timeline = slide.timeline
            assertTrue("$slide readable deadline precedes card end", timeline.readableByMs <= timeline.pageDurationMs)
            assertTrue(
                "$slide must keep its minimum reading hold and transition",
                timeline.pageDurationMs >= timeline.readableByMs + timeline.minimumHoldMs + timeline.exitMs,
            )
            assertTrue("$slide reveal is after intro", timeline.revealMs >= timeline.introMs)
            assertTrue("$slide timeline is nonempty", timeline.pageDurationMs > 0L)
        }
    }

    @Test
    fun `long reveals and month carousel extend rather than truncate pages`() {
        assertTrue(ReplayYearSlide.TOP_ARTIST.timeline.pageDurationMs > REPLAY_BASE_PAGE_MS)
        assertTrue(ReplayYearSlide.SONG_OF_YEAR.timeline.pageDurationMs > REPLAY_BASE_PAGE_MS)
        assertEquals(4_400L, ReplayYearSlide.MONTHS.timeline.carouselDurationMs)
        assertTrue(
            ReplayYearSlide.MONTHS.timeline.pageDurationMs >=
                ReplayYearSlide.MONTHS.timeline.carouselStartMs + ReplayYearSlide.MONTHS.timeline.carouselDurationMs + 1_500L,
        )
    }

    @Test
    fun `artist monogram uses stable unicode code points`() {
        assertEquals("AJ", replayArtistMonogram("Ada Jones"))
        assertEquals("林", replayArtistMonogram("林"))
        assertEquals("🎧A", replayArtistMonogram("🎧 Artist"))
    }
}
