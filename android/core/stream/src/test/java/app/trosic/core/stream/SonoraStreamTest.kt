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

    @Test
    fun `the queue classifier separates the track from the connection`() {
        // The connection. Every one of these must hold the queue, never skip.
        assertEquals(StreamTrouble.OFFLINE, SonoraStream.trouble("Software caused connection abort: recv failed"))
        assertEquals(StreamTrouble.OFFLINE, SonoraStream.trouble("Unable to resolve host \"e-cdns-proxy-1.dzcdn.net\": No address associated with hostname"))
        assertEquals(StreamTrouble.OFFLINE, SonoraStream.trouble("network is unreachable"))
        assertEquals(StreamTrouble.SLOW, SonoraStream.trouble("Read timed out"))
        assertEquals(StreamTrouble.BUSY, SonoraStream.trouble("HTTP 503 Service Unavailable"))
        assertEquals(StreamTrouble.BLOCKED, SonoraStream.trouble("the provider refuses requests from this network"))

        // The track. Only these may be skipped.
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("Track unavailable"))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("Unable to parse the file"))
    }

    @Test
    fun `a status code outranks the text`() {
        assertEquals(StreamTrouble.BUSY, SonoraStream.trouble("anything at all", 503))
        assertEquals(StreamTrouble.BUSY, SonoraStream.trouble("anything at all", 429))
        assertEquals(StreamTrouble.BUSY, SonoraStream.trouble("anything at all", 408))
        assertEquals(StreamTrouble.EXPIRED, SonoraStream.trouble("anything at all", 403))
        assertEquals(StreamTrouble.EXPIRED, SonoraStream.trouble("anything at all", 410))
        // A 404 is the recording, so the text is allowed to decide - and it usually says "not found".
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("HTTP 404 Not Found", 404))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("HTTP 416", 416))
    }

    @Test
    fun `a stalled cdn fetch is the connection, not the recording`() {
        // Both strings are thrown by DeezerDataSource's open() when the signed URL stops
        // delivering bytes. Neither contains a timeout word, so before this they matched no list
        // and fell through to TRACK - the song was skipped on a wifi/data handover.
        assertEquals(StreamTrouble.SLOW, SonoraStream.trouble("cdn stream stalled"))
        assertEquals(
            StreamTrouble.SLOW,
            SonoraStream.trouble("java.io.IOException: cdn stream stalled"),
        )
        // A stall is not evidence the network died, so it must not be read as OFFLINE.
        assertTrue(SonoraStream.trouble("cdn stream stalled") != StreamTrouble.OFFLINE)
    }

    @Test
    fun `a refused signed url is an expiry even with no status code`() {
        // DeezerDataSource throws this when every renewal was refused; the 403 is often lost
        // inside the exception chain, so the text is the only evidence left.
        assertEquals(
            StreamTrouble.EXPIRED,
            SonoraStream.trouble("cdn refused the stream with 403"),
        )
        assertEquals(
            StreamTrouble.EXPIRED,
            SonoraStream.trouble("java.io.IOException: cdn keeps refusing the signed url"),
        )
        // EXPIRED is connection trouble in the queue policy: it must never be the verdict that
        // skips. The classifier only has to promise it is not TRACK.
        assertTrue(
            "a refused URL must never be classified as a dead track",
            SonoraStream.trouble("cdn keeps refusing the signed url") != StreamTrouble.TRACK,
        )
    }

    @Test
    fun `genuinely dead recordings still read as the track`() {
        // The guard that keeps the classifier from becoming "everything is the network": these
        // must stay skippable, or a broken file would hold the queue for ever.
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("Unable to parse the file"))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("Unsupported sample rate"))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble("The file is corrupt"))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble(null))
        assertEquals(StreamTrouble.TRACK, SonoraStream.trouble(""))
    }

    @Test
    fun `an offline message beats a timeout message in the same string`() {
        // Real socket errors say both; the more specific reading must win, because it is the one
        // that means "do not skip, the connection is gone".
        assertEquals(
            StreamTrouble.OFFLINE,
            SonoraStream.trouble("Connection reset by peer: connection timed out"),
        )
    }
}
