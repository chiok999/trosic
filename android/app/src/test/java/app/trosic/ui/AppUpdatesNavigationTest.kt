package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression guards for App updates reachability, navigation insets, and theme-readable content. */
class AppUpdatesNavigationTest {
    private fun source(path: String) = File("src/main/java/app/trosic/ui/$path").readText()

    @Test
    fun `settings update destination is tappable and meets minimum touch height`() {
        val settings = source("DesignOverlays.kt")
        val row = settings.substringAfter("// Kept outside the five design-spec groups")
            .substringBefore("private val QUALITY_LABELS")
        assertTrue(row.contains("heightIn(min = 48.dp)"))
        assertTrue(row.contains("clickable("))
        assertTrue(row.contains("onClick = onOpenUpdates"))
        val screens = source("DesignScreens.kt")
        val overlays = source("DesignOverlays.kt")
        assertTrue(screens.contains("TrosicSettingsPage(onBack = { settingsPage = false })"))
        assertTrue(screens.contains("onSettings = { activeSheet = null; queueOpen = false; playerOpen = false; settingsPage = true }"))
        assertTrue(!screens.contains("DesignSheet.Settings"))
        assertTrue(!overlays.contains("data object Settings : DesignSheet"))
        assertTrue(overlays.contains(".background(T.c.bg)"))
        assertTrue(overlays.contains(".pointerInput(Unit)"))
        assertTrue(overlays.contains("PointerEventPass.Final"))
        assertTrue(overlays.contains("WindowInsets.safeDrawing"))
        assertTrue(overlays.contains("Text(\"Settings\", style = TrosicType.pageTitle"))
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
