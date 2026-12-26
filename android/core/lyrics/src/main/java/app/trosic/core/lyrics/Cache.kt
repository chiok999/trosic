package app.trosic.core.lyrics

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Where the cache document lives.
 *
 * One method each way, deliberately: the cache is a map that is read once and written rarely,
 * and the interesting part of it is the ageing and the LRU, not the file. Keeping the file behind
 * this seam is what lets all of that be tested on the JVM, and it is the same seam
 * `:core:deezer` uses for `settings.json`.
 */
interface LyricsCacheStore {
    /** The whole document, or null when there is none yet. */
    fun read(): String?

    fun write(document: String)
}

/**
 * One cache slot: either a sheet, or "we asked and nothing was usable".
 *
 * A *miss* is cached too, and that is the whole reason this class exists. Without it, a track
 * nobody has transcribed re-queries every enabled provider every time the screen opens — several
 * HTTP requests per open, forever, for an answer that will not change.
 */
data class CachedLyrics(
    val storedMs: Long,
    val hit: LyricsHit?,
    /** Providers that answered, including those with an empty answer. Failures are not here. */
    val answered: Set<String> = emptySet(),
    /** The provider set that was asked when this entry was written. */
    val enabled: Set<String> = emptySet(),
) {
    val isMiss: Boolean get() = hit == null

    fun expired(missLifetimeMs: Long, hitLifetimeMs: Long, nowMs: Long): Boolean {
        val age = nowMs - storedMs
        return if (isMiss) age > missLifetimeMs else age > hitLifetimeMs
    }
}

/**
 * The lyrics cache: 400 most recent tracks, newest last.
 *
 * Ported from `lib/lyrics/cache.dart`, which mirrors Sonora's memory + SQLite ladder
 * (GPL-3.0-or-later) with the capacity cap doing the job of the table's growth limit.
 *
 * One thing the Dart carried is deliberately **not** ported: its `_memory` list. It was appended
 * to and trimmed on every read and write and never read by anything — a leftover of Sonora's
 * two-tier ladder, where the list decided what stayed resident. Here there is one tier, so a
 * list that only exists to be trimmed is a lie about how the cache works.
 */
class LyricsCache(
    private val store: LyricsCacheStore,
    /** Where the debounced write runs. The caller's scope, so the caller decides when it dies. */
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    val missLifetimeMs: Long = 6 * 60 * 60 * 1000L,
    val hitLifetimeMs: Long = 60L * 24 * 60 * 60 * 1000L,
) {
    private val mutex = Mutex()
    private var entries = LinkedHashMap<String, CachedLyrics>()
    private var loaded = false
    private var dirty = false
    private var saveJob: Job? = null

    /**
     * The cached answer for a track, or null when there is none.
     *
     * Null means "ask the providers". An entry whose [CachedLyrics.hit] is null means "the
     * providers were asked and had nothing", which is a different answer with the same shape.
     */
    suspend fun read(key: String): CachedLyrics? = mutex.withLock {
        load()
        val entry = entries[key] ?: return@withLock null

        if (entry.expired(missLifetimeMs, hitLifetimeMs, clock())) {
            entries.remove(key)
            dirty = true
            scheduleSave()
            return@withLock null
        }
        // Re-insert so the LinkedHashMap's order stays "least recently used first", which is
        // the order the capacity trim cuts from.
        entries.remove(key)
        entries[key] = entry
        entry
    }

    /**
     * Stores a sheet, or a miss when [hit] is null, with the providers that have answered.
     *
     * [answered] is what makes a cached miss cheap *and* correct: the next lookup only asks the
     * providers that have not spoken yet. A provider that failed is deliberately absent, so it
     * gets another chance on the next open instead of having its outage cached for a week.
     */
    suspend fun write(
        key: String,
        hit: LyricsHit?,
        answered: Set<String> = emptySet(),
        enabled: Set<String> = emptySet(),
    ) = mutex.withLock {
        load()
        entries.remove(key)
        entries[key] = CachedLyrics(clock(), hit, answered, enabled)
        while (entries.size > CAPACITY) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
        dirty = true
        scheduleSave()
    }

    suspend fun clear() = mutex.withLock {
        entries.clear()
        dirty = true
        // saveLocked, not save: the mutex is not reentrant, and this already holds it.
        saveLocked()
    }

    /** Writes the document now. Called on the way out; the debounce covers everything else. */
    suspend fun save() = mutex.withLock { saveLocked() }

    private fun saveLocked() {
        if (!dirty) return
        dirty = false
        try {
            store.write(encode(entries))
        } catch (error: Exception) {
            // A cache that cannot be written is still a cache for this session. Losing it is
            // worth less than a crash on the player screen, but it should not be silent: put
            // the flag back so the next write tries again.
            dirty = true
        }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        val document = try {
            store.read()
        } catch (error: Exception) {
            null
        } ?: return
        entries = decode(document)
    }

    private fun scheduleSave() {
        // Debounced, as the Dart did: a phone has no business writing a file for every track
        // transition, and a queue of forty songs would otherwise mean forty writes.
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SAVE_DEBOUNCE_MS)
            save()
        }
    }

    companion object {
        const val CAPACITY = 400
        private const val SAVE_DEBOUNCE_MS = 800L

        /** `{trackId: {stored, hit}}`, where `hit` is absent for a miss. */
        internal fun encode(entries: Map<String, CachedLyrics>): String {
            val root = JsonObject()
            for ((key, entry) in entries) {
                root.add(
                    key,
                    JsonObject().apply {
                        addProperty("stored", entry.storedMs)
                        entry.hit?.let { add("hit", it.toJson()) }
                        if (entry.answered.isNotEmpty()) {
                            add("answered", JsonArray().apply { entry.answered.forEach { add(it) } })
                        }
                        if (entry.enabled.isNotEmpty()) {
                            add("enabled", JsonArray().apply { entry.enabled.forEach { add(it) } })
                        }
                    },
                )
            }
            return root.toString()
        }

        /**
         * Reads a document back.
         *
         * An unreadable document is an empty cache rather than an exception: it is one file, and
         * the cost of losing it is a few provider requests, while the cost of throwing is a
         * player screen that never shows lyrics again until the user clears app data.
         */
        internal fun decode(document: String): LinkedHashMap<String, CachedLyrics> {
            val out = LinkedHashMap<String, CachedLyrics>()
            try {
                val root = JsonParser.parseString(document) as? JsonObject ?: return out
                for ((key, value) in root.entrySet()) {
                    val entry = value as? JsonObject ?: continue
                    val stored = entry.get("stored")?.takeIf { it.isJsonPrimitive }?.asLong ?: continue
                    val hit = entry.get("hit") as? JsonObject
                    val answered = (entry.get("answered") as? JsonArray)
                        ?.mapNotNull { it.takeIf { value -> value.isJsonPrimitive }?.asString }
                        ?.toSet().orEmpty()
                    val enabled = (entry.get("enabled") as? JsonArray)
                        ?.mapNotNull { it.takeIf { value -> value.isJsonPrimitive }?.asString }
                        ?.toSet().orEmpty()
                    out[key] = CachedLyrics(stored, hit?.let { lyricsHitFromJson(it) }, answered, enabled)
                }
            } catch (error: Exception) {
                // Half a document is still worth keeping, so return what parsed rather than
                // nothing; a caller that wanted all-or-nothing would not be reading a cache.
            }
            return out
        }
    }
}

// --------------------------------------------------------------------------- hit JSON

/**
 * The cache's own encoding of a hit.
 *
 * Hand-written rather than generated: the model has five nested shapes and the generated Dart
 * twin this replaces needed a build step this module does not have. Every field the ranking
 * reads is here, which is the property `CacheTest` checks by round-tripping a hit through it.
 */
internal fun LyricsHit.toJson(): JsonObject = JsonObject().apply {
    addProperty("source", source)
    addProperty("trust", trust)
    isrc?.let { addProperty("isrc", it) }
    addProperty("title", title)
    addProperty("artist", artist)
    album?.let { addProperty("album", it) }
    durationMs?.let { addProperty("durationMs", it) }
    addProperty("plain", plain)
    addProperty("instrumental", instrumental)
    attribution?.let { credit ->
        add("attribution", JsonObject().apply {
            addProperty("name", credit.name)
            addProperty("url", credit.url)
            credit.contributorName?.let { addProperty("contributorName", it) }
            credit.contributorUrl?.let { addProperty("contributorUrl", it) }
        })
    }
    add("writers", JsonArray().apply { writers.forEach { add(it) } })
    add(
        "lines",
        JsonArray().apply {
            lines.forEach { line ->
                add(
                    JsonObject().apply {
                        addProperty("startMs", line.startMs)
                        line.endMs?.let { addProperty("endMs", it) }
                        addProperty("text", line.text)
                        if (line.background.isNotEmpty()) addProperty("background", line.background)
                        if (line.words.isNotEmpty()) {
                            add(
                                "words",
                                JsonArray().apply {
                                    line.words.forEach { word ->
                                        add(
                                            JsonObject().apply {
                                                addProperty("startMs", word.startMs)
                                                word.endMs?.let { addProperty("endMs", it) }
                                                addProperty("text", word.text)
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
        },
    )
}

/** The inverse of [toJson]; null when the shape is not one this app wrote. */
internal fun lyricsHitFromJson(json: JsonObject): LyricsHit? {
    val source = json.string("source") ?: return null
    return LyricsHit(
        source = source,
        trust = json.number("trust")?.toInt() ?: 0,
        isrc = json.string("isrc"),
        title = json.string("title") ?: "",
        artist = json.string("artist") ?: "",
        album = json.string("album"),
        durationMs = json.number("durationMs"),
        lines = json.elements("lines").mapNotNull { element ->
            val line = element as? JsonObject ?: return@mapNotNull null
            val start = line.number("startMs") ?: return@mapNotNull null
            val text = line.string("text") ?: return@mapNotNull null
            LyricsLine(
                startMs = start,
                text = text,
                endMs = line.number("endMs"),
                background = line.string("background") ?: "",
                words = line.elements("words").mapNotNull { wordElement ->
                    val word = wordElement as? JsonObject ?: return@mapNotNull null
                    LyricsWord(
                        startMs = word.number("startMs") ?: return@mapNotNull null,
                        endMs = word.number("endMs"),
                        text = word.string("text") ?: return@mapNotNull null,
                    )
                },
            )
        },
        plain = json.string("plain") ?: "",
        instrumental = json.get("instrumental")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
        writers = json.elements("writers").mapNotNull { element ->
            element.takeIf { it.isJsonPrimitive }?.asString
        },
        attribution = (json.get("attribution") as? JsonObject)?.let { credit ->
            val name = credit.string("name") ?: return@let null
            val url = credit.string("url") ?: return@let null
            LyricsAttribution(
                name = name,
                url = url,
                contributorName = credit.string("contributorName"),
                contributorUrl = credit.string("contributorUrl"),
            )
        },
    )
}

/** `null` for a missing key *and* for an explicit JSON null, which Gson distinguishes. */
private fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.number(key: String): Long? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong

/** The elements of an array field, or nothing when the field is absent or not an array. */
private fun JsonObject.elements(key: String): List<com.google.gson.JsonElement> =
    (get(key) as? JsonArray)?.toList() ?: emptyList()
