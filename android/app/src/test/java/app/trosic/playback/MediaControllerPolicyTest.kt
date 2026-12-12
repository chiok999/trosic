package app.trosic.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who may control playback.
 *
 * The service has to be exported for Auto, Wear, the notification and the headset buttons to
 * reach it, and that also hands every installed app a way in. media3's default is to accept every
 * controller, so these are the tests that keep the door the right width.
 *
 * The two cases that are easy to get wrong, and would have broken a shipped feature, are the
 * synthesized `UNKNOWN_UID` callers - see [MediaControllerPolicy].
 */
class MediaControllerPolicyTest {

    private val ourUid = 10_555

    private fun allows(callerUid: Int, trusted: Boolean = false) =
        MediaControllerPolicy.allows(
            ownUid = ourUid,
            callerUid = callerUid,
            trusted = trusted,
        )

    @Test
    fun `our own UI gets in`() {
        assertTrue(allows(callerUid = ourUid))
    }

    @Test
    fun `another app on the same phone does not`() {
        // A normal third-party app: its own uid, not trusted, not system.
        assertFalse(allows(callerUid = 10_999))
    }

    @Test
    fun `a third-party app is refused even if it claims another name`() {
        // Package name is not consulted at all - it travels in the controller's own connection
        // request and only becomes authoritative once media3 has verified it against the uid.
        assertFalse(allows(callerUid = 10_999, trusted = false))
    }

    @Test
    fun `media3's synthesized caller gets in`() {
        // UNKNOWN_UID is what `onBind` uses for a legacy MediaBrowserCompat (the Android Auto
        // browser) and what a component-less media button intent carries when it wakes a killed
        // service. Both are legitimate; neither can be identified any further.
        assertTrue(allows(callerUid = MediaControllerPolicy.UNKNOWN_UID))
    }

    @Test
    fun `the system uid gets in`() {
        assertTrue(allows(callerUid = MediaControllerPolicy.SYSTEM_UID))
    }

    @Test
    fun `anything media3 marks trusted gets in`() {
        // MEDIA_CONTENT_CONTROL: Bluetooth, Assistant, System UI, and the Auto and Wear hosts.
        assertTrue(allows(callerUid = 10_777, trusted = true))
    }

    @Test
    fun `an untrusted app with a high uid is still refused`() {
        // Guards the ordering: nothing after the identity checks can accidentally let a caller
        // through on a high, non-system uid.
        assertFalse(allows(callerUid = 20_000, trusted = false))
        assertFalse(allows(callerUid = 10_554, trusted = false))
    }
}
