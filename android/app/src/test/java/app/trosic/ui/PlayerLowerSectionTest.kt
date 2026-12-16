package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the rebuilt Now Playing lower section (title through bottom tools).
 *
 * These are source scans because the behaviours - a drag that previews without committing, a
 * clamped fraction that can never go NaN, a repeat glyph that follows the real mode - need a
 * device to exercise. The scans pin the wiring so a later edit cannot silently reintroduce the
 * old behaviour (immediate seek-on-drag, stale position, divider, mic glyph).
 */
class PlayerLowerSectionTest {

    private val sourceRoot = File("src/main/java")
    private val drawableRoot = File("src/main/res/drawable")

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
    fun `no sample mockup values are hardcoded in the player`() {
        val code = code("DesignPlayer.kt")
        for (sample in listOf("WILDFLOWER", "Billie Eilish", "MP3 128 kbps", "2:20", "4:21")) {
            assertFalse("sample value leaked into production code: $sample", code.contains(sample))
        }
    }

    @Test
    fun `the seek bar reads the clamped live fraction, never a stale one`() {
        val code = code("DesignPlayer.kt")
        assertTrue(code.contains("val displayedFraction"))
        assertTrue(code.contains("val displayedPositionMs"))
        assertTrue(code.contains("val safeDurationMs"))
        assertFalse("stale fraction must be gone", code.contains("actualFraction"))
        assertFalse("stale position must be gone", code.contains("positionMs = positionMs"))
        assertFalse("stale clock must be gone", code.contains("formatClock(positionMs"))
    }

    @Test
    fun `a drag previews visually and commits exactly once, on release`() {
        val code = code("DesignPlayer.kt")
        val start = code.indexOf("detectHorizontalDragGestures(")
        assertTrue("drag gesture must exist", start >= 0)
        val block = code.substring(start, code.indexOf("contentAlignment = Alignment.CenterStart", start))
        // One seekTo in the whole drag block: the release commit. Start and move must not seek.
        val seeks = block.split("seekTo(").size - 1
        assertTrue("drag must commit exactly once (found $seeks)", seeks == 1)
        assertTrue(block.contains("onDragEnd"))
        assertTrue(block.contains("onDragCancel"))
    }

    @Test
    fun `the transport uses equal 48dp targets around a 72dp disc`() {
        // F2: the phase plan's transport - 72 dp play, 48 dp neighbours, and a dot under both
        // active shuffle and active repeat. The disc used to be 61 dp and repeat had no dot.
        val code = code("DesignPlayer.kt")
        assertTrue(code.contains("Modifier.size(72.dp)"))
        assertTrue(code.contains("Modifier.size(48.dp)"))
        assertTrue(code.contains("R.drawable.ic_np_previous"))
        assertTrue(code.contains("R.drawable.ic_np_next"))
        assertTrue(code.contains("R.drawable.ic_np_pause"))
        assertTrue(code.contains("R.drawable.ic_np_play"))
        assertTrue(code.contains("R.drawable.ic_np_shuffle"))
        // Both shuffle and repeat carry the 5 dp active dot; the disc is no longer 61 dp.
        assertFalse("the old 61 dp disc must be gone", code.contains("Modifier.size(61.dp)"))
        assertEquals("one dot per active-state control", 2, code.split("Modifier.size(5.dp)").size - 1)
        assertTrue("repeat's dot reads the real mode", code.contains("val repeatActive = snapshot.repeatMode != Player.REPEAT_MODE_OFF"))
    }

    @Test
    fun `the bottom tools are four labelled columns with a no-op Devices stub`() {
        val code = code("DesignPlayer.kt")
        for (label in listOf("\"Lyrics\"", "\"Queue\"", "\"Timer\"", "\"Devices\"")) {
            assertTrue("missing tool label $label", code.contains(label))
        }
        assertTrue(code.contains("R.drawable.ic_np_devices"))
        assertTrue(code.contains("R.drawable.ic_np_queue"))
        assertTrue(code.contains("R.drawable.ic_np_timer"))
        // Devices must stay side-effect free: no cast/output call anywhere in the player.
        assertFalse("Devices must not call onCast", code.contains("onCast()"))
        assertFalse("Devices must not call onCast", code.contains("onCast?.invoke"))
        // No divider above the tools.
        assertFalse("tool divider must be gone", code.contains("drawLine(colors.line"))
    }

    @Test
    fun `the title block binds real state and the heart follows favourites`() {
        val code = code("DesignPlayer.kt")
        assertTrue(code.contains("snapshot.nowPlaying.title"))
        assertTrue(code.contains("StreamInfoLog.get(currentId)"))
        assertTrue(code.contains("R.drawable.ic_np_heart"))
        assertTrue(code.contains("R.drawable.ic_np_heart_outline"))
        assertTrue(code.contains("LowerIconButton("))
        // DZ3: the two inline size overrides (23 and 14 sp) are gone; the title and artist read
        // ladder tokens directly, so the lower section can no longer drift off the scale.
        assertTrue(code.contains("style = TrosicType.fullTitle,"))
        assertTrue(code.contains("style = TrosicType.fullArtist,"))
        assertFalse("no inline fontSize override may return", code.contains("fontSize = "))
    }

    @Test
    fun `all thirteen lower-section assets exist and carry no hardcoded colour`() {
        val names = listOf(
            "ic_np_devices", "ic_np_heart", "ic_np_heart_outline", "ic_np_lyrics",
            "ic_np_next", "ic_np_pause", "ic_np_play", "ic_np_previous",
            "ic_np_queue", "ic_np_repeat", "ic_np_repeat_one", "ic_np_shuffle",
            "ic_np_timer",
        )
        for (name in names) {
            val file = File(drawableRoot, "$name.xml")
            assertTrue("missing ${file.absolutePath}", file.isFile)
            val xml = file.readText()
            // Theme-tinted masks only: black fill/stroke, transparent fill. No asset hex.
            val hexes = Regex("#[0-9A-Fa-f]{6,8}").findAll(xml).map { it.value }.toSet()
            assertTrue(
                "$name must be theme-tinted, found $hexes",
                hexes.all { it.equals("#FF000000", ignoreCase = true) || it.equals("#00000000", ignoreCase = true) },
            )
        }
    }
}
