package app.trosic.ui

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/** Player-only preferences stay separate from the full-screen lyrics appearance settings. */
internal data class PlayerPagePreferences(
    val highContrast: Boolean = false,
    val staticBackground: Boolean = false,
    /** Track id to persistent content:// / https:// artwork override; empty string hides art. */
    val artworkOverrides: Map<String, String> = emptyMap(),
) {
    fun artworkFor(trackId: String, original: String?): String? = when (val override = artworkOverrides[trackId]) {
        null -> original
        "" -> null
        else -> override
    }
}

internal class PlayerPageStore(context: Context) {
    private val prefs = context.getSharedPreferences("trosic.player.page", Context.MODE_PRIVATE)

    fun read(): PlayerPagePreferences {
        val artworkJson = runCatching { JSONObject(prefs.getString(KEY_ARTWORK, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val artwork = buildMap {
            val keys = artworkJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                artworkJson.optString(key).takeIf { it.isNotBlank() || artworkJson.has(key) }?.let { put(key, it) }
            }
        }
        return PlayerPagePreferences(
            highContrast = prefs.getBoolean(KEY_HIGH_CONTRAST, false),
            staticBackground = prefs.getBoolean(KEY_STATIC_BACKGROUND, false),
            artworkOverrides = artwork,
        )
    }

    fun write(value: PlayerPagePreferences) {
        val artwork = JSONObject().apply { value.artworkOverrides.forEach { (id, uri) -> put(id, uri) } }
        prefs.edit {
            putBoolean(KEY_HIGH_CONTRAST, value.highContrast)
            putBoolean(KEY_STATIC_BACKGROUND, value.staticBackground)
            putString(KEY_ARTWORK, artwork.toString())
        }
    }

    companion object {
        private const val KEY_HIGH_CONTRAST = "player_high_contrast"
        private const val KEY_STATIC_BACKGROUND = "player_static_background"
        private const val KEY_ARTWORK = "player_artwork_overrides"
    }
}

/** Safely apply a seek delta without overflowing at Long boundaries. */
internal fun seekTargetAfter(positionMs: Long, durationMs: Long, deltaMs: Long): Long {
    if (durationMs <= 0L) return 0L
    val position = positionMs.coerceIn(0L, durationMs)
    return when {
        deltaMs > 0L -> {
            val remaining = durationMs - position
            if (deltaMs >= remaining) durationMs else position + deltaMs
        }
        deltaMs < 0L -> {
            val distance = if (deltaMs == Long.MIN_VALUE) Long.MAX_VALUE else -deltaMs
            if (position <= distance) 0L else position - distance
        }
        else -> position
    }
}
