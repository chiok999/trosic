package app.trosic.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The transport buttons have to show what they are set to.
 *
 * `cycleRepeat()` walks OFF -> ALL -> ONE, but the player drew the plain "repeat" glyph in all
 * three states, so "repeat all" and "repeat one" were indistinguishable: the third value of
 * repeatMode existed in the model and had no visual at all. Nothing failed - a button that lies
 * about its state compiles, renders and is tappable.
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
        // ...and the glyph it selects has to be a real mapping, not an unknown name that would
        // throw at render time from trosicIconResource's `else -> error(...)`.
        assertTrue(
            "repeat_one must be mapped to a drawable",
            code("Icons.kt").contains("\"repeat_one\" -> R.drawable.ic_trosic_repeat_one"),
        )
    }

    @Test
    fun `the repeat-one drawable exists and keeps the repeat geometry`() {
        val drawable = File("src/main/res/drawable/ic_trosic_repeat_one.xml")
        assertTrue("missing ${drawable.absolutePath}", drawable.isFile)
        val xml = drawable.readText()
        // Same arrow path as ic_trosic_repeat, so the three states line up pixel for pixel.
        val arrows = File("src/main/res/drawable/ic_trosic_repeat.xml").readText()
            .substringAfter("android:pathData=\"").substringBefore("\"")
        assertTrue(
            "the repeat-one arrows must match the repeat glyph exactly",
            xml.contains(arrows),
        )
        // A stroked numeral collapses into the arrows at the 23dp the transport draws it.
        assertTrue(
            "the numeral must be filled, not stroked",
            xml.contains("android:fillColor=\"#FF000000\""),
        )
    }

    @Test
    fun `the lyrics toggle draws a microphone`() {
        // Three bare lines was nearly the queue glyph next to it, and said nothing about lyrics.
        assertTrue(
            "the lyrics button must map to the mic drawable",
            code("Icons.kt").contains("\"lyrics\" -> R.drawable.ic_trosic_mic"),
        )
        assertTrue(
            "the mic drawable must exist",
            File("src/main/res/drawable/ic_trosic_mic.xml").isFile,
        )
    }
}
