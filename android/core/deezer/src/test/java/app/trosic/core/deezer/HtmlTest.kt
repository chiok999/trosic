package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlTest {

    @Test
    fun numericReferencesDecodeInBothBases() {
        assertEquals("J'ai", Html.unescape("J&#039;ai"))
        assertEquals("J'ai", Html.unescape("J&#39;ai"))
        assertEquals("J'ai", Html.unescape("J&#x27;ai"))
        assertEquals("A", Html.unescape("&#65;"))
        assertEquals("é", Html.unescape("&#233;"))
        assertEquals("é", Html.unescape("&#xE9;"))
    }

    @Test
    fun theFiveNamedEntitiesEveryTitleUses() {
        assertEquals("Tom & Jerry", Html.unescape("Tom &amp; Jerry"))
        assertEquals("a < b > c", Html.unescape("a &lt; b &gt; c"))
        assertEquals("\"quoted\"", Html.unescape("&quot;quoted&quot;"))
        assertEquals("it's", Html.unescape("it&apos;s"))
    }

    @Test
    fun accentedArtistNamesDecode() {
        assertEquals("Björk", Html.unescape("Bj&ouml;rk"))
        assertEquals("Sigur Rós", Html.unescape("Sigur R&oacute;s"))
        assertEquals("Céline", Html.unescape("C&eacute;line"))
        assertEquals("Françoise", Html.unescape("Fran&ccedil;oise"))
        assertEquals("Motörhead", Html.unescape("Mot&ouml;rhead"))
    }

    @Test
    fun anUnknownEntityIsLeftAloneRatherThanMangled() {
        // Not every catalogue string that contains an ampersand is HTML. Emitting an unknown
        // reference unchanged is the only safe answer.
        assertEquals("&bogus;", Html.unescape("&bogus;"))
        assertEquals("R&B", Html.unescape("R&B"))
        assertEquals("100% & more", Html.unescape("100% & more"))
        assertEquals("&", Html.unescape("&"))
        assertEquals("&amp", Html.unescape("&amp"))
    }

    @Test
    fun aSemicolonFarAwayDoesNotSwallowTheSentence() {
        // "AT&T ... ; later" must not be read as one enormous entity.
        val text = "AT&T and the rest of this sentence; it keeps going"
        assertEquals(text, Html.unescape(text))
    }

    @Test
    fun plainTextIsReturnedUnchanged() {
        assertEquals("No entities here", Html.unescape("No entities here"))
        assertEquals("", Html.unescape(""))
        assertNull(Html.unescape(null))
    }

    @Test
    fun unescapeIsIdempotentOnAlreadyDecodedText() {
        val once = Html.unescape("J&#039;ai &amp; more")
        assertEquals("J'ai & more", once)
        assertEquals("J'ai & more", Html.unescape(once))
    }

    @Test
    fun doubleEncodedTextDecodesOneLayerPerCall() {
        // Some fields really are double-escaped upstream. One call, one layer: the caller
        // decides whether a second pass is wanted, so nothing is decoded twice by surprise.
        assertEquals("Tom &amp; Jerry", Html.unescape("Tom &amp;amp; Jerry"))
        assertEquals("Tom & Jerry", Html.unescape(Html.unescape("Tom &amp;amp; Jerry")))
    }

    @Test
    fun aBrokenCodePointIsLeftAsText() {
        // Above the Unicode maximum: the reference stays visible rather than becoming a
        // replacement character nobody can explain.
        assertEquals("&#1114112;", Html.unescape("&#1114112;"))
        assertEquals("&#xZZ;", Html.unescape("&#xZZ;"))
    }

    @Test
    fun surroundingTextSurvivesEveryDecode() {
        assertEquals(
            "Track (J'ai) [feat. Tom & Jerry]",
            Html.unescape("Track (J&#039;ai) [feat. Tom &amp; Jerry]"),
        )
    }
}
