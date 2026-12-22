package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMusicRepositoryTest {
    @Test
    fun scannerDurationFailuresAreNotMistakenForShortClips() {
        assertTrue(LocalMusicRepository.isEligible(0, "album.flac", "/storage/emulated/0/Music/album.flac"))
        assertTrue(LocalMusicRepository.isEligible(-1, "album.mp3", null))
        assertFalse(LocalMusicRepository.isEligible(29_999, "notification.mp3", null))
        assertTrue(LocalMusicRepository.isEligible(30_000, "song.mp3", null))
    }

    @Test
    fun nonMusicFormatsAndRecorderFoldersAreExcluded() {
        assertFalse(LocalMusicRepository.isEligible(180_000, "ringtone.ogg", "/storage/emulated/0/Ringtones/ringtone.ogg"))
        assertFalse(LocalMusicRepository.isEligible(180_000, "memo.m4a", "/storage/emulated/0/Recordings/memo.m4a"))
        assertFalse(LocalMusicRepository.isEligible(180_000, "cover.jpg", null))
        assertTrue(LocalMusicRepository.isEligible(180_000, "song.flac", "/storage/emulated/0/Music/song.flac"))
    }

    @Test
    fun mediaStoreDiscPackedTrackNumberIsUnpacked() {
        assertEquals(3, LocalMusicRepository.trackNumber(1003))
        assertEquals(7, LocalMusicRepository.trackNumber(7))
        assertEquals(null, LocalMusicRepository.trackNumber(0))
        assertEquals(null, LocalMusicRepository.trackNumber(1000))
    }
}
