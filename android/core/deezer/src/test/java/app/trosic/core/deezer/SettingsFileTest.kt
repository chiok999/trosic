package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared settings document.
 *
 * The property that matters is the one the tests pin hardest: writing the ARL from Kotlin must
 * not cost the Flutter app a single field it wrote itself. Two codebases, one file, and the
 * only safe way to do that is to change one key and leave the rest of the document alone.
 */
class SettingsFileTest {

    private val document = """
        {"language":"en","arl":"stored-arL","deezerLanguage":"de","deezerCountry":"DE",
         "logListen":true,"wifiQuality":"MP3_320","nested":{"a":[1,2,3]}}
    """.trimIndent()

    @Test
    fun `the ARL is read from the document`() {
        assertEquals("stored-arL", SettingsFile.arl(document))
    }

    @Test
    fun `only Local Music disables Deezer pages and the music network`() {
        assertTrue(MusicMode.LOCAL_MUSIC.isLocalOnly)
        assertTrue(!MusicMode.LOCAL_MUSIC.allowsDeezerMusicNetwork)
        assertTrue(!MusicMode.ONLINE.isLocalOnly)
        assertTrue(MusicMode.ONLINE.allowsDeezerMusicNetwork)
        assertTrue(!MusicMode.HYBRID.isLocalOnly)
        assertTrue(MusicMode.HYBRID.allowsDeezerMusicNetwork)
    }

    @Test
    fun `music mode persists independently and legacy settings default to hybrid`() {
        assertEquals(MusicMode.HYBRID, SettingsFile.musicMode(document))
        val local = SettingsFile.withMusicMode(document, MusicMode.LOCAL_MUSIC)
        assertEquals(MusicMode.LOCAL_MUSIC, SettingsFile.musicMode(local))
        assertEquals("stored-arL", SettingsFile.arl(local))
        assertEquals("de", SettingsFile.locale(local).language)
        assertEquals(MusicMode.HYBRID, SettingsFile.musicMode("""{"trosicMusicMode":"UNKNOWN"}"""))
    }

    @Test
    fun `the family profile is stored next to the ARL without dropping other keys`() {
        val withProfile = SettingsFile.withFamilyProfile(document, "654321")
        assertEquals("654321", SettingsFile.familyProfile(withProfile))
        assertEquals("stored-arL", SettingsFile.arl(withProfile))
        assertEquals("de", SettingsFile.locale(withProfile).language)
        assertTrue(withProfile.contains("nested"))
        assertNull(SettingsFile.familyProfile(SettingsFile.withFamilyProfile(withProfile, null)))
    }

    @Test
    fun `a missing, blank or unreadable document has no ARL`() {
        assertNull(SettingsFile.arl(null))
        assertNull(SettingsFile.arl(""))
        assertNull(SettingsFile.arl("{}"))
        assertNull(SettingsFile.arl("""{"arl":""}"""))
        assertNull(SettingsFile.arl("""{"arl":null}"""))
        assertNull(SettingsFile.arl("not json at all"))
        assertNull(SettingsFile.arl("[1,2,3]"))
    }

    @Test
    fun `the locale comes from the document and falls back to English`() {
        assertEquals(DeezerLocale("de", "DE"), SettingsFile.locale(document))
        assertEquals(DeezerLocale("en", "US"), SettingsFile.locale(null))
        assertEquals(DeezerLocale("en", "US"), SettingsFile.locale("{}"))
        assertEquals(
            DeezerLocale("fr", "US"),
            SettingsFile.locale("""{"deezerLanguage":"fr"}"""),
        )
    }

    @Test
    fun `writing an ARL keeps every other field, nested ones included`() {
        val updated = SettingsFile.withArl(document, "new-arL")
        val parsed = updated.parseJson()

        assertEquals("new-arL", parsed?.optString("arl"))
        assertEquals("de", parsed?.optString("deezerLanguage"))
        assertEquals("DE", parsed?.optString("deezerCountry"))
        assertEquals(true, parsed?.optBoolean("logListen"))
        assertEquals("MP3_320", parsed?.optString("wifiQuality"))
        // Gson round-trips a nested array without flattening or reordering it.
        assertEquals(listOf("1", "2", "3"), parsed?.strings("nested", "a"))
    }

    @Test
    fun `an ARL can be removed, which is what signing out does`() {
        val updated = SettingsFile.withArl(document, null)
        assertNull(SettingsFile.arl(updated))
        // The rest of the document is still there.
        assertEquals("de", updated.parseJson()?.optString("deezerLanguage"))
    }

    @Test
    fun `a missing or corrupt document becomes one with just the ARL`() {
        assertEquals("""{"arl":"x"}""", SettingsFile.withArl(null, "x"))
        assertEquals("""{"arl":"x"}""", SettingsFile.withArl("garbage", "x"))
        assertTrue(SettingsFile.withArl("[1,2]", "x").startsWith("{"))
    }

    @Test
    fun `quality setters use the Dart enum names and preserve unrelated settings`() {
        val withMobile = SettingsFile.withMobileQuality(document, SettingsFile.QUALITY_FLAC)
        val withWifi = SettingsFile.withWifiQuality(withMobile, SettingsFile.QUALITY_MP3_128)

        assertEquals(9, SettingsFile.mobileQuality(withWifi))
        assertEquals(1, SettingsFile.wifiQuality(withWifi))
        assertEquals("de", withWifi.parseJson()?.optString("deezerLanguage"))
        assertEquals("stored-arL", SettingsFile.arl(withWifi))
        assertEquals(listOf("1", "2", "3"), withWifi.parseJson()?.strings("nested", "a"))
    }

    @Test
    fun `theme mode reads existing Flutter choices and defaults dark for a fresh file`() {
        assertEquals(SettingsTheme.DARK, SettingsFile.themeMode("{}"))
        assertEquals(
            SettingsTheme.SYSTEM,
            SettingsFile.themeMode("""{"theme":"Light","useSystemTheme":true}"""),
        )
        assertEquals(
            SettingsTheme.LIGHT,
            SettingsFile.themeMode("""{"theme":"Light","useSystemTheme":false}"""),
        )
        assertEquals(
            SettingsTheme.DARK,
            SettingsFile.themeMode("""{"theme":"Black","useSystemTheme":false}"""),
        )
    }

    @Test
    fun `theme setter keeps the Dart-compatible fields and other settings`() {
        val system = SettingsFile.withThemeMode(document, SettingsTheme.SYSTEM)
        val light = SettingsFile.withThemeMode(system, SettingsTheme.LIGHT)
        val dark = SettingsFile.withThemeMode(light, SettingsTheme.DARK)

        assertEquals(true, system.parseJson()?.optBoolean("useSystemTheme"))
        assertEquals("Light", light.parseJson()?.optString("theme"))
        assertEquals(false, light.parseJson()?.optBoolean("useSystemTheme"))
        assertEquals("Dark", dark.parseJson()?.optString("theme"))
        assertEquals("stored-arL", SettingsFile.arl(dark))
        assertEquals("DE", dark.parseJson()?.optString("deezerCountry"))
    }
}

/**
 * The quality the native side streams at, read out of the file the Flutter settings screen
 * writes.
 *
 * The interesting part is that the Dart stores the enum *by name* - `"MP3_320"`, not `3` - so a
 * port that guessed the wire format would read the default for every user, and the only symptom
 * would be a FLAC account quietly streaming MP3.
 */
class SettingsQualityTest {

    @Test
    fun `the qualities are read by name and mapped to deezer's numbers`() {
        val json = """{"wifiQuality":"FLAC","mobileQuality":"MP3_128"}"""

        assertEquals(9, SettingsFile.wifiQuality(json))
        assertEquals(1, SettingsFile.mobileQuality(json))
    }

    @Test
    fun `every quality the dart can store has a number`() {
        assertEquals(1, SettingsFile.wifiQuality("""{"wifiQuality":"MP3_128"}"""))
        assertEquals(3, SettingsFile.wifiQuality("""{"wifiQuality":"MP3_320"}"""))
        assertEquals(9, SettingsFile.wifiQuality("""{"wifiQuality":"FLAC"}"""))
        assertEquals(8, SettingsFile.wifiQuality("""{"wifiQuality":"ASK"}"""))
    }

    @Test
    fun `an unset quality is the default the dart writes`() {
        // MP3 320 on wifi and MP3 128 on mobile data, as in `lib/settings.dart`.
        assertEquals(3, SettingsFile.wifiQuality("{}"))
        assertEquals(1, SettingsFile.mobileQuality("{}"))
        assertEquals(3, SettingsFile.wifiQuality(null))
        assertEquals(1, SettingsFile.mobileQuality(null))
    }

    @Test
    fun `download quality defaults to flac and round trips by name`() {
        assertEquals(9, SettingsFile.downloadQuality(null))
        assertEquals(9, SettingsFile.downloadQuality("{}"))
        assertEquals(3, SettingsFile.downloadQuality(SettingsFile.withDownloadQuality("{}", 3)))
        assertEquals(1, SettingsFile.downloadQuality(SettingsFile.withDownloadQuality(null, 1)))
        assertEquals(9, SettingsFile.downloadQuality("""{"downloadQuality":"BOGUS"}"""))
    }

    @Test
    fun `writing the download quality preserves the rest of the document`() {
        val json = """{"wifiQuality":"FLAC","arl":"secret"}"""
        val updated = SettingsFile.withDownloadQuality(json, 3)

        assertEquals(3, SettingsFile.downloadQuality(updated))
        assertEquals(9, SettingsFile.wifiQuality(updated))
        assertEquals("secret", SettingsFile.arl(updated))
    }

    @Test
    fun `a quality this build does not recognise falls back instead of guessing`() {
        assertEquals(3, SettingsFile.wifiQuality("""{"wifiQuality":"OPUS"}"""))
        assertEquals(1, SettingsFile.mobileQuality("""{"mobileQuality":3}"""))
    }

    @Test
    fun `mp3 320 is the number the auto library asks for too`() {
        // Two constants that must not drift: the browse tree builds playable rows with the
        // default quality, and a head unit has no wifi-or-mobile choice to make.
        assertEquals(SettingsFile.QUALITY_MP3_320, AutoLibrary.DEFAULT_QUALITY)
    }
}

