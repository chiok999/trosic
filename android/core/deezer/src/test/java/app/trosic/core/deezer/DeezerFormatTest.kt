package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeezerFormatTest {

    @Test
    fun licensedLadderIsBestFirstAndExcludesUploads() {
        assertEquals(
            listOf("FLAC_24", "FLAC", "MP3_320", "MP3_128"),
            DeezerFormat.LICENSED.map { it.wire },
        )
        // MP3_MISC is for uploads alone; offering it for a catalogue track would spend a
        // get_url round trip on a refusal.
        assertFalse(DeezerFormat.LICENSED.contains(DeezerFormat.MP3_MISC))
    }

    @Test
    fun labelsKeepTheVaultKeysTheyAlreadyHad() {
        // The vault and the quality chip already keyed on these strings, so introducing the
        // enum must not re-key a single existing cache entry.
        assertEquals("FLAC", DeezerFormat.FLAC.label)
        assertEquals("MP3 320 kbps", DeezerFormat.MP3_320.label)
        assertEquals("MP3 128 kbps", DeezerFormat.MP3_128.label)
        assertEquals("FLAC 24", DeezerFormat.FLAC_24.label)
    }

    @Test
    fun wireNamesRoundTrip() {
        DeezerFormat.entries.forEach { format ->
            assertEquals(format, DeezerFormat.fromWire(format.wire))
        }
        assertNull(DeezerFormat.fromWire("FLAC_192"))
        assertNull(DeezerFormat.fromWire(null))
    }

    @Test
    fun hiResStartsAtTheTop() {
        assertEquals(0, formatStart(SettingsFile.QUALITY_FLAC))
        // "Auto" is not a rung on the ladder: it means "whatever the account covers", so the
        // plan ceiling is the only thing that decides where it starts.
        assertEquals(0, formatStart(SettingsFile.QUALITY_ASK))
        assertEquals(2, formatStart(SettingsFile.QUALITY_MP3_320))
        assertEquals(3, formatStart(SettingsFile.QUALITY_MP3_128))
        assertEquals(3, formatStart(-1))
        assertEquals(3, formatStart(0))
    }

    @Test
    fun aLosslessAccountAskedForLosslessGets24BitFirst() {
        assertEquals(
            listOf("FLAC_24", "FLAC", "MP3_320", "MP3_128"),
            formatsFor(planIndex = 0, requestedQuality = SettingsFile.QUALITY_FLAC).map { it.wire },
        )
    }

    @Test
    fun thePlanCeilingHoldsEvenWhenTheListenerAsksHigher() {
        // HiFi setting on a 320 account must not ask the broker for FLAC: it would refuse,
        // and the refusal is a wasted round trip on every open.
        assertEquals(
            listOf("MP3_320", "MP3_128"),
            formatsFor(planIndex = 2, requestedQuality = SettingsFile.QUALITY_FLAC).map { it.wire },
        )
        assertEquals(
            listOf("MP3_128"),
            formatsFor(planIndex = 3, requestedQuality = SettingsFile.QUALITY_FLAC).map { it.wire },
        )
    }

    @Test
    fun aLowRequestOnALosslessAccountStartsLow() {
        // The listener asked for balanced audio on a lossless plan: respect the request, do
        // not silently upgrade them.
        assertEquals(
            listOf("MP3_128"),
            formatsFor(planIndex = 0, requestedQuality = SettingsFile.QUALITY_MP3_128).map { it.wire },
        )
        assertEquals(
            listOf("MP3_320", "MP3_128"),
            formatsFor(planIndex = 0, requestedQuality = SettingsFile.QUALITY_MP3_320).map { it.wire },
        )
    }

    @Test
    fun autoOnALosslessAccountReaches24Bit() {
        assertEquals(
            listOf("FLAC_24", "FLAC", "MP3_320", "MP3_128"),
            formatsFor(planIndex = 0, requestedQuality = SettingsFile.QUALITY_ASK).map { it.wire },
        )
    }

    @Test
    fun theLadderIsNeverEmptyAndAlwaysEndsAtTheLowestRung() {
        for (plan in -1..5) {
            for (quality in listOf(-1, 0, 1, 3, 8, 9, 99)) {
                val formats = formatsFor(plan, quality)
                assertTrue("plan=$plan quality=$quality produced no formats", formats.isNotEmpty())
                assertEquals(DeezerFormat.MP3_128, formats.last())
            }
        }
    }

    @Test
    fun uploadsHaveExactlyOneFormat() {
        assertEquals(listOf(DeezerFormat.MP3_MISC), UPLOAD_FORMATS)
    }

    @Test
    fun uploadIdsAreTheNegativeNumericOnes() {
        assertTrue(isUploadTrackId("-12345"))
        assertTrue(isUploadTrackId("-1"))
        assertFalse(isUploadTrackId("12345"))
        assertFalse(isUploadTrackId("0"))
        assertFalse(isUploadTrackId("-"))
        assertFalse(isUploadTrackId("-12a45"))
        assertFalse(isUploadTrackId(""))
        assertFalse(isUploadTrackId(null))
    }
}
