package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two accounts on one phone must never see each other's queue.
 *
 * Reported from a real device: sign in as A, play a track, sign out, sign in as B, and A's track
 * was still selected and playing. `playback.json` had no account in it and the restore path never
 * asked, so "the last queue on this phone" was treated as "this user's queue".
 */
class QueueOwnershipTest {

    @Test
    fun `the same account may restore its own queue`() {
        assertTrue(QueueOwnership.sameAccount("12345", "12345"))
    }

    @Test
    fun `a different account may not`() {
        assertFalse(QueueOwnership.sameAccount("12345", "67890"))
    }

    @Test
    fun `two nulls are not the same account`() {
        // The trap. Both sides are nullable, so `owner == current` answers true for two nulls and
        // would hand an unowned queue to whoever is signed in - the leak itself.
        assertFalse(QueueOwnership.sameAccount(null, null))
        assertFalse(QueueOwnership.sameAccount(null, "12345"))
        assertFalse(QueueOwnership.sameAccount("12345", null))
        assertFalse(QueueOwnership.sameAccount("", ""))
        assertFalse(QueueOwnership.sameAccount("  ", "  "))
    }

    @Test
    fun `the owner describes the file, so signing out must not clear it`() {
        // Regression this pins: clearing the owner on sign-out made the *same* person's queue
        // un-restorable when they signed back in - and signing out and in again is exactly what
        // people do to fix a stuck session. The owner belongs to the queue on disk, not to the
        // session, so only a queue WRITE may change it.
        val saved = QueueOwnership.with("""{"arl":"secret"}""", "12345")
        // Sign-out clears the credential, and the owner survives it.
        val afterSignOut = SettingsFile.withArl(saved, null)
        assertEquals("12345", QueueOwnership.read(afterSignOut))
        // So the same account still recognises its own queue...
        assertTrue(QueueOwnership.sameAccount(QueueOwnership.read(afterSignOut), "12345"))
        // ...while the next account does not.
        assertFalse(QueueOwnership.sameAccount(QueueOwnership.read(afterSignOut), "67890"))
    }

    @Test
    fun `an unowned queue is refused even though that costs a legacy queue`() {
        // Tempting shortcut: treat "no owner recorded" as "claim it for whoever is signed in",
        // so queues saved before this check keep working. It is not safe. "No owner" cannot
        // tell "the same user's queue from before the upgrade" apart from "the other account's
        // queue, left because sign-out never finished". The second is the reported leak, so the
        // ambiguous case has to fail closed. The cost is one lost queue on the first launch of
        // the new version; the cost of guessing is two accounts sharing one.
        assertFalse(QueueOwnership.sameAccount(null, "12345"))
        assertFalse(QueueOwnership.sameAccount("", "12345"))
    }

    @Test
    fun `whitespace and case do not split one account into two`() {
        // The id is a number today, but a display name may be the fallback and names differ in
        // case between two runs. Treating that as a different account would silently throw the
        // user's own queue away.
        assertTrue(QueueOwnership.sameAccount(" 12345 ", "12345"))
        assertTrue(QueueOwnership.sameAccount("Alice", "alice"))
    }

    @Test
    fun `the account round-trips through settings json without disturbing other keys`() {
        val original = """{"arl":"secret","theme":"dark"}"""
        val withAccount = QueueOwnership.with(original, "12345")
        assertEquals("12345", QueueOwnership.read(withAccount))
        // The rest of the settings file belongs to the Dart reader too; it must survive.
        assertTrue(withAccount.contains("\"arl\""))
        assertTrue(withAccount.contains("\"theme\""))
    }

    @Test
    fun `clearing the account removes the key rather than blanking it`() {
        val withAccount = QueueOwnership.with("""{"arl":"secret"}""", "12345")
        val cleared = QueueOwnership.with(withAccount, null)
        assertEquals(null, QueueOwnership.read(cleared))
        // A blank string is not an account: read() must not treat it as one.
        assertEquals(null, QueueOwnership.read(QueueOwnership.with(withAccount, "   ")))
        assertTrue(cleared.contains("\"arl\""))
    }

    @Test
    fun `an unreadable or missing settings file is simply no account`() {
        assertEquals(null, QueueOwnership.read(null))
        assertEquals(null, QueueOwnership.read(""))
        assertEquals(null, QueueOwnership.read("not json at all"))
        assertEquals(null, QueueOwnership.read("{}"))
        // ...and writing into a broken file still records the account instead of throwing.
        assertEquals("12345", QueueOwnership.read(QueueOwnership.with("garbage", "12345")))
    }
}
