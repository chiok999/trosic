package app.trosic.core.deezer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
 * How long a removal waits before the gateway is asked, so Undo can still take it back
 * (Sonora's `held_back`: the removal is reported at once and written only once the toast goes,
 * so an Undo never re-adds the favourite at the top). Public: the toast that carries the Undo
 * in `:app` must stay up for exactly as long as the presenter is still listening for it.
 */
const val REMOVAL_UNDO_WINDOW_MS: Long = 5_000L

/** How long drags may keep coming before a playlist order is written once (Sonora's reorder timer). */
private const val REORDER_DEBOUNCE_MS = 700L

/**
 * When a whole-library load settles (Sonora's `logic::library::settle`): the shelf is failed as
 * a whole only when every fatal part failed. A part that failed beside good rows - fresh or
 * primed from disk - is a named section error, never a dead page. Pure, so the rule is testable
 * without a gateway.
 */
internal object LibrarySettle {
    /** The parts whose joint failure fails the shelf (Sonora's streaming `FATAL`). */
    val FATAL_SECTIONS: List<LibrarySection> =
        listOf(LibrarySection.TRACKS, LibrarySection.PLAYLISTS, LibrarySection.ALBUMS)

    fun settledError(errors: Map<LibrarySection, String>, hasContent: Boolean): String? {
        if (hasContent || !FATAL_SECTIONS.all { it in errors }) return null
        return FATAL_SECTIONS.joinToString(" ") { errors.getValue(it) }
    }
}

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
    /** Local playlist-folder grouping (Phase D). Null in tests and when unused. */
    private val folderStore: PlaylistFolderStore? = null,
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

    /** One-shot messages for things that happened off-screen (a delayed removal refusing). */
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    /**
     * Local playlist folders (Phase D): how the library's playlists are filed, held apart
     * from the shelf itself because Deezer has no server folders to read - see
     * [PlaylistOutline]. Loaded once from [folderStore] at construction; every edit applies
     * to the in-memory outline first and persists behind it, so the page never waits on the
     * disk. Deliberately not epoch-guarded like the pending removals: folders organise this
     * device, and an account switch changes which filings render, not what they mean.
     */
    private val outlineLock = Any()
    private val _playlistOutline = MutableStateFlow(PlaylistOutline.EMPTY)
    val playlistOutline: StateFlow<PlaylistOutline> = _playlistOutline.asStateFlow()

    init {
        val store = folderStore
        if (store != null) {
            scope.launch {
                val loaded = store.load()
                // Publish only into a still-empty outline: an edit made in the moments
                // before the file read landed already moved it on, and the disk copy
                // must not overwrite the edit (its own save writes behind it).
                synchronized(outlineLock) {
                    if (_playlistOutline.value == PlaylistOutline.EMPTY) {
                        _playlistOutline.value = loaded
                    }
                }
            }
        }
    }

    /**
     * Removals applied locally whose gateway write is still waiting out the Undo window, by
     * token. Guarded by [removalLock] because the writes run on the IO dispatcher.
     */
    private val removalLock = Any()
    private val pendingRemovals = mutableMapOf<Long, PendingRemoval>()
    private var nextRemovalToken = 0L

    /**
     * Favourite edits made while a load was in flight, replayed onto whatever that load lands
     * (Sonora's `lay_over`): a stale gateway answer must not un-like the track the listener
     * just unliked, or resurrect the one they just liked.
     */
    private val pendingTrackEdits = mutableMapOf<String, Track?>()

    /** Bumped when the account changes, so work scheduled for the last account never lands on the next. */
    private var accountEpoch = 0

    /** The reorder waiting out a pause in the listener's drags, and the one being written now. */
    private var pendingOrder: PendingOrder? = null
    private var reorderJob: Job? = null
    private var writingOrderId: String? = null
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

    private enum class RemovalKind { UNFAVOURITE_TRACK, UNSAVE_ALBUM, UNSAVE_ARTIST, REMOVE_PLAYLIST }

    /** A removal the listener has seen but the provider has not been asked about yet. */
    private class PendingRemoval(
        val token: Long,
        val kind: RemovalKind,
        val id: String,
        val epoch: Int,
        val track: Track? = null,
        val trackIndex: Int = -1,
        val album: Album? = null,
        val albumIndex: Int = -1,
        val artist: Artist? = null,
        val artistIndex: Int = -1,
        val playlist: Playlist? = null,
        val playlistIndex: Int = -1,
    ) {
        var job: Job? = null
    }

    /** A playlist order the page shows but the gateway has not been sent yet. */
    private data class PendingOrder(
        val playlistId: String,
        val kind: DetailKind,
        val seen: List<String>,
        val wanted: List<String>,
        val epoch: Int,
    )

    private val BrowseState.Library.hasAnyContent: Boolean
        get() = tracks.isNotEmpty() || albums.isNotEmpty() || artists.isNotEmpty() || playlists.isNotEmpty()

    /** The snapshot key a section is filed under (Sonora's `LibraryPart::key`). */
    private val LibrarySection.diskKey: String
        get() = when (this) {
            LibrarySection.TRACKS -> "tracks"
            LibrarySection.ALBUMS -> "albums"
            LibrarySection.ARTISTS -> "artists"
            LibrarySection.PLAYLISTS -> "playlists"
        }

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
        forgetPendingLibraryWork()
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
     * The page is reordered at once; the write waits for a pause in the drags and then goes
     * once with the final order (Sonora's `PendingOrder` + timer). A drag used to write per
     * move - a burst of full-order writes for one gesture. [Reorder.OFF] and [Reorder.RULED]
     * do nothing, because the page only draws handles for [Reorder.ON]; checking again here
     * keeps a caller that calls anyway from writing an order the listener never saw.
     *
     * The write is the existing [DeezerApi.reorderPlaylist], which re-reads the full order and
     * refuses when the playlist moved underneath. A refusal reloads the page rather than
     * leaving the optimistic order on screen as if it had been kept.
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
        scheduleReorderWrite(playlistId, detail.kind, seen, wanted)
        return true
    }

    /** Parks the latest order and restarts the pause timer; earlier moves in the burst coalesce. */
    private fun scheduleReorderWrite(
        playlistId: String,
        kind: DetailKind,
        seen: List<String>,
        wanted: List<String>,
    ) {
        val previous = pendingOrder
        pendingOrder = PendingOrder(
            playlistId = playlistId,
            kind = kind,
            // The order the gateway still holds is the one before the burst, not the page
            // order before this move - the page has been moving optimistically since.
            seen = previous?.takeIf { it.playlistId == playlistId }?.seen ?: seen,
            wanted = wanted,
            epoch = accountEpoch,
        )
        reorderJob?.cancel()
        reorderJob = scope.launch {
            delay(REORDER_DEBOUNCE_MS)
            flushPendingOrder()
        }
    }

    /** Writes the parked order once the drags pause; serialises against a write in flight. */
    private suspend fun flushPendingOrder() {
        while (true) {
            val pending = pendingOrder ?: return
            if (pending.epoch != accountEpoch) {
                pendingOrder = null
                return
            }
            if (writingOrderId != null) {
                delay(300)
                continue
            }
            pendingOrder = null
            writingOrderId = pending.playlistId
            val kept = try {
                withContext(io) { api.reorderPlaylist(pending.playlistId, pending.seen, pending.wanted) }
            } catch (e: CancellationException) {
                writingOrderId = null
                throw e
            } catch (e: Exception) {
                false
            }
            writingOrderId = null
            if (!kept) {
                // The playlist changed under the listener, or the write failed. Reloading
                // shows what the provider actually holds instead of a page that claims an
                // order it does not. Moves made during the failed write go with it.
                pendingOrder = null
                val showing = _state.value as? BrowseState.Detail
                if (showing != null && showing.id == pending.playlistId) {
                    runCatching { open(pending.kind, pending.playlistId) }
                }
                return
            }
            // Moves made while this write was out are still parked; loop to write them next,
            // against the order just confirmed (their `seen` was captured from the page,
            // which already showed the order this write sent).
        }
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
                // Favourite edits made while this section was in flight ride over its answer.
                val landed = if (section == LibrarySection.TRACKS) {
                    next.copy(tracks = landedTracks(next.tracks))
                } else {
                    next
                }
                libraryCache[section] = landed
                // Keep the whole-library cache current too: whichever door loaded a section,
                // the Library tab should open on it instead of starting cold.
                val full = libraryCache[LibrarySection.TRACKS] ?: BrowseState.Library(section = LibrarySection.TRACKS)
                val merged = when (section) {
                    LibrarySection.TRACKS -> full.copy(tracks = landed.tracks, sectionErrors = full.sectionErrors - section)
                    LibrarySection.ALBUMS -> full.copy(albums = landed.albums, sectionErrors = full.sectionErrors - section)
                    LibrarySection.ARTISTS -> full.copy(artists = landed.artists, sectionErrors = full.sectionErrors - section)
                    LibrarySection.PLAYLISTS -> full.copy(playlists = landed.playlists, sectionErrors = full.sectionErrors - section)
                }
                libraryCache[LibrarySection.TRACKS] = merged
                saveLibrarySectionDiskCache(section, merged)
                _state.value = landed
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
                    BrowseState.Favourites(
                        tracks = landedTracks(playlist.tracks),
                        totalTracks = playlist.trackCount,
                        originTab = originTab,
                    )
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
                saveLibrarySectionDiskCache(LibrarySection.TRACKS, merged)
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
            // Library sections never expire by age (Phase B): the snapshot is shed section by
            // section as fresh rows land, and a section the gateway refuses keeps its primed
            // rows. The 3-day staleness gate still applies to the home block, whose writer owns
            // savedAt; applying it here threw away a usable library after three quiet days.
            val disk = withContext(io) { metadataCache?.load() }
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
        // Phase A: each section publishes the moment it lands (Sonora's place/extend), instead
        // of the page waiting for the slowest of the four. `working` starts from what memory or
        // the disk prime already showed, so a section that refuses keeps its rows and only
        // gains a named error; the shelf fails as a whole only when every fatal part failed
        // with nothing to show (LibrarySettle).
        val landingMutex = Mutex()
        var working = known.copy(section = section, busy = true, error = null)
        if (generation == navigationGeneration) _state.value = working

        suspend fun <T> land(
            landedSection: LibrarySection,
            result: Result<List<T>>,
            place: (BrowseState.Library, List<T>) -> BrowseState.Library,
        ) {
            landingMutex.withLock {
                if (generation != navigationGeneration) return
                working = result.fold(
                    onSuccess = { rows ->
                        place(working, rows).copy(sectionErrors = working.sectionErrors - landedSection)
                    },
                    onFailure = {
                        working.copy(
                            sectionErrors = working.sectionErrors +
                                (landedSection to librarySectionError(landedSection)),
                        )
                    },
                )
                _state.value = working
                // Keep only on success (Phase B): a landed section is remembered whole; a
                // refused one leaves the previous snapshot section untouched.
                if (result.isSuccess) saveLibrarySectionDiskCache(landedSection, working)
            }
        }

        coroutineScope {
            val jobs = listOf(
                async {
                    land(LibrarySection.TRACKS, sectionResult { favouritesTracks() }) { lib, rows ->
                        lib.copy(tracks = landedTracks(rows))
                    }
                },
                async {
                    land(LibrarySection.ALBUMS, sectionResult { api.getAlbums() }) { lib, rows ->
                        lib.copy(albums = rows)
                    }
                },
                async {
                    land(LibrarySection.ARTISTS, sectionResult { api.getArtists() }) { lib, rows ->
                        lib.copy(artists = rows)
                    }
                },
                async {
                    val result = sectionResult { api.getPlaylists() }
                    land(LibrarySection.PLAYLISTS, result) { lib, rows ->
                        lib.copy(playlists = rows)
                    }
                    if (generation == navigationGeneration) {
                        result.onSuccess { rows -> pruneOutlineTo(rows.mapNotNull { it.id }) }
                    }
                },
            )
            jobs.awaitAll()
        }
        if (generation != navigationGeneration) return
        val settled = working.copy(
            busy = false,
            error = LibrarySettle.settledError(working.sectionErrors, working.hasAnyContent),
        )
        libraryLoadedAtMs = System.currentTimeMillis()
        libraryCache[LibrarySection.TRACKS] = settled.copy(section = LibrarySection.TRACKS)
        _state.value = settled
    }

    /**
     * Refetches one library section and merges it in place - the targeted relist Sonora runs
     * after a change elsewhere (`pending_relist`), instead of reloading all four sections
     * because one playlist was created, renamed or deleted. The lists already on screen stay
     * until the fresh answer lands; a refusal names the section and keeps them.
     */
    fun reloadLibrarySection(section: LibrarySection) {
        val generation = navigationGeneration
        scope.launch {
            try {
                val merged = when (section) {
                    LibrarySection.TRACKS -> {
                        val id = api.favoritesPlaylistId
                        if (id.isNullOrEmpty()) throw DeezerApiException("no favourites playlist")
                        val tracks = landedTracks(api.fullPlaylist(id).tracks)
                        mergeLibrarySection(section) { it.copy(tracks = tracks) }
                    }
                    LibrarySection.ALBUMS -> {
                        val albums = api.getAlbums()
                        mergeLibrarySection(section) { it.copy(albums = albums) }
                    }
                    LibrarySection.ARTISTS -> {
                        val artists = api.getArtists()
                        mergeLibrarySection(section) { it.copy(artists = artists) }
                    }
                    LibrarySection.PLAYLISTS -> {
                        val playlists = api.getPlaylists()
                        mergeLibrarySection(section) { it.copy(playlists = playlists) }
                    }
                }
                if (generation != navigationGeneration) return@launch
                if (section == LibrarySection.PLAYLISTS) {
                    pruneOutlineTo(merged.playlists.mapNotNull { it.id })
                }
                saveLibrarySectionDiskCache(section, merged)
                val current = _state.value as? BrowseState.Library
                if (current != null) {
                    _state.value = when (section) {
                        LibrarySection.TRACKS -> current.copy(
                            tracks = merged.tracks,
                            sectionErrors = current.sectionErrors - section,
                        )
                        LibrarySection.ALBUMS -> current.copy(
                            albums = merged.albums,
                            sectionErrors = current.sectionErrors - section,
                        )
                        LibrarySection.ARTISTS -> current.copy(
                            artists = merged.artists,
                            sectionErrors = current.sectionErrors - section,
                        )
                        LibrarySection.PLAYLISTS -> current.copy(
                            playlists = merged.playlists,
                            sectionErrors = current.sectionErrors - section,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != navigationGeneration) return@launch
                val current = _state.value as? BrowseState.Library
                if (current != null) {
                    _state.value = current.copy(
                        sectionErrors = current.sectionErrors +
                            (section to librarySectionError(section)),
                    )
                }
            }
        }
    }

    /** Merges one freshly loaded section into the whole-library cache and returns the merge. */
    private fun mergeLibrarySection(
        section: LibrarySection,
        place: (BrowseState.Library) -> BrowseState.Library,
    ): BrowseState.Library {
        val full = libraryCache[LibrarySection.TRACKS]
            ?: BrowseState.Library(section = LibrarySection.TRACKS)
        val merged = place(full).copy(sectionErrors = full.sectionErrors - section)
        libraryCache[LibrarySection.TRACKS] = merged
        return merged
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
     * Drops everything scheduled against the account that is going away: pending removal writes
     * are cancelled (never sent under the next account's session), in-flight favourite edits and
     * the waiting reorder go with them, and the epoch moves so anything already running checks
     * ownership before it publishes.
     */
    private fun forgetPendingLibraryWork() {
        accountEpoch++
        val pending = synchronized(removalLock) {
            val held = pendingRemovals.values.toList()
            pendingRemovals.clear()
            pendingTrackEdits.clear()
            held
        }
        pending.forEach { it.job?.cancel() }
        reorderJob?.cancel()
        reorderJob = null
        pendingOrder = null
        writingOrderId = null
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
                        librarySavedAt = emptyMap(),
                    )
                }
            }
        }
    }

    /**
     * Keeps one library section into the shared snapshot (Sonora's `keep`): only the section
     * that just loaded successfully is rewritten, with its own stamp. A section that failed
     * keeps whatever the last success left on disk - saving the whole merged state used to
     * re-stamp fallback rows as fresh and let a blip overwrite a good snapshot section by
     * section. Sections never expire by age; the next successful load sheds them.
     */
    private fun saveLibrarySectionDiskCache(section: LibrarySection, library: BrowseState.Library) {
        val cache = metadataCache ?: return
        scope.launch {
            withContext(io) {
                cache.update { current ->
                    val base = current ?: MetadataSnapshot()
                    val now = System.currentTimeMillis()
                    val stamps = base.librarySavedAt.toMutableMap()
                    stamps[section.diskKey] = now
                    when (section) {
                        LibrarySection.TRACKS -> base.copy(
                            libraryTracks = library.tracks.map { it.toCachedTrack() },
                            librarySavedAt = stamps,
                        )
                        LibrarySection.ALBUMS -> base.copy(
                            libraryAlbums = library.albums.map { it.toCachedAlbum() },
                            librarySavedAt = stamps,
                        )
                        LibrarySection.ARTISTS -> base.copy(
                            libraryArtists = library.artists.map { it.toCachedArtist() },
                            librarySavedAt = stamps,
                        )
                        LibrarySection.PLAYLISTS -> base.copy(
                            libraryPlaylists = library.playlists.map { it.toCachedPlaylist() },
                            librarySavedAt = stamps,
                        )
                    }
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

    /**
     * Add or remove a loved track, then verify against Deezer's refreshed playlist.
     *
     * The edit is recorded in [pendingTrackEdits] before the write leaves: a library load
     * already in flight lands with this change laid over it (Sonora's `lay_over`) instead of
     * the gateway's before picture. An add without the [track] row itself cannot be laid
     * over - there is nothing to show - so only removals and row-carrying adds record.
     */
    fun setFavouriteTrack(trackId: String, favourite: Boolean, track: Track? = null) {
        val playlistId = api.favoritesPlaylistId ?: return
        val current = _state.value as? BrowseState.Favourites
        if (current != null && trackId in current.removingTrackIds) return
        synchronized(removalLock) {
            if (!favourite || track != null) {
                pendingTrackEdits[trackId] = if (favourite) track else null
            }
        }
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
                synchronized(removalLock) { pendingTrackEdits.remove(trackId) }
                val latest = favourites ?: pending
                val landed = landedTracks(playlist.tracks)
                val next = (latest ?: BrowseState.Favourites()).copy(
                    tracks = landed,
                    totalTracks = playlist.trackCount,
                    busy = false,
                    error = null,
                    removingTrackIds = latest?.removingTrackIds.orEmpty() - trackId,
                )
                favourites = next
                val full = libraryCache[LibrarySection.TRACKS]
                    ?: BrowseState.Library(section = LibrarySection.TRACKS)
                val merged = full.copy(
                    tracks = landed,
                    sectionErrors = full.sectionErrors - LibrarySection.TRACKS,
                )
                libraryCache[LibrarySection.TRACKS] = merged
                saveLibrarySectionDiskCache(LibrarySection.TRACKS, merged)
                if (_state.value is BrowseState.Favourites) _state.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != favouritesGeneration) return@launch
                // The write refused, so the gateway still holds the old truth: the recorded
                // edit must not keep hiding (or inventing) the row on later landings.
                synchronized(removalLock) { pendingTrackEdits.remove(trackId) }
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

    /**
     * Lays the pending favourite edits over a list a load just read, and drops tracks whose
     * delayed removal is still waiting out its Undo window. Sonora's `lay_over` plus its
     * held-back removals: between them, no landing can briefly resurrect a removal or lose a
     * like the gateway has not caught up with yet.
     */
    private fun landedTracks(tracks: List<Track>): List<Track> {
        val (edits, pendingIds) = synchronized(removalLock) {
            pendingTrackEdits.toMap() to pendingRemovals.values
                .filter { it.kind == RemovalKind.UNFAVOURITE_TRACK }
                .map { it.id }
                .toSet()
        }
        var landed = tracks
        for ((id, edit) in edits) {
            landed = if (edit == null) {
                landed.filter { it.id != id }
            } else if (landed.any { it.id == id }) {
                landed.map { if (it.id == id) edit else it }
            } else {
                listOf(edit) + landed
            }
        }
        if (pendingIds.isNotEmpty()) landed = landed.filter { it.id !in pendingIds }
        return landed
    }

    /**
     * Takes a favourite track out locally at once and asks the gateway only when the Undo
     * window closes (Sonora's announced removal). Returns the Undo token, or null when the
     * track is in neither list this presenter holds - then the caller falls back to the
     * immediate path, which has to fetch the row anyway.
     */
    fun removeFavouriteTrackDelayed(trackId: String, track: Track? = null): Long? {
        val pending: PendingRemoval
        synchronized(removalLock) {
            pendingRemovals.values.firstOrNull {
                it.kind == RemovalKind.UNFAVOURITE_TRACK && it.id == trackId
            }?.let { return it.token }
            val fav = favourites
            val full = libraryCache[LibrarySection.TRACKS]
            val favIndex = fav?.tracks?.indexOfFirst { it.id == trackId } ?: -1
            val libIndex = full?.tracks?.indexOfFirst { it.id == trackId } ?: -1
            val snapshot = track
                ?: fav?.tracks?.firstOrNull { it.id == trackId }
                ?: full?.tracks?.firstOrNull { it.id == trackId }
                ?: return null
            val token = ++nextRemovalToken
            pending = PendingRemoval(
                token = token,
                kind = RemovalKind.UNFAVOURITE_TRACK,
                id = trackId,
                epoch = accountEpoch,
                track = snapshot,
                trackIndex = if (favIndex >= 0) favIndex else libIndex,
            )
            pendingRemovals[token] = pending
            pendingTrackEdits[trackId] = null
            favouriteIds.remove(trackId)
            if (fav != null && favIndex >= 0) {
                val next = fav.copy(
                    tracks = fav.tracks.filter { it.id != trackId },
                    totalTracks = fav.totalTracks?.let { (it - 1).coerceAtLeast(0) },
                )
                favourites = next
                if (_state.value is BrowseState.Favourites) _state.value = next
            }
            if (full != null && libIndex >= 0) {
                val merged = full.copy(tracks = full.tracks.filter { it.id != trackId })
                libraryCache[LibrarySection.TRACKS] = merged
                (_state.value as? BrowseState.Library)?.let { current ->
                    _state.value = current.copy(tracks = merged.tracks)
                }
            }
        }
        scheduleRemovalWrite(pending)
        return pending.token
    }

    /** Unsaves an album locally at once; the gateway write waits out the Undo window. */
    fun unsaveAlbumDelayed(id: String): Long? {
        val pending: PendingRemoval
        synchronized(removalLock) {
            pendingRemovals.values.firstOrNull {
                it.kind == RemovalKind.UNSAVE_ALBUM && it.id == id
            }?.let { return it.token }
            val full = libraryCache[LibrarySection.TRACKS] ?: return null
            val index = full.albums.indexOfFirst { it.id == id }
            if (index < 0) return null
            val token = ++nextRemovalToken
            pending = PendingRemoval(token, RemovalKind.UNSAVE_ALBUM, id, accountEpoch, album = full.albums[index], albumIndex = index)
            pendingRemovals[token] = pending
            val merged = full.copy(albums = full.albums.filter { it.id != id })
            libraryCache[LibrarySection.TRACKS] = merged
            (_state.value as? BrowseState.Library)?.let { current ->
                _state.value = current.copy(albums = merged.albums)
            }
        }
        scheduleRemovalWrite(pending)
        return pending.token
    }

    /** Unsaves an artist locally at once; the gateway write waits out the Undo window. */
    fun unsaveArtistDelayed(id: String): Long? {
        val pending: PendingRemoval
        synchronized(removalLock) {
            pendingRemovals.values.firstOrNull {
                it.kind == RemovalKind.UNSAVE_ARTIST && it.id == id
            }?.let { return it.token }
            val full = libraryCache[LibrarySection.TRACKS] ?: return null
            val index = full.artists.indexOfFirst { it.id == id }
            if (index < 0) return null
            val token = ++nextRemovalToken
            pending = PendingRemoval(token, RemovalKind.UNSAVE_ARTIST, id, accountEpoch, artist = full.artists[index], artistIndex = index)
            pendingRemovals[token] = pending
            val merged = full.copy(artists = full.artists.filter { it.id != id })
            libraryCache[LibrarySection.TRACKS] = merged
            (_state.value as? BrowseState.Library)?.let { current ->
                _state.value = current.copy(artists = merged.artists)
            }
        }
        scheduleRemovalWrite(pending)
        return pending.token
    }

    /** Removes a playlist from the library locally at once; the write waits out the Undo window. */
    fun removePlaylistFromLibraryDelayed(id: String): Long? {
        val pending: PendingRemoval
        synchronized(removalLock) {
            pendingRemovals.values.firstOrNull {
                it.kind == RemovalKind.REMOVE_PLAYLIST && it.id == id
            }?.let { return it.token }
            val full = libraryCache[LibrarySection.TRACKS] ?: return null
            val index = full.playlists.indexOfFirst { it.id == id }
            if (index < 0) return null
            val token = ++nextRemovalToken
            pending = PendingRemoval(token, RemovalKind.REMOVE_PLAYLIST, id, accountEpoch, playlist = full.playlists[index], playlistIndex = index)
            pendingRemovals[token] = pending
            val merged = full.copy(playlists = full.playlists.filter { it.id != id })
            libraryCache[LibrarySection.TRACKS] = merged
            (_state.value as? BrowseState.Library)?.let { current ->
                _state.value = current.copy(playlists = merged.playlists)
            }
        }
        scheduleRemovalWrite(pending)
        return pending.token
    }

    /**
     * Takes a pending removal back before the gateway is asked: the item returns where it was
     * and the scheduled write is cancelled, so no round trip ever happens for it to undo.
     * Returns false once the window has closed (or the account changed under it).
     */
    fun undoPendingRemoval(token: Long): Boolean {
        val pending = synchronized(removalLock) { pendingRemovals.remove(token) } ?: return false
        pending.job?.cancel()
        restoreRemoval(pending)
        return true
    }

    // ------------------------------------------------------------------ playlist folders

    /**
     * Creates a local folder (Phase D) and files nothing into it: a new folder starts empty,
     * and the playlist the listener meant to file follows through the picker. Returns the
     * folder id, or null for a blank name - the dialog already refuses those, this is the
     * belt to its braces. Folder ids are device-local UUIDs: they name this device's
     * grouping, never leave it, and cannot collide with a Deezer id.
     */
    fun createPlaylistFolder(name: String, parentId: String? = null): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val id = java.util.UUID.randomUUID().toString()
        updateOutline { it.addFolder(id, trimmed, parentId) }
        return id
    }

    fun renamePlaylistFolder(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        updateOutline { it.renameFolder(id, trimmed) }
    }

    /**
     * Deletes a folder the way Sonora dissolves one: what it held - playlists and subfolders
     * alike - moves up to the folder around it, never deleted with it.
     */
    fun dissolvePlaylistFolder(id: String) = updateOutline { it.dissolveFolder(id) }

    /** Files a playlist into a folder (null = the top level). Local only; the gateway is never told. */
    fun filePlaylist(playlistId: String, folderId: String?) = updateOutline { it.placePlaylist(playlistId, folderId) }

    /** Moves a folder under a new parent (null = the top level), never into itself or a folder inside it. */
    fun movePlaylistFolder(id: String, parentId: String?) = updateOutline { it.placeFolder(id, parentId) }

    private fun updateOutline(transform: (PlaylistOutline) -> PlaylistOutline) {
        val changed = synchronized(outlineLock) {
            val next = transform(_playlistOutline.value)
            if (next == _playlistOutline.value) return
            _playlistOutline.value = next
            next
        }
        val store = folderStore ?: return
        scope.launch { store.save(changed) }
    }

    private fun forgetPlaylistFromOutline(playlistId: String) =
        updateOutline { it.forgetPlaylist(playlistId) }

    /**
     * The last step of a playlists answer that came from the gateway: filings for playlists
     * it no longer lists are dropped, so a playlist removed on another client stops being
     * carried in the file forever. Only gateway answers prune - a refused load (or the disk
     * prime) proves nothing about what the library holds.
     */
    private fun pruneOutlineTo(playlistIds: Collection<String>) {
        val ids = playlistIds.toSet()
        updateOutline { it.pruneMissing(ids) }
    }

    /** Waits out the Undo window, then writes - unless the removal was taken back meanwhile. */
    private fun scheduleRemovalWrite(pending: PendingRemoval) {
        pending.job = scope.launch {
            delay(REMOVAL_UNDO_WINDOW_MS)
            synchronized(removalLock) {
                if (pendingRemovals[pending.token] !== pending) return@launch
                pendingRemovals.remove(pending.token)
            }
            if (pending.epoch != accountEpoch) return@launch
            val kept = try {
                performRemovalWrite(pending)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (kept) {
                onRemovalConfirmed(pending)
            } else {
                restoreRemoval(pending)
                _notices.tryEmit(
                    if (pending.kind == RemovalKind.UNFAVOURITE_TRACK) {
                        "Couldn't remove that track. It's back in your favourites."
                    } else {
                        "Couldn't remove it. It's back in your library."
                    },
                )
            }
        }
    }

    /** Performs a confirmed delayed removal. False means the item goes back where it was. */
    private suspend fun performRemovalWrite(pending: PendingRemoval): Boolean = when (pending.kind) {
        RemovalKind.UNFAVOURITE_TRACK -> {
            val playlistId = api.favoritesPlaylistId
            if (playlistId.isNullOrEmpty()) {
                false
            } else {
                favouritesMutationMutex.withLock {
                    api.removeFavorite(pending.id)
                    val refreshed = api.fullPlaylist(playlistId)
                    if (refreshed.tracks.any { it.id == pending.id }) {
                        throw DeezerApiException("Deezer did not confirm that this track was removed.")
                    }
                    if (pending.epoch == accountEpoch) {
                        val landed = landedTracks(refreshed.tracks)
                        val next = (favourites ?: BrowseState.Favourites()).copy(
                            tracks = landed,
                            totalTracks = refreshed.trackCount,
                            busy = false,
                            error = null,
                            removingTrackIds = emptySet(),
                        )
                        favourites = next
                        if (_state.value is BrowseState.Favourites) _state.value = next
                        val full = libraryCache[LibrarySection.TRACKS]
                            ?: BrowseState.Library(section = LibrarySection.TRACKS)
                        val merged = full.copy(
                            tracks = landed,
                            sectionErrors = full.sectionErrors - LibrarySection.TRACKS,
                        )
                        libraryCache[LibrarySection.TRACKS] = merged
                        (_state.value as? BrowseState.Library)?.let { current ->
                            _state.value = current.copy(
                                tracks = landed,
                                sectionErrors = current.sectionErrors - LibrarySection.TRACKS,
                            )
                        }
                        saveLibrarySectionDiskCache(LibrarySection.TRACKS, merged)
                    }
                    true
                }
            }
        }
        RemovalKind.UNSAVE_ALBUM -> setAlbumSaved(pending.id, false).also { kept ->
            if (kept && pending.epoch == accountEpoch) {
                libraryCache[LibrarySection.TRACKS]?.let {
                    saveLibrarySectionDiskCache(LibrarySection.ALBUMS, it)
                }
            }
        }
        RemovalKind.UNSAVE_ARTIST -> setArtistSaved(pending.id, false).also { kept ->
            if (kept && pending.epoch == accountEpoch) {
                libraryCache[LibrarySection.TRACKS]?.let {
                    saveLibrarySectionDiskCache(LibrarySection.ARTISTS, it)
                }
            }
        }
        RemovalKind.REMOVE_PLAYLIST -> setPlaylistSaved(pending.id, false).also { kept ->
            if (kept && pending.epoch == accountEpoch) {
                libraryCache[LibrarySection.TRACKS]?.let {
                    saveLibrarySectionDiskCache(LibrarySection.PLAYLISTS, it)
                }
            }
        }
    }

    /** The gateway confirmed: the recorded edit has done its work and can go. */
    private fun onRemovalConfirmed(pending: PendingRemoval) {
        if (pending.kind == RemovalKind.UNFAVOURITE_TRACK) {
            synchronized(removalLock) { pendingTrackEdits.remove(pending.id) }
        } else if (pending.kind == RemovalKind.REMOVE_PLAYLIST) {
            // The playlist really left the library: its folder filing goes with it. (An Undo
            // or a refused write restores the row instead, and never reaches here.)
            forgetPlaylistFromOutline(pending.id)
        }
    }

    /** Puts a taken-back (or refused) removal's row back where it came from. */
    private fun restoreRemoval(pending: PendingRemoval) {
        synchronized(removalLock) {
            when (pending.kind) {
                RemovalKind.UNFAVOURITE_TRACK -> {
                    val track = pending.track ?: return
                    pendingTrackEdits[pending.id] = track
                    favouriteIds.add(pending.id)
                    favourites?.let { fav ->
                        if (fav.tracks.none { it.id == pending.id }) {
                            val index = pending.trackIndex.coerceIn(0, fav.tracks.size)
                            val restored = fav.copy(
                                tracks = fav.tracks.toMutableList().apply { add(index, track) },
                                totalTracks = fav.totalTracks?.plus(1),
                            )
                            favourites = restored
                            if (_state.value is BrowseState.Favourites) _state.value = restored
                        }
                    }
                    libraryCache[LibrarySection.TRACKS]?.let { full ->
                        if (full.tracks.none { it.id == pending.id }) {
                            val index = pending.trackIndex.coerceIn(0, full.tracks.size)
                            val merged = full.copy(
                                tracks = full.tracks.toMutableList().apply { add(index, track) },
                            )
                            libraryCache[LibrarySection.TRACKS] = merged
                            (_state.value as? BrowseState.Library)?.let { current ->
                                if (current.tracks.none { it.id == pending.id }) {
                                    _state.value = current.copy(tracks = merged.tracks)
                                }
                            }
                        }
                    }
                }
                RemovalKind.UNSAVE_ALBUM -> {
                    val album = pending.album ?: return
                    libraryCache[LibrarySection.TRACKS]?.let { full ->
                        if (full.albums.none { it.id == pending.id }) {
                            val index = pending.albumIndex.coerceIn(0, full.albums.size)
                            val merged = full.copy(
                                albums = full.albums.toMutableList().apply { add(index, album) },
                            )
                            libraryCache[LibrarySection.TRACKS] = merged
                            (_state.value as? BrowseState.Library)?.let { current ->
                                if (current.albums.none { it.id == pending.id }) {
                                    _state.value = current.copy(albums = merged.albums)
                                }
                            }
                        }
                    }
                }
                RemovalKind.UNSAVE_ARTIST -> {
                    val artist = pending.artist ?: return
                    libraryCache[LibrarySection.TRACKS]?.let { full ->
                        if (full.artists.none { it.id == pending.id }) {
                            val index = pending.artistIndex.coerceIn(0, full.artists.size)
                            val merged = full.copy(
                                artists = full.artists.toMutableList().apply { add(index, artist) },
                            )
                            libraryCache[LibrarySection.TRACKS] = merged
                            (_state.value as? BrowseState.Library)?.let { current ->
                                if (current.artists.none { it.id == pending.id }) {
                                    _state.value = current.copy(artists = merged.artists)
                                }
                            }
                        }
                    }
                }
                RemovalKind.REMOVE_PLAYLIST -> {
                    val playlist = pending.playlist ?: return
                    libraryCache[LibrarySection.TRACKS]?.let { full ->
                        if (full.playlists.none { it.id == pending.id }) {
                            val index = pending.playlistIndex.coerceIn(0, full.playlists.size)
                            val merged = full.copy(
                                playlists = full.playlists.toMutableList().apply { add(index, playlist) },
                            )
                            libraryCache[LibrarySection.TRACKS] = merged
                            (_state.value as? BrowseState.Library)?.let { current ->
                                if (current.playlists.none { it.id == pending.id }) {
                                    _state.value = current.copy(playlists = merged.playlists)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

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
        forgetPlaylistFromOutline(id)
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
                    // The library sections keep their own keep-stamps (Phase B); this writer
                    // only carries their rows through, it must not reset when each was kept.
                    librarySavedAt = savedLibrary?.librarySavedAt.orEmpty(),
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
                // No staleness gate for library sections (Phase B): age never expires them;
                // the in-flight load sheds this copy when its own rows land.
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
        forgetPendingLibraryWork()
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
