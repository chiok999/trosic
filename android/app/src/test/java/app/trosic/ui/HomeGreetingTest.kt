package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** User-verified Home contract: no personalized greeting above the wallet, and no hero. */
class HomeGreetingTest {
    @Test
    fun `home starts with the replay wallet and has no greeting or hero`() {
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val home = source.substringAfter("private fun HomeDesignScreen(")
            .substringBefore("@Composable\nprivate fun HomeCategoryGrid")
        assertTrue("the wallet carousel opens Home", home.contains("ReplayCardCarousel("))
        assertFalse("the hero composable is gone", home.contains("HomeHero("))
        assertFalse(home.contains("HomeGreeting"))
        assertFalse(home.contains("greeting"))
        assertFalse(home.contains("savedTrackCount"))
        assertFalse(home.contains("accountName"))
        assertFalse(source.contains("Good morning"))
        assertFalse(source.contains("tracks saved"))
    }
}
