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
