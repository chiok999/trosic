package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowDepthTest {

    private fun track(id: String?, title: String = "t") = Track(id = id, title = title)

    @Test
    fun theRoundsAreTheReferencesFour() {
        assertEquals(4, FlowDepth.ROUNDS)
    }

    @Test
    fun theFirstRoundToDealATrackKeepsItInItsPlace() {
        // Deezer deals the same track in several rounds; it must appear once, where it first was.
        val merged = FlowDepth.merge(
            listOf(
                listOf(track("1"), track("2")),
                listOf(track("2"), track("3")),
            ),
        )
        assertEquals(listOf("1", "2", "3"), merged.map { it.id })
    }

    @Test
    fun roundsAreKeptInOrderSoTheFlowStartsWhereTheSingleCallDid() {
        // Round one is today's call, so four rounds must be a superset that starts the same way.
        val merged = FlowDepth.merge(
            listOf(
                listOf(track("a")),
                listOf(track("b")),
                listOf(track("c")),
            ),
        )
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }

    @Test
    fun aTrackDealtInEveryRoundAppearsOnce() {
        val merged = FlowDepth.merge(List(4) { listOf(track("same")) })
        assertEquals(1, merged.size)
    }

    @Test
    fun aTrackWithNoIdIsKeptRatherThanDropped() {
        // There is nothing to compare it against, and dropping it would shorten the Flow.
        val merged = FlowDepth.merge(listOf(listOf(track(null), track("1"))))
        assertEquals(2, merged.size)
    }

    @Test
    fun everyRoundFailingIsNotUsable() {
        assertFalse(FlowDepth.usable(emptyList(), failures = 4))
    }

    @Test
    fun oneRoundOfTracksIsUsableWhateverTheRestDid() {
        // The reference's rule: more rounds may fail than succeed and the Flow still opens.
        assertTrue(FlowDepth.usable(listOf(track("1")), failures = 3))
    }

    @Test
    fun noTracksWithNoFailuresIsStillUsable() {
        // Nothing was asked or nothing came back without refusal: not an error.
        assertTrue(FlowDepth.usable(emptyList(), failures = 0))
    }

    @Test
    fun anEmptyRoundListMergesToNothing() {
        assertEquals(emptyList<Track>(), FlowDepth.merge(emptyList()))
    }
}
