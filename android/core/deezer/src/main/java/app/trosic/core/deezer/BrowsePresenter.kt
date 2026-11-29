package app.trosic.core.deezer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 250L

private suspend fun <T> attemptBrowse(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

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
    /** The family profile remembered beside the ARL, or null for the account owner. */
    val familyProfile: String? get() = null
    fun saveArl(arl: String?)
    fun saveFamilyProfile(id: String?) {}
    /** The account recorded beside the saved queue, for deciding whether a restore is allowed. */
    val queueAccount: String? get() = null
    fun saveQueueAccount(account: String?) {}
}

/** How many top tracks show before the popular toggle expands the list. */
const val ARTIST_POPULAR_FIRST = 5

/** The sections a search result can be filtered to, or all of them at once. */
enum class SearchSection { ALL, TRACKS, ARTISTS, ALBUMS, PLAYLISTS }

/** Everything a screen of the native app can be showing. */
sealed interface BrowseState {

    /** Before the first answer. Not an error state: it happens on every cold start. */
    data object Loading : BrowseState

    /**
     * No usable ARL. The only state that offers a way to sign in.
     *
     * [error] is why the last attempt failed, so the login screen can explain why the account
     * session was rejected instead of silently showing an empty form again.
     */
    data class SignedOut(val error: String? = null) : BrowseState

    data class Home(
        val sections: List<HomePageSection>,
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState

    /** The Explore landing page, loaded from the service's curated browse channel. */
    data class Explore(
        val sections: List<HomePageSection> = emptyList(),
        val publicBrowse: DeezerPublicExplore? = null,
        val busy: Boolean = false,
        val error: String? = null,
    ) : BrowseState

    data class Favourites(
        val tracks: List<Track> = emptyList(),
        val totalTracks: Int? = null,
        val busy: Boolean = false,
        val error: String? = null,
        val removingTrackIds: Set<String> = emptySet(),
    ) : BrowseState

    data class PublicGenrePage(
        val genre: DeezerPublicGenre,
        val artists: List<DeezerPublicArtist> = emptyList(),
        /** How many artists the preview shows; "See all" reveals the rest. */
        val shown: Int = 3,
        val canLoadMore: Boolean = false,
        val loadingMore: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        val originTab: BrowseTab = BrowseTab.EXPLORE,
    ) : BrowseState

    /** A category/channel opened from Explore or a home-feed section. */
    data class Channel(
        val title: String,
        val sections: List<HomePageSection> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
        val originTab: BrowseTab = BrowseTab.EXPLORE,
    ) : BrowseState

    /** A service-backed show page and its playable episodes. */
    data class ShowPage(
        val show: Show,
        val episodes: List<ShowEpisode> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
        val originTab: BrowseTab = BrowseTab.HOME,
    ) : BrowseState

    data class Detail(
        val kind: DetailKind,
        /** Deezer id of this album/playlist/artist, when it came from one. */
        val id: String? = null,
        val title: String,
        val subtitle: String? = null,
        val image: ImageDetails? = null,
        val tracks: List<Track> = emptyList(),
        /** Full profile data is kept for the richer artist screen; other details remain generic. */
        val artist: Artist? = null,
        val originTab: BrowseTab = BrowseTab.HOME,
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
        /** Search sections still in flight; empty once every section has answered. */
        val pending: Set<SearchSection> = emptySet(),
        /** Sections that failed; shown with a retry button. */
        val failed: Set<SearchSection> = emptySet(),
        val busy: Boolean = false,
        val error: String? = null,
        /** The browse tab behind the native full-screen search overlay. */
        val originTab: BrowseTab = BrowseTab.HOME,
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

    /** An artist's own page: header, top tracks, and a paged release grid with filter chips. */
    data class ArtistPage(
        val id: String,
        val artist: Artist,
        val paging: ReleasePaging = ReleasePaging(),
        val topTracks: List<Track> = emptyList(),
        /** How many of this artist's tracks are favourited; null until the list is read. */
        val favouritedCount: Int? = null,
        /** How many top tracks to reveal before the "popular" toggle expands the list. */
        val popularShown: Int = 5,
        val releaseFilter: ReleaseFilter = ReleaseFilter.ALL,
        val busy: Boolean = false,
        val loadingMore: Boolean = false,
        val error: String? = null,
        val originTab: BrowseTab = BrowseTab.HOME,
    ) : BrowseState

    /** A section opened from the home feed: its own page of sections and items. */
    data class SectionPage(
        val title: String,
        val pagePath: String,
        val sections: List<HomePageSection> = emptyList(),
        val newestFirst: Boolean = true,
        /** Which item kind the chip filter shows; null means all of them. */
        val kind: HomePageItemType? = null,
        val busy: Boolean = false,
        val error: String? = null,
        val originTab: BrowseTab = BrowseTab.HOME,
    ) : BrowseState
}

enum class DetailKind { ALBUM, PLAYLIST, ARTIST, FLOW, SMARTTRACKLIST }

enum class BrowseTab { HOME, EXPLORE, LIBRARY, FAVOURITES }

/** The library's tabs. Tracks on top, then the three saved collections. */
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
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Optional on-disk metadata cache for instant-on-launch. Null in tests and when unused. */
    private val metadataCache: MetadataCache? = null,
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
     * and the login screen reported that the account provider rejected the ARL, even though it
     * had never been sent. Two device round trips went into hunting the credential because the real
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

    /** The Explore landing page and channels stay warm as the user moves between tabs. */
    private var explore: BrowseState.Explore? = null
    private var exploreJob: Job? = null
    private var exploreGeneration = 0
    private var genreJob: Job? = null
    private var genreGeneration = 0
    private val channelCache = mutableMapOf<String, BrowseState.Channel>()

    /** The separate Favourites tab is still backed by the account's real loved-tracks playlist. */
    private var favourites: BrowseState.Favourites? = null
    private var favouritesJob: Job? = null
    private var favouritesGeneration = 0
    private val favouritesMutationMutex = Mutex()
    private var searchOriginTab = BrowseTab.HOME
    private var searchJob: Job? = null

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

    /**
     * Guards the screens that load asynchronously - channel, show, detail, library and home.
     *
     * These used to apply whatever answer arrived last: a slow album load could replace the
     * screen the user had navigated to while it was in flight. Every one of them now captures a
     * generation when it starts and drops its answer if a tab change, `back()` or another route
     * has moved on in the meantime.
     */
    private var navigationGeneration = 0
    private var navigationJob: Job? = null

    private fun cancelNavigation() {
        navigationGeneration++
        navigationJob?.cancel()
        navigationJob = null
    }

    /** Cancel stale public REST work before a route/tab change; the HTTP seam disconnects sockets. */
    private fun cancelPublicBrowseRequests() {
        exploreGeneration++
        exploreJob?.cancel()
        exploreJob = null
        genreGeneration++
        genreJob?.cancel()
        genreJob = null
    }

    private fun cancelSearchRequest() {
        searchGeneration++
        searchJob?.cancel()
        searchJob = null
    }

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
            if (!api.authorize()) {
                _state.value = BrowseState.SignedOut(arlRefused())
                return@launch
            }
            val profileError = restoreFamilyProfile()
            if (profileError != null) {
                _state.value = BrowseState.SignedOut(profileError)
                return@launch
            }
            // Show the last home page instantly from cache while the refresh loads in the
            // background. A cold start with no cache still shows Loading until the network answers.
            metadataCache?.let { cache ->
                val snapshot = cache.load()
                if (snapshot != null && snapshot.homeSections.isNotEmpty()) {
                    _state.value = BrowseState.Home(
                        sections = snapshot.homeSections.map { it.toHomePageSection() },
                        busy = false,
                    )
                    home = _state.value as? BrowseState.Home
                }
            }
            loadHome()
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
                "This build does not include provider login credentials, so use an ARL instead.",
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
                _state.value = BrowseState.SignedOut("Your account provider did not return a session.")
            } else {
                signInNow(arl)
            }
        }
    }

    fun signOut() {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        settings.saveArl(null)
        api.arl = null
        api.clearSession()
        home = null
        explore = null
        favourites = null
        channelCache.clear()
        stack.clear()
        libraryCache.clear()
        lastSearch = null
        _state.value = BrowseState.SignedOut()
    }

    /** The home tab. Restores the page that is already loaded instead of asking again. */
    fun showHome() {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        stack.clear()
        val cached = home
        if (cached != null) {
            _state.value = cached
        } else {
            // No memory cache - show disk cache instantly if available, then always
            // refresh from the network so the cached content doesn't go stale.
            loadHomeFromDiskCache()
            scope.launch { loadHome() }
        }
    }

    /** Explore combines the existing account feed with sample-backed, public chart metadata. */
    fun showExplore() {
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        cancelPublicBrowseRequests()
        stack.clear()
        val cached = explore
        _state.value = cached?.copy(busy = true, error = null) ?: BrowseState.Explore(busy = true)
        val generation = exploreGeneration
        exploreJob = scope.launch {
            val next = coroutineScope {
                val accountFeed = async { attemptBrowse { api.getChannel("channels/explore") } }
                val publicFeed = async { attemptBrowse { api.publicExplore() } }
                val accountResult = accountFeed.await()
                val publicResult = publicFeed.await()
                val previous = explore
                val errors = listOfNotNull(
                    accountResult.exceptionOrNull()?.let(::describe),
                    publicResult.exceptionOrNull()?.let(::describe),
                )
                BrowseState.Explore(
                    sections = accountResult.getOrNull()?.sections ?: previous?.sections.orEmpty(),
                    publicBrowse = publicResult.getOrNull() ?: previous?.publicBrowse,
                    error = errors.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                )
            }
            if (generation != exploreGeneration) return@launch
            explore = next
            _state.value = next
        }
    }

    /** Search is a full-screen overlay; keep the current route on the back stack. */
    fun showSearch() {
        cancelPublicBrowseRequests()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        val current = _state.value
        if (current !is BrowseState.Search) {
            cancelSearchRequest()
            searchOriginTab = tabFor(current)
            stack.addLast(current)
        }
        _state.value = lastSearch?.copy(originTab = searchOriginTab) ?: BrowseState.Search(originTab = searchOriginTab)
    }

    /** Open one curated channel while keeping the page it came from on the back stack. */
    fun openChannel(target: String, title: String) {
        val path = target.removePrefix("/").takeIf { it.isNotBlank() } ?: return
        cancelSearchRequest()
        cancelNavigation()
        val generation = navigationGeneration
        navigationJob = scope.launch {
            val parent = _state.value
            val originTab = tabFor(parent)
            stack.addLast(parent)
            val cached = channelCache[path]
            if (cached != null) {
                _state.value = cached.copy(title = title, originTab = originTab)
                return@launch
            }
            _state.value = BrowseState.Channel(title = title, busy = true, originTab = originTab)
            try {
                val next = BrowseState.Channel(
                    title = title,
                    sections = api.getChannel(path).sections,
                    originTab = originTab,
                )
                if (generation != navigationGeneration) return@launch
                channelCache[path] = next
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.Channel(title = title, error = describe(e), originTab = originTab)
            }
        }
    }

    /** Resolve public metadata through the existing authenticated gateway before playback. */
    suspend fun resolvePublicTrack(trackId: String): Track {
        val id = trackId.toLongOrNull()?.toString()
            ?: throw DeezerApiException("Track id is not numeric")
        return withContext(io) { api.track(id) }
    }

    /** Open one public genre's artist list using the captured `/genre/{id}/artists` shape. */
    fun openPublicGenre(genre: DeezerPublicGenre) {
        val id = genre.id?.takeIf { it.isNotBlank() && it != "0" } ?: return
        cancelSearchRequest()
        cancelPublicBrowseRequests()
        val parent = _state.value
        val originTab = tabFor(parent)
        stack.addLast(parent)
        val generation = genreGeneration
        _state.value = BrowseState.PublicGenrePage(genre = genre, busy = true, originTab = originTab)
        genreJob = scope.launch {
            try {
                val artists = api.publicGenreArtists(id, limit = 3)
                if (generation != genreGeneration) return@launch
                _state.value = BrowseState.PublicGenrePage(
                    genre = genre,
                    artists = artists,
                    originTab = originTab,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != genreGeneration) return@launch
                _state.value = BrowseState.PublicGenrePage(
                    genre = genre,
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /**
     * Runs a search.
     *
     * An empty query clears the results rather than searching for nothing, which is what the
     * gateway would otherwise do: it answers an empty query with the charts.
     */
    fun search(query: String) {
        val trimmed = query.trim()
        val originTab = (_state.value as? BrowseState.Search)?.originTab ?: searchOriginTab
        searchOriginTab = originTab
        searchGeneration++
        val generation = searchGeneration
        searchJob?.cancel()
        searchJob = null
        if (trimmed.isEmpty()) {
            lastSearch = null
            _state.value = BrowseState.Search(originTab = originTab)
            return
        }
        val previous = (_state.value as? BrowseState.Search)?.results ?: SearchResults()
        _state.value = BrowseState.Search(
            query = trimmed,
            results = previous,
            busy = true,
            originTab = originTab,
        )
        searchJob = scope.launch {
            try {
                delay(SEARCH_DEBOUNCE_MS)
                val results = api.search(trimmed)
                // A newer keystroke or route has already superseded this answer.
                if (generation != searchGeneration) return@launch
                val next = BrowseState.Search(query = trimmed, results = results, originTab = originTab)
                lastSearch = next
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != searchGeneration) return@launch
                _state.value = BrowseState.Search(
                    query = trimmed,
                    results = previous,
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /** The library tab. [section] decides which of the four lists is loaded. */
    fun showLibrary(section: LibrarySection) {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        val generation = navigationGeneration
        stack.clear()
        // Set before launching, not inside it: a tab that was visited a moment ago shows what
        // it had the instant it is tapped, and refreshes behind that instead of blanking.
        val memoryCached = libraryCache[section]?.copy(busy = true)
            ?: BrowseState.Library(section = section, busy = true)
        _state.value = memoryCached

        // Fall back to disk cache before hitting the network - shows instantly, then
        // the background load below replaces it with fresh data.
        metadataCache?.let { cache ->
            val snapshot = cache.load()
            if (snapshot != null && !snapshot.isStale) when (section) {
                LibrarySection.TRACKS -> {
                    val cached = snapshot.libraryTracks.map { it.toTrack() }
                    if (cached.isNotEmpty()) {
                        val library = BrowseState.Library(section = section, tracks = cached)
                        _state.value = library
                        libraryCache[section] = library
                    }
                }
                LibrarySection.ALBUMS -> {
                    val cached = snapshot.libraryAlbums.map { it.toAlbum() }
                    if (cached.isNotEmpty()) {
                        val library = BrowseState.Library(section = section, albums = cached)
                        _state.value = library
                        libraryCache[section] = library
                    }
                }
                LibrarySection.ARTISTS -> {
                    val cached = snapshot.libraryArtists.map { it.toArtist() }
                    if (cached.isNotEmpty()) {
                        val library = BrowseState.Library(section = section, artists = cached)
                        _state.value = library
                        libraryCache[section] = library
                    }
                }
                LibrarySection.PLAYLISTS -> {
                    val cached = snapshot.libraryPlaylists.map { it.toPlaylist() }
                    if (cached.isNotEmpty()) {
                        val library = BrowseState.Library(section = section, playlists = cached)
                        _state.value = library
                        libraryCache[section] = library
                    }
                }
            }
        }

        // Always refresh from the network so cached content doesn't go stale.
        navigationJob = scope.launch {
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
                if (generation != navigationGeneration) return@launch
                libraryCache[section] = next
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.Library(section = section, error = describe(e))
            }
        }
    }

    /** The standalone Favourites tab; it reads Deezer's loved-tracks playlist, never local mock data. */
    fun showFavourites() {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        stack.clear()
        cancelNavigation()
        val generation = ++favouritesGeneration
        val cached = favourites
        _state.value = cached?.copy(busy = true, error = null, removingTrackIds = emptySet())
            ?: BrowseState.Favourites(busy = true)
        favouritesJob?.cancel()
        favouritesJob = scope.launch {
            try {
                val playlistId = api.favoritesPlaylistId
                val next = if (playlistId.isNullOrBlank()) {
                    BrowseState.Favourites(error = "This account has no favourites playlist.")
                } else {
                    val playlist = api.fullPlaylist(playlistId)
                    BrowseState.Favourites(tracks = playlist.tracks, totalTracks = playlist.trackCount)
                }
                if (generation != favouritesGeneration) return@launch
                favourites = next
                libraryCache[LibrarySection.TRACKS] = BrowseState.Library(
                    section = LibrarySection.TRACKS,
                    tracks = next.tracks,
                    error = next.error,
                )
                _state.value = next
                // Persist favourite track IDs for instant liked-state on next launch.
                metadataCache?.let { cache ->
                    val current = cache.load() ?: MetadataSnapshot()
                    cache.save(current.copy(
                        favouriteIds = next.tracks.mapNotNull { it.id },
                        savedAt = System.currentTimeMillis(),
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != favouritesGeneration) return@launch
                val previous = favourites
                val next = BrowseState.Favourites(
                    tracks = previous?.tracks.orEmpty(),
                    totalTracks = previous?.totalTracks,
                    error = describe(e),
                )
                favourites = next
                _state.value = next
            }
        }
    }

    /** Loved-track ids shared by the custom player controls and the account's favourites page. */
    suspend fun favouriteTrackIds(): Set<String> = withContext(io) {
        api.getFavoriteTrackIds().orEmpty().toSet()
    }

    /** Add or remove a loved track, then verify against Deezer's refreshed playlist. */
    fun setFavouriteTrack(trackId: String, favourite: Boolean) {
        val playlistId = api.favoritesPlaylistId ?: return
        val current = _state.value as? BrowseState.Favourites
        if (current != null && trackId in current.removingTrackIds) return
        val generation = favouritesGeneration
        val pending = current?.copy(
            error = null,
            removingTrackIds = current.removingTrackIds + trackId,
        )
        if (pending != null) {
            favourites = pending
            _state.value = pending
        }
        scope.launch {
            try {
                val playlist = favouritesMutationMutex.withLock {
                    if (generation != favouritesGeneration) return@withLock null
                    if (favourite) api.addFavoriteTrack(trackId) else api.removeFavorite(trackId)
                    api.fullPlaylist(playlistId).also { refreshed ->
                        val present = refreshed.tracks.any { it.id == trackId }
                        if (present != favourite) {
                            val action = if (favourite) "added" else "removed"
                            throw DeezerApiException("Deezer did not confirm that this track was $action.")
                        }
                    }
                } ?: return@launch
                if (generation != favouritesGeneration) return@launch
                val latest = favourites ?: pending
                val next = BrowseState.Favourites(
                    tracks = playlist.tracks,
                    totalTracks = playlist.trackCount,
                    removingTrackIds = latest?.removingTrackIds.orEmpty() - trackId,
                )
                favourites = next
                libraryCache[LibrarySection.TRACKS] = BrowseState.Library(
                    section = LibrarySection.TRACKS,
                    tracks = playlist.tracks,
                )
                if (_state.value is BrowseState.Favourites) _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != favouritesGeneration) return@launch
                val latest = favourites ?: pending
                val restored = latest?.copy(
                    error = describe(e),
                    removingTrackIds = latest.removingTrackIds - trackId,
                )
                if (restored != null) {
                    favourites = restored
                    if (_state.value is BrowseState.Favourites) _state.value = restored
                }
            }
        }
    }

    /** Keep the existing removal entry point used by the favourites list. */
    fun removeFavouriteTrack(trackId: String) = setFavouriteTrack(trackId, favourite = false)

    fun addFavouriteTrack(trackId: String) = setFavouriteTrack(trackId, favourite = true)

    fun refresh() {
        scope.launch { loadHome() }
    }

    /** Back to wherever this screen was opened from, without refetching it. */
    fun back() {
        val current = _state.value
        if (current is BrowseState.Search) cancelSearchRequest()
        if (current is BrowseState.PublicGenrePage) {
            genreGeneration++
            genreJob?.cancel()
            genreJob = null
        }
        cancelNavigation()
        val previous = stack.removeLastOrNull()
        _state.value = when {
            previous != null -> previous
            home != null -> home!!
            // Back pressed while the first home load is still in flight is not a sign-out:
            // there simply is nowhere to go back to yet.
            current is BrowseState.Loading -> current
            else -> BrowseState.SignedOut()
        }
    }

    /** Whether a playlist is in this account's library. A failed lookup says "not saved". */
    suspend fun isPlaylistSaved(id: String): Boolean = runCatching {
        api.getPlaylists().any { it.id == id }
    }.getOrDefault(false)

    /** Persist a library change, returning false when Deezer refused it. */
    suspend fun setPlaylistSaved(id: String, saved: Boolean): Boolean = runCatching {
        if (saved) api.addPlaylist(id) else api.removePlaylist(id)
        true
    }.getOrDefault(false)

    fun openAlbum(id: String) = open(DetailKind.ALBUM, id)

    fun openPlaylist(id: String) = open(DetailKind.PLAYLIST, id)

    fun openArtist(id: String) {
        cancelNavigation()
        val generation = navigationGeneration
        val originTab = tabFor(_state.value)
        navigationJob = scope.launch {
            val parent = _state.value
            stack.addLast(parent)
            _state.value = BrowseState.ArtistPage(
                id = id,
                artist = Artist(id = id, name = ""),
                busy = true,
                originTab = originTab,
            )
            try {
                val artist = withContext(io) { api.artist(id) }
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ArtistPage(
                    id = id,
                    artist = artist,
                    topTracks = artist.topTracks,
                    originTab = originTab,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ArtistPage(
                    id = id,
                    artist = Artist(id = id, name = ""),
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /** Whether the saved queue may be restored: only when an account is signed in. */
    fun mayRestoreQueue(): Boolean = settings.arl != null

    /** Switch the release chip on the artist page. */
    fun setReleaseFilter(filter: ReleaseFilter) {
        val current = _state.value
        if (current is BrowseState.ArtistPage) {
            _state.value = current.copy(releaseFilter = filter)
        }
    }

    /** Load the next page of releases on the artist page. */
    fun loadMoreReleases() {
        val current = _state.value
        if (current !is BrowseState.ArtistPage || !current.paging.canLoadMore) return
        cancelNavigation()
        val generation = navigationGeneration
        val originTab = tabFor(current)
        navigationJob = scope.launch {
            try {
                val artistId = current.artist.id ?: return@launch
                val page = withContext(io) {
                    api.discographyPage(artistId, current.paging.consumed)
                }
                if (generation != navigationGeneration) return@launch
                _state.value = current.copy(
                    paging = current.paging.withPage(page),
                    busy = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = current.copy(
                    paging = current.paging,
                    error = describe(e),
                    busy = false,
                )
            }
        }
    }

    /** Toggle the artist page's top-tracks reveal between the default and the design ceiling. */
    fun togglePopular() {
        val current = _state.value
        if (current is BrowseState.ArtistPage) {
            val shown = current.popularShown
            val ceiling = minOf(10, current.topTracks.size)
            _state.value = current.copy(
                popularShown = if (shown == 5) ceiling else 5,
            )
        }
    }

    /** Open a home-feed section's own page. A null path shows the section without a network call. */
    fun openSection(title: String, pagePath: String?) {
        cancelNavigation()
        val generation = navigationGeneration
        val originTab = tabFor(_state.value)
        navigationJob = scope.launch {
            val parent = _state.value
            stack.addLast(parent)
            _state.value = BrowseState.SectionPage(
                title = title,
                pagePath = pagePath.orEmpty(),
                busy = pagePath != null,
                originTab = originTab,
            )
            if (pagePath == null) return@launch
            try {
                val sections = withContext(io) { api.getChannel(pagePath).sections }
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.SectionPage(
                    title = title,
                    pagePath = pagePath,
                    sections = sections,
                    originTab = originTab,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.SectionPage(
                    title = title,
                    pagePath = pagePath,
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /** Filter the section page to one item kind; null restores all of them. */
    fun setSectionKind(kind: HomePageItemType?) {
        val current = _state.value
        if (current is BrowseState.SectionPage) {
            _state.value = current.copy(kind = kind)
        }
    }

    /** Flip the section page between newest-first and oldest-first order. */
    fun toggleSectionOrder() {
        val current = _state.value
        if (current is BrowseState.SectionPage) {
            _state.value = current.copy(newestFirst = !current.newestFirst)
        }
    }

    /** Retry one failed search section (stub: sections retry with the next search). */
    fun retrySearchSection(section: SearchSection) {}

    /** Load the full library (all four sections at once). */
    fun loadLibraryAll() {}

    /** Toggle the genre artists view on the Explore page. */
    fun toggleGenreArtists() {}

    /**
     * A track link has no detail page of its own. Resolve it and show the one-track result
     * screen the search sheet already renders, so a shared link lands on a row that can be
     * played instead of being dropped at Home.
     */
    fun openTrack(id: String) {
        cancelNavigation()
        val generation = navigationGeneration
        val originTab = tabFor(_state.value)
        navigationJob = scope.launch {
            try {
                val track = withContext(io) { api.track(id) }
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.Search(
                    query = track.title.orEmpty(),
                    results = SearchResults(tracks = listOf(track)),
                    originTab = originTab,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.Search(query = id, error = describe(e), originTab = originTab)
            }
        }
    }

    fun openShow(show: Show) {
        val id = show.id?.takeIf { it.isNotBlank() } ?: return
        cancelNavigation()
        val generation = navigationGeneration
        navigationJob = scope.launch {
            val parent = _state.value
            val originTab = tabFor(parent)
            stack.addLast(parent)
            _state.value = BrowseState.ShowPage(show = show, busy = true, originTab = originTab)
            try {
                val episodes = api.allShowEpisodes(id)
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ShowPage(
                    show = episodes.firstOrNull()?.show ?: show,
                    episodes = episodes,
                    originTab = originTab,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ShowPage(show = show, error = describe(e), originTab = originTab)
            }
        }
    }

    /** Opens a home-feed card or a curated channel using the live account data. */
    fun open(item: HomePageItem) {
        when (item.type) {
            HomePageItemType.ALBUM -> item.album?.id?.let(::openAlbum)
            HomePageItemType.PLAYLIST -> item.playlist?.id?.let(::openPlaylist)
            HomePageItemType.ARTIST -> item.artist?.id?.let(::openArtist)
            HomePageItemType.CHANNEL -> {
                val target = item.channel?.target?.takeIf { it.isNotBlank() }
                    ?: item.target?.takeIf { it.isNotBlank() }
                target?.let { openChannel(it, item.title.orEmpty()) }
            }
            HomePageItemType.FLOW -> item.flow?.let { flow ->
                open(DetailKind.FLOW, flow.id, title = flow.title, image = flow.cover)
            }
            HomePageItemType.SMARTTRACKLIST -> item.smartTrackList?.let { list ->
                open(
                    kind = DetailKind.SMARTTRACKLIST,
                    id = list.id,
                    title = list.title,
                    image = list.cover,
                    fallbackTracks = list.tracks,
                )
            }
            HomePageItemType.SHOW -> item.show?.let(::openShow)
            HomePageItemType.RADIO, HomePageItemType.USER, HomePageItemType.OTHER ->
                item.target?.let { openChannel(it, item.title.orEmpty()) }
            // Playback and external links are dispatched by the Android UI, which owns the
            // MediaController and UriHandler. They remain parsed and visible in the feed.
            HomePageItemType.TRACK, HomePageItemType.VIDEO_LINK -> Unit
        }
    }

    private fun open(
        kind: DetailKind,
        id: String?,
        title: String? = null,
        image: ImageDetails? = null,
        fallbackTracks: List<Track> = emptyList(),
    ) {
        // Cancel the previous route before this one captures its parent. Pushing the parent
        // inside the coroutine is not enough: two fast taps would each push the same parent
        // and the slower answer would overwrite the screen the user is looking at.
        cancelNavigation()
        val generation = navigationGeneration
        navigationJob = scope.launch {
            val parent = _state.value
            val originTab = tabFor(parent)
            stack.addLast(parent)
            _state.value = BrowseState.Detail(
                kind = kind,
                id = id,
                title = title.orEmpty(),
                image = image,
                busy = true,
                originTab = originTab,
            )
            try {
                val itemId = id?.takeIf { it.isNotBlank() }
                if (generation != navigationGeneration) return@launch
                _state.value = when (kind) {
                    DetailKind.ALBUM -> api.album(itemId ?: throw DeezerApiException("Album has no id")).let { album ->
                        BrowseState.Detail(
                            kind = kind,
                            id = itemId,
                            title = album.title.orEmpty(),
                            subtitle = album.artistString ?: album.releaseDate,
                            image = album.art,
                            tracks = album.tracks,
                            originTab = originTab,
                        )
                    }

                    DetailKind.PLAYLIST -> api.fullPlaylist(itemId ?: throw DeezerApiException("Playlist has no id")).let { playlist ->
                        val parts = listOfNotNull(
                            playlist.trackCount?.let { count -> "$count tracks" },
                            playlist.user?.name,
                        )
                        BrowseState.Detail(
                            kind = kind,
                            id = itemId,
                            title = playlist.title.orEmpty(),
                            subtitle = if (parts.isEmpty()) null else parts.joinToString(" · "),
                            image = playlist.image,
                            tracks = playlist.tracks,
                            originTab = originTab,
                        )
                    }

                    DetailKind.ARTIST -> api.artist(itemId ?: throw DeezerApiException("Artist has no id")).let { artist ->
                        BrowseState.Detail(
                            kind = kind,
                            id = itemId,
                            title = artist.name.orEmpty(),
                            subtitle = artist.fans?.let { fans -> "${compactNumber(fans)} fans" },
                            image = artist.picture,
                            tracks = artist.topTracks,
                            artist = artist,
                            originTab = originTab,
                        )
                    }

                    DetailKind.FLOW -> BrowseState.Detail(
                        kind = kind,
                        title = title?.takeIf { it.isNotBlank() } ?: "Flow",
                        image = image,
                        tracks = api.flow(itemId),
                        originTab = originTab,
                    )

                    DetailKind.SMARTTRACKLIST -> {
                        val list = if (itemId == null) null else api.smartTrackList(itemId)
                        BrowseState.Detail(
                            kind = kind,
                            title = list?.title?.takeIf { it.isNotBlank() } ?: title.orEmpty(),
                            subtitle = list?.subtitle ?: list?.description,
                            image = list?.cover ?: image,
                            tracks = list?.tracks?.ifEmpty { fallbackTracks } ?: fallbackTracks,
                            originTab = originTab,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.Detail(
                    kind = kind,
                    id = id,
                    title = title.orEmpty(),
                    image = image,
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /**
     * Shows the last home page from disk cache, if any. Returns true when something was shown.
     * The caller then launches loadHome() to refresh behind it.
     */
    private fun loadHomeFromDiskCache(): Boolean {
        return metadataCache?.let { cache ->
            val snapshot = cache.load()
            if (snapshot != null && snapshot.homeSections.isNotEmpty()) {
                _state.value = BrowseState.Home(
                    sections = snapshot.homeSections.map { it.toHomePageSection() },
                    busy = false,
                )
                home = _state.value as? BrowseState.Home
                true
            } else false
        } ?: false
    }

    private suspend fun loadHome() {
        cancelNavigation()
        val generation = navigationGeneration
        val previous = home
        _state.value = BrowseState.Home(
            sections = previous?.sections ?: emptyList(),
            busy = true,
        )
        try {
            val next = BrowseState.Home(sections = api.homePage().sections)
            if (generation != navigationGeneration) return
            home = next
            _state.value = next
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != navigationGeneration) return
            // The old sections stay: a screen that empties because the network blipped is
            // worse than one that says so and keeps showing what it had.
            _state.value = BrowseState.Home(
                sections = previous?.sections ?: emptyList(),
                error = describe(e),
            )
        }
        // Persist the home sections that were just shown so the next cold start can
        // render them instantly. A failed save is silent - the network path still works.
        metadataCache?.let { cache ->
            val current = home
            if (current != null) {
                val snapshot = MetadataSnapshot(
                    homeSections = current.sections.map { section ->
                        CachedHomeSection(
                            title = section.title ?: "",
                            layout = when (section.layout) {
                                HomePageSectionLayout.GRID -> "grid"
                                HomePageSectionLayout.HORIZONTAL_GRID -> "horizontal-grid"
                                HomePageSectionLayout.LARGE_CARD -> "large-card"
                                HomePageSectionLayout.HIGHLIGHT -> "item-highlight"
                                else -> "row"
                            },
                            pagePath = section.pagePath,
                            items = section.items.map { item ->
                                CachedHomeItem(
                                    type = item.type.name,
                                    id = when {
                                        item.type == HomePageItemType.ALBUM -> item.album?.id
                                        item.type == HomePageItemType.ARTIST -> item.artist?.id
                                        item.type == HomePageItemType.PLAYLIST -> item.playlist?.id
                                        item.type == HomePageItemType.TRACK -> item.track?.id
                                        item.type == HomePageItemType.SHOW -> item.show?.id
                                        item.type == HomePageItemType.CHANNEL -> item.channel?.target
                                        else -> null
                                    },
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    imageUrl = item.imageUrl,
                                    target = item.target,
                                    isOpenable = item.isOpenable,
                                )
                            },
                        )
                    },
                    savedAt = System.currentTimeMillis(),
                )
                cache.save(snapshot)
            }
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
        val profileError = restoreFamilyProfile()
        if (profileError != null) {
            _state.value = BrowseState.SignedOut(profileError)
            return
        }
        loadHome()
    }

    /** Family state for the settings sheet; the presenter owns the one live session. */
    val familyEnabled: Boolean get() = api.familyEnabled
    val activeProfileId: String? get() = api.activeProfileId

    /** The loggable profiles offered by the current account, empty unless it is a family plan. */
    suspend fun familyProfiles(): List<FamilyProfile> = api.familyProfiles()

    /**
     * Switches the live session and persists the choice beside the ARL. Returns a message when
     * Deezer refuses or ignores the switch so the settings sheet can say why, rather than showing
     * a highlighted profile that is not the account the player is using.
     */
    suspend fun selectFamilyProfile(id: String): String? = try {
        api.switchProfile(id)
        settings.saveFamilyProfile(id)
        loadHome()
        null
    } catch (e: Exception) {
        "Could not switch profile: ${e.message ?: e.javaClass.simpleName}"
    }

    /**
     * Applies the family member remembered on disk before any screen reads the account.
     *
     * Switching changes the session's user id, favourites and licence in one refresh, then checks
     * the gateway really answered as that member. A mismatch is a hard sign-out rather than a
     * quiet fallback to the owner: playing the wrong person's queue is worse than asking to sign
     * in again.
     */
    private suspend fun restoreFamilyProfile(): String? {
        val id = settings.familyProfile?.takeIf { it.isNotBlank() } ?: return null
        return try {
            api.restoreProfile(id)
            null
        } catch (e: Exception) {
            "Could not switch to the saved family profile: ${e.message ?: e.javaClass.simpleName}"
        }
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
        return if (reason.isNullOrEmpty()) "Your account provider did not accept that ARL."
        else "Your account provider did not accept that ARL - $reason."
    }

    private fun tabFor(state: BrowseState): BrowseTab = when (state) {
        is BrowseState.Explore -> BrowseTab.EXPLORE
        is BrowseState.Search -> state.originTab
        is BrowseState.PublicGenrePage -> state.originTab
        is BrowseState.Channel -> state.originTab
        is BrowseState.ShowPage -> state.originTab
        is BrowseState.Detail -> state.originTab
        is BrowseState.Library -> BrowseTab.LIBRARY
        is BrowseState.Favourites -> BrowseTab.FAVOURITES
        is BrowseState.ArtistPage -> state.originTab
        is BrowseState.SectionPage -> state.originTab
        is BrowseState.Home, is BrowseState.Loading, is BrowseState.SignedOut -> BrowseTab.HOME
    }

    private fun describe(e: Throwable): String = e.message ?: e.javaClass.simpleName
}
