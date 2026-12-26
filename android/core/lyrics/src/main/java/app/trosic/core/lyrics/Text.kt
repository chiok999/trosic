package app.trosic.core.lyrics

/**
 * Text helpers shared by matching, ranking and the parsers, ported from
 * `lib/lyrics/text.dart` (itself from Sonora's `music/src/lyrics/{mod,sheet}.rs`,
 * GPL-3.0-or-later).
 *
 * Ported rule-for-rule rather than rewritten: these functions decide which of six providers'
 * answers a user sees, and "close enough" here means a different winner on some song, which is
 * precisely the drift the parity tests exist to catch.
 */

/** Everything that is not a letter or a digit. CJK and accented Latin are kept, so a Japanese title still compares equal to itself when the spelling differs by spacing. */
private val NOT_WORD = Regex("[^0-9A-Za-z\\u00c0-\\uffff]+")

private val LATIN_ACCENTS = Regex("[\\u0300-\\u036f]+")

private val BRACKETED = Regex("[\\(\\[]\\s*[^\\)\\]]*[\\)\\]]")

private val FEATURE_CREDIT_SUFFIX = Regex("\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$", RegexOption.IGNORE_CASE)
private val ARTIST_CHANNEL_SUFFIX = Regex("\\s+-\\s+(?:topic|official artist channel)$", RegexOption.IGNORE_CASE)

/**
 * Credits and packaging only: who else is on the record and how the release was labelled.
 *
 * `(with X)`, `(ft. X)` and `(featuring X)` are credits exactly like `(feat. X)`; Deezer writes
 * "STAY (with Justin Bieber)" and every Apple-catalogue source files it as "STAY".
 *
 * `remix` is deliberately **not** here. A remix is a different recording with different words,
 * and stripping it made the lookup fetch - and accept - the original song's sheet for it.
 */
private val SEARCH_NOISE = Regex(
    """\((?:from|feat|ft|featuring|with|official|lyrical|video|audio)\b[^)]*\)|""" +
        """\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\b""",
    RegexOption.IGNORE_CASE,
)

private val SQUARE_BRACKETED = Regex("""\[[^]]*]""")

/** Words that name a different recording rather than a different label for the same one. */
private val VERSION_WORD = Regex(
    """\b(?:live|remix|remixed|mix|acoustic|unplugged|instrumental|karaoke|cappella|acapella|demo|""" +
        """edit|version|cover|sped|slowed|reverb|nightcore|lofi|orchestral|extended)\b""",
    RegexOption.IGNORE_CASE,
)

private val CREDIT_LABEL = Regex(
    "(lyrics?|written by|writer|composer|music|produced|作词|作詞|作曲|編曲|编曲|" +
        "歌|演唱|制作|製作)\\s*[:：]",
    RegexOption.IGNORE_CASE,
)

/**
 * Only bracketed labels count: `[Chorus]`, `(Verse 2)`. A lyric line that happens to read
 * "Chorus" is a lyric line.
 */
private val SECTION_LABEL = Regex(
    "^\\s*[\\[\\(]\\s*(chorus|verse|pre[\\s-]?chorus|bridge|intro|outro|hook|refrain|" +
        "instrumental|interlude|solo|repeat|chorus\\s*\\d+|verse\\s*\\d+)[\\s\\]\\):\\d]*$",
    RegexOption.IGNORE_CASE,
)

private val ARTIST_SEPARATORS = Regex("[,&;、/]|feat\\.?|ft\\.?", RegexOption.IGNORE_CASE)

private val NON_LATIN = Regex("[^A-Za-z]")

/** Lowercase alphanumerics only — the comparison key for titles, artists and whole sheets. */
fun fold(value: String): String = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
    // Latin accents only (U+0300-U+036F): "Tití Me Preguntó" is filed that way by LRCLIB and
    // typed "Titi Me Pregunto" in a file tag, and the two must compare equal. The kana voicing
    // marks live outside this range on purpose - they change the syllable, not its decoration.
    .replace(LATIN_ACCENTS, "")
    .lowercase()
    .replace(NOT_WORD, "")

/** Removes release labels and trailing featured-artist metadata from a title search. */
fun String.forLyricsSearch(): String = cleanLyricsSearchText()
    .substringBefore(" | ")
    .replace(FEATURE_CREDIT_SUFFIX, "")
    .trim()
    .ifBlank { this }

/** Removes bracketed release/video noise and channel labels without dropping co-artists. */
fun String.artistForLyricsSearch(): String = cleanLyricsSearchText()
    .replace(ARTIST_CHANNEL_SUFFIX, "")
    .trim()
    .ifBlank { this }

private fun String.cleanLyricsSearchText(): String = replace(SEARCH_NOISE, " ")
    // `[Official Video]` is packaging, `[Live]` and `[Remix]` are another recording: keep those.
    .replace(SQUARE_BRACKETED) { if (VERSION_WORD.containsMatchIn(it.value)) it.value else " " }
    .replace(Regex("\\s+"), " ")
    .trim()

/**
 * The title without an edition label - "Wonderwall (Remastered)" -> "Wonderwall" - or null when
 * there is nothing to drop or the label names another recording (live, remix, acoustic...).
 *
 * For hosts that match titles literally: a remaster is the same recording, so asking again by
 * its plain name is safe, while doing the same for "(Live)" would fetch the studio words.
 */
fun String.withoutEditionLabel(): String? {
    val base = baseTitle(this).replace(Regex("\\s+"), " ").trim()
    if (base.isEmpty() || base == trim()) return null
    val dropped = BRACKETED.findAll(this).joinToString(" ") { it.value } + " " + substringAfter(" - ", "")
    return base.takeUnless { VERSION_WORD.containsMatchIn(dropped) }
}

/** Title without parenthesised/bracketed qualifiers and without a ` - ` suffix. */
fun baseTitle(value: String): String {
    var title = value.replace(BRACKETED, " ")
    val dash = title.indexOf(" - ")
    if (dash > 0) title = title.substring(0, dash)
    return title
}

/**
 * `alike` from Sonora: equal after folding, or one is contained in the other and makes up at
 * least half of it (so "Song" matches "Song (Remastered)" but not "Song II").
 */
fun alike(a: String, b: String): Boolean {
    val left = fold(baseTitle(a))
    val right = fold(baseTitle(b))
    if (left.isEmpty() || right.isEmpty()) return false
    if (left == right) return true
    val shorter = if (left.length <= right.length) left else right
    val longer = if (left.length <= right.length) right else left
    return shorter.length * 2 >= longer.length && longer.contains(shorter)
}

/** Artist names split on the separators the providers actually use. */
fun artistNames(value: String): List<String> = value.split(ARTIST_SEPARATORS)
    .map { it.trim() }
    .filter { it.isNotEmpty() }

/** Whole-string match, or any single artist name matching any other. */
fun artistsAlike(wanted: String, found: String): Boolean {
    val left = fold(wanted)
    val right = fold(found)
    if (left.isEmpty() || right.isEmpty()) return false
    if (left == right) return true
    if (left.contains(right) || right.contains(left)) return true
    val wantedNames = artistNames(wanted).map(::fold).filter { it.isNotEmpty() }.toSet()
    for (name in artistNames(found).map(::fold)) {
        if (name.isEmpty()) continue
        if (wantedNames.contains(name) || wantedNames.any { it.contains(name) || name.contains(it) }) {
            return true
        }
    }
    return false
}

fun isSectionLabel(text: String): Boolean = SECTION_LABEL.matches(text.trim())

/** Drops `[Chorus]`-style labels and leading credit lines ("Lyrics: …", "作词 : …"). */
fun stripLabels(lines: List<LyricsLine>): List<LyricsLine> = lines.filter { line ->
    line.text.trim().isNotEmpty() &&
        !isSectionLabel(line.text) &&
        !CREDIT_LABEL.containsMatchIn(line.text)
}

/** `sheet::instrumental` — a sheet of shouted "AHHH!!" lines is a placeholder, not a song. */
fun looksInstrumental(lines: List<LyricsLine>): Boolean {
    if (lines.size < 3) return false
    var shouts = 0
    for (line in lines) {
        val letters = line.text.replace(NON_LATIN, "")
        if (letters.length >= 4 && letters == letters.uppercase()) shouts++
    }
    return shouts * 6 >= lines.size
}

/**
 * Sorts by start time, closes every line with the next one's start, and removes duplicates
 * that several timestamps can produce.
 *
 * The sort is stable here, where Dart's `List.sort` is not. For lines that start at the same
 * instant with different text that keeps them in the order the provider sent them, which is
 * the only order that means anything; nothing in the ranking depends on it.
 */
fun normalizeLines(lines: List<LyricsLine>, trackLengthMs: Long? = null): List<LyricsLine> {
    val cleaned = stripLabels(lines).sortedBy { it.startMs }

    val result = mutableListOf<LyricsLine>()
    for (i in cleaned.indices) {
        val line = cleaned[i]
        val declared = line.endMs
        var end = when {
            declared != null && declared > line.startMs -> declared
            i + 1 < cleaned.size -> cleaned[i + 1].startMs
            else -> line.startMs + 6_000
        }
        if (trackLengthMs != null && end > trackLengthMs) end = trackLengthMs
        if (end <= line.startMs) end = line.startMs + 2_000

        val text = line.text.trim()
        val last = result.lastOrNull()
        if (last != null && last.startMs == line.startMs && last.text == text) continue

        result.add(
            LyricsLine(
                startMs = line.startMs,
                endMs = end,
                text = text,
                words = line.words,
                // A normalisation pass must not quietly drop the background lane.
                background = line.background,
            ),
        )
    }
    return result
}
