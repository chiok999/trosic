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
import java.net.URLEncoder

private const val SEARCH_DEBOUNCE_MS = 250L

/** How long a loaded library is trusted before the tab refetches: a minute. */
private const val LIBRARY_FRESH_MS = 60_000L

/**
 * How many of an artist's top tracks the page holds.
 *
 * The page shows five and expands to ten. Holding ten means the expansion costs nothing and the
 * list cannot scroll past what was actually fetched.
 */
private const val ARTIST_PAGE_TRACKS = 10

/**
 * The first page of the Popular table. [ARTIST_POPULAR_MAX] is the most it ever reveals.
 *
 * Public rather than internal: `internal` is module-scoped in Kotlin, and the UI that draws this
 * table lives in `:app`, a different module. Growing the table and labelling its button have to
 * agree on one number, so it is exported instead of copied.
 */
const val ARTIST_POPULAR_FIRST = 5

/**
 * The most the Popular table ever reveals. Sonora's `LISTED_MAX`.
 *
 * Named rather than read off the loaded list: "expanded" is a fixed ceiling the design chose, so
 * the table cannot silently grow to whatever the endpoint happened to send. If `pageArtist`
 * returns fewer than this, the table expands to what exists, and the button label says "Show all"
 * - which is true either way. "Show more" would not be, and that was the bug.
 */
private const val ARTIST_POPULAR_MAX = 10

/**
 * How many artists a genre page opens with, and how many each "See all" asks for.
 *
 * Three is what the Explore rail links from and what `RECON.md` records as the captured shape.
 * It stays as the preview; [GENRE_PAGE_SIZE] is what an expansion requests, which is Deezer's own
 * ceiling on this endpoint.
 */
private const val GENRE_PREVIEW = 3
private const val GENRE_PAGE_SIZE = 50

/**
 * How many releases one "Show more" request asks for.
 *
 * Fifty is Deezer's own page size for `album.getDiscography` in Sonora's client, and it keeps an
 * artist with a large discography to a handful of taps rather than a dozen.
 */
private const val RELEASE_PAGE_SIZE = 50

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
    val musicMode: MusicMode get() = MusicMode.DEFAULT
    fun saveArl(arl: String?)
    fun saveFamilyProfile(id: String?) {}
    fun saveMusicMode(mode: MusicMode) {}

    /**
     * The account the saved queue belongs to, or null when nothing was recorded.
     *
     * Default-null so a settings implementation that predates this check keeps compiling; the
     * consequence of not implementing it is that its queue never restores, which is the safe
     * direction to fail in.
     */
    val queueAccount: String? get() = null
    fun saveQueueAccount(account: String?) {}
}

/** Everything a screen of the native app can be showing. */
sealed interface BrowseState {

    /** Before the first answer. Not an error state: it happens on every cold start. */
    data object Loading : BrowseState

    /** A saved account exists, but the selected Local Music mode deliberately prevents Deezer calls. */
    data object SavedAccountOffline : BrowseState

    /**
     * No usable ARL. The only state that offers a way to sign in.
     *
     * [error] is why the last attempt failed, so the login screen can explain why the account
     * session was rejected instead of silently showing an empty form again.
     */
    data class SignedOut(val error: String? = null) : BrowseState

    data class Home(
        val sections: List<HomePageSection>,
        /** The complete saved-artist profile tab, independent of whichever cards Home's feed includes. */
        val favoriteArtists: List<Artist> = emptyList(),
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
        /**
         * Which tab this page belongs to. Opened from the Library grid's Favourite tracks card
         * it is a pushed page (LIBRARY, so Back returns there); opened from the Favourites tab
         * it is that tab itself. Without this the two were indistinguishable and Back from the
         * card's page fell through to Home - or closed the app when no home was cached.
         */
        val originTab: BrowseTab = BrowseTab.FAVOURITES,
    ) : BrowseState

    data class PublicGenrePage(
        val genre: DeezerPublicGenre,
        val artists: List<DeezerPublicArtist> = emptyList(),
        /**
         * How many of [artists] the page is drawing.
         *
         * The page opens on the same three-artist preview the Explore rail links from, and "See
         * all" reveals the rest. A preview with no way through it was the bug; the number itself
         * is not the problem, so it is kept and given a door.
         */
        val shown: Int = GENRE_PREVIEW,
        /**
         * True while more artists can be requested.
         *
         * Stops when a page adds nothing new - the same rule `ReleasePaging` uses, and the same
         * rule Sonora's queue builder uses (`if !fresh || … break`). A page that returns only
         * artists already on screen is the end of the list, so the button always terminates.
         */
        val canLoadMore: Boolean = true,
        /** True while a "See all" request is in flight. */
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

    /**
     * The full list behind one home-section "See all".
     *
     * A separate route rather than a bigger sheet, because a sheet cannot page, cannot be
     * returned to with `back`, and has nowhere to put a filter row. [pagePath] is the section's
     * own `target` from the feed - the address Deezer gives for "the rest of this row" - so the
     * page asks for exactly the row it came from and cannot drift into a different list.
     *
     * [items] are the real feed items, not a drawing card: a tile has to keep the album, artist
     * or playlist it stands for, or tapping it does nothing.
     */
    data class SectionPage(
        val title: String,
        val pagePath: String? = null,
        val sections: List<HomePageSection> = emptyList(),
        /** Which kind the grid is narrowed to; null means every kind the section actually holds. */
        val kind: HomePageItemType? = null,
        /** Newest first by default; flipped by the sort control. */
        val newestFirst: Boolean = true,
        val originTab: BrowseTab = BrowseTab.HOME,
        val busy: Boolean = false,
        val error: String? = null,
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
        /**
         * Whether this playlist's rows can be dragged, decided once when the page loads from
         * ownership, Deezer's read-only mark and whether the whole playlist is on the page.
         * Always [Reorder.OFF] for an album or an artist: their order is not the listener's.
         */
        val reorder: Reorder = Reorder.OFF,
    ) : BrowseState

    /**
     * An artist page: the data for the header, the popular tracks and the discography.
     *
     * Separate from [Detail] because the page needs the split discography and the fan count,
     * which a generic album/playlist detail has no use for. [artist] is the parsed profile and
     * is null only while the first load is in flight.
     *
     * [discography] and [topTracks] are each allowed to be empty: an artist with no releases is
     * unusual but real, and the page hides a section rather than showing it empty.
     */
    data class ArtistPage(
        val id: String,
        val artist: Artist? = null,
        /** Every top track the page holds; the table shows five and expands to all of them. */
        val topTracks: List<Track> = emptyList(),
        /** How many of [topTracks] the Popular table is showing: 5, then up to [ARTIST_POPULAR_MAX]. */
        val popularShown: Int = ARTIST_POPULAR_FIRST,
        /**
         * The paged release grid. Paging state rather than a finished list, because the grid
         * loads another page on every "Show more" until Deezer has nothing left - finishing the
         * discography up front would either cost one huge request or silently truncate it.
         */
        val paging: ReleasePaging = ReleasePaging(),
        /** Which chip the grid is filtered by. Filtering always runs over everything loaded. */
        val releaseFilter: ReleaseFilter = ReleaseFilter.ALL,
        /** True while a "Show more" request is in flight, so the button can show it. */
        val loadingMore: Boolean = false,
        /**
         * How many of this artist's tracks are in the listener's favourites.
         *
         * Deezer has no "favourite tracks by artist" endpoint, so this is the favourites
         * playlist filtered by artist id - an exact answer, not an estimate. Null until the
         * favourites list has been read, so a zero is never shown as a fact before it is known.
         */
        val favouritedCount: Int? = null,
        /**
         * The releases this artist is featured on, from [DeezerApi.appearsOn].
         *
         * Loaded after the page is on screen, like [favouritedCount], because it is a second
         * `album.getDiscography` call and the page must not wait on it. Empty until it arrives,
         * and the section is drawn only once it has something - a header over nothing reads as a
         * bug rather than as "Deezer lists no appearances".
         */
        val appearsOn: List<Album> = emptyList(),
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
        val busy: Boolean = false,
        val error: String? = null,
        /** The browse tab behind the native full-screen search overlay. */
        val originTab: BrowseTab = BrowseTab.HOME,
        /**
         * Which sections are still in flight. Each of the four searches reports separately, so
         * the page can show a skeleton for the ones that have not answered yet and the rows for
         * the ones that have.
         */
        val pending: Set<SearchSection> = emptySet(),
        /**
         * The sections the latest search failed to load, so the page can offer a retry without
         * pretending the four arrive together.
         */
        val failed: Set<SearchSection> = emptySet(),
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
        /** Per-section failures from a whole-library load; sections that loaded stay usable. */
        val sectionErrors: Map<LibrarySection, String> = emptyMap(),
    ) : BrowseState
}

enum class DetailKind { ALBUM, PLAYLIST, ARTIST, FLOW, SMARTTRACKLIST }

/** The results page's filter chips, in the order they are drawn. */
enum class SearchSection { ALL, SONGS, ARTISTS, ALBUMS, PLAYLISTS }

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
    /** A Local Music selection blocks every catalog path without changing the saved account. */
    private val musicNetworkAllowed: () -> Boolean = { true },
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
    /** Favourite track IDs persisted to disk so the liked state survives a cold start. */
    private val favouriteIds = mutableSetOf<String>()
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

    /** When the library last finished loading from the gateway; drives the freshness window. */
    private var libraryLoadedAtMs: Long = 0L

    private data class SectionResults(
        val tracks: Result<List<Track>>,
        val albums: Result<List<Album>>,
        val artists: Result<List<Artist>>,
        val playlists: Result<List<Playlist>>,
    )

    private val BrowseState.Library.hasAnyContent: Boolean
        get() = tracks.isNotEmpty() || albums.isNotEmpty() || artists.isNotEmpty() || playlists.isNotEmpty()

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
    fun start(forceOnline: Boolean = false) {
        scope.launch {
            // Inside the launch, not before it: `settings.arl` opens and parses a file, and
            // `start` is called from `onCreate` on the main thread.
            val arl = settings.arl
            if (!forceOnline && !musicNetworkAllowed()) {
                // Local Music suppresses Deezer requests; it does not sign the account out. An ARL
                // is only persisted after Deezer accepted it, so retain the signed-in UI state from
                // that saved session without authorizing or browsing over the network. Otherwise
                // a cold launch falsely offers the Deezer sign-in card in the offline Home.
                _state.value = if (arl.isNullOrEmpty()) {
                    BrowseState.SignedOut()
                } else {
                    BrowseState.SavedAccountOffline
                }
                return@launch
            }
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
            // Show the last home page from disk cache instantly, then refresh from the network
            // so the user never stares at a blank screen on cold start.
            loadHomeFromDiskCache()
            loadHome()
        }
    }

    /** Apply the selected source without ever clearing or replacing the Deezer credential/session. */
    fun onMusicModeChanged() {
        if (musicNetworkAllowed()) {
            start()
            return
        }
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        // Keep the live authenticated account visible to settings; source selection is not sign-out.
        if (api.isAuthorized) _state.value = home ?: BrowseState.SignedOut()
        else _state.value = BrowseState.SignedOut()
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

    /**
     * Records the signed-in account beside the saved queue, when it is known.
     *
     * Never overwrites a known account with nothing: `userId` is null until `authorize()` has
     * completed, and writing null over a real id would make that account's own queue
     * un-restorable on the next launch.
     */
    private fun rememberQueueAccount() {
        val id = api.userId?.takeIf { it.isNotBlank() && it != "0" }
            ?: api.userName?.takeIf { it.isNotBlank() }
            ?: return
        settings.saveQueueAccount(id)
    }

    /**
     * True when the saved queue may be restored for the account that is signed in now.
     *
     * Called by the UI before restoring. A queue recorded for a different account - or with no
     * record at all, when an account is known to be signed in - is somebody else's, and
     * restoring it is the cross-account leak this exists to stop.
     */
    fun mayRestoreQueue(): Boolean {
        val current = api.userId?.takeIf { it.isNotBlank() && it != "0" } ?: api.userName
        return QueueOwnership.sameAccount(settings.queueAccount, current)
    }

    fun signOut() {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        settings.saveArl(null)
        api.arl = null
        // Detach before clearing the session, not after. A response already in flight can land
        // between the two, and `adoptCookies` invokes this callback for any rotation it sees -
        // which would write the signed-out account's fresh ARL straight back to disk and
        // resurrect the session on the next launch. Reinstalled on the next sign-in.
        api.onArlRotated = null
        api.clearSession()
        // The recorded queue owner is deliberately NOT cleared here. It describes the queue
        // sitting on disk, not the session: clearing it would make the same person's queue
        // un-restorable when they sign back in, which is a real regression (people sign out to
        // fix a stuck session and expect their queue back). Leaving it is safe even if this
        // call is interrupted - a stale queue that is still A's is refused for B by the
        // comparison, which is the direction that matters.
        home = null
        explore = null
        favourites = null
        channelCache.clear()
        stack.clear()
        libraryCache.clear()
        // Same leak class as the profile switch: the in-memory cache went, the disk snapshot
        // stayed - and a different account signing in on this device would render this
        // account's library from it on the first cold visit.
        clearLibraryDiskCache()
        lastSearch = null
        // The private favourite-id set belongs to the account that was signed in. It survived
        // sign-out, so the next account's first `loadHome()` wrote this account's ids into the
        // metadata snapshot - and with them into the liked state of tracks the new account has
        // never hearted. `signOut` cleared every other per-account cache and missed this one.
        favouriteIds.clear()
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
            // Fall back to disk cache before hitting the network - shows instantly, then
            // the background load below replaces it with fresh data.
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

    /** Resolve a track by Deezer ID, for cold-start lookups when knownTracks is empty. */
    suspend fun track(id: String): Track = api.track(id)

    /** Resolve public metadata through the existing authenticated gateway before playback. */
    /**
     * Who made a track, for the credits sheet.
     *
     * On [io] and not cached: credits live only on `song.getData`, which no listing carries, so
     * this is one small request per opening. Returning the rows rather than throwing keeps the
     * sheet's failure case - "Deezer names nobody" and "the call failed" are different sentences
     * and the UI says which.
     */
    /**
     * Moves the playlist row at [from] to [to], counted after the move.
     *
     * The page is reordered at once and the write follows, which is the reference's split
     * (`move_track`, `crates/state/src/detail.rs:449`): a drag that waited on the gateway would
     * snap back and forward on every move. [Reorder.OFF] and [Reorder.RULED] do nothing, because
     * the page only draws handles for [Reorder.ON]; checking again here keeps a caller that
     * calls anyway from writing an order the listener never saw.
     *
     * The write is the existing [DeezerApi.reorderPlaylist], which re-reads the full order and
     * refuses when the playlist moved underneath. A refusal reloads the page rather than leaving
     * the optimistic order on screen as if it had been kept.
     *
     * @return true when the row moved on this page
     */
    suspend fun moveTrack(from: Int, to: Int): Boolean {
        val detail = _state.value as? BrowseState.Detail ?: return false
        if (!detail.reorder.movable) return false
        val playlistId = detail.id ?: return false
        val tracks = detail.tracks
        if (from == to || from !in tracks.indices || to !in tracks.indices) return false
        // Every row must be nameable: an order is a list of ids, so a page holding a row with
        // no id cannot say what it is moving. The reference makes the same refusal.
        val seen = tracks.map { it.id ?: return false }
        val wanted = seen.toMutableList().apply { add(to, removeAt(from)) }
        val moved = tracks.toMutableList().apply { add(to, removeAt(from)) }
        _state.value = detail.copy(tracks = moved)
        val kept = withContext(io) { api.reorderPlaylist(playlistId, seen, wanted) }
        if (!kept) {
            // The playlist changed under the listener, or the write failed. Reloading shows what
            // the provider actually holds instead of a page that claims an order it does not.
            runCatching { open(detail.kind, playlistId) }
        }
        return kept
    }

    suspend fun credits(trackId: String): List<CreditRow> = withContext(io) {
        val id = trackId.toLongOrNull()?.toString()
            ?: throw DeezerApiException("Track id is not numeric")
        api.credits(id)
    }

    suspend fun resolvePublicTrack(trackId: String): Track {
        val id = trackId.toLongOrNull()?.toString()
            ?: throw DeezerApiException("Track id is not numeric")
        return withContext(io) { api.track(id) }
    }

    /** Resolve the playback credentials for one row using `song.getData` and its FALLBACK. */
    suspend fun resolvePlaybackTrack(track: Track): Track = withContext(io) {
        api.resolvePlaybackTrack(track)
    }

    suspend fun resolvePublicTracks(ids: List<String>): List<Track> = withContext(io) {
        api.tracks(ids.filter { it.toLongOrNull() != null })
    }

    suspend fun searchGenres(): List<DeezerPublicGenre> = withContext(io) { api.searchGenres() }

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
                val artists = api.publicGenreArtists(id, limit = GENRE_PREVIEW)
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
     * Reveal every artist the genre page is holding.
     *
     * If none are being held back, it asks Deezer for the next page instead. That is what makes
     * "See all" honest: on a genre with more artists than the preview showed, the first tap
     * shows the ones already fetched and the next tap continues the list, until a page adds
     * nothing and the button disappears.
     */
    fun toggleGenreArtists() {
        val page = _state.value as? BrowseState.PublicGenrePage ?: return
        if (page.shown < page.artists.size) {
            _state.value = page.copy(shown = page.artists.size)
            return
        }
        if (!page.canLoadMore || page.loadingMore) return
        val generation = genreGeneration
        _state.value = page.copy(loadingMore = true, error = null)
        genreJob = scope.launch {
            try {
                val next = api.publicGenreArtists(
                    genreId = page.genre.id.orEmpty(),
                    limit = GENRE_PAGE_SIZE,
                    index = page.artists.size,
                )
                if (generation != genreGeneration) return@launch
                val current = _state.value as? BrowseState.PublicGenrePage ?: return@launch
                val seen = current.artists.mapNotNullTo(HashSet()) { it.id }
                val added = next.filter { it.id != null && seen.add(it.id) }
                _state.value = current.copy(
                    artists = current.artists + added,
                    // A page that contributes no new artist is the end of the list, so the
                    // button cannot spin on an endpoint that keeps repeating itself.
                    canLoadMore = added.isNotEmpty(),
                    shown = current.artists.size + added.size,
                    loadingMore = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != genreGeneration) return@launch
                val current = _state.value as? BrowseState.PublicGenrePage ?: return@launch
                // Keep what is on screen and stop offering more; the message says why.
                _state.value = current.copy(
                    loadingMore = false,
                    canLoadMore = false,
                    error = describe(e),
                )
            }
        }
    }

    /**
     * Open the full list behind a section's "See all".
     *
     * [pagePath] is the section's own target. A section with no target has no "further" list to
     * ask for, so the page opens on what the feed already gave us rather than guessing an
     * endpoint - the rail's own items, drawn full width.
     */
    fun openSection(title: String, pagePath: String?) {
        val path = pagePath?.removePrefix("/")?.takeIf { it.isNotBlank() }
        cancelSearchRequest()
        cancelNavigation()
        val generation = navigationGeneration
        navigationJob = scope.launch {
            val parent = _state.value
            val originTab = tabFor(parent)
            stack.addLast(parent)
            if (path == null) {
                // Nothing to fetch: draw what the feed already delivered. Matched on the title
                // the caller passed, case-insensitively, and falling back to every section so a
                // renamed row cannot leave the page blank when the items are right there.
                val sections = home?.sections.orEmpty()
                val matching = sections.filter { it.title?.equals(title, ignoreCase = true) == true }
                _state.value = BrowseState.SectionPage(
                    title = title,
                    sections = matching.ifEmpty { sections },
                    originTab = originTab,
                )
                return@launch
            }
            _state.value = BrowseState.SectionPage(title = title, pagePath = path, busy = true, originTab = originTab)
            try {
                val next = BrowseState.SectionPage(
                    title = title,
                    pagePath = path,
                    sections = api.getChannel(path).sections,
                    originTab = originTab,
                )
                if (generation != navigationGeneration) return@launch
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.SectionPage(
                    title = title,
                    pagePath = path,
                    error = describe(e),
                    originTab = originTab,
                )
            }
        }
    }

    /** Narrow a section page to one kind of item, or back to all of them. */
    fun setSectionKind(kind: HomePageItemType?) {
        val page = _state.value as? BrowseState.SectionPage ?: return
        _state.value = page.copy(kind = kind)
    }

    /** Flip a section page between newest first and oldest first. */
    fun toggleSectionOrder() {
        val page = _state.value as? BrowseState.SectionPage ?: return
        _state.value = page.copy(newestFirst = !page.newestFirst)
    }

    /**
     * Runs a search.
     *
     * An empty query clears the results rather than searching for nothing, which is what the
     * gateway would otherwise do: it answers an empty query with the charts.
     *
     * The four kinds are four requests against the public catalog, issued together, and each is
     * painted as it lands. That is what the page is built on: an artist list that answers in 80ms
     * is on screen while the tracks are still coming, instead of the page waiting for the slowest
     * of four. [BrowseState.Search.pending] is the set still in flight, which the page renders as
     * skeletons.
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
            _state.value = BrowseState.Search(query = query, originTab = originTab)
            return
        }
        val previous = (_state.value as? BrowseState.Search)?.results ?: SearchResults()
        _state.value = BrowseState.Search(
            query = query, results = previous, busy = true, originTab = originTab,
            pending = SearchSection.entries.filter { it != SearchSection.ALL }.toSet(),
        )
        searchJob = scope.launch {
            try {
                delay(SEARCH_DEBOUNCE_MS)
                if (generation != searchGeneration) return@launch
                coroutineScope {
                    val gateway = async { attemptBrowse { api.search(trimmed) } }
                    var anySuccess = false
                    var firstFailure: Throwable? = null
                    api.publicSearchEach(trimmed).collect { (section, answer) ->
                        if (generation != searchGeneration) return@collect
                        val current = _state.value as? BrowseState.Search ?: return@collect
                        val chip = chipOf(section)
                        val next = answer.fold(
                            onSuccess = { part ->
                                anySuccess = true
                                current.copy(results = merge(current.results, part, section),
                                    pending = current.pending - chip, failed = current.failed - chip)
                            },
                            onFailure = { error ->
                                if (firstFailure == null) firstFailure = error
                                current.copy(pending = current.pending - chip, failed = current.failed + chip)
                            },
                        )
                        _state.value = next
                    }
                    val found = gateway.await()
                    if (generation != searchGeneration) return@coroutineScope
                    val current = _state.value as? BrowseState.Search ?: return@coroutineScope
                    found.exceptionOrNull()?.let { if (firstFailure == null) firstFailure = it }
                    val gatewayResults = found.getOrNull()
                    if (gatewayResults != null) anySuccess = true
                    val settled = current.copy(
                        results = if (gatewayResults != null) current.results.copy(
                            shows = gatewayResults.shows, episodes = gatewayResults.episodes,
                        ) else current.results,
                        pending = emptySet(), busy = false,
                        error = if (!anySuccess) describe(firstFailure ?: DeezerApiException("search failed")) else null,
                    )
                    lastSearch = settled
                    _state.value = settled
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != searchGeneration) return@launch
                _state.value = BrowseState.Search(query = query, results = previous,
                    error = describe(e), originTab = originTab)
            }
        }
    }

    /**
     * Searches one section again, after it failed.
     *
     * Retry is per section because the failure is: three sections showing and one refusing is a
     * different problem from nothing loading, and re-running the whole search would blank the
     * three that already worked.
     */
    fun retrySearchSection(section: SearchSection) {
        val current = _state.value as? BrowseState.Search ?: return
        val trimmed = current.query.trim()
        if (trimmed.isEmpty()) return
        val originTab = current.originTab
        searchGeneration++
        val generation = searchGeneration
        searchJob?.cancel()
        val target = transportOf(section)
        _state.value = current.copy(
            busy = true,
            pending = current.pending + section,
            failed = current.failed - section,
            error = null,
        )
        searchJob = scope.launch {
            try {
                val path = publicSearchPaths(trimmed).first { it.first == target }.second
                val answer = attemptBrowse { api.fromPublicSearch(target, api.readPublicSearch(path)) }
                val running = answer.getOrNull()?.let { merge(current.results, it, target) } ?: current.results
                val failure = answer.exceptionOrNull()
                if (generation != searchGeneration) return@launch
                val next = current.copy(
                    results = running,
                    busy = false,
                    pending = current.pending - section,
                    failed = if (failure == null) current.failed - section else current.failed + section,
                    error = failure?.let(::describe),
                )
                lastSearch = next
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != searchGeneration) return@launch
                _state.value = current.copy(busy = false, error = describe(e))
            }
        }
    }

    /** Keeps each answer in its own section, rather than replacing the whole result set. */
    private fun merge(
        into: SearchResults,
        part: PublicSearchResults,
        section: DeezerApi.PublicSearchSection,
    ): SearchResults = when (section) {
        DeezerApi.PublicSearchSection.TRACKS -> into.copy(tracks = part.tracks)
        DeezerApi.PublicSearchSection.ARTISTS -> into.copy(artists = part.artists)
        DeezerApi.PublicSearchSection.ALBUMS -> into.copy(albums = part.albums)
        DeezerApi.PublicSearchSection.PLAYLISTS -> into.copy(playlists = part.playlists)
    }

    /** The chip a wire section reports under. */
    private fun chipOf(section: DeezerApi.PublicSearchSection): SearchSection = when (section) {
        DeezerApi.PublicSearchSection.TRACKS -> SearchSection.SONGS
        DeezerApi.PublicSearchSection.ARTISTS -> SearchSection.ARTISTS
        DeezerApi.PublicSearchSection.ALBUMS -> SearchSection.ALBUMS
        DeezerApi.PublicSearchSection.PLAYLISTS -> SearchSection.PLAYLISTS
    }

    /** The wire section a chip retries. `ALL` is not a single request, so it is not offered. */
    private fun transportOf(section: SearchSection): DeezerApi.PublicSearchSection = when (section) {
        SearchSection.ARTISTS -> DeezerApi.PublicSearchSection.ARTISTS
        SearchSection.ALBUMS -> DeezerApi.PublicSearchSection.ALBUMS
        SearchSection.PLAYLISTS -> DeezerApi.PublicSearchSection.PLAYLISTS
        else -> DeezerApi.PublicSearchSection.TRACKS
    }

    /** The four public search paths for a query, in the order the page shows them. */
    private fun publicSearchPaths(query: String): List<Pair<DeezerApi.PublicSearchSection, String>> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return listOf(
            DeezerApi.PublicSearchSection.TRACKS to "search?q=$encoded&limit=${DeezerApi.Companion.TRACK_LIMIT}",
            DeezerApi.PublicSearchSection.ARTISTS to "search/artist?q=$encoded&limit=${DeezerApi.Companion.MIX_LIMIT}",
            DeezerApi.PublicSearchSection.ALBUMS to "search/album?q=$encoded&limit=${DeezerApi.Companion.MIX_LIMIT}",
            DeezerApi.PublicSearchSection.PLAYLISTS to "search/playlist?q=$encoded&limit=${DeezerApi.Companion.MIX_LIMIT}",
        )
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
        _state.value = libraryCache[section]?.copy(busy = true)
            ?: BrowseState.Library(section = section, busy = true)
        // Fall back to disk cache before hitting the network - shows instantly, then
        // the background load below replaces it with fresh data.
        loadLibraryFromDiskCache(section, generation)
        navigationJob = scope.launch {
            try {
                val next = when (section) {
                    LibrarySection.TRACKS -> {
                        val id = api.favoritesPlaylistId
                        if (id.isNullOrEmpty()) {
                            val previous = libraryCache[section] ?: BrowseState.Library(section = section)
                            previous.copy(
                                section = section,
                                error = "This account has no favourites playlist.",
                            )
                        } else {
                            BrowseState.Library(section = section, tracks = api.fullPlaylist(id).tracks)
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
                // Keep the whole-library cache current too: whichever door loaded a section,
                // the Library tab should open on it instead of starting cold.
                val full = libraryCache[LibrarySection.TRACKS] ?: BrowseState.Library(section = LibrarySection.TRACKS)
                val merged = when (section) {
                    LibrarySection.TRACKS -> full.copy(tracks = next.tracks, sectionErrors = full.sectionErrors - section)
                    LibrarySection.ALBUMS -> full.copy(albums = next.albums, sectionErrors = full.sectionErrors - section)
                    LibrarySection.ARTISTS -> full.copy(artists = next.artists, sectionErrors = full.sectionErrors - section)
                    LibrarySection.PLAYLISTS -> full.copy(playlists = next.playlists, sectionErrors = full.sectionErrors - section)
                }
                libraryCache[LibrarySection.TRACKS] = merged
                saveLibraryDiskCache(merged)
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                // A refused refresh keeps the list that was on screen: replacing it with an
                // empty error state is how a blip reads as "my library was deleted".
                val previous = libraryCache[section] ?: BrowseState.Library(section = section)
                _state.value = previous.copy(
                    section = section,
                    busy = false,
                    error = librarySectionError(section),
                )
            }
        }
    }

    /** The standalone Favourites tab; it reads Deezer's loved-tracks playlist, never local mock data. */
    fun showFavourites(fromLibraryCard: Boolean = false) {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        // From the Library grid's Favourite tracks card this is a pushed page, not a tab
        // switch: the Library goes on the stack first, so Back returns to it (M13). A tab tap
        // still resets the stack as before. The guard keeps a double-tap from stacking the
        // Favourites page under itself.
        val originTab = if (fromLibraryCard) BrowseTab.LIBRARY else BrowseTab.FAVOURITES
        if (fromLibraryCard) {
            if (_state.value is BrowseState.Library) stack.addLast(_state.value)
        } else {
            stack.clear()
        }
        cancelNavigation()
        val generation = ++favouritesGeneration
        val cached = favourites
        _state.value = cached?.copy(busy = true, error = null, removingTrackIds = emptySet(), originTab = originTab)
            ?: BrowseState.Favourites(busy = true, originTab = originTab)
        favouritesJob?.cancel()
        favouritesJob = scope.launch {
            try {
                val playlistId = api.favoritesPlaylistId
                val next = if (playlistId.isNullOrBlank()) {
                    BrowseState.Favourites(error = "This account has no favourites playlist.", originTab = originTab)
                } else {
                    val playlist = api.fullPlaylist(playlistId)
                    BrowseState.Favourites(tracks = playlist.tracks, totalTracks = playlist.trackCount, originTab = originTab)
                }
                if (generation != favouritesGeneration) return@launch
                favourites = next
                favouriteIds.clear()
                favouriteIds += next.tracks.mapNotNull { it.id }.filter { it.isNotBlank() }
                val full = libraryCache[LibrarySection.TRACKS] ?: BrowseState.Library(section = LibrarySection.TRACKS)
                val merged = full.copy(
                    tracks = next.tracks,
                    sectionErrors = if (next.error != null) {
                        full.sectionErrors + (LibrarySection.TRACKS to next.error)
                    } else {
                        full.sectionErrors - LibrarySection.TRACKS
                    },
                )
                libraryCache[LibrarySection.TRACKS] = merged
                saveLibraryDiskCache(merged)
                _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != favouritesGeneration) return@launch
                val previous = favourites
                val next = BrowseState.Favourites(
                    tracks = previous?.tracks.orEmpty(),
                    totalTracks = previous?.totalTracks,
                    error = describe(e),
                    originTab = originTab,
                )
                favourites = next
                _state.value = next
            }
        }
    }

    /**
     * Loads every library section at once so the filter chips show real content.
     *
     * A visit used to blank the page and refetch all four sections: the busy state ignored the
     * cache this function itself writes, and a single failed request discarded the other three
     * (an account with no favourites playlist id got none of albums/artists/playlists at all).
     * Now a fresh-enough clean cache answers instantly, a stale one renders while it refreshes,
     * sections load independently with each failure named in
     * [BrowseState.Library.sectionErrors] and the previous lists kept on screen, and a cold
     * start falls back to the disk snapshot before the network answers.
     */
    fun loadLibraryAll(section: LibrarySection = LibrarySection.TRACKS, force: Boolean = false) {
        cancelPublicBrowseRequests()
        cancelSearchRequest()
        favouritesJob?.cancel()
        favouritesGeneration++
        cancelNavigation()
        val generation = navigationGeneration
        stack.clear()
        val cached = libraryCache[LibrarySection.TRACKS]
        // Inside the freshness window with nothing outstanding, a tab tap is a no-op: the page
        // already shows this data. A recorded section error skips the window so the tap retries
        // it, and `force` is how a just-created playlist punches through.
        if (!force && cached != null && !cached.busy && cached.sectionErrors.isEmpty() &&
            System.currentTimeMillis() - libraryLoadedAtMs < LIBRARY_FRESH_MS
        ) {
            _state.value = cached.copy(section = section)
            return
        }
        _state.value = cached?.copy(section = section, busy = true, error = null)
            ?: BrowseState.Library(section = section, busy = true)
        startLibraryLoad(section, generation)
    }

    /**
     * Launches the four-section load. Split from [loadLibraryAll] so `back()` can restart a
     * load that search cancelled without clearing the navigation stack a second time.
     */
    private fun startLibraryLoad(section: LibrarySection, generation: Int) {
        navigationJob = scope.launch { loadLibrarySections(section, generation) }
    }

    private suspend fun loadLibrarySections(section: LibrarySection, generation: Int) {
        // Cold start with nothing in memory: the disk snapshot draws the page while the
        // gateway answers, instead of a blank grid. The presenter only ever wrote empty
        // library lists there (see the home-load writer), so this fallback never fired.
        var previous = libraryCache[LibrarySection.TRACKS]
        if (previous == null || !previous.hasAnyContent) {
            val disk = withContext(io) { metadataCache?.load() }?.takeIf { !it.isStale }
            val diskLibrary = disk?.let {
                BrowseState.Library(
                    section = LibrarySection.TRACKS,
                    tracks = it.libraryTracks.map { cached -> cached.toTrack() },
                    albums = it.libraryAlbums.map { cached -> cached.toAlbum() },
                    artists = it.libraryArtists.map { cached -> cached.toArtist() },
                    playlists = it.libraryPlaylists.map { cached -> cached.toPlaylist() },
                )
            }
            if (diskLibrary != null && diskLibrary.hasAnyContent) {
                previous = diskLibrary
                libraryCache[LibrarySection.TRACKS] = diskLibrary
                if (generation == navigationGeneration) {
                    _state.value = diskLibrary.copy(section = section, busy = true)
                }
            }
        }
        val known = previous ?: BrowseState.Library(section = LibrarySection.TRACKS)
        val results = coroutineScope {
            val tracks = async { sectionResult { favouritesTracks() } }
            val albums = async { sectionResult { api.getAlbums() } }
            val artists = async { sectionResult { api.getArtists() } }
            val playlists = async { sectionResult { api.getPlaylists() } }
            SectionResults(tracks.await(), albums.await(), artists.await(), playlists.await())
        }
        if (generation != navigationGeneration) return
        val errors = mutableMapOf<LibrarySection, String>()
        fun <T> pick(result: Result<List<T>>, failureSection: LibrarySection, fallback: List<T>): List<T> =
            result.fold(
                onSuccess = { it },
                onFailure = {
                    errors[failureSection] = librarySectionError(failureSection)
                    fallback
                },
            )
        val next = BrowseState.Library(
            section = section,
            tracks = pick(results.tracks, LibrarySection.TRACKS, known.tracks),
            albums = pick(results.albums, LibrarySection.ALBUMS, known.albums),
            artists = pick(results.artists, LibrarySection.ARTISTS, known.artists),
            playlists = pick(results.playlists, LibrarySection.PLAYLISTS, known.playlists),
            sectionErrors = errors,
        )
        libraryLoadedAtMs = System.currentTimeMillis()
        libraryCache[LibrarySection.TRACKS] = next.copy(section = LibrarySection.TRACKS)
        _state.value = next
        saveLibraryDiskCache(next)
    }

    /** A section load that reports failure as a value: one section refusing must not cancel
     * the other three, which a throwing `async` in a `coroutineScope` would do. */
    private suspend fun <T> sectionResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** The loved-tracks list, whole. A missing favourites playlist fails this section only;
     * it is not a reason to skip albums, artists and playlists as well. */
    private suspend fun favouritesTracks(): List<Track> {
        val id = api.favoritesPlaylistId
        if (id.isNullOrEmpty()) throw DeezerApiException("no favourites playlist")
        return api.fullPlaylist(id).tracks
    }

    /** The user-facing sentence for a section that would not load. The gateway's own message
     * is for logs; the raw text is what a failed load used to put on screen verbatim. */
    private fun librarySectionError(section: LibrarySection): String =
        if (section == LibrarySection.TRACKS && api.favoritesPlaylistId.isNullOrEmpty()) {
            "This account has no favourites playlist."
        } else {
            "Couldn't load your ${librarySectionLabel(section)} right now."
        }

    private fun librarySectionLabel(section: LibrarySection): String = when (section) {
        LibrarySection.TRACKS -> "favourite tracks"
        LibrarySection.ALBUMS -> "albums"
        LibrarySection.ARTISTS -> "artists"
        LibrarySection.PLAYLISTS -> "playlists"
    }

    /**
     * Wipes the library lists (and favourite ids) from the disk snapshot, leaving home cached.
     * Used when the account those lists belong to goes away - a family-profile switch or a
     * sign-out - so the next account never renders them from [loadLibrarySections]' restore.
     */
    private fun clearLibraryDiskCache() {
        val cache = metadataCache ?: return
        scope.launch {
            withContext(io) {
                cache.update { current ->
                    (current ?: MetadataSnapshot()).copy(
                        libraryTracks = emptyList(),
                        libraryAlbums = emptyList(),
                        libraryArtists = emptyList(),
                        libraryPlaylists = emptyList(),
                        favouriteIds = emptyList(),
                    )
                }
            }
        }
    }

    /** Persists the library lists into the shared snapshot without disturbing home/favourites. */
    private fun saveLibraryDiskCache(library: BrowseState.Library) {
        val cache = metadataCache ?: return
        scope.launch {
            withContext(io) {
                cache.update { current ->
                    (current ?: MetadataSnapshot()).copy(
                        libraryTracks = library.tracks.map { it.toCachedTrack() },
                        libraryAlbums = library.albums.map { it.toCachedAlbum() },
                        libraryArtists = library.artists.map { it.toCachedArtist() },
                        libraryPlaylists = library.playlists.map { it.toCachedPlaylist() },
                        savedAt = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    private fun Track.toCachedTrack(): CachedTrack = CachedTrack(
        id = id,
        title = title,
        artist = artists.firstOrNull()?.name,
        imageUrl = albumArt?.fullUrl,
        durationSeconds = durationSeconds,
    )

    private fun Album.toCachedAlbum(): CachedAlbum = CachedAlbum(
        id = id,
        title = title,
        artist = artists.firstOrNull()?.name,
        imageUrl = art?.fullUrl,
        fans = fans,
        favoriteDate = favoriteDate,
    )

    private fun Artist.toCachedArtist(): CachedArtist = CachedArtist(
        id = id,
        name = name,
        imageUrl = picture?.fullUrl,
        fans = fans,
        favoriteDate = favoriteDate,
    )

    private fun Playlist.toCachedPlaylist(): CachedPlaylist = CachedPlaylist(
        id = id,
        title = title,
        imageUrl = image?.fullUrl,
        trackCount = trackCount,
        favoriteDate = favoriteDate,
    )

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
        val restored = when {
            previous != null -> previous
            home != null -> home!!
            // Back pressed while the first home load is still in flight is not a sign-out:
            // there simply is nowhere to go back to yet.
            current is BrowseState.Loading -> current
            else -> BrowseState.SignedOut()
        }
        _state.value = restored
        // Opening search over a still-loading library cancels its load (showSearch) and stacks
        // the busy page; landing back on it would spin forever. Restart the load it lost -
        // without loadLibraryAll's stack clear, which would eat the rest of the back history.
        if (restored is BrowseState.Library && restored.busy) {
            startLibraryLoad(restored.section, navigationGeneration)
        }
    }

    /** Whether a playlist is in this account's library. A failed lookup says "not saved". */
    suspend fun isPlaylistSaved(id: String): Boolean = runCatching {
        api.getPlaylists().any { it.id == id }
    }.getOrDefault(false)

    /** Whether the named album is in the account's library, asked of the library itself. */
    /**
     * Creates a playlist and returns its id, or null when Deezer refused it.
     *
     * The reference's `create_playlist` sends `status: 0` for a private playlist
     * (`crates/deezer/src/client.rs:1535`); Trosic's `DeezerApi.createPlaylist` documents 1 as
     * private and was already tested, so the number is left to that call rather than guessed here
     * a second time.
     */
    suspend fun createPlaylist(title: String): String? = runCatching {
        api.createPlaylist(title.trim()).takeIf { it.isNotBlank() }
    }.getOrNull()

    suspend fun isAlbumSaved(id: String): Boolean = runCatching {
        api.getAlbums().any { it.id == id }
    }.getOrDefault(false)

    /**
     * Persist an album library change, returning false when Deezer refused it.
     *
     * The reference splits these by collection and never crosses them (`set_album_saved`,
     * `crates/deezer/src/client.rs:1601`): an album goes through `album.addFavorite` keyed by
     * `ALB_ID`. Before this existed the album page's Save ran the *playlist* path with an album
     * id, which is a write the gateway rejects at best and misapplies at worst.
     */
    suspend fun setAlbumSaved(id: String, saved: Boolean): Boolean = runCatching {
        if (saved) api.addFavoriteAlbum(id) else api.removeAlbum(id)
        true
    }.getOrDefault(false)

    /**
     * Persist a library change, returning false when Deezer refused it.
     *
     * Only for a playlist the account owns. Deezer has no "follow this playlist" call: the
     * reference refuses it outright - `add_playlist_to_library` is `bail!("deezer cannot follow a
     * playlist")` (`crates/deezer/src/client.rs:1569`) - and the list the picker shows is the
     * account's own playlists from the profile tab, which is what `isPlaylistSaved` checks. So
     * this covers removal, and adding back a playlist the account already owns.
     */
    suspend fun setPlaylistSaved(id: String, saved: Boolean): Boolean = runCatching {
        if (saved) api.addPlaylist(id) else api.removePlaylist(id)
        true
    }.getOrDefault(false)

    /**
     * Persist an artist library change, returning false when Deezer refused it. Mirrors
     * [setAlbumSaved]: an artist goes through `artist.addFavorite` / `artist.deleteFavorite`,
     * never the playlist path.
     */
    suspend fun setArtistSaved(id: String, saved: Boolean): Boolean = runCatching {
        if (saved) api.addFavoriteArtist(id) else api.removeArtist(id)
        true
    }.getOrDefault(false)

    /**
     * Renames a playlist the account owns, returning false when Deezer refused it. The current
     * playlist is read first so its description and visibility survive: `playlist.update` writes
     * the whole row, and sending an empty description or the default status would silently
     * blank the one and unshare the other.
     */
    suspend fun renamePlaylist(id: String, title: String): Boolean = runCatching {
        val clean = title.trim()
        if (clean.isEmpty()) return@runCatching false
        val current = api.playlist(id)
        api.updatePlaylist(id, clean, current.description.orEmpty(), current.status ?: 1)
        true
    }.getOrDefault(false)

    /**
     * Deletes a playlist the account owns, returning false when Deezer refused it. Distinct
     * from [setPlaylistSaved]'s removal (`playlist.deleteFavorite`): delete is the destructive
     * `playlist.delete`, offered only for playlists the account created.
     */
    suspend fun deleteOwnPlaylist(id: String): Boolean = runCatching {
        api.deletePlaylist(id)
        true
    }.getOrDefault(false)

    fun openAlbum(id: String) = open(DetailKind.ALBUM, id)

    /**
     * Load the next page of an artist's releases.
     *
     * Repeats until a tap finds nothing left, which is the requirement: the grid must not stop at
     * a fixed count. Paging ends when a page contributes no release that is not already shown -
     * see [ReleasePaging.withPage] for why that, and not the page size, is the stopping rule.
     *
     * Guarded against re-entry because the button is on screen during the request and a second
     * tap would otherwise issue the same page twice and fold it in twice.
     */
    fun loadMoreReleases() {
        val page = _state.value as? BrowseState.ArtistPage ?: return
        if (!page.paging.canLoadMore || page.loadingMore) return
        val generation = navigationGeneration
        _state.value = page.copy(loadingMore = true, error = null)
        scope.launch {
            try {
                val next = api.discographyPage(
                    artistId = page.id,
                    start = nextPageStart(page.paging),
                    nb = RELEASE_PAGE_SIZE,
                )
                if (generation != navigationGeneration) return@launch
                val current = _state.value as? BrowseState.ArtistPage ?: return@launch
                _state.value = current.copy(
                    paging = current.paging.withPage(next),
                    loadingMore = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                val current = _state.value as? BrowseState.ArtistPage ?: return@launch
                // A failed page keeps everything already loaded and stops offering more, so the
                // button cannot spin on a broken endpoint. Reloading the page retries it.
                _state.value = current.copy(
                    loadingMore = false,
                    paging = current.paging.copy(canLoadMore = false),
                    error = describe(e),
                )
            }
        }
    }

    /** Switch the release grid's chip. Filtering is over everything loaded, never one page. */
    fun setReleaseFilter(filter: ReleaseFilter) {
        val page = _state.value as? BrowseState.ArtistPage ?: return
        if (page.releaseFilter == filter) return
        _state.value = page.copy(releaseFilter = filter)
    }

    /** Reveal the rest of the artist's top tracks, or collapse back to five. */
    fun togglePopular() {
        val page = _state.value as? BrowseState.ArtistPage ?: return
        val expanded = page.popularShown > ARTIST_POPULAR_FIRST
        _state.value = page.copy(
            popularShown = if (expanded) {
                ARTIST_POPULAR_FIRST
            } else {
                minOf(page.topTracks.size, ARTIST_POPULAR_MAX)
            },
        )
    }

    /**
     * Count how many of this artist's tracks are in the listener's favourites.
     *
     * There is no endpoint for this - Deezer exposes the favourites playlist, not a per-artist
     * count - so the playlist is filtered by artist id. The count is only written once the list
     * has actually been read: showing "0 songs" before then would be a guess presented as a fact,
     * and the row is meant to be hidden when it is genuinely zero.
     */
    fun loadArtistFavouriteCount() {
        val page = _state.value as? BrowseState.ArtistPage ?: return
        val generation = navigationGeneration
        scope.launch {
            val tracks = runCatching {
                val playlistId = api.favoritesPlaylistId
                if (playlistId.isNullOrBlank()) emptyList() else api.fullPlaylist(playlistId).tracks
            }.getOrDefault(emptyList())
            if (generation != navigationGeneration) return@launch
            val current = _state.value as? BrowseState.ArtistPage ?: return@launch
            _state.value = current.copy(favouritedCount = tracks.count { it.isBy(page.id) })
        }
    }

    /**
     * Fills in what the artist is featured on, after the page is drawn.
     *
     * Deliberately not awaited and not allowed to fail the page: the section is secondary, and
     * [DeezerApi.appearsOn] already answers an empty list rather than throwing, so a gateway
     * refusal costs this section and nothing else.
     */
    private fun loadArtistAppearances(id: String) {
        val generation = navigationGeneration
        scope.launch {
            val appearances = api.appearsOn(id)
            if (generation != navigationGeneration) return@launch
            val current = _state.value as? BrowseState.ArtistPage ?: return@launch
            if (current.id != id) return@launch
            _state.value = current.copy(appearsOn = appearances)
        }
    }

    fun openPlaylist(id: String) = open(DetailKind.PLAYLIST, id)

    /**
     * Open an artist page.
     *
     * One gateway call: `deezer.pageArtist` already answers with the profile, the albums and the
     * top tracks together, so the page does not fan out into three requests and cannot show three
     * sections arriving at different times. The split into Albums and Singles and EPs is done by
     * [ArtistDiscography] from the one release list that call returns.
     *
     * A failure keeps whatever was on screen behind it in the back stack, so Back still works.
     */
    fun openArtist(id: String) {
        if (id.isBlank()) return
        cancelNavigation()
        val generation = navigationGeneration
        navigationJob = scope.launch {
            val parent = _state.value
            val originTab = tabFor(parent)
            stack.addLast(parent)
            _state.value = BrowseState.ArtistPage(id = id, originTab = originTab, busy = true)
            try {
                val artist = api.artist(id)
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ArtistPage(
                    id = id,
                    artist = artist,
                    // The page shows five and expands to ten, so ten is the useful number to
                    // hold; asking for the full top-100 would spend the call on rows that can
                    // never be reached.
                    topTracks = artist.topTracks.take(ARTIST_PAGE_TRACKS),
                    // pageArtist already returned a first block of releases, so the grid starts
                    // with something on screen instead of empty while the discography loads.
                    //
                    // `consumed` is reset to 0 rather than left at the seed's size: the seed
                    // came from pageArtist and the paging comes from album.getDiscography, and
                    // nothing guarantees the two endpoints order their first block the same
                    // way. Starting the discography at "however many pageArtist happened to
                    // return" could skip releases that discography had above that offset. The
                    // first "Show more" therefore re-reads from the beginning and lets dedupe
                    // absorb the overlap - one redundant request, in exchange for the guarantee
                    // that no release can be missed.
                    paging = if (artist.albums.isEmpty()) {
                        ReleasePaging()
                    } else {
                        ReleasePaging.complete(artist.albums)
                            .copy(canLoadMore = true, consumed = 0)
                    },
                    originTab = originTab,
                )
                // Deliberately after the page is on screen and not awaited: the favourites count
                // is one extra request against the favourites playlist, and the page must not
                // wait on it to draw. It fills in when it arrives, and the row is absent until
                // then rather than showing a zero it has not earned.
                loadArtistFavouriteCount()
                loadArtistAppearances(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                _state.value = BrowseState.ArtistPage(
                    id = id,
                    originTab = originTab,
                    error = describe(e),
                )
            }
        }
    }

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
                            // Ownership is the account's id against the playlist's owner. A
                            // playlist whose owner the answer did not name is not treated as
                            // theirs: offering a drag that the gateway will refuse is worse
                            // than offering none.
                            reorder = Reorder.of(
                                // Compared as numbers, not strings: the account's id comes back
                                // through a Long and the owner's through a raw gateway string,
                                // and a padded or differently-formatted pair that means the same
                                // user would otherwise silently disable the feature forever.
                                owned = Reorder.sameUser(playlist.user?.id, api.userId),
                                collaborative = false,
                                readOnly = null,
                                whole = playlist.tracks.size >= (playlist.trackCount ?: 0),
                                canWriteOrder = playlist.id != null,
                            ),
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

    private suspend fun loadHome() {
        cancelNavigation()
        val generation = navigationGeneration
        val previous = home
        _state.value = BrowseState.Home(
            sections = previous?.sections ?: emptyList(),
            favoriteArtists = previous?.favoriteArtists.orEmpty(),
            busy = true,
        )
        try {
            val sections = api.homePage().sections
            // Deezer's Home page feed is not the saved-artists profile tab. Load that real tab
            // separately so every saved artist is available, rather than mistaking a two-card
            // editorial/feed section for the user's favorites.
            val favoriteArtists = try {
                api.getArtists()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                previous?.favoriteArtists.orEmpty()
            }
            val next = BrowseState.Home(sections = sections, favoriteArtists = favoriteArtists)
            if (generation != navigationGeneration) return
            home = next
            _state.value = next
            // Persist the fresh home page to disk so the next cold start shows it instantly.
            metadataCache?.let { cache ->
                // The library lists used to be written as emptyList() here, on every home load:
                // the disk library was wiped as a side effect of opening Home, and the reader
                // downstream could never find anything. Persist what is known, and fall back to
                // what is already on disk.
                val knownLibrary = libraryCache[LibrarySection.TRACKS]
                val savedLibrary = cache.load()
                val snapshot = MetadataSnapshot(
                    homeSections = next.sections.map { section ->
                        CachedHomeSection(
                            title = section.title.orEmpty(),
                            layout = when (section.layout) {
                                HomePageSectionLayout.GRID -> "grid"
                                HomePageSectionLayout.HORIZONTAL_GRID -> "horizontal-grid"
                                HomePageSectionLayout.LARGE_CARD -> "large-card"
                                HomePageSectionLayout.HIGHLIGHT -> "item-highlight"
                                HomePageSectionLayout.ROW -> "row"
                            },
                            pagePath = section.pagePath,
                            items = section.items.map { item ->
                                val itemId = when (item.type) {
                                    HomePageItemType.ALBUM -> item.album?.id
                                    HomePageItemType.ARTIST -> item.artist?.id
                                    HomePageItemType.PLAYLIST -> item.playlist?.id
                                    HomePageItemType.TRACK -> item.track?.id
                                    HomePageItemType.SHOW -> item.show?.id
                                    HomePageItemType.CHANNEL -> item.channel?.target
                                    HomePageItemType.FLOW -> item.flow?.id
                                    else -> null
                                }
                                CachedHomeItem(
                                    type = item.type.toString(),
                                    id = itemId,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    imageUrl = item.imageUrl,
                                    target = item.target,
                                    isOpenable = item.isOpenable,
                                )
                            },
                        )
                    },
                    libraryTracks = knownLibrary?.tracks?.map { it.toCachedTrack() } ?: savedLibrary?.libraryTracks.orEmpty(),
                    libraryAlbums = knownLibrary?.albums?.map { it.toCachedAlbum() } ?: savedLibrary?.libraryAlbums.orEmpty(),
                    libraryArtists = knownLibrary?.artists?.map { it.toCachedArtist() } ?: savedLibrary?.libraryArtists.orEmpty(),
                    libraryPlaylists = knownLibrary?.playlists?.map { it.toCachedPlaylist() } ?: savedLibrary?.libraryPlaylists.orEmpty(),
                    favouriteIds = favouriteIds.toList(),
                    // Without this the field keeps its default 0, `isStale` compares now against
                    // the epoch, and every read is "stale" - so the instant-on cache this whole
                    // file exists for was never once used. Found by audit, not by a test: nothing
                    // asserted that a snapshot the presenter writes is fresh.
                    savedAt = System.currentTimeMillis(),
                )
                cache.save(snapshot)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != navigationGeneration) return
            // The old sections stay: a screen that empties because the network blipped is
            // worse than one that says so and keeps showing what it had.
            _state.value = BrowseState.Home(
                sections = previous?.sections ?: emptyList(),
                favoriteArtists = previous?.favoriteArtists.orEmpty(),
                error = describe(e),
            )
        }
    }

    /** Show the last home page from disk cache, if any. No network call. Runs on the IO dispatcher. */
    private fun loadHomeFromDiskCache() {
        metadataCache?.let { cache ->
            scope.launch {
                val snapshot = withContext(io) { cache.load() } ?: return@launch
                if (snapshot.isStale) return@launch
                val sections = snapshot.homeSections.map { it.toHomePageSection() }
                val cached = BrowseState.Home(sections = sections)
                home = cached
                _state.value = cached
            }
        }
    }

    /** Show the last library list from disk cache for [section], if any. No network call. Runs on the IO dispatcher. */
    private fun loadLibraryFromDiskCache(section: LibrarySection, generation: Int) {
        metadataCache?.let { cache ->
            scope.launch {
                val snapshot = withContext(io) { cache.load() } ?: return@launch
                if (snapshot.isStale) return@launch
                // A refresh that already landed wins over the disk copy arriving late.
                if (generation != navigationGeneration) return@launch
                when (section) {
                    LibrarySection.TRACKS -> {
                        val cached = snapshot.libraryTracks.map { it.toTrack() }
                        if (cached.isNotEmpty()) {
                            val library = BrowseState.Library(section = section, tracks = cached)
                            libraryCache[section] = library
                            _state.value = library
                        }
                    }
                    LibrarySection.ALBUMS -> {
                        val cached = snapshot.libraryAlbums.map { it.toAlbum() }
                        if (cached.isNotEmpty()) {
                            val library = BrowseState.Library(section = section, albums = cached)
                            libraryCache[section] = library
                            _state.value = library
                        }
                    }
                    LibrarySection.ARTISTS -> {
                        val cached = snapshot.libraryArtists.map { it.toArtist() }
                        if (cached.isNotEmpty()) {
                            val library = BrowseState.Library(section = section, artists = cached)
                            libraryCache[section] = library
                            _state.value = library
                        }
                    }
                    LibrarySection.PLAYLISTS -> {
                        val cached = snapshot.libraryPlaylists.map { it.toPlaylist() }
                        if (cached.isNotEmpty()) {
                            val library = BrowseState.Library(section = section, playlists = cached)
                            libraryCache[section] = library
                            _state.value = library
                        }
                    }
                }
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
        if (!musicNetworkAllowed()) {
            // Credential management remains available in Local Music mode, but successful sign-in
            // must not start catalog or browse requests until the listener selects Online/Hybrid.
            loadHomeFromDiskCache()
            _state.value = home ?: BrowseState.SignedOut()
            return
        }
        // Deliberately does NOT touch the recorded queue owner. Writing "this account owns the
        // queue" at sign-in is what would launder a previous account's queue into the new one:
        // if sign-out never completed, the old queue is still on disk, and claiming it here
        // would make the restore below accept it. Ownership is recorded where the queue is
        // written, by whoever was playing at the time.
        val profileError = restoreFamilyProfile()
        if (profileError != null) {
            // A saved family profile that can no longer be restored must not lock a valid ARL
            // out. Clear it and load home as the owner; the user can re-select a profile from
            // settings instead of being refused with no in-app recovery.
            settings.saveFamilyProfile(null)
        }
        loadHome()
    }

    /** Family state for the settings sheet; the presenter owns the one live session. */
    val familyEnabled: Boolean get() = api.familyEnabled
    val activeProfileId: String? get() = api.activeProfileId

    /** Stable local-history owner; null until Deezer has confirmed an account id. */
    val replayHistoryScope: String?
        get() = api.userId?.takeIf { it.isNotBlank() && it != "0" }?.let { accountId ->
            "deezer:$accountId:${api.activeProfileId?.takeIf(String::isNotBlank) ?: "owner"}"
        }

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
        // The previous member's library must not survive the switch (M11): not in memory, where
        // showLibrary would serve it until the reload landed - or keep it if a visit was
        // interrupted - and not in the disk snapshot a cold start restores. The home writer
        // only ever writes sections, never library lists, so nothing refills them from this
        // member's data until their own Library visit does.
        libraryCache.clear()
        libraryLoadedAtMs = 0L
        clearLibraryDiskCache()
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
     * A failed exchange is not proof that the ARL is invalid: DNS, connection and session
     * failures can all produce a missing user result. Keep the message neutral and include the
     * gateway/client detail when available so the offline choice remains a real alternative.
     */
    private fun arlRefused(): String {
        val reason = api.lastAuthError
        return if (reason.isNullOrEmpty()) "Couldn't verify the Deezer session. Check your connection or account cookies."
        else "Couldn't verify the Deezer session: $reason"
    }

    private fun tabFor(state: BrowseState): BrowseTab = when (state) {
        is BrowseState.Explore -> BrowseTab.EXPLORE
        is BrowseState.Search -> state.originTab
        is BrowseState.PublicGenrePage -> state.originTab
        is BrowseState.Channel -> state.originTab
        is BrowseState.SectionPage -> state.originTab
        is BrowseState.ShowPage -> state.originTab
        is BrowseState.Detail -> state.originTab
        is BrowseState.ArtistPage -> state.originTab
        is BrowseState.Library -> BrowseTab.LIBRARY
        is BrowseState.Favourites -> state.originTab
        is BrowseState.Home, is BrowseState.Loading, is BrowseState.SignedOut, BrowseState.SavedAccountOffline -> BrowseTab.HOME
    }

    private fun describe(e: Throwable): String = e.message ?: e.javaClass.simpleName
}
