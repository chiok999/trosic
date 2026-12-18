package app.trosic.ui

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class BrandAssetsTest {
    @Test
    fun `home and sign in render the supplied image assets rather than a letter mark`() {
        val components = File("src/main/java/app/trosic/ui/DesignComponents.kt").readText()
        val screens = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()

        assertTrue(components.contains("painterResource(R.drawable.trosic_brand_icon)"))
        assertTrue(components.contains("painterResource(R.drawable.trosic_wordmark)"))
        assertTrue(screens.contains("painterResource(R.drawable.trosic_brand_icon)"))
        assertTrue(screens.contains("painterResource(R.drawable.trosic_wordmark)"))
        assertNotNull(ImageIO.read(File("src/main/res/drawable-nodpi/trosic_brand_icon.png")))
        assertNotNull(ImageIO.read(File("src/main/res/drawable-nodpi/trosic_wordmark.png")))
    }

    @Test
    fun `adaptive launcher icon styles have art at every Android density`() {
        val densities = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
        val foregrounds = listOf(
            "ic_launcher_foreground.png",
            "ic_launcher_aurora_foreground.png",
            "ic_launcher_ink_foreground.png",
        )
        val adaptiveIcons = listOf(
            "ic_launcher.xml", "ic_launcher_round.xml",
            "ic_launcher_aurora.xml", "ic_launcher_aurora_round.xml",
            "ic_launcher_ink.xml", "ic_launcher_ink_round.xml",
        )

        densities.forEach { density ->
            foregrounds.forEach { asset ->
                val image = File("src/main/res/mipmap-$density/$asset")
                assertTrue("missing launcher foreground: $image", image.isFile)
                assertNotNull("invalid launcher PNG: $image", ImageIO.read(image))
            }
        }
        adaptiveIcons.forEach { asset ->
            val xml = File("src/main/res/mipmap-anydpi/$asset")
            assertTrue("missing adaptive launcher resource: $xml", xml.isFile)
        }
    }
}
