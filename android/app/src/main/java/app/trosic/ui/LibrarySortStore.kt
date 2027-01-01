package app.trosic.ui

import android.content.Context
import androidx.core.content.edit

/**
 * The Library's sort cycle position, remembered per section (Phase D of the Sonora study,
 * `docs/sonora/library.md`): Sonora keeps each section's view mode in settings, and coming
 * back to Albums to find them re-sorted A–Z because Playlists was cycled last visit is the
 * small daily friction this removes. The default stays A–Z - the Step 5 choice - and only
 * the position persists, never a different vocabulary: an unknown stored value reads as
 * the default rather than sorting by a label nothing recognises.
 *
 * Player-page preferences stay in their own file (`trosic.player.page`); these get the
 * same treatment under `trosic.library`, one key per section.
 */
internal class LibrarySortStore(context: Context) {
    private val prefs = context.getSharedPreferences("trosic.library", Context.MODE_PRIVATE)

    fun sortFor(section: String): String =
        prefs.getString("sort_$section", DEFAULT)?.takeIf { it in SORTS } ?: DEFAULT

    fun save(section: String, sort: String) {
        if (sort !in SORTS) return
        prefs.edit { putString("sort_$section", sort) }
    }

    companion object {
        val SORTS = listOf("A–Z", "Z–A", "Recently added")
        const val DEFAULT = "A–Z"
        val SECTIONS = listOf("Albums", "Artists", "Playlists")
    }
}
