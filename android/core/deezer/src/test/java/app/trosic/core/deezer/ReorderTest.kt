package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reorder verdict, branch by branch.
 *
 * Each branch is a promise the UI makes about a control, so the cases are the promises, not the
 * code paths: a row with a handle must be a row the provider will accept a move for.
 */
class ReorderTest {

    @Test
    fun `someone else's playlist offers no handles`() {
        assertEquals(
            Reorder.OFF,
            Reorder.of(owned = false, collaborative = false, readOnly = null, whole = true),
        )
    }

    @Test
    fun `a collaborative playlist is editable by its members even when not owned`() {
        assertEquals(
            Reorder.ON,
            Reorder.of(owned = false, collaborative = true, readOnly = null, whole = true),
        )
    }

    @Test
    fun `Deezer's read-only mark refuses the move with a reason`() {
        val verdict = Reorder.of(owned = true, collaborative = false, readOnly = true, whole = true)
        assertEquals(Reorder.RULED, verdict)
        assertFalse(verdict.draggable)
        // A refusal is only useful if it says something; an empty message is the same as none.
        assertTrue(verdict.refusal.orEmpty().isNotEmpty())
    }

    @Test
    fun `a client that cannot write the order refuses rather than pretending`() {
        assertEquals(
            Reorder.RULED,
            Reorder.of(owned = true, collaborative = false, readOnly = null, whole = true, canWriteOrder = false),
        )
    }

    @Test
    fun `a partly loaded playlist has no order to change`() {
        // A move is counted against the whole playlist, so moving row 3 of page one would land it
        // against rows that were never loaded.
        assertEquals(
            Reorder.OFF,
            Reorder.of(owned = true, collaborative = false, readOnly = null, whole = false),
        )
    }

    @Test
    fun `an owned fully loaded playlist can be reordered and refuses nothing`() {
        val verdict = Reorder.of(owned = true, collaborative = false, readOnly = null, whole = true)
        assertEquals(Reorder.ON, verdict)
        assertTrue(verdict.draggable)
        assertNull(verdict.refusal)
    }

    @Test
    fun `a missing read-only mark is not treated as read-only`() {
        // The gateway does not always carry the flag. Inventing a refusal would lock the
        // listener out of their own playlist; the write still confirms against the provider.
        assertEquals(
            Reorder.ON,
            Reorder.of(owned = true, collaborative = false, readOnly = null, whole = true),
        )
    }

    @Test
    fun `an explicit false read-only mark is not a refusal`() {
        assertEquals(
            Reorder.ON,
            Reorder.of(owned = true, collaborative = false, readOnly = false, whole = true),
        )
    }
}
