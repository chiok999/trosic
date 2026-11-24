package app.trosic.core.deezer

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * The other file both UIs share: `playback.json`, the saved queue.
 *
 * `lib/service/audio_service.dart` writes it on every queue change and reads it at startup, so a
 * native UI that ignored it would lose the user's queue the moment they opened the app the other
 * way — and a native UI that wrote it *differently* would be worse, because the Dart deletes a
 * file it cannot parse.
 *
 * That last part shapes this file more than anything else. Dart's `MediaItemConverter` reads
 * `duration`, `playable` and `extras` with casts that throw on null, and the loader's answer to a
 * throw is `f.delete()`. So every entry written here carries a number, a boolean and an object,
 * whether or not this side knows the value. `QueueFileTest` pins that, because the failure is
 * invisible from here: the file looks fine and the other UI quietly empties the queue.
 *
 * Pure functions on strings, no file access — the file lives in `:app`, where a `Context` does.
 */
object QueueFile {

    const val FILE_NAME = "playback.json"

    /**
     * `just_audio`'s `LoopMode.values` is `[off, one, all]` and media3's `REPEAT_MODE_*` is
     * `0, 1, 2` in the same order, so the stored index means the same thing to both. That is a
     * coincidence of two libraries and not a contract; the test says so out loud so that a
     * future media3 does not silently turn "repeat one" into "repeat all".
     */
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    /** Reads a saved queue, or null when there is none worth restoring. */
    fun read(json: String?): SavedPlayback? {
        val root = json.parseJson() as? JsonObject ?: return null
        val queue = root.objects("queue").mapNotNull { entry(it) }
        // An empty queue is not a queue. Restoring one would clear what is playing for nothing.
        if (queue.isEmpty()) return null
        return SavedPlayback(
            index = (root.optInt("index") ?: 0).coerceIn(0, queue.size - 1),
            positionMs = (root.optLong("position") ?: 0L).coerceAtLeast(0L),
            repeatMode = root.optInt("loopMode") ?: REPEAT_OFF,
            shuffleModeEnabled = root.optBoolean("shuffle") == true,
            queue = queue,
            queueSource = root.get("queueSource").present(),
        )
    }

    /**
     * The same document with the playback state replaced.
     *
     * Parsed and re-serialised rather than built from nothing, so a key this side has never
     * heard of survives — the property that makes one file safe for two codebases.
     */
    fun withPlayback(json: String?, playback: SavedPlayback): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        root.put("index", playback.index)
        root.put("position", playback.positionMs)
        root.put("loopMode", playback.repeatMode)
        root.put("shuffle", playback.shuffleModeEnabled)
        playback.queueSource?.let { root.add("queueSource", it) }
        root.add(
            "queue",
            JsonArray().apply { playback.queue.forEach { add(it.toJson()) } },
        )
        return root.toString()
    }

    private fun entry(json: JsonObject): QueueEntry? {
        val id = json.optString("id") ?: return null
        return QueueEntry(
            id = id,
            title = json.optString("title") ?: "",
            album = json.optString("album"),
            artist = json.optString("artist"),
            genre = json.optString("genre"),
            durationMs = json.optLong("duration"),
            artUri = json.optString("artUri"),
            playable = json.optBoolean("playable") != false,
            extras = json.get("extras").present(),
        )
    }
}

/** One entry of a saved queue: enough to rebuild a playable item and a row in the list. */
data class QueueEntry(
    val id: String,
    val title: String = "",
    val album: String? = null,
    val artist: String? = null,
    val genre: String? = null,
    val durationMs: Long? = null,
    val artUri: String? = null,
    val playable: Boolean = true,
    /**
     * Kept as raw JSON on purpose.
     *
     * The Dart puts a whole serialised `Track` in here and reads it back on restore; this side
     * has no such encoder, so it preserves what it finds and writes an empty object when it does
     * not. What that costs is described where the native side writes the file.
     */
    val extras: JsonElement? = null,
) {
    /**
     * The wire form.
     *
     * `duration`, `playable` and `extras` are always present and never null, because Dart's
     * converter casts them and its loader deletes the file when a cast throws.
     */
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("id", id)
        addProperty("title", title)
        album?.let { addProperty("album", it) }
        artist?.let { addProperty("artist", it) }
        genre?.let { addProperty("genre", it) }
        addProperty("duration", durationMs ?: 0L)
        artUri?.let { addProperty("artUri", it) }
        addProperty("playable", playable)
        add("extras", (extras as? JsonObject) ?: JsonObject())
        // `rating` is written as null by the Dart and read back as null; it is not part of
        // anything here, and omitting it is the same answer as writing it.
    }
}

/** A saved playback state: what was queued, where it was, and how far into it. */
data class SavedPlayback(
    val index: Int = 0,
    val positionMs: Long = 0L,
    val repeatMode: Int = QueueFile.REPEAT_OFF,
    /** media3 has a shuffle flag too; losing it across restarts made the toggle look broken. */
    val shuffleModeEnabled: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    /**
     * Where the queue came from, as the Dart wrote it.
     *
     * Opaque here and passed back untouched: the Flutter UI uses it to label the queue, and a
     * native write that dropped it would take that label away.
     */
    val queueSource: JsonElement? = null,
)
