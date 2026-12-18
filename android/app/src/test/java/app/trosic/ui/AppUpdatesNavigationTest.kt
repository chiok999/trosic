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
        assertTrue(overlays.contains(".fullScreenInputFence()"))
        val fence = overlays.substringAfter("internal fun Modifier.fullScreenInputFence()")
            .substringBefore("@Composable\ninternal fun TrosicSettingsPage")
        assertTrue(fence.contains("awaitPointerEvent()"))
        assertTrue(!fence.contains("consume()"))
        assertTrue(overlays.contains("WindowInsets.safeDrawing"))
        assertTrue(overlays.contains("Text(\"Settings\", style = TrosicType.pageTitle"))
    }

    @Test
    fun `settings and app updates keep their own hit target without consuming gestures`() {
        val settings = source("DesignOverlays.kt")
        val updates = source("AppUpdatesScreen.kt")
        assertTrue(settings.contains(".fullScreenInputFence()"))
        assertTrue(updates.contains(".fullScreenInputFence()"))
        assertTrue(settings.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(updates.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(settings.contains("IconButton(onClick = onBack)"))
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
