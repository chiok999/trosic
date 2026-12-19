package app.trosic

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeezerStreamSafetyTest {

    private val initial = ResolvedStream(
        url = "https://cdn.example/old-signed-url",
        encrypted = true,
        quality = 3,
        effectiveTrackId = "track-42",
        format = "MP3_320",
    )

    @Test
    fun `renewal may replace only the signed URL`() {
        val renewed = initial.copy(url = "https://cdn.example/new-signed-url")
        assertTrue(sameStreamRepresentation(initial, renewed))
    }

    @Test
    fun `renewal rejects changes to track quality format or encryption`() {
        assertFalse(sameStreamRepresentation(initial, initial.copy(effectiveTrackId = "track-43")))
        assertFalse(sameStreamRepresentation(initial, initial.copy(quality = 9)))
        assertFalse(sameStreamRepresentation(initial, initial.copy(format = "FLAC")))
        assertFalse(sameStreamRepresentation(initial, initial.copy(encrypted = false)))
        assertFalse(sameStreamRepresentation(initial, initial.copy(format = null)))
    }

    @Test
    fun `unknown length EOF is clean but short known EOF is not`() {
        assertTrue(isCleanStreamEof(C.LENGTH_UNSET.toLong(), delivered = 17L))
        assertTrue(isCleanStreamEof(expectedLength = 17L, delivered = 17L))
        assertFalse(isCleanStreamEof(expectedLength = 18L, delivered = 17L))
    }

    @Test
    fun `encrypted ranges are not truncated before decryption`() {
        assertTrue(upstreamLengthFor(encrypted = true, requestedLength = 100L) == C.LENGTH_UNSET.toLong())
        assertTrue(upstreamLengthFor(encrypted = true, requestedLength = C.LENGTH_UNSET.toLong()) == C.LENGTH_UNSET.toLong())
        assertTrue(upstreamLengthFor(encrypted = false, requestedLength = 100L) == 100L)
    }
}
