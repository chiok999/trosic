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
}
