package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the ARL field accepts.
 *
 * These are the shapes that actually arrive from a browser's devtools and from cookie
 * extensions. The bare token is only one of them, and accepting only that one turns a paste
 * into a refusal that looks like an expired credential.
 */
class ArlTest {

    /** A plausible ARL: hex, the length Deezer actually issues. */
    private val token = "a".repeat(64) + "0123456789abcdef".repeat(8)

    @Test
    fun `the bare token is accepted`() {
        assertEquals(token, arlFromInput(token))
    }

    @Test
    fun `surrounding whitespace is not part of the token`() {
        assertEquals(token, arlFromInput("  $token\n"))
    }

    @Test
    fun `a lone arl pair is unwrapped`() {
        assertEquals(token, arlFromInput("arl=$token"))
        assertEquals(token, arlFromInput("  arl = $token ;  "))
    }

    @Test
    fun `a whole cookie header yields the arl and nothing else`() {
        val header = "sid=fr--abc; arl=$token; dzr_login=me; locale=fr"
        assertEquals(token, arlFromInput(header))
    }

    @Test
    fun `the arl is found whatever order the cookies arrive in`() {
        assertEquals(token, arlFromInput("arl=$token; sid=fr--abc"))
        assertEquals(token, arlFromInput("sid=fr--abc; arl=$token"))
    }

    @Test
    fun `a cookie whose name merely contains arl is not the arl`() {
        // `arl_backup=…` must not be mistaken for the real thing; only an exact name matches.
        assertNull(arlFromInput("arl_backup=${"f".repeat(64)}"))
    }

    @Test
    fun `something that is not hex is refused`() {
        assertNull(arlFromInput("arl=not-an-arl-at-all-just-words-here-xxxx"))
    }

    @Test
    fun `a truncated copy is refused rather than sent`() {
        assertNull(arlFromInput("abc123"))
    }

    @Test
    fun `an empty field is refused`() {
        assertNull(arlFromInput(""))
        assertNull(arlFromInput("   "))
        assertNull(arlFromInput(";;;"))
    }

    @Test
    fun `a cookie header with no arl in it is refused`() {
        assertNull(arlFromInput("sid=fr--abc; dzr_login=me; locale=fr"))
    }

    @Test
    fun `the shape check accepts either case and the lengths Deezer issues`() {
        assertEquals(true, looksLikeArl("A".repeat(32)))
        assertEquals(true, looksLikeArl("0123456789abcdefABCDEF".repeat(9)))
        assertEquals(false, looksLikeArl("a".repeat(31)))
        assertEquals(false, looksLikeArl("g".repeat(64)))
    }
}
