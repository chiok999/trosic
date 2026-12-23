package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerPageStateTest {
    @Test
    fun `seek deltas clamp at both ends and for unknown duration`() {
        assertEquals(0L, seekTargetAfter(12_000L, 0L, 10_000L))
        assertEquals(0L, seekTargetAfter(0L, 60_000L, -10_000L))
        assertEquals(60_000L, seekTargetAfter(58_000L, 60_000L, 10_000L))
        assertEquals(0L, seekTargetAfter(5_000L, 60_000L, -10_000L))
        assertEquals(25_000L, seekTargetAfter(20_000L, 60_000L, 5_000L))
    }

    @Test
    fun `seek deltas do not overflow at long boundaries`() {
        assertEquals(Long.MAX_VALUE, seekTargetAfter(Long.MAX_VALUE - 1L, Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(0L, seekTargetAfter(Long.MAX_VALUE, Long.MAX_VALUE, Long.MIN_VALUE))
        assertEquals(Long.MAX_VALUE, seekTargetAfter(Long.MAX_VALUE, Long.MAX_VALUE, 0L))
    }

    @Test
    fun `artwork overrides can hide replace and restore the original`() {
        val preferences = PlayerPagePreferences(artworkOverrides = mapOf("track" to "content://picked/image"))
        assertEquals("content://picked/image", preferences.artworkFor("track", "https://original"))
        assertEquals("https://original", preferences.artworkFor("another", "https://original"))
        assertEquals(null, preferences.copy(artworkOverrides = mapOf("track" to "")).artworkFor("track", "https://original"))
    }
}
