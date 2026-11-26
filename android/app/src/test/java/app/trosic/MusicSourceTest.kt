package app.trosic

import app.trosic.core.deezer.SettingsFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Choosing between the two routes, and what happens when the choice cannot be honoured.
 *
 * The fallback rules are the whole point. This file outlives the build that wrote it: an install
 * upgraded from the Flutter build has no value at all, and a value written by a future version
 * may name a route this build has never heard of. Neither case may leave the app on no route.
 */
class MusicSourceTest {

    @Test
    fun `no stored value means Deezer - the route that works everywhere`() {
        assertEquals(MusicSource.DEEZER, MusicSource.from(null))
    }

    @Test
    fun `a document with no such key means Deezer`() {
        // Every install upgraded from the Flutter build looks like this.
        assertEquals(MusicSource.DEEZER, MusicSource.from("""{"theme":"Dark","arl":"abc"}"""))
    }

    @Test
    fun `a stored YouTube choice is honoured`() {
        assertEquals(MusicSource.YOUTUBE, MusicSource.from("""{"trosicMusicSource":"YOUTUBE"}"""))
    }

    @Test
    fun `a stored Deezer choice is honoured`() {
        assertEquals(MusicSource.DEEZER, MusicSource.from("""{"trosicMusicSource":"DEEZER"}"""))
    }

    @Test
    fun `a value this build does not know falls back to Deezer rather than failing`() {
        // A future version may add a route, or rename one. Losing the preference is recoverable;
        // landing on no route is not.
        assertEquals(MusicSource.DEEZER, MusicSource.from("""{"trosicMusicSource":"SPOTIFY"}"""))
        assertEquals(MusicSource.DEEZER, MusicSource.from("""{"trosicMusicSource":"youtube"}"""))
        assertEquals(MusicSource.DEEZER, MusicSource.from("""{"trosicMusicSource":""}"""))
    }

    @Test
    fun `unparseable json does not throw`() {
        assertEquals(MusicSource.DEEZER, MusicSource.from("{not json at all"))
    }

    @Test
    fun `the enum names are what get written, not ordinals`() {
        val written = SettingsFile.withMusicSource(null, MusicSource.YOUTUBE.name)
        // An ordinal would be "1" here, and would silently mean a different route the moment a
        // value is inserted into the enum.
        assertTrue("expected the name in the document: $written", written.contains("\"YOUTUBE\""))
        assertEquals(MusicSource.YOUTUBE, MusicSource.from(written))
    }

    @Test
    fun `writing a route preserves the rest of the document`() {
        val original = """{"theme":"Light","arl":"secret","trosicFamilyProfile":"9"}"""
        val written = SettingsFile.withMusicSource(original, MusicSource.YOUTUBE.name)

        // This is the same requirement the quality and theme writers have: a settings write must
        // not be a rewrite of a file the app inherited from another client.
        assertTrue(written.contains("\"theme\":\"Light\""))
        assertTrue(written.contains("\"arl\":\"secret\""))
        assertTrue(written.contains("\"trosicFamilyProfile\":\"9\""))
        assertTrue(written.contains("\"trosicMusicSource\":\"YOUTUBE\""))
    }

    @Test
    fun `round-tripping both routes preserves the choice`() {
        MusicSource.entries.forEach { source ->
            val written = SettingsFile.withMusicSource(null, source.name)
            assertEquals(source, MusicSource.from(written))
        }
    }

    @Test
    fun `a build without YouTube offers only Deezer`() {
        assertEquals(listOf(MusicSource.DEEZER), MusicSource.availableIn(youTubeAvailable = false))
    }

    @Test
    fun `a build with YouTube offers both`() {
        val offered = MusicSource.availableIn(youTubeAvailable = true)
        assertEquals(2, offered.size)
        assertTrue(offered.contains(MusicSource.DEEZER))
        assertTrue(offered.contains(MusicSource.YOUTUBE))
    }

    @Test
    fun `the default is the route that always exists`() {
        // Stated as a test because it is a product decision, not an incidental default: a build
        // that cannot offer YouTube must still be a working music app on first launch.
        assertEquals(MusicSource.DEEZER, SettingsPreferences().musicSource)
        assertFalse(MusicSource.availableIn(youTubeAvailable = false).contains(MusicSource.YOUTUBE))
    }
}
