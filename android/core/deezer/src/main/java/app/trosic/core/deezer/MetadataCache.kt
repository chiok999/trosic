package app.trosic.core.deezer

import app.trosic.core.deezer.AtomicFile
import app.trosic.core.deezer.optArray
import app.trosic.core.deezer.optBoolean
import app.trosic.core.deezer.optInt
import app.trosic.core.deezer.optLong
import app.trosic.core.deezer.optObject
import app.trosic.core.deezer.optString
import app.trosic.core.deezer.parseJson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File

/** How long a cached snapshot is trusted before it is treated as stale: 3 days. */
internal const val METADATA_CACHE_MAX_AGE_MS: Long = 3L * 24 * 60 * 60 * 1000L

/** File name for the metadata snapshot, kept in cacheDir so the OS may reclaim it under pressure. */
public const val METADATA_CACHE_FILE_NAME = "metadata.json"


/** A snapshot narrow enough to render a screen from before the network answers. */
public data class MetadataSnapshot(
    /** Cached home sections, enough to draw the feed without a request. */
    public val homeSections: List<CachedHomeSection> = emptyList(),
    /** Cached library lists, enough to draw the Library tab without a request. */
    public val libraryTracks: List<CachedTrack> = emptyList(),
    public val libraryAlbums: List<CachedAlbum> = emptyList(),
    public val libraryArtists: List<CachedArtist> = emptyList(),
    public val libraryPlaylists: List<CachedPlaylist> = emptyList(),
    /** Favourite track IDs, enough to show the Favourites tab and liked state. */
    public val favouriteIds: List<String> = emptyList(),
    /** When the snapshot was written. Older than [METADATA_CACHE_MAX_AGE_MS] is stale. */
    public val savedAt: Long = 0L,
    /**
     * When each library section ("tracks" / "albums" / "artists" / "playlists") was last kept
     * whole. Sonora's snapshot discipline (`archive/snapshot.rs`): a section's stamp moves only
     * when that section loaded successfully, and sections never expire by age - a primed section
     * is shed only when its own fresh rows arrive. The home block keeps using [savedAt]/[isStale].
     */
    public val librarySavedAt: Map<String, Long> = emptyMap(),
) {
    public val isStale: Boolean get() = System.currentTimeMillis() - savedAt > METADATA_CACHE_MAX_AGE_MS
}

/** One home section, reduced to what the screen needs to draw instantly. */
public data class CachedHomeSection(
    public val title: String,
    public val layout: String,
    public val pagePath: String?,
    public val items: List<CachedHomeItem> = emptyList(),
) {
    /** Rebuilds a [HomePageSection] from the cached values, good enough for instant display. */
    public fun toHomePageSection(): HomePageSection {
        return HomePageSection(
            title = title.takeIf { it.isNotBlank() } ?: "",
            layout = when (layout) {
                "grid" -> HomePageSectionLayout.GRID
                "horizontal-grid" -> HomePageSectionLayout.HORIZONTAL_GRID
                "large-card" -> HomePageSectionLayout.LARGE_CARD
                "item-highlight" -> HomePageSectionLayout.HIGHLIGHT
                else -> HomePageSectionLayout.ROW
            },
            subtitle = null,
            pagePath = pagePath,
            hasMore = false,
            items = items.map { it.toHomePageItem() },
            filterable = false,
        )
    }
}

/** One home-feed item, reduced to title, image and route. */
public data class CachedHomeItem(
    public val type: String,
    public val id: String?,
    public val title: String?,
    public val subtitle: String?,
    public val imageUrl: String?,
    public val target: String?,
    public val isOpenable: Boolean = false,
) {
    /** Rebuilds a [HomePageItem] from the cached values. Typed fields are set only where the
     * cache holds an id, which is enough for `isOpenable` to reflect whether the card can route. */
    public fun toHomePageItem(): HomePageItem {
        val itemType = when (type.uppercase()) {
            "ALBUM" -> HomePageItemType.ALBUM
            "ARTIST" -> HomePageItemType.ARTIST
            "PLAYLIST" -> HomePageItemType.PLAYLIST
            "TRACK" -> HomePageItemType.TRACK
            "SHOW" -> HomePageItemType.SHOW
            "CHANNEL" -> HomePageItemType.CHANNEL
            "FLOW" -> HomePageItemType.FLOW
            "SMARTTRACKLIST" -> HomePageItemType.SMARTTRACKLIST
            "RADIO" -> HomePageItemType.RADIO
            "USER" -> HomePageItemType.USER
            "VIDEO_LINK" -> HomePageItemType.VIDEO_LINK
            else -> HomePageItemType.OTHER
        }
        return HomePageItem(
            type = itemType,
            album = when { itemType == HomePageItemType.ALBUM -> Album(id = id); else -> null },
            artist = when { itemType == HomePageItemType.ARTIST -> Artist(id = id); else -> null },
            playlist = when { itemType == HomePageItemType.PLAYLIST -> Playlist(id = id); else -> null },
            track = when { itemType == HomePageItemType.TRACK -> Track(id = id); else -> null },
            show = when { itemType == HomePageItemType.SHOW -> Show(id = id); else -> null },
            channel = when { itemType == HomePageItemType.CHANNEL -> DeezerChannel(target = target); else -> null },
            rawTitle = title,
            rawSubtitle = subtitle,
            rawImageUrl = imageUrl,
            rawType = type,
            target = target,
        )
    }
}

/** One library track, enough for a row without a network round trip. */
public data class CachedTrack(
    public val id: String?,
    public val title: String?,
    public val artist: String?,
    public val imageUrl: String?,
    public val durationSeconds: Int?,
) {
    /** Rebuilds a minimal [Track] from the cached values, good enough for a library row. */
    public fun toTrack(): Track {
        return Track(
            id = id,
            title = title,
            artists = artist?.let { listOf(Artist(name = artist)) } ?: emptyList(),
            albumArt = imageUrl?.let { ImageDetails(fullUrl = imageUrl) },
            durationSeconds = durationSeconds,
        )
    }
}

/** One library album. */
public data class CachedAlbum(
    public val id: String?,
    public val title: String?,
    public val artist: String?,
    public val imageUrl: String?,
    public val fans: Int?,
    public val favoriteDate: String? = null,
) {
    /** Rebuilds a minimal [Album] from the cached values. */
    public fun toAlbum(): Album {
        return Album(
            id = id,
            title = title,
            artists = artist?.let { listOf(Artist(name = artist)) } ?: emptyList(),
            art = imageUrl?.let { ImageDetails(fullUrl = imageUrl) },
            fans = fans,
            favoriteDate = favoriteDate,
        )
    }
}

/** One library artist. */
public data class CachedArtist(
    public val id: String?,
    public val name: String?,
    public val imageUrl: String?,
    public val fans: Int?,
    public val favoriteDate: String? = null,
) {
    /** Rebuilds a minimal [Artist] from the cached values. */
    public fun toArtist(): Artist {
        return Artist(
            id = id,
            name = name,
            picture = imageUrl?.let { ImageDetails(fullUrl = imageUrl) },
            fans = fans,
            favoriteDate = favoriteDate,
        )
    }
}

/** One library playlist. */
public data class CachedPlaylist(
    public val id: String?,
    public val title: String?,
    public val imageUrl: String?,
    public val trackCount: Int?,
    public val favoriteDate: String? = null,
) {
    /** Rebuilds a minimal [Playlist] from the cached values. */
    public fun toPlaylist(): Playlist {
        return Playlist(
            id = id,
            title = title,
            image = imageUrl?.let { ImageDetails(fullUrl = imageUrl) },
            trackCount = trackCount,
            favoriteDate = favoriteDate,
        )
    }
}

/**
 * File-backed metadata cache.
 *
 * One JSON document in `cacheDir/metadata.json`, written through [AtomicFile] so a torn write
 * never leaves a corrupt snapshot on disk. The whole snapshot is one file because the screens
 * that need it (home, library, favourites) are all loaded together at launch and the document
 * stays small - a few hundred KB at most, nowhere near the 200 MB budget.
 *
 * Reads and writes happen on the caller's dispatcher; this class is free of Android types so
 * it can be unit-tested on the JVM like [QueueStore] and [SettingsStore].
 */
public class MetadataCache(private val file: File) {

    private val lock = Any()

    /** The last snapshot read from disk, or null when there is none. */
    public fun load(): MetadataSnapshot? = synchronized(lock) {
        // The whole read is guarded, not just the file read. `readSnapshot` is what turns the
        // JSON into objects, and it is the half that meets data written by an *older* build -
        // the one file on disk a version bump cannot re-generate. A throw there used to escape
        // into the caller's coroutine and take the process with it, which is a crash a user can
        // only escape by clearing app storage.
        runCatching {
            val root = if (!file.exists()) null else file.readText().parseJson() as? JsonObject
            root?.let(::readSnapshot)
        }.getOrNull()
    }

    /** Replaces the on-disk snapshot with [snapshot]. */
    public fun save(snapshot: MetadataSnapshot) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            AtomicFile.write(file, writeSnapshot(snapshot).toString())
        }
    }

    /**
     * Replaces the snapshot with [transform] applied to the current one, under the same lock,
     * so two features saving different parts (home, library) cannot clobber each other with a
     * stale whole-file write. An unreadable current snapshot transforms from null.
     */
    public fun update(transform: (MetadataSnapshot?) -> MetadataSnapshot) = synchronized(lock) {
        runCatching {
            val root = if (!file.exists()) null else file.readText().parseJson() as? JsonObject
            val current = runCatching { root?.let(::readSnapshot) }.getOrNull()
            file.parentFile?.mkdirs()
            AtomicFile.write(file, writeSnapshot(transform(current)).toString())
        }
    }

    /** The size of the cache file in bytes, or 0 when there is none. */
    public fun sizeBytes(): Long = synchronized(lock) {
        if (file.exists()) file.length() else 0L
    }

    /** Deletes the cache file. Returns true when something was removed. */
    public fun clear(): Boolean = synchronized(lock) {
        if (file.exists() && file.delete()) true else false
    }

    // ------------------------------------------------------------------ serialization

    private fun readSnapshot(root: JsonObject): MetadataSnapshot {
        // A snapshot with no home block still carries library and favourites worth reading:
        // returning an empty snapshot here used to throw that data away unread.
        val sectionsArray = root.optObject("home")?.optArray("sections")
        val homeSections = mutableListOf<CachedHomeSection>()
        for (element in sectionsArray ?: JsonArray()) {
            val section = element as? JsonObject ?: continue
            val itemsArray = section.optArray("items") ?: JsonArray()
            val cachedItems = mutableListOf<CachedHomeItem>()
            for (itemElement in itemsArray) {
                val item = itemElement as? JsonObject ?: continue
                cachedItems += CachedHomeItem(
                    type = optString(item, "t") ?: "",
                    id = optString(item, "i")?.takeIf { it.isNotEmpty() },
                    title = optString(item, "ti")?.takeIf { it.isNotEmpty() },
                    subtitle = optString(item, "su")?.takeIf { it.isNotEmpty() },
                    imageUrl = optString(item, "im")?.takeIf { it.isNotEmpty() },
                    target = optString(item, "ta")?.takeIf { it.isNotEmpty() },
                    isOpenable = optBoolean(item, "o") ?: false,
                )
            }
            homeSections += CachedHomeSection(
                title = optString(section, "ti") ?: "",
                layout = optString(section, "l") ?: "row",
                pagePath = optString(section, "pa")?.takeIf { it.isNotEmpty() },
                items = cachedItems,
            )
        }

        val library = root.optObject("library")
        val libraryTracks = library?.optArray("tracks")?.let { readTracks(it) } ?: emptyList()
        val libraryAlbums = library?.optArray("albums")?.let { readAlbums(it) } ?: emptyList()
        val libraryArtists = library?.optArray("artists")?.let { readArtists(it) } ?: emptyList()
        val libraryPlaylists = library?.optArray("playlists")?.let { readPlaylists(it) } ?: emptyList()

        val favourites = root.optArray("fav").texts()

        val savedAt = optLong(root, "savedAt") ?: 0L

        val libraryAt = mutableMapOf<String, Long>()
        library?.optObject("at")?.let { at ->
            for (key in listOf("tracks", "albums", "artists", "playlists")) {
                optLong(at, key)?.let { libraryAt[key] = it }
            }
        }

        return MetadataSnapshot(
            homeSections = homeSections,
            libraryTracks = libraryTracks,
            libraryAlbums = libraryAlbums,
            libraryArtists = libraryArtists,
            libraryPlaylists = libraryPlaylists,
            favouriteIds = favourites,
            savedAt = savedAt,
            librarySavedAt = libraryAt,
        )
    }

    private fun readTracks(arr: JsonArray): List<CachedTrack> =
        arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            CachedTrack(
                id = optString(obj, "i")?.takeIf { it.isNotEmpty() },
                title = optString(obj, "ti")?.takeIf { it.isNotEmpty() },
                artist = optString(obj, "ar")?.takeIf { it.isNotEmpty() },
                imageUrl = optString(obj, "im")?.takeIf { it.isNotEmpty() },
                durationSeconds = optInt(obj, "du")?.takeIf { it > 0 },
            )
        }

    private fun readAlbums(arr: JsonArray): List<CachedAlbum> =
        arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            CachedAlbum(
                id = optString(obj, "i")?.takeIf { it.isNotEmpty() },
                title = optString(obj, "ti")?.takeIf { it.isNotEmpty() },
                artist = optString(obj, "ar")?.takeIf { it.isNotEmpty() },
                imageUrl = optString(obj, "im")?.takeIf { it.isNotEmpty() },
                fans = optInt(obj, "fa")?.takeIf { it > 0 },
                favoriteDate = optString(obj, "fd")?.takeIf { it.isNotEmpty() },
            )
        }

    private fun readArtists(arr: JsonArray): List<CachedArtist> =
        arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            CachedArtist(
                id = optString(obj, "i")?.takeIf { it.isNotEmpty() },
                name = optString(obj, "ti")?.takeIf { it.isNotEmpty() },
                imageUrl = optString(obj, "im")?.takeIf { it.isNotEmpty() },
                fans = optInt(obj, "fa")?.takeIf { it > 0 },
                favoriteDate = optString(obj, "fd")?.takeIf { it.isNotEmpty() },
            )
        }

    private fun readPlaylists(arr: JsonArray): List<CachedPlaylist> =
        arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            CachedPlaylist(
                id = optString(obj, "i")?.takeIf { it.isNotEmpty() },
                title = optString(obj, "ti")?.takeIf { it.isNotEmpty() },
                imageUrl = optString(obj, "im")?.takeIf { it.isNotEmpty() },
                trackCount = optInt(obj, "tc")?.takeIf { it > 0 },
                favoriteDate = optString(obj, "fd")?.takeIf { it.isNotEmpty() },
            )
        }

    private fun writeSnapshot(snapshot: MetadataSnapshot): JsonObject {
        val root = JsonObject()

        val home = JsonObject()
        val sections = JsonArray()
        for (section in snapshot.homeSections) {
            val s = JsonObject()
            s.addProperty("ti", section.title)
            s.addProperty("l", section.layout)
            section.pagePath?.let { s.addProperty("pa", it) }
            val items = JsonArray()
            for (item in section.items) {
                val it = JsonObject()
                it.addProperty("t", item.type)
                item.id?.let { id -> it.addProperty("i", id) }
                item.title?.let { title -> it.addProperty("ti", title) }
                item.subtitle?.let { subtitle -> it.addProperty("su", subtitle) }
                item.imageUrl?.let { imageUrl -> it.addProperty("im", imageUrl) }
                item.target?.let { target -> it.addProperty("ta", target) }
                it.addProperty("o", item.isOpenable)
                items.add(it)
            }
            s.add("items", items)
            sections.add(s)
        }
        home.add("sections", sections)
        root.add("home", home)

        val library = JsonObject()
        library.add("tracks", writeTracks(snapshot.libraryTracks))
        library.add("albums", writeAlbums(snapshot.libraryAlbums))
        library.add("artists", writeArtists(snapshot.libraryArtists))
        library.add("playlists", writePlaylists(snapshot.libraryPlaylists))
        val at = JsonObject()
        for ((key, stamp) in snapshot.librarySavedAt) at.addProperty(key, stamp)
        library.add("at", at)
        root.add("library", library)

        val fav = JsonArray()
        for (id in snapshot.favouriteIds) fav.add(id)
        root.add("fav", fav)

        root.addProperty("savedAt", snapshot.savedAt)
        return root
    }

    private fun writeTracks(tracks: List<CachedTrack>): JsonArray {
        val arr = JsonArray()
        for (t in tracks) {
            val obj = JsonObject()
            t.id?.let { obj.addProperty("i", it) }
            t.title?.let { obj.addProperty("ti", it) }
            t.artist?.let { obj.addProperty("ar", it) }
            t.imageUrl?.let { obj.addProperty("im", it) }
            t.durationSeconds?.let { obj.addProperty("du", it) }
            arr.add(obj)
        }
        return arr
    }

    private fun writeAlbums(albums: List<CachedAlbum>): JsonArray {
        val arr = JsonArray()
        for (a in albums) {
            val obj = JsonObject()
            a.id?.let { obj.addProperty("i", it) }
            a.title?.let { obj.addProperty("ti", it) }
            a.artist?.let { obj.addProperty("ar", it) }
            a.imageUrl?.let { obj.addProperty("im", it) }
            a.fans?.let { obj.addProperty("fa", it) }
            a.favoriteDate?.let { obj.addProperty("fd", it) }
            arr.add(obj)
        }
        return arr
    }

    private fun writeArtists(artists: List<CachedArtist>): JsonArray {
        val arr = JsonArray()
        for (a in artists) {
            val obj = JsonObject()
            a.id?.let { obj.addProperty("i", it) }
            a.name?.let { obj.addProperty("ti", it) }
            a.imageUrl?.let { obj.addProperty("im", it) }
            a.fans?.let { obj.addProperty("fa", it) }
            a.favoriteDate?.let { obj.addProperty("fd", it) }
            arr.add(obj)
        }
        return arr
    }

    private fun writePlaylists(playlists: List<CachedPlaylist>): JsonArray {
        val arr = JsonArray()
        for (p in playlists) {
            val obj = JsonObject()
            p.id?.let { obj.addProperty("i", it) }
            p.title?.let { obj.addProperty("ti", it) }
            p.imageUrl?.let { obj.addProperty("im", it) }
            p.trackCount?.let { obj.addProperty("tc", it) }
            p.favoriteDate?.let { obj.addProperty("fd", it) }
            arr.add(obj)
        }
        return arr
    }

    // Gson helpers used like SettingsFile does: null-safe reads off JsonObject.
    private fun optString(obj: JsonObject, key: String): String? = obj.optString(key)
    private fun optInt(obj: JsonObject, key: String): Int? = obj.optInt(key)
    private fun optLong(obj: JsonObject, key: String): Long? = obj.optLong(key)
    private fun optBoolean(obj: JsonObject, key: String): Boolean? = obj.optBoolean(key)
}
