package app.trosic.core.deezer

/**
 * How a credit is grouped on the song screen, and which roles belong in each group.
 *
 * Mirrors Sonora's `CreditSection` (`crates/music/src/models.rs:106`), including its rule that
 * a role nobody recognises is a *performance* — instruments and voices dominate a real credit
 * list, so the unknown case is the safe one.
 *
 * The order of the enum is the order the sections are drawn in, so it is deliberately
 * `Performance` first: the face of a song is who performs it.
 */
enum class CreditSection(val heading: String) {
    /** Who sings and plays on the recording. */
    PERFORMANCE("Performed by"),

    /** Who wrote the music and the lyrics. */
    WRITING("Written by"),

    /** Who produced, recorded, mixed and mastered it. */
    PRODUCTION("Produced by"),

    /** The labels and distributors that delivered the credits. */
    SOURCE("Source"),
    ;

    companion object {
        /**
         * The group of [role], matched the way the reference matches: on substrings of the
         * lowercased role name, checked from the most specific group to the least.
         *
         * Substring matching is deliberate rather than exact-string matching. Deezer's roles
         * arrive as DDEX words (`MasteringSecondEngineer` -> `mastering second engineer`), and
         * the same job is spelled several ways across providers - matching on `mastering`
         * catches all of them, where an equality check catches one.
         */
        fun of(role: String): CreditSection {
            val text = role.lowercase()
            fun has(vararg words: String) = words.any { text.contains(it) }
            return when {
                has("publisher", "label", "distribut", "copyright", "manufacturer") -> SOURCE
                has(
                    "composer", "lyricist", "writer", "author", "arranger",
                    "librettist", "orchestrat", "adapter", "translator",
                ) -> WRITING
                has(
                    "produc", "engineer", "mixer", "mixing", "mastering", "recording",
                    "programm", "editor", "editing", "sound design", "tonmeister",
                    "tape operator", "recordist", "studio personnel",
                ) -> PRODUCTION
                // Everything else, including every instrument and voice.
                else -> PERFORMANCE
            }
        }
    }
}

/**
 * One person on a song's credits, with every role they are credited for.
 *
 * Sonora collapses a person's several credits into one row (`credit_rows`,
 * `crates/views/src/screens/song.rs:813`): a producer who also played bass appears once, with
 * both roles. Two people who share a name stay apart when their ids do.
 */
data class CreditRow(
    val section: CreditSection,
    val name: String,
    val roles: List<String>,
    val artistId: String? = null,
) {
    /** The roles as one line, with repeats removed and nothing shown for an unknown role. */
    val roleLine: String get() = roles.joinToString(", ")
}

/**
 * Groups [credits] into the rows a song screen draws.
 *
 * Three rules, all from the reference:
 *
 *  * one row per person per section, their roles merged;
 *  * two spellings of one job show once - `Mixer` and `Mixing engineer` are one label;
 *  * the track's own artists lead the performance section, whether or not Deezer credited
 *    them there, because a provider that lists only writers would otherwise show a song with
 *    nobody performing it.
 *
 * @param artists the track's artists. When [credits] already accredits one of them in the
 *     performance section that row is kept and not duplicated.
 */
fun creditRows(credits: List<Credit>, artists: List<Artist> = emptyList()): List<CreditRow> {
    val grouped = mutableListOf<CreditRow>()

    for (credit in credits) {
        val section = CreditSection.of(credit.role)
        val existing = grouped.indexOfFirst { row ->
            row.section == section &&
                row.name.equals(credit.name, ignoreCase = true) &&
                // Two people of one name stay apart when the provider tells them apart by id.
                (row.artistId == null || credit.artistId == null || row.artistId == credit.artistId)
        }
        if (existing >= 0) {
            val row = grouped[existing]
            grouped[existing] = row.copy(
                artistId = row.artistId ?: credit.artistId,
                roles = if (row.roles.any { it.equals(credit.role, ignoreCase = true) }) {
                    row.roles
                } else {
                    row.roles + credit.role
                },
            )
        } else if (credit.name.isNotBlank()) {
            grouped += CreditRow(
                section = section,
                name = credit.name,
                roles = if (credit.role.isBlank()) emptyList() else listOf(credit.role),
                artistId = credit.artistId,
            )
        }
    }

    // The track's own artists lead the performers, also when the provider lists only writers,
    // sources or session players.
    val heading = if (grouped.isEmpty()) "Performed by" else "Main artist"
    val missing = artists
        .filter { artist ->
            val name = artist.name ?: return@filter false
            grouped.none { row ->
                row.section == CreditSection.PERFORMANCE &&
                    if (row.artistId != null && artist.id != null) {
                        row.artistId == artist.id
                    } else {
                        row.name.equals(name, ignoreCase = true)
                    }
            }
        }
        .map { artist ->
            CreditRow(
                section = CreditSection.PERFORMANCE,
                name = artist.name.orEmpty(),
                roles = listOf(heading),
                artistId = artist.id,
            )
        }
    val rows = missing + grouped

    // A stable sort by section keeps the enum's order and, within it, the order people first
    // appeared - which is the order the credits were given in, most significant first.
    return rows.sortedBy { it.section.ordinal }
}
