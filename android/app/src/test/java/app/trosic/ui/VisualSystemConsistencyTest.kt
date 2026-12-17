package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exceptional screens must use the same named type and spacing system as the Compose UI. */
class VisualSystemConsistencyTest {
    @Test
    fun `no screen bypasses the shared type ladder with Material typography`() {
        val ui = File("src/main/java/app/trosic/ui")
        val outsideTheme = ui.listFiles { file -> file.extension == "kt" }
            .orEmpty()
            .filter { it.name != "Theme.kt" }
            .filter { it.readText().contains("MaterialTheme.typography") }
            .map { it.name }
        assertTrue("screen files using Material typography: $outsideTheme", outsideTheme.isEmpty())
        val activity = source("../MainActivity.kt")
        assertFalse(activity.contains("MaterialTheme.typography"))
    }

    @Test
    fun `legacy standalone screens read the shared Trosic type and spacing tokens`() {
        val updates = source("ui/AppUpdatesScreen.kt")
        val signIn = source("ui/DeezerSignIn.kt")
        val activity = source("MainActivity.kt")
        assertTrue(updates.contains("TrosicType.pageTitle"))
        assertTrue(updates.contains("TrosicType.settingTitle"))
        assertTrue(updates.contains("TrosicType.settingSub"))
        assertTrue(updates.contains("Spacing.xxl"))
        assertTrue(signIn.contains("TrosicType.settingSub"))
        assertTrue(signIn.contains("Spacing.sm"))
        val notice = activity.substringAfter("private fun InterruptedLaunchNotice(")
            .substringBefore("private companion object")
        assertTrue(notice.contains("TrosicType.detailTitle"))
        assertTrue(notice.contains("TrosicType.settingSub"))
        assertTrue(notice.contains("Spacing.xxl"))
        assertTrue(notice.contains("Spacing.sm"))
    }

    @Test
    fun `app updates text uses explicit theme ink in both appearances`() {
        val updates = source("ui/AppUpdatesScreen.kt")
        assertTrue(updates.contains("Text(\"App updates\", style = TrosicType.pageTitle, color = T.c.t1)"))
        assertTrue(updates.contains("color = T.c.t1"))
        assertTrue(updates.contains("color = T.c.t2"))
        assertTrue(updates.contains("color = T.c.danger"))
    }

    private fun source(relative: String): String =
        File("src/main/java/app/trosic/$relative").readText()
}
