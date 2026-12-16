package app.trosic.ui

import java.io.File
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase E (3.1) — the Home greeting, tested where it is decidable.
 *
 * Three promises, each a trap the reference copy walked into:
 *
 *  - the time of day is **real** and bucketed at the person's boundaries — tested at every hour
 *    of the day and at each boundary minute, because a screenshot cannot tell 8 a.m. from 8 p.m.;
 *  - a missing, blank, e-mail-shaped or placeholder name degrades to `"Good evening"` with **no
 *    comma** — never `"Good evening, "`;
 *  - the subtitle is a fact the app can back (`N tracks saved`) or it is absent. It is never a
 *    number taken from the feed, and never the prototype's "new releases from artists you love".
 */
class HomeGreetingTest {

    // ------------------------------------------------------------------ the clock

    @Test
    fun `every hour of the day lands in the expected part`() {
        // 05-11 morning, 12-16 afternoon, 17-21 evening, 22-04 night. Written as a full 24-hour
        // table on purpose: a boundary that moves by one hour should fail the hour it moved.
        val expected = buildMap {
            for (h in 0..23) {
                put(h, when (h) {
                    in 5..11 -> DayPart.MORNING
                    in 12..16 -> DayPart.AFTERNOON
                    in 17..21 -> DayPart.EVENING
                    else -> DayPart.NIGHT
                })
            }
        }
        for (hour in 0..23) {
            assertEquals("hour $hour", expected[hour], dayPart(LocalTime.of(hour, 0)))
        }
        // The literal boundaries the doc names, spelled out rather than derived from the same
        // when-block the implementation uses.
        assertEquals(DayPart.NIGHT, dayPart(LocalTime.of(4, 59)))
        assertEquals(DayPart.MORNING, dayPart(LocalTime.of(5, 0)))
        assertEquals(DayPart.MORNING, dayPart(LocalTime.of(11, 59)))
        assertEquals(DayPart.AFTERNOON, dayPart(LocalTime.of(12, 0)))
        assertEquals(DayPart.AFTERNOON, dayPart(LocalTime.of(16, 59)))
        assertEquals(DayPart.EVENING, dayPart(LocalTime.of(17, 0)))
        assertEquals(DayPart.EVENING, dayPart(LocalTime.of(21, 59)))
        assertEquals(DayPart.NIGHT, dayPart(LocalTime.of(22, 0)))
        assertEquals(DayPart.NIGHT, dayPart(LocalTime.of(23, 59)))
    }

    @Test
    fun `each part has its own words`() {
        assertEquals("Good morning", greetingFor(DayPart.MORNING))
        assertEquals("Good afternoon", greetingFor(DayPart.AFTERNOON))
        assertEquals("Good evening", greetingFor(DayPart.EVENING))
        assertEquals("Good night", greetingFor(DayPart.NIGHT))
    }

    // ------------------------------------------------------------------ the name

    @Test
    fun `a real name follows the comma`() {
        assertEquals("Good evening, Noah", greetingLine(DayPart.EVENING, "Noah"))
        assertEquals("Good morning, Noah Kahan", greetingLine(DayPart.MORNING, "Noah Kahan"))
        // Trimmed, not rewritten: the greeting does not invent capitals or shorten a name.
        assertEquals("Good afternoon, noah kahan", greetingLine(DayPart.AFTERNOON, "  noah kahan  "))
    }

    @Test
    fun `no name means no comma, never a dangling comma`() {
        assertEquals("Good evening", greetingLine(DayPart.EVENING, null))
        assertEquals("Good evening", greetingLine(DayPart.EVENING, ""))
        assertEquals("Good evening", greetingLine(DayPart.EVENING, "   "))
        for (part in DayPart.entries) {
            val line = greetingLine(part, null)
            assertFalse("no comma without a name ($part)", line.contains(","))
            assertFalse("no trailing space ($part)", line.endsWith(" "))
        }
    }

    @Test
    fun `placeholders, e-mails and ids are not names`() {
        assertNull("case-insensitive placeholder", greetingName("User"))
        assertNull("a literal default", greetingName("deezer"))
        assertNull("a role, not a person", greetingName("listener"))
        assertNull("an e-mail address is not a display name", greetingName("noah@example.com"))
        assertNull("a numeric id is not a name", greetingName("424242"))
        assertNull("blank", greetingName(" \t "))
        assertEquals("Noah", greetingName("Noah"))
        assertEquals("Noah Kahan", greetingName(" Noah Kahan "))
    }

    // ------------------------------------------------------------------ the subtitle

    @Test
    fun `the subtitle is a count the app holds, or nothing at all`() {
        assertNull("a fresh install says nothing rather than inventing a figure", greetingSubtitle(0))
        assertNull("a negative count is nonsense, so it is absent", greetingSubtitle(-3))
        assertEquals("1 track saved", greetingSubtitle(1))
        assertEquals("2 tracks saved", greetingSubtitle(2))
        assertEquals("120 tracks saved", greetingSubtitle(120))
        assertNull("never the prototype's claim: this function has no way to say it", greetingSubtitle(0))
    }

    @Test
    fun `homeGreeting composes the three decisions once`() {
        val evening = homeGreeting(LocalTime.of(20, 15), "Noah", 12)
        assertEquals("Good evening, Noah", evening.line)
        assertEquals("12 tracks saved", evening.subtitle)

        val anonymous = homeGreeting(LocalTime.of(3, 0), null, 0)
        assertEquals("Good night", anonymous.line)
        assertNull("nothing to say means no subtitle line at all", anonymous.subtitle)
    }

    // ------------------------------------------------------------------ the render

    @Test
    fun `the greeting header paints pageTitle and the hero is still below it`() {
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val header = source.substringAfter("private fun HomeGreetingHeader(")
            .substringBefore("/**\n * The Flow feature")
        assertTrue("§4A: the greeting is in pageTitle, not a new token", header.contains("TrosicType.pageTitle"))
        assertTrue("the subtitle uses the existing body style", header.contains("TrosicType.heroDescription"))
        assertTrue("the line is one line with an ellipsis", header.contains("maxLines = 1"))
        assertTrue("the subtitle only exists when there is one", header.contains("if (greeting.subtitle != null)"))

        // The header is drawn above the hero inside the capped content column, and the screen
        // calls the pure function with the session name and the saved count.
        val screen = source.substringAfter("private fun HomeDesignScreen(")
            .substringBefore("private fun HomeGreetingHeader(")
        assertTrue(screen.contains("HomeGreetingHeader(greeting, gutter)"))
        assertTrue(
            "greeting must sit above the feature",
            screen.indexOf("HomeGreetingHeader(greeting, gutter)") < screen.indexOf("HomeHero("),
        )
        assertTrue(screen.contains("homeGreeting(greetingTime, accountName, savedTrackCount)"))
        assertTrue("the clock is read once, outside the text", screen.contains("val greetingTime = remember { LocalTime.now() }"))
        // Prose is allowed to quote the copy it explains; code is not. Strip comment lines first.
        val screenCode = screen.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertFalse("the screen must not hardcode a greeting", screenCode.contains("Good evening"))
        assertFalse("no invented subtitle copy in the screen", screenCode.contains("new releases from artists"))
        assertFalse("no dangling-comma form anywhere in the screen", screenCode.contains("\"Good evening, \""))

        // The call site passes the real account name and the real saved count.
        val app = source.substringAfter("is BrowseState.Home -> HomeDesignScreen(")
            .substringBefore("is BrowseState.Explore ->")
        assertTrue(app.contains("accountName = TrosicSession.api.userName"))
        assertTrue(app.contains("savedTrackCount = likedIds.size"))
    }

    @Test
    fun `the greeting source keeps the honesty promises by construction`() {
        val source = File("src/main/java/app/trosic/ui/HomeGreeting.kt").readText()
        // The subtitle only ever reads the count it is handed; no feed items are involved.
        assertTrue(source.contains("internal fun greetingSubtitle(savedTrackCount: Int): String?"))
        assertFalse("no feed-derived figure in the greeting", source.contains("sections.sumOf"))
        assertFalse("the greeting file does not import feed items at all", source.contains("HomePageItem"))
        // The phrase from the prototype may appear in prose (it is quoted to explain why it is
        // banned) but never in executable code.
        val code = source.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        assertFalse("the invented claim must not exist in code", code.contains("new releases from artists you love"))
        // The name's refusal list is a real list, not a comment.
        assertTrue(code.contains("PLACEHOLDER_NAMES"))
    }
}
