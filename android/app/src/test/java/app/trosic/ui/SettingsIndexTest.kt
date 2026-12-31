package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsIndexTest {
    @Test
    fun `index destinations appear in the planned order and groups`() {
        assertEquals(
            listOf(
                SettingsDestination.ACCOUNT,
                SettingsDestination.PLAYBACK,
                SettingsDestination.CONTENT,
                SettingsDestination.STREAMING_QUALITY,
                SettingsDestination.APPEARANCE,
                SettingsDestination.LYRICS,
                SettingsDestination.DOWNLOADS,
                SettingsDestination.LOCAL_MUSIC,
                SettingsDestination.STORAGE,
                SettingsDestination.REPLAYS,
                SettingsDestination.IMPORT,
                SettingsDestination.LANGUAGE,
                SettingsDestination.ABOUT,
                SettingsDestination.APP_UPDATES,
            ),
            SettingsDestination.entries.toList(),
        )
        assertEquals(SettingsIndexGroup.ACCOUNT, SettingsDestination.ACCOUNT.group)
        assertEquals(SettingsIndexGroup.PLAYBACK_AND_CONTENT, SettingsDestination.PLAYBACK.group)
        assertEquals(SettingsDestination.PLAYBACK.group, SettingsDestination.CONTENT.group)
        assertEquals(SettingsDestination.CONTENT.group, SettingsDestination.STREAMING_QUALITY.group)
        assertEquals(SettingsIndexGroup.PERSONALIZATION, SettingsDestination.APPEARANCE.group)
        assertEquals(SettingsDestination.APPEARANCE.group, SettingsDestination.LYRICS.group)
        assertEquals(SettingsIndexGroup.LIBRARY, SettingsDestination.DOWNLOADS.group)
        assertEquals(SettingsDestination.DOWNLOADS.group, SettingsDestination.LOCAL_MUSIC.group)
        assertEquals(SettingsDestination.LOCAL_MUSIC.group, SettingsDestination.STORAGE.group)
        assertEquals(SettingsDestination.STORAGE.group, SettingsDestination.REPLAYS.group)
        assertEquals(SettingsDestination.REPLAYS.group, SettingsDestination.IMPORT.group)
        assertEquals(SettingsIndexGroup.APP_INFO, SettingsDestination.LANGUAGE.group)
        assertEquals(SettingsDestination.LANGUAGE.group, SettingsDestination.ABOUT.group)
        assertEquals(SettingsIndexGroup.UPDATES, SettingsDestination.APP_UPDATES.group)
    }

    @Test
    fun `search includes destination titles and option terms`() {
        assertEquals(listOf(SettingsDestination.CONTENT), settingsDestinationsMatching("explicit"))
        assertEquals(listOf(SettingsDestination.PLAYBACK), settingsDestinationsMatching("autoplay"))
        assertEquals(listOf(SettingsDestination.PLAYBACK), settingsDestinationsMatching("sleep timer"))
        assertEquals(listOf(SettingsDestination.APPEARANCE), settingsDestinationsMatching("accent color"))
        assertEquals(listOf(SettingsDestination.APPEARANCE), settingsDestinationsMatching("reduce motion"))
        assertEquals(listOf(SettingsDestination.LYRICS), settingsDestinationsMatching("lyrics providers"))
        assertTrue(settingsDestinationsMatching("crossfade").isEmpty())
        assertEquals(listOf(SettingsDestination.LOCAL_MUSIC), settingsDestinationsMatching("All audio folders"))
        assertEquals(listOf(SettingsDestination.DOWNLOADS), settingsDestinationsMatching("download quality"))
        assertEquals(listOf(SettingsDestination.DOWNLOADS), settingsDestinationsMatching("remove download"))
        assertEquals(listOf(SettingsDestination.ACCOUNT), settingsDestinationsMatching("Local Music mode"))
        assertEquals(listOf(SettingsDestination.ACCOUNT), settingsDestinationsMatching("online"))
        assertEquals(listOf(SettingsDestination.ACCOUNT), settingsDestinationsMatching("hybrid"))
        assertEquals(listOf(SettingsDestination.APP_UPDATES), settingsDestinationsMatching("release notes"))
        assertEquals(SettingsDestination.entries.toList(), settingsDestinationsMatching("  "))
        assertTrue(settingsDestinationsMatching("not a setting").isEmpty())
    }

    @Test
    fun `streaming quality selector maps saved values to Deezer qualities`() {
        assertEquals("Auto", streamingQualityLabel(8))
        assertEquals("Balanced", streamingQualityLabel(1))
        assertEquals("High", streamingQualityLabel(3))
        assertEquals("HiFi", streamingQualityLabel(9))
        assertEquals(8, streamingQualityValue("Auto"))
        assertEquals(1, streamingQualityValue("Balanced"))
        assertEquals(3, streamingQualityValue("High"))
        assertEquals(9, streamingQualityValue("HiFi"))
    }

    @Test
    fun `index routes real settings pages and keeps unreleased destinations as placeholders`() {
        val index = source("SettingsIndexScreen.kt")
        val screens = source("DesignScreens.kt")
        val overlays = source("DesignOverlays.kt")
        assertTrue(index.contains("SettingsIndexRow(destination = destination, onClick = { onOpen(destination) })"))
        assertTrue(index.contains(".clickable(role = Role.Button, onClick = onClick)"))
        assertTrue(index.contains("SettingsDestination.entries.filter { it.group == group && it in visible }"))
        assertTrue(index.contains("SettingsSearchField("))
        assertTrue(screens.contains("TrosicSettingsDestinationPage("))
        assertTrue(index.contains("TrosicSettingsPage(title = destination.title"))
        assertTrue(index.contains("SettingsDestination.ACCOUNT -> AccountSettingsContent"))
        assertTrue(index.contains("musicMode = musicMode,"))
        assertTrue(index.contains("MusicModeSelector(mode = musicMode, onMode = onMusicMode)"))
        assertTrue(index.contains("options = listOf(\"Online\", \"Local Music\", \"Hybrid\")"))
        assertTrue(index.contains("if (requested != mode) pendingMode = requested"))
        assertTrue(index.contains("AlertDialog("))
        assertTrue(index.contains("Text(\"Switch\")"))
        assertTrue(index.contains("Text(\"Cancel\")"))
        assertTrue(screens.contains("requestedMusicMode = mode"))
        assertTrue(screens.contains("offlineTab = 0"))
        assertTrue(index.contains("SettingsDestination.PLAYBACK -> PlaybackSettingsContent"))
        assertTrue(index.contains("SettingsDestination.APPEARANCE -> AppearanceSettingsContent"))
        assertTrue(index.contains("SettingsDestination.LYRICS -> LyricsSettingsContent"))
        assertTrue(index.contains("SettingsDestination.CONTENT -> ContentSettingsContent"))
        assertTrue(index.contains("SettingsDestination.STREAMING_QUALITY -> StreamingQualitySettingsContent"))
        assertTrue(index.contains("SettingsDestination.REPLAYS -> TrosicReplaySettingsPage("))
        assertTrue(index.contains("TrosicReplaySettingsPage("))
        assertTrue(index.contains("APP_ICONS(\"App icons\""))
        assertTrue(index.contains("LYRICS_PROVIDERS(\"Lyrics providers\""))
        assertTrue(screens.contains("selectedSettingsDestination = null"))
        assertTrue(screens.contains("selectedSettingsSubpage = null"))
        assertTrue(!screens.contains("TrosicSettingsContent"))
        assertTrue(!overlays.contains("internal fun TrosicSettingsContent"))
        assertTrue(index.contains("toggleable(value = checked"))
        assertFalse(index.contains("onClick = {}"))
    }

    private fun source(file: String): String =
        File("src/main/java/app/trosic/ui/$file").readText()
}
