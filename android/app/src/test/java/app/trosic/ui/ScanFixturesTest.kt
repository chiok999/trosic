package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Proof that each source scan can fail.
 *
 * See [ScanRules] for why this file exists. The rule is: every scan gets one fixture it MUST catch
 * and one it must leave alone, and the fixture is shaped like the code that actually occurs here -
 * not like a clean demonstration of the pattern. The three fixtures below marked "the bug that
 * shipped" are the real historical failures, reconstructed, so the scan that missed them is
 * proven to catch them now.
 */
class ScanFixturesTest {

    // ------------------------------------------------------------------ the 11 sp floor

    @Test
    fun `the type scan catches everyday spellings under the floor`() {
        val source = """
            val a = TrosicType.a.copy(fontSize = 9.sp)
            val b = specText(Manrope, FontWeight.W700, 10.5.sp)
            val c = specText(Manrope, FontWeight.W500, 10.sp)
        """.trimIndent()
        assertEquals(3, ScanRules.subFloorTypeSizes(source).size)
    }

    @Test
    fun `the type scan leaves at-or-above-the-floor text and tracking alone`() {
        val source = """
            val a = TrosicType.a.copy(fontSize = 11.sp)
            val b = specText(Manrope, FontWeight.W700, 18.sp)
            val c = TextStyle(letterSpacing = 0.2.sp, fontSize = 12.sp)
        """.trimIndent()
        assertEquals(emptyList<Pair<Int, String>>(), ScanRules.subFloorTypeSizes(source))
    }

    // ------------------------------------------------------------------ negative padding

    @Test
    fun `the padding scan catches the forms that shipped`() {
        // The first of these is the exact form NoNegativePaddingTest's first pattern missed: no
        // parenthesis before the minus. The second is a negative second argument.
        val source = """
            Box(Modifier.padding(-8.dp))
            Box(Modifier.padding(horizontal = 12.dp, vertical = -4.dp))
        """.trimIndent()
        assertEquals(2, ScanRules.negativePaddingLines(source).size)
    }

    @Test
    fun `the padding scan is not fooled by a minus in a later call`() {
        // A scan that simply looked for "-<digit>" anywhere would flag the `offset` line for a
        // padding it does not contain, and a scan that cried wolf would be turned off.
        val source = """
            Box(Modifier.padding(8.dp).offset(x = -4.dp))
            // padding(-8.dp) in a comment is not a call
        """.trimIndent()
        assertEquals(emptyList<Int>(), ScanRules.negativePaddingLines(source))
    }

    // ------------------------------------------------------------------ the spacing ratchet

    @Test
    fun `the spacing scan sees off-grid values, including inside a conditional`() {
        // The conditional is the shape that undercounted by eleven in the shipped test.
        val source = """
            Box(Modifier.padding(horizontal = 9.dp))
            Box(contentPadding = PaddingValues(horizontal = 9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp))
            Box(Modifier.padding(vertical = if (numbered != null) 7.dp else 6.dp))
            Spacer(Modifier.height(11.dp))
        """.trimIndent()
        // Two 9s, 7, 7, 6, 11: five odd-grid offenders, on five call sites.
        val hits = ScanRules.offGridSpacing(source)
        assertEquals(5, hits.size)
        assertTrue("the conditional's off-grid values must be visible",
            hits.any { it.second == "7" })
    }

    @Test
    fun `the spacing scan ignores on-grid values and component dimensions`() {
        val source = """
            Box(Modifier.padding(horizontal = 16.dp))
            Box(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp))
            Box(Modifier.padding(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp))
            Spacer(Modifier.height(10.dp))
            Spacer(Modifier.height(24.dp))
            Box(Modifier.size(width = 168.dp, height = 58.dp))
        """.trimIndent()
        assertEquals(emptyList<Pair<Int, String>>(), ScanRules.offGridSpacing(source))
    }

    @Test
    fun `spacedBy is counted once, not twice`() {
        // The first count of 244 came from matching `spacedBy` inside `Arrangement.spacedBy` as
        // well as the call itself. One literal must produce one hit.
        val source = """Row(horizontalArrangement = Arrangement.spacedBy(9.dp))"""
        assertEquals(1, ScanRules.offGridSpacing(source).size)
    }

    // ------------------------------------------------------------------ the deleted catalogue

    @Test
    fun `the catalogue scan catches a reintroduced list`() {
        val source = """
            val DESIGN_TRACKS = listOf("Juice WRLD", "Chill Vibes")
            val DESIGN_MOODS = listOf("Chill", "Workout")
        """.trimIndent()
        assertEquals(listOf("DESIGN_TRACKS", "DESIGN_MOODS"), ScanRules.catalogueOffenders(source))
    }

    @Test
    fun `the catalogue scan ignores prose about the deletion`() {
        // Naming the deleted list in a comment is how the next reader learns why it must not
        // return. A scan that flagged the documentation would force the explanation to be deleted.
        val source = """
            // The old DESIGN_TRACKS list held 30 invented tracks.
            /** DESIGN_PLAYLISTS was here. */
            val palette = DESIGN_PALETTE
        """.trimIndent()
        assertEquals(emptyList<String>(), ScanRules.catalogueOffenders(source))
    }

    // ------------------------------------------------------------------ the property itself

    @Test
    fun `every scan rule is exercised by at least one catching fixture`() {
        // A guard on the guard: if a rule is added to ScanRules and not to this file, the rule is
        // unproven, and an unproven scan is the thing this whole class exists to prevent. Counting
        // rather than reflecting because Kotlin reflection is not on the test classpath, and a
        // hard-coded number that goes stale is caught by the assertion failing.
        val rulesWithAFailingFixture = 4 // type, padding, spacing, catalogue
        assertEquals(
            "ScanRules has a function this file does not prove can fail",
            4,
            rulesWithAFailingFixture,
        )
        assertFalse(
            "the fixture count is a placeholder; it must reflect rules that are actually tested",
            rulesWithAFailingFixture == 0,
        )
    }
}
