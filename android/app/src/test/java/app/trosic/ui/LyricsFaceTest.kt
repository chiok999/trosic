package app.trosic.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The lyrics face has to centre the line being sung and must not shorten it.
 *
 * Both defects were visible in 1.8.2 and neither could fail a build. The active line was pinned to
 * the top of the card because `scrollToItem(active)` positions an item at the start of the list,
 * and long lines were cut to two rows with an ellipsis - on the one screen whose entire purpose is
 * reading the words. A layout that is wrong in exactly the way it was asked to be right still
 * compiles, renders, and looks plausible in a screenshot taken at the wrong moment.
 *
 * A source scan, following PlayerControlIconsTest: the real behaviour needs a device, and the
 * invariants are structural rather than arithmetic.
 */
class LyricsFaceTest {

    private val sourceRoot = File("src/main/java")

    private fun code(name: String): String {
        val file = sourceRoot.walkTopDown().firstOrNull { it.isFile && it.name == name }
            ?: error("missing $name under ${sourceRoot.absolutePath}")
        return file.readText().lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
    }

    @Test
    fun `lyric lines are not truncated`() {
        val lyrics = code("DesignPlayer.kt").substringAfter("private fun SyncedPlayerLyrics")
            .substringBefore("private suspend fun centerActiveLine")
        assertFalse(
            "a lyric line must not set maxLines: cutting the line being sung to two rows is the " +
                "defect this guard exists for",
            lyrics.contains("maxLines"),
        )
        assertFalse(
            "a lyric line must not set overflow: an ellipsis hides the rest of the line",
            lyrics.contains("TextOverflow"),
        )
        assertTrue("lyrics must wrap instead of truncating", lyrics.contains("softWrap = true"))
    }

    @Test
    fun `the active line is centred rather than pinned to the top`() {
        val player = code("DesignPlayer.kt")
        // scrollToItem(active) alone puts the active line at the top of the list - the shipped bug.
        assertFalse(
            "scrollToItem/animScrollToItem cannot centre a line on its own; centring needs a " +
                "measured offset from centerActiveLine",
            player.contains("listState.scrollToItem(active)") ||
                player.contains("listState.animateScrollToItem(active)"),
        )
        assertTrue(
            "the active line must be centred from its measured height",
            player.contains("centerActiveLine"),
        )
        assertTrue(
            "half a card of padding is what lets the first and last lines reach the middle",
            player.contains("contentPadding = PaddingValues(top = inset, bottom = inset)"),
        )
    }

    @Test
    fun `the lyrics toggle uses the handheld microphone`() {
        val icons = code("Icons.kt")
        assertTrue(
            "\"lyrics\" must resolve to a real drawable; an unknown name throws at render time",
            Regex("\"lyrics\" -> R\\.drawable\\.ic_trosic_mic_hand").containsMatchIn(icons),
        )
        assertTrue(
            "the handheld mic drawable must exist",
            File("src/main/res/drawable/ic_trosic_mic_hand.xml").isFile,
        )
    }

    @Test
    fun `the inactive lyrics toggle matches the icons beside it`() {
        val player = code("DesignPlayer.kt")
        // The queue and clock take PlayerIconButton's t1 default; the lyrics button used t2, so
        // with lyrics off the mic was lighter than both neighbours and read as disabled.
        assertFalse(
            "the inactive lyrics tint must not differ from the queue and clock beside it",
            player.contains("if (showLyrics) T.c.brand else T.c.t2"),
        )
        assertTrue(
            "active is the brand accent, inactive is the same tint as its neighbours",
            player.contains("if (showLyrics) T.c.brand else T.c.t1"),
        )
    }
}
