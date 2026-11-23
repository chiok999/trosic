package app.trosic.core.deezer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * What the native UI needs from wherever the settings live.
 *
 * An interface rather than a file, because the presenter is the part of the native app that
 * can be tested without a device: everything it decides - which screen shows, what an error
 * turns into, when an ARL is worth keeping - is exercised on the JVM against a fake, and the
 * Compose layer above it only renders the result.
 */
interface AppSettings {
    /** The signed-in account, or null. Read from `settings.json`: see [SettingsFile]. */
    val arl: String?
    val locale: DeezerLocale
    fun saveArl(arl: String?)
}

/** Everything a screen of the native app can be showing. */
sealed interface BrowseState {

    /** Before the first answer. Not an error state: it happens on every cold start. */
    data object Loading : BrowseState

    /**
     * No usable ARL. The only state that offers a way to sign in.
     *
     * [error] is why the last attempt failed, so the login screen can say "Deezer rejected
     * that ARL" instead of silently showing an empty form again.
     */
    data class SignedOut(val error: String? = null) : BrowseState

    data class Home(
        val sections: List<HomePageSection>,
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState

    data class Detail(
        val kind: DetailKind,
        val title: String,
        val subtitle: String? = null,
        val image: ImageDetails? = null,
        val tracks: List<Track> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState

    /**
     * A search and its results.
     *
     * [query] is what the search in flight asked for; [results] are the ones on screen, which
     * are not necessarily the same thing. A failed search keeps the results that were already
     * there, for the same reason a failed home page does: the alternative is a screen that
     * empties under the user's fingers.
     */
    data class Search(
        val query: String = "",
        val results: SearchResults = SearchResults(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState

    /** One tab of the library: favourite tracks, or the saved albums, artists and playlists. */
    data class Library(
        val section: LibrarySection,
        val tracks: List<Track> = emptyList(),
        val albums: List<Album> = emptyList(),
        val artists: List<Artist> = emptyList(),
        val playlists: List<Playlist> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState
}

enum class DetailKind { ALBUM, PLAYLIST, ARTIST }

/** The library's tabs. Favourites on top, then the three lists the Flutter UI's tab shows. */
enum class LibrarySection { TRACKS, ALBUMS, ARTISTS, PLAYLISTS }

/**
 * The state machine behind the native screens.
 *
 * It owns no Android type, which is the point: the Compose layer collects [state] and renders
 * it, so the decisions that are easy to get wrong - what a rejected ARL shows, whether a
 * failed home page replaces the screen or annotates it, what `back` returns to - are covered
 * by tests that run in CI instead of by a person tapping a phone.
 *
 * Errors never escape as exceptions. Every network call here is one the user can survive: the
 * state carries the message, the screen shows it, and content that was already on screen stays
 * there.
 */
class BrowsePresenter(
    scope: CoroutineScope,
    private val api: DeezerApi,
    private val settings: AppSettings,
    private val login: DeezerLogin? = null,
    io: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * The scope every call into [api] runs on.
     *
     * The caller's Job is kept, so cancelling the activity still cancels a browse in flight,
     * but the dispatcher is *replaced* rather than inherited. [DeezerApi] blocks - it is
     * `HttpURLConnection` underneath - and on Android a blocking socket read on the main thread
     * is not merely slow, it throws `NetworkOnMainThreadException`.
     *
     * That exception is a `RuntimeException`, so `rawAuthorize`'s catch turned it into `false`,
     * and the login screen reported "Deezer did not accept that ARL" for an ARL that had never
     * been sent. Two device round trips went into hunting the credential because the real
     * answer - the thread - was caught and thrown away. Deriving the dispatcher here instead of
     * trusting the caller is what makes that unrepeatable: there is no scope a caller can pass
     * that puts a socket read on the main thread.
     *
     * `_state` is a `MutableStateFlow`, so writing it from a background thread is safe and the
     * UI still reads it on the main one.
     */
    private val scope: CoroutineScope = CoroutineScope(scope.coroutineContext + io)

    private val _state = MutableStateFlow<BrowseState>(BrowseState.Loading)
    val state: StateFlow<BrowseState> = _state.asStateFlow()

    /**
     * Whether this build can turn an email and password into an ARL.
     *
     * The login screen asks before offering the option, because the exchange needs Deezer
     * client credentials that this build does not ship. Offering a form that can only ever
     * answer "no client id" is worse than not offering it: the user types a password, gets an
     * error about a configuration file, and has no idea whether the fault is theirs. Sonora
     * does not offer a password path for Deezer either - its `SignIn::Secret` is the ARL and
     * nothing else - so this matches the reference rather than falling short of it.
     */
    val canSignInWithPassword: Boolean
        get() = login != null

    /** The home page, kept so `back` from a detail screen does not refetch it. */
    private var home: BrowseState.Home? = null

    /**
     * The screens `back` returns to, most recent last.
     *
     * A stack rather than a single "previous", because search and the library open details too:
     * back from an album found by search has to return to the search, not to the home page.
     * Tab switches clear it - which is what the Flutter UI's bottom bar does as well, popping
     * every route before it changes tab, so a tab is never somewhere you can go back into.
     */
    private val stack = ArrayDeque<BrowseState>()

    /** What each library tab last showed, so switching tabs does not blank the screen. */
    private val libraryCache = mutableMapOf<LibrarySection, BrowseState.Library>()

    /** The last search that finished, so returning to the tab does not refetch it. */
    private var lastSearch: BrowseState.Search? = null

    /**
     * Bumped by every search request.
     *
     * Without it, typing "daft" fires four searches and whichever answers last wins - on a slow
     * network that is often "d", so the results stop matching what is in the box.
     */
    private var searchGeneration = 0

    /** Reads the stored ARL and either lands on the home page or asks for one. */
    fun start() {
        scope.launch {
            // Inside the launch, not before it: `settings.arl` opens and parses a file, and
            // `start` is called from `onCreate` on the main thread.
            val arl = settings.arl
            if (arl.isNullOrEmpty()) {
                _state.value = BrowseState.SignedOut()
                return@launch
            }
            api.arl = arl
            api.locale = settings.locale
            _state.value = BrowseState.Loading
            if (api.authorize()) loadHome() else _state.value = BrowseState.SignedOut(arlRefused())
        }
    }

    /** Signs in with a pasted ARL. Stored only once Deezer has accepted it. */
    fun signInWithArl(arl: String) {
        val parsed = arlFromInput(arl)
        if (parsed == null) {
            // Said here rather than sent to Deezer: a malformed ARL produces the same refusal
            // as an expired one, and only one of those is fixed by pasting it again.
            _state.value = BrowseState.SignedOut(
                "That does not look like an ARL. Paste the value of the arl cookie - a long hex " +
                    "string - or the whole Cookie header.",
            )
            return
        }
        scope.launch { signInNow(parsed) }
    }

    /**
     * Signs in with an email and password, which is a three-hop exchange for an ARL and then
     * the same path as [signInWithArl].
     *
     * Needs the app's Deezer client id and secret; without them the native UI can only accept
     * a pasted ARL, and this says so rather than failing quietly.
     */
    fun signInWithPassword(email: String, password: String) {
        val credentials = login
        if (credentials == null) {
            _state.value = BrowseState.SignedOut(
                "This build has no Deezer client id, so paste an ARL instead.",
            )
            return
        }
        scope.launch {
            _state.value = BrowseState.Loading
            val arl = try {
                credentials.getArlByEmailAndPassword(email.trim(), password)
            } catch (e: DeezerLoginException) {
                _state.value = BrowseState.SignedOut(e.detail?.toString() ?: e.type)
                return@launch
            }
            if (arl == null) {
                _state.value = BrowseState.SignedOut("Deezer did not return an ARL.")
            } else {
                signInNow(arl)
            }
        }
    }

    fun signOut() {
        settings.saveArl(null)
        api.arl = null
        api.clearSession()
        home = null
        stack.clear()
        libraryCache.clear()
        lastSearch = null
        _state.value = BrowseState.SignedOut()
    }

    /** The home tab. Restores the page that is already loaded instead of asking again. */
    fun showHome() {
        stack.clear()
        val cached = home
        if (cached != null) {
            _state.value = cached
        } else {
            scope.launch { loadHome() }
        }
    }

    /** The search tab, with whatever the last search found still on screen. */
    fun showSearch() {
        stack.clear()
        _state.value = lastSearch ?: BrowseState.Search()
    }

    /**
     * Runs a search.
     *
     * An empty query clears the results rather than searching for nothing, which is what the
     * gateway would otherwise do: it answers an empty query with the charts.
     */
    fun search(query: String) {
        val trimmed = query.trim()
        searchGeneration += 1
        if (trimmed.isEmpty()) {
            lastSearch = null
            _state.value = BrowseState.Search()
            return
        }
        val previous = (_state.value as? BrowseState.Search)?.results ?: SearchResults()
        scope.launch {
            val generation = searchGeneration
            _state.value = BrowseState.Search(query = trimmed, results = previous, busy = true)
            try {
                val results = api.search(trimmed)
                // A newer keystroke has already superseded this one, so its answer is stale.
                if (generation != searchGeneration) return@launch
                val next = BrowseState.Search(query = trimmed, results = results)
                lastSearch = next
                _state.value = next
            } catch (e: Exception) {
                if (generation != searchGeneration) return@launch
                _state.value = BrowseState.Search(query = trimmed, results = previous, error = describe(e))
            }
        }
    }

    /** The library tab. [section] decides which of the four lists is loaded. */
    fun showLibrary(section: LibrarySection) {
        stack.clear()
        // Set before launching, not inside it: a tab that was visited a moment ago shows what
        // it had the instant it is tapped, and refreshes behind that instead of blanking.
        _state.value = libraryCache[section]?.copy(busy = true)
            ?: BrowseState.Library(section = section, busy = true)
        scope.launch {
            try {
                val next = when (section) {
                    LibrarySection.TRACKS -> {
                        val id = api.favoritesPlaylistId
                        if (id.isNullOrEmpty()) {
                            BrowseState.Library(
                                section = section,
                                error = "This account has no favourites playlist.",
                            )
                        } else {
                            BrowseState.Library(section = section, tracks = api.playlist(id).tracks)
                        }
                    }

                    LibrarySection.ALBUMS ->
                        BrowseState.Library(section = section, albums = api.getAlbums())

                    LibrarySection.ARTISTS ->
                        BrowseState.Library(section = section, artists = api.getArtists())

                    LibrarySection.PLAYLISTS ->
                        BrowseState.Library(section = section, playlists = api.getPlaylists())
                }
                libraryCache[section] = next
                _state.value = next
            } catch (e: Exception) {
                _state.value = BrowseState.Library(section = section, error = describe(e))
            }
        }
    }

    fun refresh() {
        scope.launch { loadHome() }
    }

    /** Back to wherever this screen was opened from, without refetching it. */
    fun back() {
        _state.value = stack.removeLastOrNull() ?: home ?: BrowseState.SignedOut()
    }

    fun openAlbum(id: String) = open(DetailKind.ALBUM, id)

    fun openPlaylist(id: String) = open(DetailKind.PLAYLIST, id)

    fun openArtist(id: String) = open(DetailKind.ARTIST, id)

    /**
     * Opens whatever a home-screen tile points at.
     *
     * Flow, smart track lists, channels and shows have no native screen yet, so those taps do
     * nothing: ignoring one is better than navigating somewhere empty.
     */
    fun open(item: HomePageItem) {
        when (item.type) {
            HomePageItemType.ALBUM -> item.album?.id?.let(::openAlbum)
            HomePageItemType.PLAYLIST -> item.playlist?.id?.let(::openPlaylist)
            HomePageItemType.ARTIST -> item.artist?.id?.let(::openArtist)
            else -> Unit
        }
    }

    private fun open(kind: DetailKind, id: String) {
        scope.launch {
            // Pushed inside the coroutine, so two fast taps cannot push the same screen twice.
            stack.addLast(_state.value)
            _state.value = BrowseState.Detail(kind = kind, title = "", busy = true)
            try {
                _state.value = when (kind) {
                    DetailKind.ALBUM -> api.album(id).let { album ->
                        BrowseState.Detail(
                            kind = kind,
                            title = album.title.orEmpty(),
                            subtitle = album.artistString ?: album.releaseDate,
                            image = album.art,
                            tracks = album.tracks,
                        )
                    }

                    DetailKind.PLAYLIST -> api.fullPlaylist(id).let { playlist ->
                        val parts = listOfNotNull(
                            playlist.trackCount?.let { count -> "$count tracks" },
                            playlist.user?.name,
                        )
                        BrowseState.Detail(
                            kind = kind,
                            title = playlist.title.orEmpty(),
                            subtitle = if (parts.isEmpty()) null else parts.joinToString(" · "),
                            image = playlist.image,
                            tracks = playlist.tracks,
                        )
                    }

                    DetailKind.ARTIST -> api.artist(id).let { artist ->
                        BrowseState.Detail(
                            kind = kind,
                            title = artist.name.orEmpty(),
                            subtitle = artist.fans?.let { fans -> "${compactNumber(fans)} fans" },
                            image = artist.picture,
                            // Top tracks for now; the discography is a screen of its own.
                            tracks = artist.topTracks,
                        )
                    }
                }
            } catch (e: Exception) {
                _state.value = BrowseState.Detail(kind = kind, title = "", error = describe(e))
            }
        }
    }

    private suspend fun loadHome() {
        val previous = home
        _state.value = BrowseState.Home(
            sections = previous?.sections ?: emptyList(),
            busy = true,
        )
        try {
            val next = BrowseState.Home(sections = api.homePage().sections)
            home = next
            _state.value = next
        } catch (e: Exception) {
            // The old sections stay: a screen that empties because the network blipped is
            // worse than one that says so and keeps showing what it had.
            _state.value = BrowseState.Home(
                sections = previous?.sections ?: emptyList(),
                error = describe(e),
            )
        }
    }

    /**
     * The tail of every sign-in path: authorize, and only then keep the ARL.
     *
     * Storing a rejected ARL would make the next launch fail the same way before the user
     * could correct it.
     */
    private suspend fun signInNow(arl: String) {
        _state.value = BrowseState.Loading
        api.arl = arl
        api.locale = settings.locale
        if (!api.authorize()) {
            api.arl = null
            _state.value = BrowseState.SignedOut(arlRefused())
            return
        }
        settings.saveArl(arl)
        loadHome()
    }

    /**
     * What the login screen says when an ARL is turned away.
     *
     * Carries the gateway's own reason when it gave one. The bare sentence is a guess that the
     * credential is bad, and the guess is wrong often enough to be expensive: a refused
     * *session* looks exactly the same from here and has nothing to do with the ARL the user
     * just pasted.
     */
    private fun arlRefused(): String {
        val reason = api.lastAuthError
        return if (reason.isNullOrEmpty()) "Deezer did not accept that ARL."
        else "Deezer did not accept that ARL - $reason."
    }

    private fun describe(e: Exception): String = e.message ?: e.javaClass.simpleName
}
