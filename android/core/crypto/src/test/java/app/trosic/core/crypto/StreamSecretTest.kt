package app.trosic.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parsing rules are the whole risk in runtime extraction; they need no network. */
class StreamSecretTest {
    @Test
    fun findsTheJsBundleBeforeAppWeb() {
        val html = """<script src="/ignored.js"></script>
        <script src="https://www.deezer.com/assets/app-web.abc123.js"></script>
        <script>window.app-web = true;</script>"""
        assertEquals(
            "https://www.deezer.com/assets/app-web.abc123.js",
            StreamSecret.findBundle(html),
        )
        assertNull(StreamSecret.findBundle("no bundle here"))
    }

    @Test
    fun parsesAndReversesBothHalves() {
        val first = StreamSecret.findHalf(
            "junk 0x61%2C0x62%2C0x63%2C0x64%2C0x65%2C0x66%2C0x65%2C0x67 more",
            0x61,
            0x67,
        )
        val second = StreamSecret.findHalf(
            "junk 0x31%2C0x32%2C0x33%2C0x35%2C0x36%2C0x37%2C0x38%2C0x34 more",
            0x31,
            0x34,
        )
        assertArrayEquals(
            byteArrayOf(0x67, 0x65, 0x66, 0x65, 0x64, 0x63, 0x62, 0x61),
            first,
        )
        assertArrayEquals(
            byteArrayOf(0x34, 0x38, 0x37, 0x36, 0x35, 0x33, 0x32, 0x31),
            second,
        )
        assertNull(StreamSecret.findHalf("0x61%2C0x67 only", 0x61, 0x67))
    }

    @Test
    fun fallbackIsPinnedAndInvalidSecretsAreRejected() {
        assertTrue(StreamSecret.isValid(StreamSecret.FALLBACK))
        assertFalse(StreamSecret.isValid("not the secret".toByteArray()))
        assertFalse(DeezerCrypto.installSecret("g4el58wc0zvf9na2".toByteArray()))
    }
}
