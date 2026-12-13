package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The share link is the one string this app hands to another app, so a wrong one is not a cosmetic
 * bug: it leaves the app, gets pasted into a chat, and 404s for someone else.
 *
 * Both cases below were reachable before this test existed, and neither was hypothetical - one is
 * the podcast player's own media id, the other is a documented Deezer id shape.
 */
class ShareLinksTest {

    @Test
    fun `a track id becomes its public page`() {
        assertEquals("https://www.deezer.com/track/3135556", deezerTrackShareUrl("3135556"))
    }

    @Test
    fun `a podcast episode id is refused, not turned into a dead track link`() {
        // `episodeMediaId` builds "episode:<id>", and the player passes its current media id to the
        // share sheet. Before the guard this produced deezer.com/track/episode:4821.
        assertNull(deezerTrackShareUrl("episode:4821"))
        assertNull(deezerTrackShareUrl("episode:"))
    }

    @Test
    fun `a user upload is refused, because it has no public page`() {
        // Sonora: a negative SNG_ID is a user upload. It plays for the account that owns it and it
        // has no public Deezer page, so a share link to it is a 404 for the recipient.
        assertNull(deezerTrackShareUrl("-42"))
        assertNull(deezerTrackShareUrl("0"))
    }

    @Test
    fun `non-numeric ids are refused`() {
        for (id in listOf("abc", "12a", " 12 3 ", "1.5", "1e9", "0x10", "١٢٣")) {
            assertNull("\"$id\" is not a Deezer track id", deezerTrackShareUrl(id))
        }
    }

    @Test
    fun `an absent id is refused`() {
        assertNull(deezerTrackShareUrl(null))
        assertNull(deezerTrackShareUrl(""))
        assertNull(deezerTrackShareUrl("   "))
    }

    @Test
    fun `leading zeros are canonicalised, so one track has one link`() {
        assertEquals("https://www.deezer.com/track/42", deezerTrackShareUrl("0042"))
        assertEquals(deezerTrackShareUrl("42"), deezerTrackShareUrl(" 42 "))
    }

    @Test
    fun `an absurdly long digit string is refused rather than overflowing`() {
        assertNull(deezerTrackShareUrl("9".repeat(400)))
    }

    @Test
    fun `the largest real id still works`() {
        // Deezer ids are long but nowhere near Long.MAX_VALUE. Kept so the numeric bound is
        // exercised from above as well as below.
        assertEquals("https://www.deezer.com/track/999999999", deezerTrackShareUrl("999999999"))
    }
}
