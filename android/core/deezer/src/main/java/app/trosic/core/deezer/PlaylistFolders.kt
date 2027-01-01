package app.trosic.core.deezer

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File

/**
 * One local playlist folder: a named group of playlists, itself optionally inside another
 * folder. Deezer has no server-side folders - Sonora's Deezer client implements no outline
 * at all, which is the trait default (`crates/logic/src/outline.rs` models the ones other
 * providers list, and Sonora's own study in `docs/sonora/library.md` calls this Phase D) - so
 * on Trosic a folder is local grouping state: filenames on this device, keyed by the playlist
 * ids the account already lists. Nothing here ever reaches the gateway, which is also why
 * the outline survives a sign-out (like the downloads registry, it organises this device,
 * and a filing for a playlist the signed-in library does not list simply never renders)
 * while account caches do not.
 */
data class PlaylistFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
)

/**
 * How the library's playlists are filed into folders - Sonora's `Outline`, ported as an
 * immutable value: the shelf's playlist list stays flat and every page keeps working off it,
 * while this names the folder each playlist sits in. A playlist the outline does not name
 * (one made after it was read, say) sits at the top level. Every operation returns a new
 * outline, or this one unchanged when the move is a no-op, so the presenter can publish it
 * through a [kotlinx.coroutines.flow.StateFlow] and persist only real changes.
 */
data class PlaylistOutline(
    val folders: Map<String, PlaylistFolder> = emptyMap(),
    /** Top-level folder ids, in display order. */
    val top: List<String> = emptyList(),
    /** Folder id to the subfolder ids directly inside it, in display order. */
    val children: Map<String, List<String>> = emptyMap(),
    /** Playlist id to the folder it is filed in. Absent means the top level. */
    val filed: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = folders.isEmpty()
    val isNotEmpty: Boolean get() = folders.isNotEmpty()

    fun folder(id: String?): PlaylistFolder? = id?.let { folders[it] }

    /** The folder `playlistId` sits in, or null at the top level. */
    fun folderOfPlaylist(playlistId: String): String? = filed[playlistId]

    /** The subfolders directly inside `parentId` (null = the top level), in display order. */
    fun childFolders(parentId: String?): List<PlaylistFolder> =
        (if (parentId == null) top else children[parentId].orEmpty()).mapNotNull { folders[it] }

    /** Every folder: top-level ones first, each followed by the folders inside it. */
    fun orderedFolders(): List<PlaylistFolder> {
        val found = mutableListOf<PlaylistFolder>()
        val seen = mutableSetOf<String>()
        val waiting = top.asReversed().toMutableList()
        while (waiting.isNotEmpty()) {
            val id = waiting.removeAt(waiting.lastIndex)
            if (!seen.add(id)) continue
            val folder = folders[id] ?: continue
            found += folder
            waiting += children[id].orEmpty().asReversed()
        }
        return found
    }

    /** The folders leading to `folderId`, outermost first and the folder itself last. */
    fun path(folderId: String): List<PlaylistFolder> {
        val path = mutableListOf<PlaylistFolder>()
        val seen = mutableSetOf<String>()
        var step = folders[folderId]
        while (step != null && seen.add(step.id)) {
            path += step
            step = step.parentId?.let { folders[it] }
        }
        return path.asReversed()
    }

    /** Whether `ancestorId` is `folderId` or holds it, however deep - a folder moved there would sit inside itself. */
    fun holds(ancestorId: String, folderId: String): Boolean =
        path(folderId).any { it.id == ancestorId }

    /** Every folder id in `folderId`'s subtree, the folder itself included, however deep. */
    fun subtreeFolderIds(folderId: String): Set<String> {
        val result = linkedSetOf<String>()
        val waiting = mutableListOf(folderId)
        while (waiting.isNotEmpty()) {
            val current = waiting.removeAt(waiting.lastIndex)
            if (!result.add(current)) continue
            waiting += children[current].orEmpty()
        }
        return result
    }

    /** Every playlist filed anywhere inside `folderId`'s subtree, however deep. */
    fun playlistIdsIn(folderId: String): Set<String> {
        val byFolder = filed.entries.groupBy({ it.value }, { it.key })
        val result = mutableSetOf<String>()
        for (id in subtreeFolderIds(folderId)) {
            result += byFolder[id].orEmpty()
        }
        return result
    }

    /** Adds an empty folder at the end of `parentId` (an unknown parent files it at the top level). */
    fun addFolder(id: String, name: String, parentId: String?): PlaylistOutline {
        if (id.isEmpty() || folders.containsKey(id)) return this
        val parent = parentId?.takeIf { folders.containsKey(it) }
        val folder = PlaylistFolder(id, name, parent)
        val withFolder = folders + (id to folder)
        return if (parent == null) {
            copy(folders = withFolder, top = top + id)
        } else {
            copy(folders = withFolder, children = children + (parent to (children[parent].orEmpty() + id)))
        }
    }

    fun renameFolder(id: String, name: String): PlaylistOutline {
        val current = folders[id] ?: return this
        if (current.name == name) return this
        return copy(folders = folders + (id to current.copy(name = name)))
    }

    /**
     * Files `playlistId` in `folderId` (null = the top level). Moving into a folder the
     * outline does not know is ignored: a listing that no longer has the folder holds the
     * truth, and there is nowhere honest to file it instead.
     */
    fun placePlaylist(playlistId: String, folderId: String?): PlaylistOutline {
        if (folderId != null && !folders.containsKey(folderId)) return this
        if (filed[playlistId] == folderId) return this
        return if (folderId == null) copy(filed = filed - playlistId)
        else copy(filed = filed + (playlistId to folderId))
    }

    /**
     * Moves a folder to the end of `parentId` (null = the top level). A move into the folder
     * itself or one inside it is ignored, as is a move into a folder the outline does not
     * know; moving to the parent it already sits in changes nothing.
     */
    fun placeFolder(folderId: String, parentId: String?): PlaylistOutline {
        val folder = folders[folderId] ?: return this
        if (parentId != null && !folders.containsKey(parentId)) return this
        if (parentId != null && holds(folderId, parentId)) return this
        if (folder.parentId == parentId) return this
        val detached = detachFolder(folderId)
        return detached.attachFolder(folderId, parentId)
    }

    private fun detachFolder(folderId: String): PlaylistOutline {
        val folder = folders[folderId] ?: return this
        val withFolder = folders + (folderId to folder.copy(parentId = null))
        val parentId = folder.parentId
        return if (parentId == null) {
            copy(folders = withFolder, top = top - folderId)
        } else {
            copy(folders = withFolder, children = children + (parentId to (children[parentId].orEmpty() - folderId)))
        }
    }

    private fun attachFolder(folderId: String, parentId: String?): PlaylistOutline {
        val folder = folders[folderId] ?: return this
        val withFolder = folders + (folderId to folder.copy(parentId = parentId))
        return if (parentId == null) {
            copy(folders = withFolder, top = top + folderId)
        } else {
            copy(folders = withFolder, children = children + (parentId to (children[parentId].orEmpty() + folderId)))
        }
    }

    /**
     * Takes the folder out and moves what it held to the end of the folder around it, the way
     * deleting a folder leaves its playlists in the library rather than deleting them with it.
     */
    fun dissolveFolder(folderId: String): PlaylistOutline {
        val folder = folders[folderId] ?: return this
        val parentId = folder.parentId
        val movedFiled = mutableMapOf<String, String>()
        for ((playlistId, holder) in filed) {
            val target = if (holder == folderId) parentId else holder
            if (target != null) movedFiled[playlistId] = target
        }
        var next = copy(folders = folders - folderId, filed = movedFiled, children = children - folderId)
        next = if (parentId == null) {
            next.copy(top = next.top - folderId)
        } else {
            next.copy(children = next.children + (parentId to (next.children[parentId].orEmpty() - folderId)))
        }
        for (childId in children[folderId].orEmpty()) {
            val child = next.folders[childId] ?: continue
            next = next.copy(folders = next.folders + (childId to child.copy(parentId = parentId)))
            next = if (parentId == null) {
                next.copy(top = next.top + childId)
            } else {
                next.copy(children = next.children + (parentId to (next.children[parentId].orEmpty() + childId)))
            }
        }
        return next
    }

    /** Takes a playlist that left the library out of the folder it sat in. */
    fun forgetPlaylist(playlistId: String): PlaylistOutline =
        if (filed.containsKey(playlistId)) copy(filed = filed - playlistId) else this

    /**
     * Drops filings for playlists the library no longer lists - removed on another client,
     * say - so the file does not grow filings for playlists that will never render again.
     * Only ever called with a list the gateway just answered with: a refused load must not
     * prune against whatever happened to be on screen.
     */
    fun pruneMissing(playlistIds: Set<String>): PlaylistOutline {
        val kept = filed.filterKeys { it in playlistIds }
        return if (kept.size == filed.size) this else copy(filed = kept)
    }

    fun toJson(): JsonObject {
        val foldersArray = JsonArray()
        for (folder in folders.values) {
            foldersArray.add(JsonObject().apply {
                addProperty("id", folder.id)
                addProperty("name", folder.name)
                if (folder.parentId != null) addProperty("parent", folder.parentId)
            })
        }
        val topArray = JsonArray().apply { top.forEach { add(it) } }
        val childrenObject = JsonObject()
        for ((parent, ids) in children) {
            childrenObject.add(parent, JsonArray().apply { ids.forEach { add(it) } })
        }
        val filedObject = JsonObject()
        for ((playlistId, holder) in filed) {
            filedObject.addProperty(playlistId, holder)
        }
        return JsonObject().apply {
            add("folders", foldersArray)
            add("top", topArray)
            add("children", childrenObject)
            add("filed", filedObject)
        }
    }

    companion object {
        val EMPTY = PlaylistOutline()

        /**
         * Reads the outline back, tolerating what a hand-edited or half-written file can
         * hold: folders are kept first-wins, a parent that is missing (or the folder
         * itself) reads as the top level, stored order lists are filtered to folders that
         * exist and belong where the list claims, and anything unlisted is appended in
         * folder order - so a partially damaged file degrades to a flatter outline rather
         * than an empty one, and can never describe a folder inside itself.
         */
        fun fromJson(root: JsonObject?): PlaylistOutline {
            if (root == null) return EMPTY
            val parsed = LinkedHashMap<String, PlaylistFolder>()
            for (element in root.objects("folders")) {
                val id = element.optString("id")?.takeIf { it.isNotEmpty() } ?: continue
                val name = element.optString("name") ?: continue
                if (parsed.containsKey(id)) continue
                parsed[id] = PlaylistFolder(id, name, element.optString("parent"))
            }
            if (parsed.isEmpty()) return EMPTY
            val folders = parsed.mapValues { (id, folder) ->
                val parent = folder.parentId?.takeIf { it != id && parsed.containsKey(it) }
                if (parent == folder.parentId) folder else folder.copy(parentId = parent)
            }
            fun sanitizedList(stored: List<String>, belongs: (PlaylistFolder) -> Boolean): List<String> {
                val listed = stored.filter { id -> folders[id]?.let(belongs) == true }.distinct()
                val unlisted = folders.values.filter { belongs(it) && it.id !in listed }.map { it.id }
                return listed + unlisted
            }
            val top = sanitizedList(root.strings("top")) { it.parentId == null }
            val childrenObject = root.optObject("children")
            val children = folders.keys.associateWith { parentId ->
                sanitizedList(childrenObject?.strings(parentId).orEmpty()) { it.parentId == parentId }
            }.filterValues { it.isNotEmpty() }
            val filed = mutableMapOf<String, String>()
            val filedObject = root.optObject("filed")
            if (filedObject != null) {
                for (playlistId in filedObject.keySet()) {
                    val holder = filedObject.optString(playlistId)?.takeIf { folders.containsKey(it) } ?: continue
                    filed[playlistId] = holder
                }
            }
            return PlaylistOutline(folders = folders, top = top, children = children, filed = filed)
        }
    }
}

/**
 * The outline's file: one small JSON document, written whole and atomically (see
 * [AtomicFile]) so a kill mid-write leaves the old outline or the new one, never half of
 * either. Lives in filesDir rather than the metadata cache's cacheDir: cache clears must
 * not unfile the user's library, and the snapshot writer rewrites its own file freely.
 */
class PlaylistFolderStore(private val file: File) {
    private val lock = Any()

    fun load(): PlaylistOutline = synchronized(lock) {
        if (!file.exists()) return PlaylistOutline.EMPTY
        val root = runCatching { file.readText().parseJson() as? JsonObject }.getOrNull()
        PlaylistOutline.fromJson(root)
    }

    fun save(outline: PlaylistOutline) {
        synchronized(lock) {
            runCatching { AtomicFile.write(file, outline.toJson().toString()) }
        }
    }
}
