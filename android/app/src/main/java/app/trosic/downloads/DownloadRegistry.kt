package app.trosic.downloads

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import app.trosic.core.deezer.AtomicFile
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The on-disk memory of finished downloads: which tracks live as plain files in the public
 * Music folder, and where. The files themselves are the listener's property (any player can
 * open them); this registry is what lets Trosic recognise its own downloads, show them in the
 * downloads screen, and prefer the local file when the track is tapped.
 *
 * One JSON document in the app's files directory, written through [AtomicFile] on every
 * change. A corrupt or missing document reads as "no downloads yet" rather than a crash -
 * worst case the files are still sitting in `Music/Trosic` for the listener to keep.
 */
internal object DownloadRegistry {

    private const val FILE_NAME = "downloads.json"

    private val gson = Gson()
    private val lock = Any()

    @Volatile
    private var loaded = false
    private var file: File? = null

    private val _entries = MutableStateFlow<List<DownloadedTrack>>(emptyList())

    /** Every finished download, newest last. */
    val entries: StateFlow<List<DownloadedTrack>> = _entries.asStateFlow()

    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Both spellings of a downloaded track: the id the UI asked for and the id Deezer actually
     * served, which differ exactly when the served stream was a FALLBACK record. Keying menus
     * on the requested id alone would miss every fallback download.
     */
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()

    /** Loads the registry once. Safe to call repeatedly, from any thread. */
    fun init(context: Context) {
        synchronized(lock) {
            if (loaded) return
            file = File(context.applicationContext.filesDir, FILE_NAME)
            val parsed = runCatching {
                val registryFile = file
                if (registryFile != null && registryFile.exists()) {
                    parseEntries(registryFile.readText())
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
            publishLocked(parsed)
            loaded = true
        }
    }

    /** The entry for [trackId] under either spelling of the id, or null when not downloaded. */
    fun entryFor(trackId: String?): DownloadedTrack? {
        if (trackId.isNullOrBlank() || !loaded) return null
        return _entries.value.firstOrNull {
            it.trackId == trackId || it.effectiveTrackId == trackId
        }
    }

    /** Local audio [Uri] for [trackId], or null when the track is not a finished download. */
    fun localUriFor(trackId: String?): Uri? {
        val uriString = entryFor(trackId)?.uriString ?: return null
        return runCatching { uriString.toUri() }.getOrNull()
    }

    /** Records [entry] as downloaded, replacing any earlier entry for the same requested id. */
    fun put(entry: DownloadedTrack) {
        synchronized(lock) {
            if (!loaded) return
            val next = _entries.value.filter { it.trackId != entry.trackId } + entry
            publishLocked(next)
            saveLocked(next)
        }
    }

    /** Forgets the download filed under [trackId]. Deleting the file itself is the caller's job. */
    fun remove(trackId: String) {
        synchronized(lock) {
            if (!loaded) return
            val next = _entries.value.filter {
                it.trackId != trackId && it.effectiveTrackId != trackId
            }
            if (next.size == _entries.value.size) return
            publishLocked(next)
            saveLocked(next)
        }
    }

    private fun publishLocked(list: List<DownloadedTrack>) {
        _entries.value = list
        _downloadedIds.value = list.flatMapTo(mutableSetOf()) {
            listOf(it.trackId, it.effectiveTrackId)
        }
    }

    private fun saveLocked(list: List<DownloadedTrack>) {
        val registryFile = file ?: return
        runCatching { AtomicFile.write(registryFile, serializeEntries(list)) }
    }

    internal fun serializeEntries(entries: List<DownloadedTrack>): String =
        gson.toJson(entries)

    internal fun parseEntries(json: String?): List<DownloadedTrack> {
        if (json.isNullOrBlank()) return emptyList()
        val type = object : TypeToken<List<DownloadedTrack>>() {}.type
        return runCatching { gson.fromJson<List<DownloadedTrack>>(json, type) }
            .getOrNull()
            .orEmpty()
    }
}
