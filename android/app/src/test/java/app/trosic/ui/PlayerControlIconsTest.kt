package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The transport buttons have to show what they are set to.
 *
 * `cycleRepeat()` walks OFF -> ONE -> ALL, but the player drew the plain "repeat" glyph in all
 * three states, so "repeat all" and "repeat one" were indistinguishable: the third value of
 * repeatMode existed in the model and had no visual at all. Nothing failed - a button that lies
 * about its state compiles, renders and is tappable.
 *
 * The lower Now Playing section now draws its own theme-tinted vectors (`ic_np_*`), so the
 * repeat-one glyph is `ic_np_repeat_one` rather than the shared `ic_trosic_repeat_one`. The
 * invariant is the same: the mode selects a distinct glyph, and that glyph is a real asset.
 *
 * A source scan because the fix is a `when` on the player snapshot, which needs a device to
 * exercise; the repo already guards non-compilable invariants this way (see the catalogue gate).
 */
class PlayerControlIconsTest {

    private val sourceRoot = File("src/main/java")

    private fun source(name: String): String {
        val file = sourceRoot.walkTopDown().firstOrNull { it.isFile && it.name == name }
        assertTrue("missing $name under ${sourceRoot.absolutePath}", file != null)
        return file!!.readText()
    }

    private fun code(f: String): String =
        source(f).lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")

    @Test
    fun `the repeat button shows the repeat-one glyph in repeat-one`() {
        val code = code("DesignPlayer.kt")
        assertTrue(
            "the player must select a glyph from repeatMode, or repeat-one is unreadable",
            code.contains("snapshot.repeatMode == Player.REPEAT_MODE_ONE"),
        )
        // ...and the glyph it selects has to be the lower-section repeat-one asset.
        assertTrue(
            "repeat-one must select ic_np_repeat_one",
            code.contains("R.drawable.ic_np_repeat_one"),
        )
        assertTrue(
            "repeat-all/off must select ic_np_repeat",
            code.contains("R.drawable.ic_np_repeat"),
        )
    }

    @Test
    fun `the repeat-one drawable exists and keeps the repeat geometry`() {
        val drawable = File("src/main/res/drawable/ic_np_repeat_one.xml")
        assertTrue("missing ${drawable.absolutePath}", drawable.isFile)
        val xml = drawable.readText()
        // Same arrows as ic_np_repeat, so the three states line up pixel for pixel.
        val arrows = File("src/main/res/drawable/ic_np_repeat.xml").readText()
            .substringAfter("android:pathData=\"").substringBefore("\"")
        assertTrue(
            "the repeat-one arrows must match the repeat glyph exactly",
            xml.contains(arrows),
        )
        // The numeral is what makes repeat-one readable at 21dp.
        assertTrue(
            "the repeat-one glyph must carry its own numeral path",
            xml.contains("M15 14L18 11V23"),
        )
    }

    @Test
    fun `the lyrics tool draws a speech bubble, not a microphone`() {
        val code = code("DesignPlayer.kt")
        assertTrue(
            "the lyrics tool must use the lower-section bubble asset",
            code.contains("R.drawable.ic_np_lyrics"),
        )
        assertTrue(
            "the bubble drawable must exist",
            File("src/main/res/drawable/ic_np_lyrics.xml").isFile,
        )
    }
}
