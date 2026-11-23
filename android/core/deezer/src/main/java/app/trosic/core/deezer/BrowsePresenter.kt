package app.trosic.core.deezer

import kotlinx.coroutines.CoroutineScope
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
    /** The signed-in account, or null. Shared with the Flutter app: see [SettingsFile]. */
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
}

enum class DetailKind { ALBUM, PLAYLIST, ARTIST }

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
    private val scope: CoroutineScope,
    private val api: DeezerApi,
    private val settings: AppSettings,
    private val login: DeezerLogin? = null,
) {

    private val _state = MutableStateFlow<BrowseState>(BrowseState.Loading)
    val state: StateFlow<BrowseState> = _state.asStateFlow()

    /** The home page, kept so `back` from a detail screen does not refetch it. */
    private var home: BrowseState.Home? = null

    /** Reads the stored ARL and either lands on the home page or asks for one. */
    fun start() {
        val arl = settings.arl
        if (arl.isNullOrEmpty()) {
            _state.value = BrowseState.SignedOut()
            return
        }
        api.arl = arl
        api.locale = settings.locale
        scope.launch {
            _state.value = BrowseState.Loading
            if (api.authorize()) loadHome() else _state.value = BrowseState.SignedOut()
        }
    }

    /** Signs in with a pasted ARL. Stored only once Deezer has accepted it. */
    fun signInWithArl(arl: String) {
        val trimmed = arl.trim()
        if (trimmed.isEmpty()) {
            _state.value = BrowseState.SignedOut("That ARL is empty.")
            return
        }
        scope.launch { signInNow(trimmed) }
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
        _state.value = BrowseState.SignedOut()
    }

    fun refresh() {
        scope.launch { loadHome() }
    }

    /** Back to the home page, without refetching it. */
    fun back() {
        _state.value = home ?: BrowseState.SignedOut()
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
            _state.value = BrowseState.SignedOut("Deezer did not accept that ARL.")
            return
        }
        settings.saveArl(arl)
        loadHome()
    }

    private fun describe(e: Exception): String = e.message ?: e.javaClass.simpleName
}
