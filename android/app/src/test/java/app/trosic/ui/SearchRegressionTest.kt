package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRegressionTest {
    private val player = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
    private val results = File("src/main/java/app/trosic/ui/SearchResults.kt").readText()

    /**
     * The search field must not lose the user's cursor, must not fight an echo of its own text,
     * and must stay clear of the keyboard.
     *
     * The mechanism changed with Compose 1.13: the value/onValueChange overload is deprecated and
     * the field now holds a TextFieldState, which owns the selection itself - so the old
     * assertions on `TextFieldValue` and `if (changed) onQuery(next.text)` were checking the API
     * this project no longer uses, not the behaviour. What has to stay true is:
     *  - the state is the editor (rememberTextFieldState), and pressing the field does not rebuild
     *    it from the outside (no key(externalQueryKey) around it),
     *  - the field reports its text outward and nothing writes back into it,
     *  - the surface keeps imePadding.
     *
     * The middle point used to be the opposite: the field was created empty and never seeded.
     * That lost the query on recreation - reopening search (or rotating) built a fresh field
     * while `state.query` still held the old text, so the box was empty over results for a
     * query the user could not see. The field now seeds once from `state.query` at creation:
     * `remember` applies it a single time, so it cannot fight the echo of the user's own
     * keystrokes (`BrowsePresenter.search` stores the query untrimmed, and later values are
     * ignored by the remembered state), and nothing ever writes into the field afterwards -
     * the write-back, not the seed, was the crash described in TextFieldOwnershipTest.
     */
    @Test fun `search input keeps the field as the only owner of its text`() {
        val overlay = player.substringAfter("private fun SearchDesignOverlay(")
            .substringBefore("private fun SearchResultRow(")
        assertTrue(overlay.contains("val searchField = rememberTextFieldState(initialText = query)"))
        assertTrue(overlay.contains("val currentQuery by rememberUpdatedState(query)"))
        assertTrue(overlay.contains("snapshotFlow { searchField.text.toString() }"))
        assertTrue(overlay.contains("if (it != currentQuery) onQuery(it)"))
        assertTrue(overlay.contains("imePadding()"))
        assertFalse(overlay.contains("key(externalQueryKey)"))
        assertFalse(
            "the field must not be written back into from outside - see TextFieldOwnershipTest",
            overlay.contains("setTextAndPlaceCursorAtEnd"),
        )
    }

    @Test fun `search genre and history actions use real sources`() {
        val wiring = player.substringAfter("SearchDesignOverlay(")
            .substringBefore("TrosicBottomSheet(")
        assertTrue(wiring.contains("genres = searchGenres"))
        assertTrue(wiring.contains("presenter::openPublicGenre"))
        assertTrue(wiring.contains("presenter.resolvePublicTrack(listen.id)"))
        assertTrue(wiring.contains("presenter.resolvePublicTracks"))
        assertFalse(wiring.contains("searchFor(listen.title)"))
    }

    @Test fun `track taps resolve missing stream credentials before queue construction`() {
        val tap = player.substringAfter("fun playTrack(track: Track")
            .substringBefore("fun setFavourite(")
        assertTrue(tap.contains("mediaItemFor(track) != null"))
        assertTrue(tap.contains("presenter.resolvePlaybackTrack(track)"))
        assertTrue(tap.contains("player.playQueue(items, index)"))
        assertFalse(player.contains("This track is not ready to play"))
        assertFalse(player.contains("That mix is not ready yet"))

        val queued = player.substringAfter("TrackAction.AddToQueue ->")
            .substringBefore("TrackAction.Share ->")
        assertTrue(queued.contains("presenter.resolvePlaybackTrack(track)"))
    }

    @Test fun `filtered song results include the top song and reset scroll`() {
        assertTrue(results.contains("else tracks"))
        assertTrue(results.contains("LaunchedEffect(query, chip)"))
    }
}
