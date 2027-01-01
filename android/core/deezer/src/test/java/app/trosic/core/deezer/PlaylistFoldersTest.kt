package app.trosic.core.deezer

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The local playlist outline (Phase D, `docs/sonora/library.md`): Sonora's `Outline` logic
 * ported as an immutable value, with the same guarantees its Rust tests pin - a dissolved
 * folder leaves its contents to the folder around it, a folder never files into itself, and
 * a playlist that left the library leaves its folder. Deezer lists no folders of its own,
 * so these ops are the whole feature: what lands here is exactly what the Playlists page
 * shows, and [PlaylistOutline.pruneMissing] is what the presenter runs when the gateway's
 * playlist list lands.
 */
class PlaylistFoldersTest {

    /** Rock holds playlist a and folder Punk, which holds playlist b. */
    private fun outline(): PlaylistOutline {
        var outline = PlaylistOutline.EMPTY
        outline = outline.addFolder("rock", "Rock", null)
        outline = outline.addFolder("punk", "Punk", "rock")
        outline = outline.placePlaylist("a", "rock")
        outline = outline.placePlaylist("b", "punk")
        return outline
    }

    @Test
    fun `a dissolved folder leaves its contents to the folder around it`() {
        val dissolved = outline().dissolveFolder("punk")

        assertNull(dissolved.folder("punk"))
        assertEquals("rock", dissolved.folderOfPlaylist("b"))
        assertEquals(listOf("a", "b").toSet(), dissolved.playlistIdsIn("rock"))
        assertTrue(dissolved.childFolders("rock").isEmpty())

        val emptied = dissolved.dissolveFolder("rock")
        assertTrue(emptied.isEmpty)
        assertNull(emptied.folderOfPlaylist("a"))
        assertNull(emptied.folderOfPlaylist("b"))
        assertEquals(emptied, emptied.dissolveFolder("rock"))
    }

    @Test
    fun `dissolving a folder re-parents the folders inside it in order`() {
        var outline = outline()
        outline = outline.addFolder("ska", "Ska", "punk")
        val dissolved = outline.dissolveFolder("punk")

        assertEquals("rock", dissolved.folder("ska")?.parentId)
        assertEquals(listOf("ska"), dissolved.childFolders("rock").map { it.id })
        assertEquals("rock", dissolved.folderOfPlaylist("b"))
    }

    @Test
    fun `a folder moves out of its parent but never into itself or a folder inside it`() {
        val outline = outline()

        assertEquals(outline, outline.placeFolder("rock", "punk"))
        assertEquals(outline, outline.placeFolder("punk", "punk"))

        val moved = outline.placeFolder("punk", null)
        assertEquals(listOf("rock", "punk"), moved.top)
        assertNull(moved.folder("punk")?.parentId)
        assertEquals(setOf("a"), moved.playlistIdsIn("rock"))
        assertEquals(setOf("b"), moved.playlistIdsIn("punk"))
    }

    @Test
    fun `a forgotten playlist leaves its folder`() {
        val forgotten = outline().forgetPlaylist("b")

        assertTrue(forgotten.childFolders("punk").isEmpty())
        assertNull(forgotten.folderOfPlaylist("b"))
        assertTrue(forgotten.playlistIdsIn("punk").isEmpty())
        // Forgetting twice, or a playlist that was never filed, changes nothing.
        assertEquals(forgotten, forgotten.forgetPlaylist("b"))
        assertEquals(forgotten, forgotten.forgetPlaylist("never-filed"))
    }

    @Test
    fun `filing into an unknown folder is ignored and the top level unfiles`() {
        val outline = outline()

        assertEquals(outline, outline.placePlaylist("a", "ghost"))
        val unfiled = outline.placePlaylist("a", null)
        assertNull(unfiled.folderOfPlaylist("a"))
        assertEquals("punk", unfiled.folderOfPlaylist("b"))
    }

    @Test
    fun `paths read outermost first and holds knows its ancestors`() {
        val outline = outline()

        assertEquals(listOf("Rock", "Punk"), outline.path("punk").map { it.name })
        assertEquals(listOf("Rock"), outline.path("rock").map { it.name })
        assertTrue(outline.holds("rock", "punk"))
        assertTrue(outline.holds("punk", "punk"))
        assertFalse(outline.holds("punk", "rock"))
        assertTrue(outline.path("ghost").isEmpty())
    }

    @Test
    fun `pruning drops filings for playlists the library no longer lists`() {
        val outline = outline()

        val pruned = outline.pruneMissing(setOf("a"))
        assertEquals("rock", pruned.folderOfPlaylist("a"))
        assertNull(pruned.folderOfPlaylist("b"))
        // Pruning against the full list is a no-op, so a landing that changed nothing
        // writes nothing either.
        assertEquals(outline, outline.pruneMissing(setOf("a", "b", "c")))
    }

    @Test
    fun `adding under an unknown parent files at the top level and duplicates are ignored`() {
        val outline = outline()

        val added = outline.addFolder("jazz", "Jazz", "ghost")
        assertNull(added.folder("jazz")?.parentId)
        assertEquals(listOf("rock", "jazz"), added.top)

        val duplicated = outline.addFolder("rock", "Rock Two", null)
        assertEquals("Rock", duplicated.folder("rock")?.name)
        assertEquals(outline, duplicated)
    }

    @Test
    fun `the outline survives a JSON round trip`() {
        val outline = outline()

        assertEquals(outline, PlaylistOutline.fromJson(outline.toJson()))
        assertEquals(PlaylistOutline.EMPTY, PlaylistOutline.fromJson(null))
        assertEquals(PlaylistOutline.EMPTY, PlaylistOutline.fromJson(PlaylistOutline.EMPTY.toJson()))
    }

    @Test
    fun `a damaged outline degrades to a flatter one instead of looping`() {
        // A folder cycle (a in b, b in a), a ghost in the top list, and a filing into a
        // folder that does not exist: reading must terminate, drop the ghost filing, and
        // keep walking paths safely.
        val damaged = """
            {"folders":[
              {"id":"a","name":"A","parent":"b"},
              {"id":"b","name":"B","parent":"a"}],
             "top":["ghost","a"],
             "children":{"a":["b"],"ghost":["a"]},
             "filed":{"x":"ghost","y":"a"}}
        """.trimIndent()

        val decoded = PlaylistOutline.fromJson(damaged.parseJson() as? com.google.gson.JsonObject)
        assertNull(decoded.folderOfPlaylist("x"))
        assertEquals("a", decoded.folderOfPlaylist("y"))
        assertEquals(listOf("b", "a"), decoded.path("a").map { it.id })
        // Neither folder is reachable from a top level the cycle never reaches.
        assertTrue(decoded.orderedFolders().isEmpty())
    }

    @Test
    fun `the store writes the file and reads it back`() {
        val dir = Files.createTempDirectory("trosic-folders").toFile()
        try {
            val file = java.io.File(dir, "playlist-folders.json")
            val store = PlaylistFolderStore(file)
            assertEquals(PlaylistOutline.EMPTY, store.load())

            val outline = outline()
            store.save(outline)
            assertTrue(file.isFile)
            assertEquals(outline, PlaylistFolderStore(file).load())
        } finally {
            dir.deleteRecursively()
        }
    }
}
