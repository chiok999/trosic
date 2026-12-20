package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression guards for full-page Settings navigation, tap isolation, and update-page readability. */
class AppUpdatesNavigationTest {
    private fun source(path: String) = File("src/main/java/app/trosic/ui/$path").readText()

    @Test
    fun `settings index and every destination are full-page routes`() {
        val screens = source("DesignScreens.kt")
        val overlays = source("DesignOverlays.kt")
        val index = source("SettingsIndexScreen.kt")
        assertTrue(screens.contains("TrosicSettingsPage(onBack = { settingsPage = false })"))
        assertTrue(screens.contains("TrosicSettingsIndexScreen {"))
        assertTrue(screens.contains("selectedSettingsSubpage = null"))
        assertTrue(screens.contains("TrosicSettingsDestinationPage("))
        assertTrue(screens.contains("selectedSettingsDestination = null"))
        assertTrue(screens.contains("settingsPage && selectedSettingsSubpage != null -> selectedSettingsSubpage = null"))
        assertTrue(screens.contains("settingsPage && selectedSettingsDestination != null -> selectedSettingsDestination = null"))
        assertTrue(!screens.contains("DesignSheet.Settings"))
        assertTrue(!screens.contains("TrosicSettingsContent"))
        assertTrue(!overlays.contains("internal fun TrosicSettingsContent"))
        assertTrue(overlays.contains(".fullScreenInputFence()"))
        assertTrue(overlays.contains("awaitPointerEvent()"))
        assertTrue(!overlays.contains("consume()"))
        assertTrue(overlays.contains("windowInsetsPadding(WindowInsets.safeDrawing)"))
        assertTrue(overlays.contains(".imePadding()"))
        assertTrue(overlays.contains("style = TrosicType.pageTitleHero"))
        assertTrue(overlays.contains("color = T.c.t1"))
        assertTrue(index.contains("APP_UPDATES("))
        assertTrue(index.contains("SettingsIndexGroup.UPDATES"))
    }

    @Test
    fun `settings index mounts the existing update page and keeps release details controls`() {
        val index = source("SettingsIndexScreen.kt")
        val updates = source("AppUpdatesScreen.kt")
        assertTrue(index.contains("SettingsDestination.APP_UPDATES -> AppUpdatesScreen(onBack = onBack)"))
        assertTrue(index.contains("SettingsDestination.IMPORT -> ImportSettingsContent()"))
        assertTrue(index.contains("SettingsDestination.LANGUAGE -> LanguageSettingsContent()"))
        assertTrue(index.contains("SettingsDestination.ABOUT -> AboutSettingsContent()"))
        assertTrue(index.contains("ABOUT_LICENSE_URL = \"https://github.com/chiok999/trosic/blob/main/LICENSE\""))
        assertTrue(index.contains("ABOUT_BUG_URL = \"https://github.com/chiok999/trosic/issues/new\""))
        assertTrue(updates.contains("Installed version: ${'$'}{BuildConfig.VERSION_NAME}"))
        assertTrue(updates.contains("Latest stable release: ${'$'}{release.tag}"))
        assertTrue(updates.contains("Text(\"Release notes\""))
        assertTrue(updates.contains("Text(if (release == null) \"Check for updates\" else \"Check again\""))
    }

    @Test
    fun `settings page owns its hit target without consuming gestures`() {
        val settings = source("DesignOverlays.kt")
        val updates = source("AppUpdatesScreen.kt")
        assertTrue(settings.contains(".fullScreenInputFence()"))
        assertTrue(settings.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(updates.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(settings.contains("IconButton("))
        assertTrue(updates.contains("IconButton(onClick = onBack)"))
        assertTrue(!settings.contains("PointerEventPass.Final"))
        assertTrue(!updates.contains("PointerEventPass.Final"))
    }

    @Test
    fun `bottom sheet reserves the live navigation inset inside scroll content`() {
        val sheet = source("DesignOverlays.kt")
        val scroll = sheet.substringAfter(".verticalScroll(rememberScrollState())")
            .substringBefore("body()")
        assertTrue(scroll.contains("windowInsetsPadding(WindowInsets.navigationBars)"))
        assertTrue(scroll.contains(".padding(horizontal = Spacing.xl)"))
        assertTrue(!sheet.contains(".padding(bottom = 14.dp)"))
    }

    @Test
    fun `update page applies safe drawing insets and explicit colors for both themes`() {
        val updates = source("AppUpdatesScreen.kt")
        assertTrue(updates.contains("WindowInsets.safeDrawing"))
        assertTrue(updates.contains("windowInsetsPadding(WindowInsets.safeDrawing)"))
        assertTrue(updates.contains("T.c.bg"))
        assertTrue(updates.contains("LocalContentColor provides T.c.t1"))
        assertTrue(updates.contains("T.c.t1"))
        assertTrue(updates.contains("T.c.t2"))
        assertTrue(updates.contains("T.c.danger"))
        assertTrue(updates.contains("T.c.brandFill"))
        assertTrue(updates.contains("T.c.onBrand"))
        assertTrue(!updates.contains("MaterialTheme.typography"))
    }
}
