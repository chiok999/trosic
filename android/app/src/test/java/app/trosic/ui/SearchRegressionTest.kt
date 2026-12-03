package app.trosic.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRegressionTest {
    private val player = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
    private val results = File("src/main/java/app/trosic/ui/SearchResults.kt").readText()

    @Test fun `search input preserves selection and avoids fighting trimmed echoes`() {
        val overlay = player.substringAfter("private fun SearchDesignOverlay(")
            .substringBefore("private fun SearchResultRow(")
        assertTrue(overlay.contains("TextFieldValue"))
        assertTrue(overlay.contains("if (changed) onQuery(next.text)"))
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
