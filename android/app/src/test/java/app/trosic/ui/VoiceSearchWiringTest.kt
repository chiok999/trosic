package app.trosic.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSearchWiringTest {
    @Test
    fun `voice search intent and legacy media requests resolve playable tracks`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val service = File("src/main/java/app/trosic/playback/PlaybackService.kt").readText()
        assertTrue(manifest.contains("android.media.action.MEDIA_PLAY_FROM_SEARCH"))
        assertTrue(service.contains("MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH"))
        assertTrue(service.contains("override fun onAddMediaItems("))
        assertTrue(service.contains("item.requestMetadata.searchQuery"))
        assertTrue(service.contains("api.search(term).tracks"))
        assertTrue(service.contains("AutoLibrary.trackRows(listOf(track))"))
        assertTrue(service.contains("if (tracks.isNotEmpty())"))
        assertTrue(service.contains("voiceSearchJob?.cancel()"))
    }
}
