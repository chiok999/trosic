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
    fun `search includes planned options as well as destination titles`() {
        assertEquals(listOf(SettingsDestination.CONTENT), settingsDestinationsMatching("explicit"))
        assertEquals(listOf(SettingsDestination.PLAYBACK), settingsDestinationsMatching("crossfade"))
        assertEquals(listOf(SettingsDestination.LOCAL_MUSIC), settingsDestinationsMatching("All audio folders"))
        assertEquals(listOf(SettingsDestination.APP_UPDATES), settingsDestinationsMatching("release notes"))
        assertEquals(SettingsDestination.entries.toList(), settingsDestinationsMatching("  "))
        assertTrue(settingsDestinationsMatching("not a setting").isEmpty())
    }

    @Test
    fun `index rows navigate and destinations are intentionally empty in phase one`() {
        val index = source("SettingsIndexScreen.kt")
        val screens = source("DesignScreens.kt")
        val overlays = source("DesignOverlays.kt")
        assertTrue(index.contains("SettingsIndexRow(destination = destination, onClick = { onOpen(destination) })"))
        assertTrue(index.contains(".clickable(role = Role.Button, onClick = onClick)"))
        assertTrue(index.contains("SettingsDestination.entries.filter { it.group == group && it in visible }"))
        assertTrue(index.contains("SettingsSearchField("))
        assertTrue(screens.contains("TrosicSettingsDestinationPage(destination)"))
        assertTrue(index.contains("TrosicSettingsPage(title = destination.title"))
        assertTrue(screens.contains("selectedSettingsDestination = null"))
        assertTrue(!screens.contains("TrosicSettingsContent"))
        assertTrue(!overlays.contains("internal fun TrosicSettingsContent"))
        assertFalse(index.contains("toggleable("))
    }

    private fun source(file: String): String =
        File("src/main/java/app/trosic/ui/$file").readText()
}
