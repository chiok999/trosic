package app.trosic.core.deezer

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumRightsTest {

    private fun array(json: String) = JsonParser.parseString(json.trimIndent()).asJsonArray

    private val now = 1_800_000_000L

    // ------------------------------------------------------------------ unlocksAt

    @Test
    fun aFutureStampIsTheUnlockTime() {
        val songs = array(
            """[{"SNG_ID":"1","RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 3600}}}]""",
        )
        assertEquals(now + 3600, AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun theLatestFutureStampWins() {
        // The album is whole once its last withheld song unlocks.
        val songs = array(
            """[{"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 60}}},
                {"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 7200}}},
                {"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 30}}}]""",
        )
        assertEquals(now + 7200, AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun aStampInThePastIsNotAnUnlockTime() {
        // This is the normal case for a released album: every song carries a stamp that has
        // already passed. Answering it would put "unlocks 3 years ago" on every album.
        val songs = array(
            """[{"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now - 86400}}},
                {"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now - 1}}}]""",
        )
        assertNull(AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun theAdsStampIsUsedWhenTheSubStampIsAbsent() {
        val songs = array("""[{"RIGHTS":{"STREAM_ADS_TIMESTAMP":${now + 120}}}]""")
        assertEquals(now + 120, AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun theSubStampIsPreferredWhenBothArePresent() {
        val songs = array(
            """[{"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 500},
                          "STREAM_ADS_TIMESTAMP":${now + 100}}}]""",
        )
        assertEquals(now + 500, AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun aStampEqualToNowIsAlreadyUnlocked() {
        val songs = array("""[{"RIGHTS":{"STREAM_SUB_TIMESTAMP":$now}}]""")
        assertNull(AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun songsWithoutRightsAreSkippedRatherThanEndingTheSearch() {
        val songs = array(
            """[{"SNG_ID":"1"},
                {"RIGHTS":{"STREAM_SUB_TIMESTAMP":${now + 99}}},
                {"SNG_ID":"3"}]""",
        )
        assertEquals(now + 99, AlbumRights.unlocksAt(songs, now))
    }

    @Test
    fun noSongsMeansNoUnlockTime() {
        assertNull(AlbumRights.unlocksAt(null, now))
        assertNull(AlbumRights.unlocksAt(array("[]"), now))
        assertNull(AlbumRights.unlocksAt(array("""[{"SNG_ID":"1"}]"""), now))
    }

    // ------------------------------------------------------------------ nextOffset

    @Test
    fun aFullPageAdvancesByWhatItListed() {
        assertEquals(1000, AlbumRights.nextOffset(0, 1000, 2500))
        assertEquals(2000, AlbumRights.nextOffset(1000, 1000, 2500))
    }

    @Test
    fun aShortPageAdvancesByItsOwnLengthNotTheLimit() {
        // The bug this prevents: advancing by the requested limit skips whatever the page did
        // not contain, silently dropping songs from the middle of a release. A 1000-row limit
        // would jump to 2000 here and lose rows 1500-1999.
        assertEquals(1500, AlbumRights.nextOffset(1000, 500, 2600))
        assertEquals(1500, AlbumRights.nextOffset(1000, 500, 0))
    }

    @Test
    fun theWalkEndsAtTheReportedTotal() {
        assertNull(AlbumRights.nextOffset(2000, 500, 2500))
        assertNull(AlbumRights.nextOffset(0, 12, 12))
    }

    @Test
    fun anEmptyPageAlwaysEndsTheWalk() {
        // Without this, a listing that reports a total it never reaches would loop forever.
        assertNull(AlbumRights.nextOffset(0, 0, 2500))
        assertNull(AlbumRights.nextOffset(0, 0, 0))
    }

    @Test
    fun anUnreportedTotalDoesNotEndTheWalkEarly() {
        // total 0 means "not reported", not "nothing here".
        assertEquals(25, AlbumRights.nextOffset(0, 25, 0))
    }

    @Test
    fun aTotalOneRowLongerIsOneMorePage() {
        assertEquals(49, AlbumRights.nextOffset(0, 49, 50))
        assertNull(AlbumRights.nextOffset(49, 1, 50))
    }
}
