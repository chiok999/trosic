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
     * The middle point used to be the opposite: the field was re-seeded from `state.query` when
     * the two differed, to "avoid fighting trimmed echoes". There is no echo to fight -
     * `BrowsePresenter.search` stores the query it was handed, untrimmed, so `state.query` always
     * equals what the field just sent. What the seeding did do was write into a TextFieldState
     * from outside the field while a composition had that text snapshotted, which is the crash
     * described in TextFieldOwnershipTest. One direction only is both safe and sufficient.
     */
    @Test fun `search input keeps the field as the only owner of its text`() {
        val overlay = player.substringAfter("private fun SearchDesignOverlay(")
            .substringBefore("private fun SearchResultRow(")
        assertTrue(overlay.contains("rememberTextFieldState(state.query)"))
        assertTrue(overlay.contains("snapshotFlow { searchField.text.toString() }"))
        assertTrue(overlay.contains("imePadding()"))
        assertFalse(overlay.contains("key(externalQueryKey)"))
        assertFalse(
            "the field must not be seeded back from state - see TextFieldOwnershipTest",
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

    @Test fun `filtered song results include the top song and reset scroll`() {
        assertTrue(results.contains("else tracks"))
        assertTrue(results.contains("LaunchedEffect(query, chip)"))
    }
}
