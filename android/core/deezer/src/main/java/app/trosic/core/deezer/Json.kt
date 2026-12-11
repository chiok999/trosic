package app.trosic.core.deezer

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/**
 * Reading Deezer's JSON the way the Dart client reads it, but without `dynamic`.
 *
 * Deezer's private gateway is untyped and inconsistent: ids arrive as strings in one endpoint
 * and numbers in the next, booleans arrive as `true` or as `1`, and a key that is absent is
 * indistinguishable from one that is JSON null. `lib/api/definitions.dart` absorbs all of that
 * with `dynamic` and a cast at the point of use, which means a missing key throws wherever the
 * author happened to forget. Here every read goes through one of these functions and returns
 * null instead, so a field Deezer drops degrades to a null field rather than a crash in the
 * middle of a screen that is being built.
 *
 * `JsonNull` is treated as absent everywhere. That is the single most important rule in this
 * file: `JsonObject.get` returns a `JsonNull` instance for an explicit null, and calling
 * `asString` on it throws.
 *
 * These are public rather than `internal` because the lyrics providers in `:core:lyrics` read
 * the same kind of untyped third-party JSON and want the same discipline; a second copy of
 * them would drift.
 */

/** This element, or null when it is missing or JSON null. */
fun JsonElement?.present(): JsonElement? = if (this == null || this is JsonNull) null else this

/** Follows [path] through nested objects; null if any step is missing, null or not an object. */
fun JsonElement?.walk(vararg path: String): JsonElement? {
    var current: JsonElement? = this.present()
    for (key in path) {
        val obj = current as? JsonObject ?: return null
        current = obj.get(key).present() ?: return null
    }
    return current
}

fun JsonElement?.optObject(vararg path: String): JsonObject? = walk(*path) as? JsonObject

fun JsonElement?.optArray(vararg path: String): JsonArray? = walk(*path) as? JsonArray

/**
 * The value as text, for the fields Dart reads with `toString()`.
 *
 * Numbers keep their JSON spelling, so a song id that arrives as `3135556` becomes
 * `"3135556"` and never `"3135556.0"`: Gson renders integral primitives without a fraction.
 */
fun JsonElement?.optString(vararg path: String): String? {
    return when (val value = walk(*path)) {
        null -> null
        is JsonPrimitive -> value.asString
        else -> value.toString()
    }
}

/** `int.parse(...)` on the text form; null when absent or not a number. */
fun JsonElement?.optInt(vararg path: String): Int? = optString(*path)?.trim()?.toIntOrNull()

fun JsonElement?.optLong(vararg path: String): Long? = optString(*path)?.trim()?.toLongOrNull()

/** Deezer spells booleans `true`, `1` and `"1"` in different endpoints. All three are true. */
fun JsonElement?.optBoolean(vararg path: String): Boolean? {
    val value = walk(*path) ?: return null
    if (value is JsonPrimitive && value.isBoolean) return value.asBoolean
    return when (optString(*path)?.trim()?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }
}

/** The objects in an array, skipping nulls; empty when the array is missing. */
fun JsonElement?.objects(vararg path: String): List<JsonObject> =
    optArray(*path)?.mapNotNull { element -> element as? JsonObject } ?: emptyList()

/**
 * The first element of an array as an object.
 *
 * `JsonArray.get(0)` throws on an empty array, and Deezer sends `"pictures": []` for items
 * whose artwork has not been generated yet.
 */
fun JsonElement?.firstObject(vararg path: String): JsonObject? =
    optArray(*path)?.takeIf { it.size() > 0 }?.get(0) as? JsonObject

/** The texts in an array, skipping nulls. */
fun JsonElement?.strings(vararg path: String): List<String> =
    optArray(*path)?.mapNotNull { element -> element.present()?.let { (it as? JsonPrimitive)?.asString ?: it.toString() } }
        ?: emptyList()

/**
 * The texts in an array read as strings only, skipping anything that is not a primitive.
 *
 * This is [strings] for callers that hold the array itself rather than a path to it, and it
 * deliberately differs in one way: an object or array among the values is skipped rather than
 * rendered as JSON text. Use it where the values are names - a name is never a nested object,
 * so anything that is one is a malformed response and is better left out than shown.
 *
 * Nested `[["a"], ["b"]]` is unwrapped one level, because Deezer sends contributors both ways.
 */
fun JsonArray?.texts(): List<String> = this?.flatMap { element ->
    when (val value = element.present()) {
        is JsonPrimitive -> listOf(value.asString)
        is JsonArray -> value.texts()
        else -> emptyList()
    }
}.orEmpty()

/** Parses [this] as JSON, or null when it is blank or malformed. A bad body is never a crash. */
fun String?.parseJson(): JsonElement? {
    val text = this?.trim().orEmpty()
    if (text.isEmpty()) return null
    return try {
        JsonParser.parseString(text).present()
    } catch (e: RuntimeException) {
        null
    }
}

/** Builds a request body. Values are converted by type; null becomes a JSON null. */
internal fun json(vararg pairs: Pair<String, Any?>): JsonObject {
    val result = JsonObject()
    for ((key, value) in pairs) result.put(key, value)
    return result
}

/** Adds [value] converted by its Kotlin type, mirroring what `jsonEncode` does in Dart. */
internal fun JsonObject.put(key: String, value: Any?) {
    when (value) {
        null -> add(key, JsonNull.INSTANCE)
        is JsonElement -> add(key, value)
        is String -> addProperty(key, value)
        is Boolean -> addProperty(key, value)
        is Number -> addProperty(key, value)
        is Char -> addProperty(key, value)
        is List<*> -> add(key, value.toJsonArray())
        is Array<*> -> add(key, value.toList().toJsonArray())
        else -> addProperty(key, value.toString())
    }
}

private fun List<*>.toJsonArray(): JsonArray {
    val array = JsonArray()
    for (item in this) {
        val holder = JsonObject()
        holder.put("v", item)
        array.add(holder.get("v"))
    }
    return array
}

/**
 * The first non-empty string among [keys], decoded of HTML entities.
 *
 * The two Deezer APIs spell the same field differently (`SNG_TITLE` versus `title`,
 * `NB_TRAK` versus `nb_tracks`) and a record from one never carries the other's spelling.
 * Sonora reads every field this way (`wire::text`), and so must anything that parses both.
 */
fun JsonObject.firstText(vararg keys: String): String? {
    for (key in keys) {
        val value = optString(key)?.let(::decodeEntities)
        if (!value.isNullOrEmpty()) return value
    }
    return null
}

/** [firstText], but null when the result is blank rather than merely non-empty. */
fun JsonObject.firstTextOrNull(vararg keys: String): String? =
    firstText(*keys)?.takeIf { it.isNotBlank() }

/**
 * The first number among [keys], spelled as a JSON number, a numeric string, or a float whose
 * fraction is zero.
 *
 * A field Deezer sends as `"200000"` in one endpoint and `200000` in the next is the same
 * number. Reading it with `optInt` alone silently yields null on the string form, which then
 * renders as 0 and looks like a genuine zero.
 */
fun JsonObject.firstLong(vararg keys: String): Long? {
    for (key in keys) {
        val value = walk(key) ?: continue
        if (value !is JsonPrimitive) continue
        if (value.isNumber) {
            val asDouble = value.asDouble
            if (asDouble.isFinite() && asDouble % 1.0 == 0.0) return asDouble.toLong()
            continue
        }
        val text = value.asString.trim()
        text.toLongOrNull()?.let { return it }
        // "12.0" is what a JSON round trip through a float produces.
        text.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 }?.let { return it.toLong() }
    }
    return null
}

/** [firstLong] narrowed to Int, null when absent or out of range. */
fun JsonObject.firstInt(vararg keys: String): Int? =
    firstLong(*keys)?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()

/**
 * The first flag among [keys], accepting `true`, `1`, `"1"` and `"true"`.
 *
 * An absent key is null, not false: callers that treat absence as false must say so, because
 * "Deezer did not mention it" and "Deezer said no" are different answers.
 */
fun JsonObject.firstBoolean(vararg keys: String): Boolean? {
    for (key in keys) {
        optBoolean(key)?.let { return it }
    }
    return null
}

/** [value] with its HTML entities decoded; blank stays blank rather than becoming null. */
fun decodeEntities(value: String?): String? = Html.unescape(value)

/**
 * A track title and its version, joined the way the web player shows them.
 *
 * The gateway sends `SNG_TITLE` without the version and the version in a field of its own;
 * the public API's `title` already ends with it. Appending unconditionally - which is what
 * this app did - turns a public-API remix into "Song (Remix) (Remix)".
 */
fun versionedTitle(title: String?, version: String?): String? {
    val base = title ?: return null
    val suffix = version?.trim().orEmpty()
    if (suffix.isEmpty()) return base
    if (base.contains(suffix, ignoreCase = true)) return base
    return "$base $suffix"
}

/**
 * Every artist a track credits, from whichever of the five shapes the answer used.
 *
 * Sonora's `wire::artists_of` reads the same five, in the same order, for the same reason:
 * the gateway lists `ARTISTS`, a full public record lists `contributors`, a `song.getData`
 * answer lists names only under `SNG_CONTRIBUTORS.main_artist`, a public track may carry a
 * single `artist` object, and some listings carry nothing but a flat `ART_NAME`.
 *
 * Reading only `ARTISTS` - which is what this app did, with a one-deep fallback to the track's
 * own object - leaves a public-API track or a `song.getData` answer with no artist at all, and
 * the row renders a blank line where the name should be.
 */
fun artistsOf(json: JsonObject): List<Artist> {
    // 1 and 2: a list of objects carrying ids, whatever it is called.
    for (key in listOf("ARTISTS", "contributors")) {
        val listed = json.objects(key).mapNotNull { entry ->
            val name = entry.optString("ART_NAME") ?: entry.optString("name")
            if (name.isNullOrBlank()) return@mapNotNull null
            Artist(
                id = (entry.optString("ART_ID") ?: entry.optString("id"))?.takeIf { it.isNotBlank() },
                name = decodeEntities(name),
            )
        }
        if (listed.isNotEmpty()) return listed
    }

    // 3: names only, from the contributors of a song.getData record. Several names cannot be
    // attributed to one id, so an id is attached only when there is exactly one name.
    val names = (json.optArray("SNG_CONTRIBUTORS", "main_artist")
        ?: json.optArray("SNG_CONTRIBUTORS", "mainartist"))
        .texts()
        .filter { it.isNotBlank() }
    if (names.isNotEmpty()) {
        val singleId = json.optString("ART_ID")?.takeIf { it.isNotBlank() }
        return names.map { name ->
            Artist(
                id = singleId.takeIf { names.size == 1 },
                name = decodeEntities(name),
            )
        }
    }

    // 4: one artist as an object.
    json.optObject("artist")?.let { single ->
        val name = single.optString("name") ?: single.optString("ART_NAME")
        if (!name.isNullOrBlank()) {
            return listOf(
                Artist(
                    id = (single.optString("id") ?: single.optString("ART_ID"))?.takeIf { it.isNotBlank() },
                    name = decodeEntities(name),
                ),
            )
        }
    }

    // 5: a bare name on the record itself.
    val flat = json.firstText("ART_NAME", "artist_name")
    if (flat != null) {
        return listOf(Artist(id = json.optString("ART_ID")?.takeIf { it.isNotBlank() }, name = flat))
    }
    return emptyList()
}
