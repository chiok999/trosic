package app.trosic.core.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The saved queue, and the contract it has to keep with the Dart that reads the same file.
 *
 * Most of these tests are not about this code being right; they are about the *other* codebase
 * not deleting the file. Dart's converter casts `duration`, `playable` and `extras` without a
 * null check and its loader answers a throw by deleting `playback.json`, so a queue written here
 * with a missing field looks perfectly valid in every native test and quietly empties the
 * user's queue the next time they open the Flutter UI.
 */
class QueueFileTest {

    private val dartDocument = """
        {"index":2,"position":45000,"loopMode":1,
         "queueSource":{"id":"908622995","text":"Late Roads","source":"album"},
         "queue":[
           {"id":"1","title":"First","album":"Late Roads","artist":"The Comets","genre":"Rock",
            "duration":200000,"artUri":"https://e-cdns-images.dzcdn.net/images/cover/abc/140x140-000000-80-0-0.jpg",
            "playable":true,"displayTitle":null,"displaySubtitle":null,"displayDescription":null,
            "rating":null,"extras":{"SNG_ID":"1","ART_NAME":"The Comets"}},
           {"id":"2","title":"Second","duration":180000,"playable":true,"extras":{}},
           {"id":"3","title":"Third","duration":210000,"playable":true,"extras":{}}
         ]}
    """.trimIndent()

    @Test
    fun `a queue the dart saved is read back`() {
        val saved = QueueFile.read(dartDocument)!!

        assertEquals(2, saved.index)
        assertEquals(45_000L, saved.positionMs)
        assertEquals(QueueFile.REPEAT_ONE, saved.repeatMode)
        assertEquals(3, saved.queue.size)

        val first = saved.queue[0]
        assertEquals("1", first.id)
        assertEquals("First", first.title)
        assertEquals("Late Roads", first.album)
        assertEquals("The Comets", first.artist)
        assertEquals("Rock", first.genre)
        assertEquals(200_000L, first.durationMs)
        assertTrue(first.playable)
        assertTrue(first.artUri!!.startsWith("https://e-cdns-images.dzcdn.net"))
        // The Dart's own extras survive, which is what lets it restore a full Track.
        assertEquals("The Comets", first.extras!!.asJsonObject.get("ART_NAME").asString)
    }

    @Test
    fun `where the queue came from is kept and written back untouched`() {
        val saved = QueueFile.read(dartDocument)!!
        val rewritten = QueueFile.withPlayback(dartDocument, saved.copy(positionMs = 0L))

        // Read it back as the Dart would: the label is still there and still says album.
        assertEquals("album", rewritten.parseJson()!!.optString("queueSource", "source"))
        assertEquals("Late Roads", rewritten.parseJson()!!.optString("queueSource", "text"))
    }

    @Test
    fun `a key this side has never heard of survives a native write`() {
        val document = """{"index":0,"futureKey":{"a":1},"queue":[{"id":"1","duration":1000}]}"""

        val rewritten = QueueFile.withPlayback(document, QueueFile.read(document)!!)

        assertEquals(1, rewritten.parseJson()!!.optInt("futureKey", "a"))
    }

    @Test
    fun `every entry is written with the three fields the dart casts`() {
        val bare = SavedPlayback(
            queue = listOf(QueueEntry(id = "1")),
        )

        val written = QueueFile.withPlayback(null, bare)
        val entry = written.parseJson()!!.objects("queue").single()

        // Null in any of these is a thrown cast on the other side, and a deleted queue file.
        assertEquals(0L, entry.optLong("duration"))
        assertEquals(true, entry.optBoolean("playable"))
        assertTrue(entry.get("extras").isJsonObject)
        assertEquals("1", entry.optString("id"))
        assertEquals("", entry.optString("title"))
    }

    @Test
    fun `an entry with no id is dropped rather than restored as nothing`() {
        val document = """{"queue":[{"title":"no id"},{"id":"2","duration":1000}]}"""

        val saved = QueueFile.read(document)!!

        assertEquals(1, saved.queue.size)
        assertEquals("2", saved.queue[0].id)
    }

    @Test
    fun `an index outside the queue is clamped into it`() {
        val document = """{"index":99,"queue":[{"id":"1","duration":1},{"id":"2","duration":1}]}"""

        assertEquals(1, QueueFile.read(document)!!.index)
    }

    @Test
    fun `an empty queue is not a queue`() {
        assertNull(QueueFile.read("""{"index":0,"queue":[]}"""))
        assertNull(QueueFile.read("""{"index":0}"""))
    }

    @Test
    fun `a file this build cannot parse is no queue at all`() {
        // The Dart deletes a file it cannot read. Starting empty is the same outcome, minus the
        // destroy: a half-written file from a killed process is not the user's fault.
        assertNull(QueueFile.read("{truncated"))
        assertNull(QueueFile.read(""))
        assertNull(QueueFile.read(null))
        assertNull(QueueFile.read("[1,2,3]"))
    }

    @Test
    fun `a repeat mode survives the trip in both directions`() {
        for (mode in listOf(QueueFile.REPEAT_OFF, QueueFile.REPEAT_ONE, QueueFile.REPEAT_ALL)) {
            val document = """{"loopMode":$mode,"queue":[{"id":"1","duration":1}]}"""
            val saved = QueueFile.read(document)!!

            assertEquals(mode, saved.repeatMode)
            assertEquals(mode, QueueFile.withPlayback(null, saved).parseJson()!!.optInt("loopMode"))
        }
    }

    @Test
    fun `shuffle survives the trip in both directions`() {
        val saved = QueueFile.read(
            """{"shuffle":true,"queue":[{"id":"1","duration":1}]}""",
        )!!
        assertTrue(saved.shuffleModeEnabled)
        assertTrue(QueueFile.withPlayback(null, saved).parseJson()!!.optBoolean("shuffle") == true)

        val off = QueueFile.read("""{"queue":[{"id":"1","duration":1}]}""")!!
        assertFalse(off.shuffleModeEnabled)
    }

    @Test
    fun `a queue written here is readable by the rules the dart uses`() {
        val written = QueueFile.withPlayback(
            null,
            SavedPlayback(
                index = 1,
                positionMs = 12_345L,
                repeatMode = QueueFile.REPEAT_ALL,
                queue = listOf(
                    QueueEntry(id = "1", title = "First", artist = "The Comets", durationMs = 200_000L),
                    QueueEntry(id = "2", title = "Second", durationMs = 180_000L),
                ),
            ),
        )
        val root = written.parseJson()!!

        // What mediaItemFromMap does, field by field: none of these may be missing or null.
        for (entry in root.objects("queue")) {
            assertTrue(entry.optString("id") != null)
            assertTrue(entry.optLong("duration") != null)
            assertTrue(entry.optBoolean("playable") != null)
            assertTrue(entry.get("extras").isJsonObject)
        }
        assertEquals(1, root.optInt("index"))
        assertEquals(12_345L, root.optLong("position"))
        assertEquals(2, root.optInt("loopMode"))
        // `walk` rather than `get`: the parsed document is a JsonElement, and this module's
        // helper is the one that treats a JSON null the same as an absent key.
        assertNull(root.walk("queueSource"))
    }
}
