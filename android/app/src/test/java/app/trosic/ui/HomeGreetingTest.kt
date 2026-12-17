package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** User-verified Home contract: no personalized greeting or saved-track claim above the hero. */
class HomeGreetingTest {
    @Test
    fun `home starts with the hero and has no greeting or saved-count copy`() {
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val home = source.substringAfter("private fun HomeDesignScreen(")
            .substringBefore("private fun HomeHero(")
        assertFalse(home.contains("HomeGreeting"))
        assertFalse(home.contains("greeting"))
        assertFalse(home.contains("savedTrackCount"))
        assertFalse(home.contains("accountName"))
        assertTrue(home.contains("HomeHero(activeMode, onPlay"))
        assertFalse(source.contains("Good morning"))
        assertFalse(source.contains("tracks saved"))
    }
}
