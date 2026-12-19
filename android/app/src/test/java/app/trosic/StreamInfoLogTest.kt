package app.trosic

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamInfoLogTest {
    @Test
    fun `stream chip label reflects resolver fallback format rather than requested quality`() {
        assertEquals("MP3 128 kbps", StreamInfoLog.formatForWireFormat("MP3_128", 9))
        assertEquals("MP3 320 kbps", StreamInfoLog.formatForWireFormat("MP3_320", 9))
        assertEquals("FLAC", StreamInfoLog.formatForWireFormat("FLAC", 3))
        assertEquals("FLAC 24", StreamInfoLog.formatForWireFormat("FLAC_24", 3))
        assertEquals("Upload", StreamInfoLog.formatForWireFormat("MP3_MISC", 3))
    }
}
