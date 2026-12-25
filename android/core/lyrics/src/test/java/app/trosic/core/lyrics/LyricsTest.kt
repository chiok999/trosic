package app.trosic.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parity with `test/lyrics_test.dart`.
 *
 * These are the outcomes the Dart pipeline produces, written down so the Kotlin port can be
 * checked against them rather than against a reading of the algorithm. The numbers in
 * [rank] are an equilibrium, not a set of independent tunables: this file is what stops a
 * "harmless" change to one of them from quietly deciding that a different provider wins.
 */
class RankTest {

    private val query = LyricsQuery(
        title = "Blinding Lights",
        artist = "The Weeknd",
        album = "After Hours",
        durationMs = 200_000,
    )

    private fun line(at: Long, text: String) = LyricsLine(startMs = at, text = text)

    /**
     * A sheet that runs to 190 s of a 200 s track, i.e. past the 60 % line, so it is graded
     * complete rather than truncated.
     */
    private fun fullSheet(source: String, trust: Int = 0, plain: Boolean = false): LyricsHit =
        if (plain) {
            LyricsHit(
                source = source,
                trust = trust,
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200_000,
                plain = "I said ooh ooh\nI'm blinded by the lights",
            )
        } else {
            LyricsHit(
                source = source,
                trust = trust,
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200_000,
                lines = listOf(line(0, "I said ooh ooh"), line(190_000, "I'm blinded by the lights")),
            )
        }

    @Test
    fun `a sheet for a different song is dropped`() {
        val other = fullSheet("lrclib").copy(title = "Starboy", artist = "The Weeknd")
        assertTrue(rank(listOf(other), query).isEmpty())
    }

    @Test
    fun `a different artist is dropped even with the right title`() {
        val cover = fullSheet("lrclib").copy(artist = "Someone Else")
        assertTrue(rank(listOf(cover), query).isEmpty())
    }

    @Test
    fun `a duration more than ten seconds out is dropped`() {
        val wrong = fullSheet("lrclib").copy(durationMs = 230_000)
        assertTrue(rank(listOf(wrong), query).isEmpty())
    }

    @Test
    fun `a synced sheet beats a plain one`() {
        val ranked = rank(listOf(fullSheet("lrclib", plain = true), fullSheet("musixmatch")), query)
        assertEquals("musixmatch", ranked.first().source)
    }

    @Test
    fun `word timing beats line timing when the user prefers it`() {
        val wordTimed = fullSheet("kugou").let { hit ->
            hit.copy(
                lines = hit.lines.map {
                    it.copy(words = listOf(LyricsWord(startMs = it.startMs, text = it.text)))
                },
            )
        }
        val ranked = rank(listOf(fullSheet("musixmatch"), wordTimed), query, preferWordSynced = true)
        assertEquals("kugou", ranked.first().source)
        assertTrue(ranked.first().wordSynced)
    }

    @Test
    fun `without the preference, word timing still wins on score`() {
        val wordTimed = fullSheet("kugou").let { hit ->
            hit.copy(
                lines = hit.lines.map {
                    it.copy(words = listOf(LyricsWord(startMs = it.startMs, text = it.text)))
                },
            )
        }
        val ranked = rank(listOf(fullSheet("musixmatch"), wordTimed), query)
        assertEquals("kugou", ranked.first().source)
    }

    @Test
    fun `a sheet that stops early is demoted below a complete one`() {
        // Ends at 30 s of a 200 s track: under the 60 % line, so it is graded truncated.
        val truncated = fullSheet("musixmatch").copy(
            lines = listOf(line(0, "I said ooh ooh"), line(10_000, "I'm blinded")),
        )
        val complete = fullSheet("lrclib").copy(
            lines = listOf(line(0, "I said ooh ooh"), line(190_000, "I'm blinded by the lights")),
        )
        val ranked = rank(listOf(truncated, complete), query)
        assertEquals("lrclib", ranked.first().source)
        assertEquals(0, grade(truncated, query))
        assertEquals(2, grade(complete, query))
    }

    @Test
    fun `identical sheets from different sources collapse into one`() {
        val ranked = rank(listOf(fullSheet("lrclib"), fullSheet("musixmatch")), query)
        assertEquals(1, ranked.size)
        assertEquals(fingerprint(fullSheet("lrclib")), fingerprint(fullSheet("musixmatch")))
    }

    @Test
    fun `the user's provider order breaks a tie between equals`() {
        val a = fullSheet("lrclib")
        val b = fullSheet("musixmatch").copy(title = "Blinding Lights (Remastered)")
        assertEquals("musixmatch", rank(listOf(a, b), query, priority = listOf("musixmatch")).first().source)
        assertEquals("lrclib", rank(listOf(a, b), query, priority = listOf("lrclib")).first().source)
    }

    @Test
    fun `an instrumental sheet is usable but never ranked as word-timed`() {
        val instrumental = fullSheet("deezer").copy(instrumental = true, lines = emptyList())
        assertEquals(2, grade(instrumental, query))
        assertEquals(1, rank(listOf(instrumental), query).size)
    }

    @Test
    fun `a sheet of shouted lines is rejected as a placeholder`() {
        val shouts = LyricsHit(
            source = "kugou",
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_000,
            lines = listOf(line(0, "AHHH"), line(5_000, "OHHH"), line(10_000, "YEAH")),
        )
        assertTrue(rank(listOf(shouts), query).isEmpty())
    }

    @Test
    fun `an empty sheet with no text at all is unusable`() {
        val empty = LyricsHit(source = "lrclib", title = "Blinding Lights", artist = "The Weeknd")
        assertEquals(-1, grade(empty, query))
        assertTrue(rank(listOf(empty), query).isEmpty())
    }

    @Test
    fun `matching tolerates a remaster suffix and a featuring credit`() {
        assertTrue(matched(query, fullSheet("x").copy(title = "Blinding Lights (Remastered)")))
        assertTrue(matched(query, fullSheet("x").copy(artist = "The Weeknd feat. Daft Punk")))
        // A short title against a long one is the rejection that actually fires.
        assertFalse(matched(query, fullSheet("x").copy(title = "Lights")))
    }
}

class TextTest {

    @Test
    fun `folding keeps letters from any alphabet and drops everything else`() {
        assertEquals("daftpunk", fold("Daft Punk!"))
        assertEquals("夜に駆ける", fold("夜に駆ける"))
        assertEquals("", fold("..."))
    }

    @Test
    fun `a base title drops bracketed qualifiers and a dash suffix`() {
        assertEquals("One More Time", baseTitle("One More Time (Radio Edit)").trim())
        assertEquals("Song", baseTitle("Song - Live at Wembley"))
    }

    @Test
    fun `alike matches a suffix, and a same-stem sequel too`() {
        assertTrue(alike("Song", "Song (Remastered)"))
        // Sonora's rule is "the shorter is at least half the longer and is contained in it",
        // which lets a sequel through: 4 * 2 >= 6. The Dart file's comment claims otherwise;
        // the code says this, and the port follows the code.
        assertTrue(alike("Song", "Song II"))
        // What it does reject is a title that shares nothing, or is a small part of a long one.
        assertFalse(alike("Song", "Completely Different"))
        assertFalse(alike("Lights", "Blinding Lights"))
        assertFalse(alike("", "Song"))
    }

    @Test
    fun `artists match across the separators providers actually use`() {
        assertTrue(artistsAlike("Daft Punk", "Daft Punk feat. Pharrell"))
        assertTrue(artistsAlike("A, B", "B & C"))
        assertFalse(artistsAlike("Daft Punk", "The Strokes"))
    }

    @Test
    fun `only bracketed section labels are labels`() {
        assertTrue(isSectionLabel("[Chorus]"))
        assertTrue(isSectionLabel("(Verse 2)"))
        // A lyric line that happens to read "Chorus" is a lyric line.
        assertFalse(isSectionLabel("Chorus"))
    }

    @Test
    fun `credit lines and labels are stripped, lyrics are not`() {
        val kept = stripLabels(
            listOf(
                LyricsLine(0, "[Chorus]"),
                LyricsLine(1, "Lyrics: Someone"),
                LyricsLine(2, "作词 : 米津玄師"),
                LyricsLine(3, "I said ooh ooh"),
            ),
        )
        assertEquals(listOf("I said ooh ooh"), kept.map { it.text })
    }

    @Test
    fun `a sheet of shouts looks instrumental`() {
        val shouts = (0 until 7).map { LyricsLine(it * 1_000L, "AHHH") }
        assertTrue(looksInstrumental(shouts))

        // The threshold is one shouting line in six, so a single shout in a real-length sheet
        // does not condemn the whole thing - which is the point: a "woah" is not a placeholder.
        val mostlyLyrics = (0 until 7).map { i ->
            LyricsLine(i * 1_000L, if (i == 3) "OHHH" else "I said ooh ooh")
        }
        assertFalse(looksInstrumental(mostlyLyrics))

        // Two in seven is over the line.
        val twoShouts = mostlyLyrics.mapIndexed { i, l ->
            if (i == 5) l.copy(text = "YEAH") else l
        }
        assertTrue(looksInstrumental(twoShouts))

        // Under three lines is never called instrumental, whatever it says.
        assertFalse(looksInstrumental(listOf(LyricsLine(0, "AHHH"), LyricsLine(1, "OHHH"))))
    }

    @Test
    fun `normalising closes each line with the next one's start`() {
        val lines = normalizeLines(listOf(LyricsLine(0, "One"), LyricsLine(5_000, "Two")))
        assertEquals(5_000L, lines[0].endMs)
        // The last line has nothing after it, so it gets the six second tail.
        assertEquals(11_000L, lines[1].endMs)
    }

    @Test
    fun `normalising clamps to the track length and never inverts a line`() {
        val lines = normalizeLines(listOf(LyricsLine(0, "One")), trackLengthMs = 1_000)
        assertEquals(1_000L, lines[0].endMs)

        // An end before the start would draw backwards; two seconds is the floor.
        val inverted = normalizeLines(listOf(LyricsLine(0, "One"), LyricsLine(0, "Two")))
        assertTrue(inverted.all { (it.endMs ?: 0) > it.startMs })
    }

    @Test
    fun `normalising drops a duplicate that several timestamps produce`() {
        val lines = normalizeLines(listOf(LyricsLine(0, "One"), LyricsLine(0, "One")))
        assertEquals(1, lines.size)
    }
}

class LrcTest {

    @Test
    fun `line stamps become start times, and lines without one are ignored`() {
        val lines = parseLrc(
            """
            [ti:Blinding Lights]
            [00:01.50]I said ooh ooh
            [00:05]I'm blinded by the lights
            a line with no stamp
            """.trimIndent(),
        )
        assertEquals(2, lines.size)
        assertEquals(1_500L, lines[0].startMs)
        assertEquals("I said ooh ooh", lines[0].text)
        assertEquals(5_000L, lines[1].startMs)
    }

    @Test
    fun `the fraction is read by how many digits it has`() {
        assertEquals(500L, parseLrc("[00:00.5]x")[0].startMs)
        assertEquals(500L, parseLrc("[00:00.50]x")[0].startMs)
        assertEquals(500L, parseLrc("[00:00.500]x")[0].startMs)
        assertEquals(1_230L, parseLrc("[00:01.23]x")[0].startMs)
    }

    @Test
    fun `an offset tag shifts every line, including a negative one`() {
        assertEquals(2_000L, parseLrc("[offset:500]\n[00:01.50]x")[0].startMs)
        assertEquals(500L, parseLrc("[offset:-1000]\n[00:01.50]x")[0].startMs)
    }

    @Test
    fun `word stamps become words, each ending where the next begins`() {
        val lines = parseLrc("[00:10.00]<00:10.00>I <00:10.40>said <00:10.90>ooh")
        assertEquals(1, lines.size)
        assertEquals("I said ooh", lines[0].text)
        val words = lines[0].words
        assertEquals(3, words.size)
        assertEquals(10_000L, words[0].startMs)
        assertEquals(10_400L, words[0].endMs)
        assertEquals("I ", words[0].text)
        // The last word has nothing after it, so it has no end.
        assertEquals(null, words[2].endMs)
    }

    @Test
    fun `background vocal rows attach to the preceding stamped lyric`() {
        val lines = parseLrc(
            "[00:18.20]<00:18.20>Praise <00:18.90>...\n" +
                "[bg:<00:19.29>(Let <00:19.58>every<00:19.82>...)]",
        )

        assertEquals(1, lines.size)
        assertEquals("Praise ...", lines.single().text)
        assertEquals("(Let every...)", lines.single().background)
    }

    @Test
    fun `several stamps on one line share the text but not the word timing`() {
        val lines = parseLrc("[00:01.00][00:30.00]<00:01.00>La la la")
        assertEquals(2, lines.size)
        assertEquals(1_000L, lines[0].startMs)
        assertEquals(30_000L, lines[1].startMs)
        assertEquals("La la la", lines[0].text)
        assertEquals("La la la", lines[1].text)
        // Word stamps are absolute to the first timestamp, so reusing them on the repeat would
        // place every word at the wrong offset. Neither copy keeps them, not just the second:
        // the stamps belong to the line as it was written, and there is only one of those.
        assertEquals(0, lines[0].words.size)
        assertEquals(0, lines[1].words.size)
    }

    @Test
    fun `a colon before the fraction parses too`() {
        assertEquals(1_250L, parseLrc("[00:01:25]x")[0].startMs)
    }

    @Test
    fun `an empty sheet parses to nothing`() {
        assertTrue(parseLrc("").isEmpty())
        assertTrue(parseLrc("[ti:Nothing]\n[ar:Nobody]").isEmpty())
    }
}

/**
 * Which line the screen should be highlighting.
 *
 * Small, but it is the one piece of the panel that is wrong in a way a user notices immediately:
 * off by one and every line lights up a beat early, clamped and the first line glows through an
 * instrumental intro.
 */
class ActiveLineTest {

    private val hit = LyricsHit(
        source = "LRCLIB",
        lines = listOf(
            LyricsLine(startMs = 10_000L, text = "First", endMs = 12_000L),
            LyricsLine(startMs = 12_000L, text = "Second", endMs = 15_000L),
            LyricsLine(startMs = 15_000L, text = "Third"),
        ),
    )

    @Test
    fun `nothing is active before the first line starts`() {
        assertEquals(-1, hit.activeLineAt(0L))
        assertEquals(-1, hit.activeLineAt(9_999L))
    }

    @Test
    fun `a line is active from the instant it starts`() {
        assertEquals(0, hit.activeLineAt(10_000L))
        assertEquals(1, hit.activeLineAt(12_000L))
        assertEquals(2, hit.activeLineAt(15_000L))
    }

    @Test
    fun `the last line stays active past its end`() {
        // The singer holds the final note; there is no next line to hand over to.
        assertEquals(2, hit.activeLineAt(600_000L))
    }

    @Test
    fun `a sheet with no lines has no active line`() {
        assertEquals(-1, hit.copy(lines = emptyList()).activeLineAt(30_000L))
    }
}

