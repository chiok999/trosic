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
     *  - text arriving from outside is only written back when it differs, which is what stops the
     *    field and the presenter echoing each other,
     *  - the surface keeps imePadding.
     */
    @Test fun `search input preserves selection and avoids fighting trimmed echoes`() {
        val overlay = player.substringAfter("private fun SearchDesignOverlay(")
            .substringBefore("private fun SearchResultRow(")
        assertTrue(overlay.contains("rememberTextFieldState(state.query)"))
        assertTrue(overlay.contains("if (searchField.text.toString() != state.query)"))
        assertTrue(overlay.contains("snapshotFlow { searchField.text.toString() }"))
        assertTrue(overlay.contains("imePadding()"))
        assertFalse(overlay.contains("key(externalQueryKey)"))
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
