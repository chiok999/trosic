package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One owner for the player's repeat mode.
 *
 * `PlayerActions.setAutoplay` is not a stored preference - it *writes* the live player's repeat
 * mode (ALL for on, OFF for off). The screen used to call it from a `LaunchedEffect` keyed on
 * `actions`, and `actions` is `remember(connected)`, so the effect re-ran on every controller
 * reconnect and every app resume. A listener who had pressed Repeat to "repeat one" got their
 * mode overwritten by the stored switch value as soon as they came back from a call.
 *
 * The stored preference cannot be the authority here, because `repeatMode` has THREE values and
 * the switch only has two: repeating one track is not "autoplay off", and restoring the enum
 * from a boolean is how it got destroyed.
 *
 * The player already carries the mode across a reconnect - the service persists it with the
 * queue and `restoreQueue` writes it back - so the screen must read it and only the switch may
 * write it. This test is a source scan because the write is reached through a media3
 * `MediaController`, which cannot be constructed on the JVM.
 */
class PlaybackControlOwnershipTest {

    private val sourceRoot = File("src/main/java")

    private fun sourceOf(name: String): String {
        val file = sourceRoot.walkTopDown().firstOrNull { it.isFile && it.name == name }
        assertTrue("missing source file $name under ${sourceRoot.absolutePath}", file != null)
        return file!!.readText()
    }

    /** Comment lines removed, so the explanation above the deletion cannot trip the scan. */
    private fun codeOf(text: String): String =
        text.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")

    @Test
    fun `the screen never restores the player's repeat mode from the stored switch`() {
        val code = codeOf(sourceOf("DesignScreens.kt"))
        assertTrue(
            "DesignScreens must not call setAutoplay outside an explicit user action: the " +
                "stored boolean cannot represent repeat-one, so applying it on connect " +
                "destroys the listener's choice",
            !code.contains("setAutoplay(previewSettings.autoplay)"),
        )
    }

    @Test
    fun `setAutoplay is still reachable from the switch itself`() {
        // The fix must not be "delete the control". A user tapping Autoplay still writes the
        // player, comparing against the player's live mode rather than the stored value.
        val code = codeOf(sourceOf("DesignScreens.kt"))
        assertTrue(
            "the Autoplay switch must still reach the player",
            code.contains("setAutoplay(next.autoplay)"),
        )
        assertTrue(
            "the switch must compare against the player's mode, not storage",
            code.contains("snapshot.repeatMode == Player.REPEAT_MODE_ALL"),
        )
    }

    @Test
    fun `repeat one survives a reconnect in the store`() {
        // The mechanism that replaces the re-apply: the mode is persisted and restored with the
        // queue, so it is the player - not the switch - that carries it across a reconnect.
        val store = codeOf(sourceOf("QueueStore.kt"))
        assertTrue("the queue snapshot must carry repeatMode", store.contains("repeatMode"))
        val activity = codeOf(sourceOf("MainActivity.kt"))
        assertTrue(
            "restoreQueue must put the repeat mode back on the connected player",
            activity.contains("connected.repeatMode = saved.repeatMode"),
        )
        // Repeat one is one of the values that must survive, so the enum must be stored whole.
        assertEquals(
            "the snapshot must not flatten repeatMode to a boolean",
            false,
            store.contains("repeatIsAll"),
        )
    }
}
