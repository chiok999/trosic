package app.trosic.core.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonoraStreamTest {

    @Test
    fun `the ladder doubles from half a second and tops out at eight seconds`() {
        assertEquals(500L, SonoraStream.retryDelayMs(0))
        assertEquals(1_000L, SonoraStream.retryDelayMs(1))
        assertEquals(2_000L, SonoraStream.retryDelayMs(2))
        assertEquals(4_000L, SonoraStream.retryDelayMs(3))
        assertEquals(8_000L, SonoraStream.retryDelayMs(4))
        assertEquals(8_000L, SonoraStream.retryDelayMs(99))
    }

    @Test
    fun `the window is measured from the first failure`() {
        assertFalse(SonoraStream.windowExpired(0L, 44_999_000_000L))
        assertTrue(SonoraStream.windowExpired(0L, 45_000_000_000L))
        assertFalse(SonoraStream.windowExpired(10_000_000_000L, 54_999_000_000L))
    }

    @Test
    fun `status classification follows the ranged ladder`() {
        assertEquals(StreamFailure.EXPIRED, SonoraStream.classifyStatus(403))
        assertEquals(StreamFailure.EXPIRED, SonoraStream.classifyStatus(410))
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyStatus(408))
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyStatus(429))
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyStatus(503))
        assertEquals(StreamFailure.FINAL, SonoraStream.classifyStatus(404))
    }

    @Test
    fun `network and busy text is passing, a plain refusal is final`() {
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyMessage("Connection reset by peer"))
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyMessage("too many requests"))
        assertEquals(StreamFailure.PASSING, SonoraStream.classifyMessage("Read timed out"))
        assertEquals(StreamFailure.FINAL, SonoraStream.classifyMessage("Track unavailable"))
    }

    @Test
    fun `a content range is parsed and validated`() {
        assertEquals(ContentRange(12, 34, 56), SonoraStream.contentRange("bytes 12-34/56"))
        assertEquals(ContentRange(0, 99, null), SonoraStream.contentRange("bytes 0-99/*"))
        assertNull(SonoraStream.contentRange("bytes 12-34"))
        assertNull(SonoraStream.contentRange("bytes 34-12/56"))
        assertNull(SonoraStream.contentRange(null))
    }

    @Test
    fun `a signed url never reaches a log line`() {
        val signed = "https://cdntest.dzcdn.net/mobile/1/abc?token=secret&expires=123"
        val clean = SonoraStream.withoutUrl("cdn refused $signed with 403")
        assertFalse(clean.contains("token=secret"))
        assertTrue(clean.contains("403"))
    }
}
