package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayableTest {

    @Test
    fun aHealthyTrackHasNoReasonToRefuse() {
        assertNull(
            notPlayableReason(
                trackId = "3135556",
                trackToken = "token",
                readable = true,
                hasLicense = true,
            ),
        )
    }

    @Test
    fun anAccountWithNoLicenceIsTheReasonBeforeAnyTrackFault() {
        // Checked first on purpose: with no licence token the broker is never asked, so no
        // statement about the track itself would be true.
        assertEquals(
            NotPlayableReason.NOT_LICENSED_ACCOUNT,
            notPlayableReason("3135556", "token", readable = true, hasLicense = false),
        )
        assertEquals(
            NotPlayableReason.NOT_LICENSED_ACCOUNT,
            notPlayableReason(null, null, readable = false, hasLicense = false),
        )
    }

    @Test
    fun anUnreadableTrackIsRegionBlockedNotUnlicensed() {
        // `readable: 0` is a geographic refusal. Reporting it as "not licensed" would tell the
        // listener to check their subscription for a track their country cannot have.
        assertEquals(
            NotPlayableReason.REGION_BLOCKED,
            notPlayableReason("3135556", null, readable = false, hasLicense = true),
        )
    }

    @Test
    fun anAbsentReadableFlagIsNotARefusal() {
        // The gateway omits `readable` on plenty of ordinary answers; treating missing as false
        // would blank most of the catalogue.
        assertNull(notPlayableReason("3135556", "token", readable = null, hasLicense = true))
    }

    @Test
    fun aMissingTokenIsACatalogueRefusalForACatalogueTrack() {
        assertEquals(
            NotPlayableReason.NOT_LICENSED_TRACK,
            notPlayableReason("3135556", null, readable = true, hasLicense = true),
        )
        assertEquals(
            NotPlayableReason.NOT_LICENSED_TRACK,
            notPlayableReason("3135556", "", readable = true, hasLicense = true),
        )
    }

    @Test
    fun aMissingTokenOnAnUploadIsTheUploadsOwnProblem() {
        // Same symptom, different cause and different message: nothing about re-signing in
        // helps, because the stream a file of the listener's own would come from does not exist.
        assertEquals(
            NotPlayableReason.UPLOAD_UNAVAILABLE,
            notPlayableReason("-12345", null, readable = true, hasLicense = true),
        )
    }

    @Test
    fun everyReasonHasSomethingToShowTheListener() {
        for (reason in NotPlayableReason.entries) {
            val message = reason.message
            if (message.isEmpty()) throw AssertionError("$reason has no message")
            if (message.last() !in ".!") throw AssertionError("$reason does not read as a sentence")
        }
    }

    @Test
    fun uploadsAreOfferedExactlyOneFormat() {
        for (plan in 0..3) {
            for (quality in listOf(-1, 1, 3, 8, 9)) {
                assertEquals(
                    "plan=$plan quality=$quality",
                    listOf(DeezerFormat.MP3_MISC),
                    offerFormats("-12345", planIndex = plan, requestedQuality = quality),
                )
            }
        }
    }

    @Test
    fun catalogueTracksGetThePlanCappedLadder() {
        assertEquals(
            listOf("FLAC_24", "FLAC", "MP3_320", "MP3_128"),
            offerFormats("3135556", planIndex = 0, requestedQuality = SettingsFile.QUALITY_FLAC)
                .map { it.wire },
        )
        assertEquals(
            listOf("MP3_128"),
            offerFormats("3135556", planIndex = 3, requestedQuality = SettingsFile.QUALITY_FLAC)
                .map { it.wire },
        )
    }

    @Test
    fun aMalformedNegativeIdIsTreatedAsACatalogueTrack() {
        // "-" and "-12a45" are not upload ids, so they take the normal ladder rather than
        // being sent to MP3_MISC on a guess.
        assertEquals(
            listOf(DeezerFormat.MP3_320, DeezerFormat.MP3_128),
            offerFormats("-", planIndex = 2, requestedQuality = SettingsFile.QUALITY_MP3_320),
        )
    }
}
