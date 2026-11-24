package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The credential and the queue live in files that must never be observed half-written. */
class AtomicFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a write replaces the old document in full`() {
        val file = File(folder.root, "settings.json")
        file.writeText("{\"arl\":\"old\"}")

        AtomicFile.write(file, "{\"arl\":\"new\"}")

        assertEquals("{\"arl\":\"new\"}", file.readText())
        // No temp file survives a successful rename, and there is only one document left.
        assertFalse(folder.root.listFiles()!!.any { it.name.startsWith(".settings.json.") })
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    @Test
    fun `a first write creates the document and its directory`() {
        val dir = File(folder.root, "nested")
        val file = File(dir, "playback.json")

        AtomicFile.write(file, "{\"queue\":[]}")

        assertTrue(dir.isDirectory)
        assertEquals("{\"queue\":[]}", file.readText())
    }
}
