package app.trosic.playback

import app.trosic.youtube.YtMediaRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The ranged-read arithmetic.
 *
 * Both failure modes here are silent: a request one byte too long is a 416 at playback time,
 * and one byte too short makes the player re-open at the wrong position. Neither is visible in
 * a unit test unless it is written down, and neither is reachable in a device test without a
 * real track. So the arithmetic is checked directly.
 */
class YtRangeTest {

    private fun ranged(
        total: Long?,
        chunk: Long? = null,
        bounded: Boolean = true,
        chunks: Boolean = false,
    ) = YtMediaRequest(
        headers = emptyMap(),
        requireBoundedRange = bounded,
        useRangeChunks = chunks,
        contentLengthBytes = total,
        rangeChunkSizeBytes = chunk,
    )

    @Test
    fun `a mid-file read asks for one full chunk`() {
        val media = ranged(total = 10_000_000, chunk = 2_000_000)
        assertEquals(2_000_000L, YtRange.wantedLength(media, position = 0))
        assertEquals(2_000_000L, YtRange.wantedLength(media, position = 4_000_000))
    }

    @Test
    fun `the final read is the remainder, not a full chunk`() {
        // Asking for a full chunk when 500 bytes remain is a 416 from the CDN. This is the
        // single most likely way this code would break a track that otherwise plays.
        val media = ranged(total = 10_000_000, chunk = 2_000_000)
        assertEquals(500L, YtRange.wantedLength(media, position = 9_999_500))
    }

    @Test
    fun `a read starting exactly at the end asks for nothing`() {
        val media = ranged(total = 1_000, chunk = 512)
        assertNull(YtRange.wantedLength(media, position = 1_000))
    }

    @Test
    fun `a plain progressive stream is left unbounded`() {
        val media = ranged(total = 5_000_000, bounded = false, chunks = false)
        assertNull("the extractor did not ask for ranges", YtRange.wantedLength(media, position = 0))
    }

    @Test
    fun `an unknown size cannot be bounded`() {
        val media = ranged(total = null, chunk = 2_000_000)
        assertNull("bounding requires knowing the total", YtRange.wantedLength(media, position = 0))
    }

    @Test
    fun `a zero or negative size is treated as unknown`() {
        assertNull(YtRange.wantedLength(ranged(total = 0), position = 0))
        assertNull(YtRange.wantedLength(ranged(total = -5), position = 0))
    }

    @Test
    fun `a seek near the end does not overrun`() {
        val media = ranged(total = 3_000_000, chunk = 2_000_000)
        assertEquals(200_000L, YtRange.wantedLength(media, position = 2_800_000))
    }

    @Test
    fun `useRangeChunks alone also bounds the read`() {
        val media = ranged(total = 1_000, chunk = 400, bounded = false, chunks = true)
        assertEquals(400L, YtRange.wantedLength(media, position = 0))
    }

    @Test
    fun `end byte is inclusive, so a 1-byte read covers exactly one byte`() {
        assertEquals(0L, YtRange.endByte(position = 0, length = 1))
        assertEquals(1023L, YtRange.endByte(position = 0, length = 1024))
        assertEquals(2047L, YtRange.endByte(position = 1024, length = 1024))
    }

    @Test
    fun `consecutive chunks tile the file without gaps or overlap`() {
        // This is the property that matters: chunk N's end plus one must be chunk N+1's start,
        // or playback skips or repeats bytes.
        val total = 5_000_000L
        val media = ranged(total = total, chunk = 1_500_000)
        var position = 0L
        var covered = 0L
        while (position < total) {
            val length = YtRange.wantedLength(media, position)!!
            val end = YtRange.endByte(position, length)
            assertEquals("chunk must start where the last ended", position, covered)
            covered = end + 1
            position = end + 1
        }
        assertEquals("chunks must cover the whole file exactly once", total, covered)
    }
}
