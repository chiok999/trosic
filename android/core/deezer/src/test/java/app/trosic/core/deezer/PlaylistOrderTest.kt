package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reference's own tests, ported case for case from `crates/music/src/order.rs`, plus the
 * cases that pin why each step exists.
 */
class PlaylistOrderTest {

    // ------------------------------------------------------------------ moveItem

    @Test
    fun movesAnItemDownAndUp() {
        val items = mutableListOf("a", "b", "c", "d")
        assertTrue(PlaylistOrder.moveItem(items, 0, 2))
        assertEquals(listOf("b", "c", "a", "d"), items)
        assertTrue(PlaylistOrder.moveItem(items, 3, 0))
        assertEquals(listOf("d", "b", "c", "a"), items)
    }

    @Test
    fun leavesTheListAloneForAnEmptyOrOutsideMove() {
        val items = mutableListOf("a", "b")
        assertFalse(PlaylistOrder.moveItem(items, 1, 1))
        assertFalse(PlaylistOrder.moveItem(items, 2, 0))
        assertFalse(PlaylistOrder.moveItem(items, 0, 2))
        assertEquals(listOf("a", "b"), items)
    }

    // ------------------------------------------------------------------ placement

    @Test
    fun placesAMoveInFrontOfTheNextListedRow() {
        // A full order of five where 1 and 3 are not listed.
        val listed = listOf(0, 2, 4)
        val down = PlaylistOrder.placement(listed, 0, 1)!!
        assertEquals(PlaylistOrder.Placement(from = 0, before = 4), down)
        assertEquals(3, down.to)

        val up = PlaylistOrder.placement(listed, 2, 0)!!
        assertEquals(PlaylistOrder.Placement(from = 4, before = 0), up)
        assertEquals(0, up.to)
    }

    @Test
    fun placesAMoveToTheEndAfterTheLastListedRow() {
        val listed = listOf(0, 1, 2)
        val end = PlaylistOrder.placement(listed, 0, 2)!!
        assertEquals(PlaylistOrder.Placement(from = 0, before = 3), end)
        assertEquals(2, end.to)

        // It lands straight after the last listed row, wherever that sits in the full order.
        assertEquals(4, PlaylistOrder.placement(listOf(0, 1, 3), 0, 2)!!.before)
        assertEquals(6, PlaylistOrder.placement(listOf(0, 1, 2, 5), 0, 3)!!.before)
    }

    @Test
    fun refusesAnEmptyOrOutsideMove() {
        assertNull(PlaylistOrder.placement(listOf(0, 1), 1, 1))
        assertNull(PlaylistOrder.placement(listOf(0, 1), 2, 0))
    }

    // ------------------------------------------------------------------ confirm

    @Test
    fun confirmsTheListingTheListenerSaw() {
        assertTrue(PlaylistOrder.confirm(listOf("a", "b", "c"), listOf("a", "b", "c")))
    }

    @Test
    fun refusesAListingThatChangedElsewhere() {
        // A track added after the moved one would shift where the move lands.
        assertFalse(PlaylistOrder.confirm(listOf("a", "x", "b", "c"), listOf("a", "b", "c")))
        assertFalse(PlaylistOrder.confirm(listOf("b", "a", "c"), listOf("a", "b", "c")))
        // A row the provider would not name is not the row the listener saw.
        assertFalse(PlaylistOrder.confirm(listOf("a", null), listOf("a", "")))
    }

    // ------------------------------------------------------------------ moves

    @Test
    fun oneMovedTrackIsOneMoveRatherThanARewrite() {
        // b c d a: only "a" moved, so everything else keeps its order and does not move.
        val steps = PlaylistOrder.moves(listOf("a", "b", "c", "d"), listOf("b", "c", "d", "a"))!!
        assertEquals(1, steps.size)
        assertEquals(0 to 3, steps.single())
    }

    @Test
    fun theMovesReallyDoProduceTheWantedOrder() {
        val seen = listOf("a", "b", "c", "d", "e")
        val wanted = listOf("e", "c", "a", "b", "d")
        val steps = PlaylistOrder.moves(seen, wanted)!!
        val applied = seen.toMutableList()
        for ((from, to) in steps) PlaylistOrder.moveItem(applied, from, to)
        assertEquals(wanted, applied)
    }

    @Test
    fun aReversalIsAppliedInFull() {
        val seen = listOf("a", "b", "c", "d")
        val wanted = seen.reversed()
        val applied = seen.toMutableList()
        for ((from, to) in PlaylistOrder.moves(seen, wanted)!!) PlaylistOrder.moveItem(applied, from, to)
        assertEquals(wanted, applied)
    }

    @Test
    fun anAlreadyOrderedPlaylistNeedsNoMoves() {
        assertEquals(emptyList<Pair<Int, Int>>(), PlaylistOrder.moves(listOf("a", "b"), listOf("a", "b")))
    }

    @Test
    fun aRepeatedTrackIsTwoRowsRatherThanOneCollapsedCopy() {
        // A playlist may hold the same track twice; the second copy must not be lost.
        val seen = listOf("a", "b", "a")
        val wanted = listOf("a", "a", "b")
        val steps = PlaylistOrder.moves(seen, wanted)!!
        val applied = seen.toMutableList()
        for ((from, to) in steps) PlaylistOrder.moveItem(applied, from, to)
        assertEquals(wanted, applied)
    }

    @Test
    fun anOrderThatLosesOrInventsATrackIsRefused() {
        assertNull(PlaylistOrder.moves(listOf("a", "b"), listOf("a")))
        assertNull(PlaylistOrder.moves(listOf("a", "b"), listOf("a", "c")))
        assertNull(PlaylistOrder.moves(listOf("a", "b"), listOf("a", "b", "c")))
    }

    // ------------------------------------------------------------------ placements

    @Test
    fun placementsAreCountedAfterTheMovesBeforeThem() {
        // The reference's central subtlety: with a hidden row in the middle, the second move
        // lands relative to where the first one left things, not to the original order.
        val full = listOf("a", "hidden", "b", "c")
        val total = full.size
        val listed = listOf(0, 2, 3)
        val steps = PlaylistOrder.moves(listOf("a", "b", "c"), listOf("b", "a", "c"))!!
        val placements = PlaylistOrder.placements(total, listed, steps)!!

        val order = full.toMutableList()
        for (placement in placements) PlaylistOrder.moveItem(order, placement.from, placement.to)
        // "b" is put in front of the next *listed* row, which is "a" - so it lands before "a"
        // and the hidden row ends up after it. That is the reference's behaviour: the hidden
        // entry keeps its neighbour ("a") and is not treated as if it were not there.
        assertEquals(listOf("b", "a", "hidden", "c"), order)
    }

    @Test
    fun aPlacementOutsideTheListedRowsIsRefused() {
        assertNull(PlaylistOrder.placements(3, listOf(0, 1, 2), listOf(5 to 0)))
    }

    // ------------------------------------------------------------------ longestRising

    @Test
    fun anAlreadyRisingRunMarksEveryRowAsStaying() {
        // 0 1 2 3 is already rising, so nothing needs to move at all.
        assertEquals(listOf(true, true, true, true), PlaylistOrder.longestRising(listOf(0, 1, 2, 3)).toList())
        // A run that dips marks the dipped row: 0 1 0 2 keeps 0,1,2 rising.
        assertEquals(listOf(true, true, false, true), PlaylistOrder.longestRising(listOf(0, 1, 0, 2)).toList())
    }

    @Test
    fun aMoveFromTheEndMarksOnlyThatRowForMoving() {
        // Seen a b c d, wanted b c d a: targets are 1 2 3 0, so 1,2,3 stay and 0 moves.
        val targets = listOf(1, 2, 3, 0)
        assertEquals(listOf(true, true, true, false), PlaylistOrder.longestRising(targets).toList())
    }
}
