package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class BrandAssetsTest {
    @Test
    fun `home and sign in render the supplied soundwave icon and wordmark assets`() {
        val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()
        val landing = File("src/main/java/app/trosic/ui/TrosicLandingScreen.kt").readText()

        assertTrue("the signed-in chrome uses the supplied icon", components.contains("painterResource(R.drawable.trosic_brand_icon)"))
        assertTrue("the signed-in chrome uses the supplied wordmark", components.contains("painterResource(R.drawable.trosic_wordmark)"))
        assertTrue("the landing screen uses the supplied app icon", landing.contains("painterResource(R.drawable.trosic_brand_icon)"))
        assertNotNull(ImageIO.read(File("src/main/res/drawable-nodpi/trosic_brand_icon.png")))
        assertNotNull(ImageIO.read(File("src/main/res/drawable-nodpi/trosic_wordmark.png")))
    }

    @Test
    fun `all nine soundwave icons have previews adaptive layers and launcher aliases`() {
        val expectedTitles = listOf(
            "Midnight", "Electric", "Ocean", "Emerald", "Gold",
            "Crimson", "Sunset", "Neon Pink", "Acid Lime",
        )
        assertEquals(expectedTitles, AppIcon.entries.map(AppIcon::title))

        val drawableDir = File("src/main/res/drawable-nodpi")
        AppIcon.entries.forEach { icon ->
            val id = icon.title.lowercase().replace(' ', '_')
            listOf(
                "app_icon_preview_$id.png",
                "launcher_${id}_background.png",
            ).forEach { name ->
                val image = File(drawableDir, name)
                assertTrue("missing icon artwork: $image", image.isFile)
                assertNotNull("invalid icon PNG: $image", ImageIO.read(image))
            }
            assertFalse("duplicate per-theme foreground remains for $id",
                File(drawableDir, "launcher_${id}_foreground.png").exists())
            assertTrue("missing API 26 adaptive icon resource for ${icon.title}",
                File("src/main/res/mipmap-anydpi/ic_launcher_$id.xml").isFile)
            val adaptiveIcon = File("src/main/res/mipmap-anydpi/ic_launcher_$id.xml")
            assertTrue("adaptive icon doesn't share the soundwave foreground: $adaptiveIcon",
                adaptiveIcon.readText().contains("@drawable/launcher_soundwave_foreground"))
            val themedIcon = File("src/main/res/mipmap-anydpi-v33/ic_launcher_$id.xml")
            assertTrue("missing themed icon resource for ${icon.title}", themedIcon.isFile)
            assertTrue("themed icon has no monochrome layer: $themedIcon",
                themedIcon.readText().contains("<monochrome android:drawable=\"@drawable/launcher_monochrome\""))
        }
        assertNotNull(ImageIO.read(File(drawableDir, "launcher_soundwave_foreground.png")))
        assertNotNull(ImageIO.read(File(drawableDir, "launcher_monochrome.png")))
        assertFalse("retired Pearl preview remains", File(drawableDir, "app_icon_preview_pearl.png").exists())
        assertFalse("retired Pearl layer remains", File(drawableDir, "launcher_pearl_foreground.png").exists())
        assertFalse("retired Pearl adaptive resource remains",
            File("src/main/res/mipmap-anydpi/ic_launcher_pearl.xml").exists())

        val manifest = File("src/main/AndroidManifest.xml").readText()
        val aliasBlocks = Regex("(?s)<activity-alias\\b.*?</activity-alias>")
            .findAll(manifest).map { it.value }.toList()
        assertEquals("nine selectable aliases plus the legacy recovery alias", 10, aliasBlocks.size)
        assertFalse("retired Pearl remains in the selectable icon list",
            AppIcon.entries.any { it.title == "Pearl" })
        val legacyPearl = manifest.substringAfter("android:name=\"app.trosic.PearlIconActivity\"")
            .substringBefore("</activity-alias>")
        assertTrue("legacy recovery alias must reuse Midnight artwork",
            legacyPearl.contains("android:icon=\"@mipmap/ic_launcher_midnight\""))
        assertTrue("legacy recovery alias stays disabled for new installs",
            legacyPearl.contains("android:enabled=\"false\""))
        assertTrue("component state is repaired during package replacement",
            manifest.contains("android.intent.action.MY_PACKAGE_REPLACED") &&
                manifest.contains("app.trosic.ui.IconMigrationReceiver"))
        assertTrue(File("src/main/java/app/trosic/ui/IconMigrationReceiver.kt").readText()
            .contains("AppIcon.current(context)"))
        expectedTitles.forEach { title ->
            val aliasName = title.split(' ').joinToString("") { it.replaceFirstChar(Char::uppercase) }
            assertTrue("missing launcher alias for $title", manifest.contains("app.trosic.${aliasName}IconActivity"))
        }
        assertEquals("Midnight remains the sole manifest-enabled launcher alias", 1,
            aliasBlocks.count { it.contains("android:enabled=\"true\"") })
        assertTrue(manifest.contains("app.trosic.MidnightIconActivity") &&
            manifest.contains("android:enabled=\"true\""))
    }

    @Test
    fun `app icon settings explain the available choices instead of advertising a placeholder`() {
        assertFalse(SettingsSubpage.APP_ICONS.message.contains("soon", ignoreCase = true))
        val settings = File("src/main/java/app/trosic/ui/SettingsIndexScreen.kt").readText()
        assertTrue(settings.contains("AppIconPickerContent()"))
    }
}
