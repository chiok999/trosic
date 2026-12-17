package app.trosic.ui

/**
 * The source scans, and proof that each one can fail.
 *
 * Four tests in this package police the UI sources by reading them: the 11 sp floor, the spacing
 * ratchet, negative padding, and the deleted design catalogue. Every one of them asserts the same
 * thing - "zero offenders" - and that is the shape of assertion that rots silently. A regex that
 * stops matching, a source root that moves, a `walkTopDown` that starts filtering the wrong files:
 * in all three cases the scan finds nothing, the test passes, and the property it was guarding is
 * unguarded from that moment on.
 *
 * `BRUTAL_AUDIT.md` §2 already found this exact blindness one layer down, in `NoNegativePaddingTest`
 * itself: its pattern required a `(` before the minus, so it matched neither `padding(-8.dp)` - the
 * form that actually occurs - nor a negative second argument. Thirteen negative paddings were added
 * during the UI remediation and every one of them sat in a draw path while the test reported clean.
 *
 * So the rules live here as pure `String -> List<...>` functions, and [ScanFixturesTest] runs each
 * one over a fixture that MUST be caught as well as over a fixture that must not be. The real tests
 * call the same functions over the real tree, which means there is one implementation and it is
 * proven both ways.
 *
 * A note on what these cannot do: they are text scans. They cannot tell `padding(-8.dp)` in a
 * composable from the same characters in a string literal, and they are not meant to - the cost of
 * a false positive is a red build someone looks at, and the cost of a false negative has already
 * been a crash on a signed-in screen.
 */
object ScanRules {

    /**
     * The source with comment lines blanked, offsets preserved.
     *
     * Every rule here reads code, not prose. The deletions and the off-grid debt are *documented*
     * in comment blocks - naming the removed value is how the next reader learns why it is gone -
     * so a scan that counted comments would force the explanation to be deleted to stay green.
     * Each line is replaced by spaces of the same length rather than removed, so line numbers in a
     * failure message still point at the real file.
     */
    private fun withoutCommentLines(source: String): String =
        source.lines().joinToString("\n") { line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("//") || trimmed.startsWith("*")) " ".repeat(line.length) else line
        }

    /**
     * The text inside the call whose `(` is at [openIndex], up to its balancing `)`, or null when
     * the parens do not balance in this file.
     *
     * Null rather than a partial read on purpose: a truncated argument list would hide the values
     * after the imbalance, and silently under-reporting is the failure mode these scans have
     * already had twice. Brace counting rather than a regex because the arguments routinely
     * contain a nested call or an `if` expression.
     */
    private fun balancedArgument(source: String, openIndex: Int): String? {
        var depth = 0
        for (i in openIndex until source.length) {
            when (source[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return source.substring(openIndex + 1, i)
                }
            }
        }
        return null
    }

    // ------------------------------------------------------------------ the 11 sp floor

    /** The design brief's floor, `trosic-2026-design-direction.md:85` ("never below 11 sp"). */
    const val TYPE_FLOOR_SP = 11.0

    /**
     * Type sizes under the floor, as (line, value) with 1-based line numbers.
     *
     * Two spellings are policed: an explicit `fontSize = 10.sp` and a call to the type helper
     * `specText(Manrope, FontWeight.W700, 10.sp)`, because the scale is built out of the second and
     * the earlier grep only looked at the first.
     *
     * Tracking (`letterSpacing`) is not type size and is exempt: a tracked all-caps label carries
     * several sp of it deliberately.
     */
    fun subFloorTypeSizes(source: String, floor: Double = TYPE_FLOOR_SP): List<Pair<Int, String>> {
        val hits = mutableListOf<Pair<Int, String>>()
        withoutCommentLines(source).lines().forEachIndexed { index, line ->
            // `fontSize = 9.sp` and `copy(fontSize = 9.sp)` both land here.
            Regex("""fontSize\s*=\s*(\d+(?:\.\d+)?)\.sp""").findAll(line).forEach { match ->
                if (match.groupValues[1].toDouble() < floor) hits += index + 1 to match.groupValues[1]
            }

            // The size in `specText(Font, Weight, 10.5.sp, ...)` is the third argument. Read as an
            // argument list rather than by scanning for `.sp`, so a line height or a tracking value
            // in a later position is not mistaken for a type size.
            //
            // This is what the 11 sp floor test could not see before: the whole type scale is built
            // out of `specText`, and the original check only looked at `fontSize =`.
            for (call in Regex("""specText\s*\(([^)]*)\)""").findAll(line)) {
                val args = call.groupValues[1].split(',')
                val size = args.getOrNull(2)?.trim()?.removeSuffix(".sp")?.toDoubleOrNull() ?: continue
                if (size < floor) hits += index + 1 to args[2].trim()
            }
        }
        return hits
    }

    // ------------------------------------------------------------------ negative padding

    /**
     * `.padding(...)` calls whose own arguments contain a negative number, as 1-based line numbers.
     *
     * Walks each call's balanced argument list rather than trying to express it in one pattern. The
     * version that shipped before used `\(` before the minus, so `padding(-8.dp)` - and every
     * negative second argument - went unseen.
     */
    fun negativePaddingLines(rawSource: String): List<Int> {
        val source = withoutCommentLines(rawSource)
        val hits = mutableListOf<Int>()
        val call = Regex("""\.padding\s*\(""")
        val negative = Regex("""(?<![\w.])-\d""")
        for (match in call.findAll(source)) {
            var index = match.range.last + 1
            var depth = 1
            while (index < source.length && depth > 0) {
                when (source[index]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                index++
            }
            val arguments = source.substring(match.range.last + 1, minOf(index, source.length))
            if (negative.containsMatchIn(arguments)) {
                hits += source.substring(0, match.range.first).count { it == '\n' } + 1
            }
        }
        return hits
    }

    // ------------------------------------------------------------------ the spacing ratchet

    /** The measured mobile spacing scale: every 2 dp step from 2 through 56. */
    val GRID = (0..56 step 2).map { it.toDouble() }.toSet()

    /** The call openings whose `.dp` arguments count as spacing rather than as a dimension. */
    private val SPACING_CALLS = listOf(
        Regex("""\.padding\s*\("""),
        Regex("""\bPaddingValues\s*\("""),
        Regex("""\bspacedBy\s*\("""),
        Regex("""Spacer\s*\(\s*Modifier\.(?:height|width)\s*\("""),
    )

    /**
     * Off-grid spacing literals, as (line, value).
     *
     * Balanced-paren walking again, and for the same reason: `padding(vertical = if (x) 7.dp else
     * 6.dp)` is common here, and a `[^)]*` argument pattern stops at the inner `)` and cannot see
     * eleven of the values it was supposed to police.
     */
    fun offGridSpacing(rawSource: String, grid: Set<Double> = GRID): List<Pair<Int, String>> {
        val source = withoutCommentLines(rawSource)
        val hits = mutableListOf<Pair<Int, String>>()
        for (opening in SPACING_CALLS) {
            for (match in opening.findAll(source)) {
                val args = balancedArgument(source, match.range.last) ?: continue
                val line = source.take(match.range.first).count { it == '\n' } + 1
                for (literal in Regex("""(\d+(?:\.\d+)?)\.dp""").findAll(args)) {
                    if (literal.groupValues[1].toDouble() !in grid) {
                        hits += line to literal.groupValues[1]
                    }
                }
            }
        }
        return hits
    }

    // ------------------------------------------------------------------ the deleted catalogue

    /**
     * `DESIGN_*` catalogue names that must not come back, matched in CODE only.
     *
     * Comment lines are stripped before scanning because the deletions are documented in prose -
     * naming the invented list is how the next reader learns why it must not return. Only
     * executable code is a regression.
     */
    fun catalogueOffenders(source: String): List<String> {
        val code = source.lines()
            .map { it.trimStart() }
            .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
            .joinToString("\n")
        return FORBIDDEN.findAll(code).map { it.value }.toList()
    }

    private val FORBIDDEN = Regex(
        """\bDESIGN_(TRACKS|PLAYLISTS|ARTISTS|FAVOURITE_ARTISTS|HOME_MADE|MIXES|FRESH_PICKS|""" +
            """NEW_RELEASES|PODCASTS|GENRES|CATEGORIES|EXPLORE_TILES|LIBRARY_ITEMS|HOME_MODES|""" +
            """MOODS|CHARTS)\b""",
    )
}
