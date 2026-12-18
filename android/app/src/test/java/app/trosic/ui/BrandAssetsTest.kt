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
    fun `all launcher icon styles are generated for every Android density`() {
        val densities = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
        val assets = listOf(
            "ic_launcher.png", "ic_launcher_round.png", "ic_launcher_foreground.png",
            "ic_launcher_aurora.png", "ic_launcher_aurora_round.png", "ic_launcher_aurora_foreground.png",
            "ic_launcher_ink.png", "ic_launcher_ink_round.png", "ic_launcher_ink_foreground.png",
        )

        densities.forEach { density ->
            assets.forEach { asset ->
                val image = File("src/main/res/mipmap-$density/$asset")
                assertTrue("missing launcher art: $image", image.isFile)
                assertNotNull("invalid launcher PNG: $image", ImageIO.read(image))
            }
        }
    }
}
