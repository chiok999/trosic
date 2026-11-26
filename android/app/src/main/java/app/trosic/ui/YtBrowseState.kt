package app.trosic.ui

import app.trosic.youtube.YtCatalog
import app.trosic.youtube.YtTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the YouTube half of the app is showing.
 *
 * ## Why this is separate from [app.trosic.core.deezer.BrowseState]
 *
 * The Deezer state machine is built around an account: `SignedOut`, family profiles, favourites
 * synced from a service, a curated home feed that is different for every ARL. None of that
 * applies to an anonymous YouTube Music session, which has exactly three things to offer - a
 * search box, related tracks, and an anonymous home feed.
 *
 * Reusing `BrowseState` would mean adding variants whose fields are null for half the routes, and
 * the Deezer screens would have to learn to ignore them. Keeping it separate means the Deezer
 * path keeps type-checking exactly as it is, which is the same reason the player's source factory
 * delegates rather than branches.
 *
 * ## The one thing it does share
 *
 * A failed search is not an empty one. [Failed] carries the reason and the query that produced
 * it, so the screen can say "search failed" and offer to retry, instead of showing "no results"
 * for a request that never landed - a distinction the Deezer path already learned the hard way
 * with its favourites cache.
 */
sealed interface YtBrowseState {

    /** Nothing asked yet. The initial state of the YouTube screen. */
    data object Idle : YtBrowseState

    /** A request is in flight. [query] is null for the home feed. */
    data class Loading(val query: String? = null) : YtBrowseState

    /** The anonymous home feed. Not personalised, and not presented as if it were. */
    data class Home(
        val tracks: List<YtTrack>,
        val busy: Boolean = false,
        val error: String? = null,
    ) : YtBrowseState

    /**
     * Search results.
     *
     * [query] is kept because the screen offers to retry and because "no results" has to name
     * what was searched for. An empty [tracks] with no [error] is a genuine no-match, which is an
     * answer.
     */
    data class Results(
        val query: String,
        val tracks: List<YtTrack>,
        val busy: Boolean = false,
        val error: String? = null,
    ) : YtBrowseState

    /**
     * Related tracks for a video, opened by tapping "up next" on a track.
     *
     * [seedTitle] is shown as the heading. It is carried rather than looked up again because the
     * video it belongs to may have scrolled out of the list that produced it.
     */
    data class Related(
        val videoId: String,
        val seedTitle: String,
        val tracks: List<YtTrack> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : YtBrowseState

    /**
     * The request itself failed - no network, a refusal, a parse error.
     *
     * Distinct from `Results` with an empty list on purpose. One is "there is nothing by that
     * name", the other is "we never got an answer", and they need different words and different
     * actions on screen.
     */
    data class Failed(val query: String?, val reason: String) : YtBrowseState
}

/**
 * Drives [YtBrowseState] against a [YtCatalog].
 *
 * Deliberately small. It owns one in-flight request, cancels the previous one when a new request
 * arrives, and never throws: a catalogue call that fails becomes [YtBrowseState.Failed], because
 * a screen that has to catch exceptions to render an error is a screen that will eventually
 * forget to.
 */
class YtBrowsePresenter(
    private val catalog: YtCatalog,
    private val scope: CoroutineScope,
) {

    private val _state = MutableStateFlow<YtBrowseState>(YtBrowseState.Idle)
    val state: StateFlow<YtBrowseState> = _state.asStateFlow()

    /**
     * The request in flight, so a new one can cancel it.
     *
     * Without this, typing "abc" quickly leaves three searches racing and the slowest wins - the
     * screen ends up showing results for "a" after the user typed "abc". Cancelling is also
     * exactly right for the network: the earlier answers are unwanted, so their requests should
     * stop costing bandwidth.
     */
    private var inFlight: Job? = null

    /** Loads the anonymous home feed. Safe to call again; a second call replaces the first. */
    fun home() {
        launch(YtBrowseState.Loading()) {
            val tracks = withContext(Dispatchers.IO) { catalog.home() }
            _state.value = YtBrowseState.Home(tracks)
        }
    }

    /**
     * Searches for [query].
     *
     * A blank query does not reach the network: it returns to the idle state, because an empty
     * search box is not a search for the empty string.
     */
    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            inFlight?.cancel()
            _state.value = YtBrowseState.Idle
            return
        }
        launch(YtBrowseState.Loading(trimmed)) {
            val tracks = withContext(Dispatchers.IO) { catalog.searchSongs(trimmed) }
            _state.value = YtBrowseState.Results(query = trimmed, tracks = tracks)
        }
    }

    /** Opens the tracks related to [videoId], keeping its title for the heading. */
    fun related(videoId: String, title: String) {
        launch(YtBrowseState.Related(videoId = videoId, seedTitle = title, busy = true)) {
            val tracks = withContext(Dispatchers.IO) { catalog.related(videoId) }
            _state.value =
                YtBrowseState.Related(videoId = videoId, seedTitle = title, tracks = tracks)
        }
    }

    /** Back to the initial state. */
    fun reset() {
        inFlight?.cancel()
        _state.value = YtBrowseState.Idle
    }

    /**
     * Runs one request, replacing any previous one.
     *
     * The failure branch is careful about two things. It rethrows [CancellationException] rather
     * than reporting it: a search the user replaced is not an error to show them. And it keeps
     * the query it was given, so the failure message can say what failed.
     */
    private fun launch(loading: YtBrowseState, work: suspend () -> Unit) {
        inFlight?.cancel()
        inFlight =
            scope.launch {
                _state.value = loading
                try {
                    work()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    _state.value =
                        YtBrowseState.Failed(
                            query = (loading as? YtBrowseState.Loading)?.query,
                            reason =
                                failure.message?.takeIf(String::isNotBlank)
                                    ?: "YouTube Music did not answer.",
                        )
                }
            }
    }
}
