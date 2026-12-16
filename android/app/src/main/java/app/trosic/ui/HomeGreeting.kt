package app.trosic.ui

import java.time.LocalTime

/**
 * Phase E (3.1) — the Home greeting, as pure functions.
 *
 * The handoff's §4A asks for `"Good evening, <name>"` above the hero with a subtitle. Three
 * facts decide what can honestly be printed, and every one of them is a trap the old prototype
 * fell into:
 *
 *  - **the time of day is real**: [LocalTime.now] bucketed into morning / afternoon / evening /
 *    night. A hardcoded "Good evening" is a claim about the clock that is wrong for most of the
 *    day. The bucket boundaries are tested at every hour on the JVM, because this is the one
 *    piece of the greeting that cannot be judged from a screenshot;
 *  - **the name may be missing, blank, or a placeholder**: Deezer accounts created from an email
 *    often carry the local part as `BLOG_NAME`, and some carry none at all. With nothing usable
 *    the greeting is `"Good evening"` — **no comma** — never `"Good evening, "`. A placeholder
 *    name is treated exactly like a missing one rather than printed as if it were a person;
 *  - **the subtitle is a fact or it is absent**: `"3 new releases from artists you love"` is a
 *    claim the app cannot count, so it is never printed. The only subtitle this release allows
 *    is a count the app actually holds: the number of tracks saved to the account. With no
 *    saved tracks — including the fresh-install case, which is what the fixture photographs —
 *    there is no subtitle line at all rather than a fabricated one.
 */

/** The four real times of day the greeting knows. */
internal enum class DayPart { MORNING, AFTERNOON, EVENING, NIGHT }

/**
 * The bucket [time] falls into.
 *
 * MORNING 05:00–11:59, AFTERNOON 12:00–16:59, EVENING 17:00–21:59, NIGHT 22:00–04:59.
 *
 * The boundaries are the ones a person would name (midnight is night, not "evening"; noon starts
 * the afternoon) rather than an even four-way split, which would call 3 a.m. "morning".
 */
internal fun dayPart(time: LocalTime): DayPart = when (time.hour) {
    in 5..11 -> DayPart.MORNING
    in 12..16 -> DayPart.AFTERNOON
    in 17..21 -> DayPart.EVENING
    else -> DayPart.NIGHT
}

/** The greeting's opening words for [part]. */
internal fun greetingFor(part: DayPart): String = when (part) {
    DayPart.MORNING -> "Good morning"
    DayPart.AFTERNOON -> "Good afternoon"
    DayPart.EVENING -> "Good evening"
    DayPart.NIGHT -> "Good night"
}

/**
 * Account names that are not a person's name and must not be printed as one.
 *
 * Deezer fills `BLOG_NAME` with whatever the account was created with: the local part of an email
 * (`listener123`), a literal default, or sometimes the string `"deezer"` itself. These are
 * filtered case-insensitively; the greeting falls back to its no-name form exactly as if the
 * field had been absent.
 */
private val PLACEHOLDER_NAMES = setOf(
    "deezer", "user", "guest", "friend", "anonymous", "unknown", "listener",
    "member", "account", "profile",
)

/**
 * The name the greeting may print, or `null` when there is none.
 *
 * Trimmed; `null`/blank is `null`. A value that looks like an email address or a plain
 * placeholder is `null` too: "Good evening, listener@example.com" or "Good evening, user" is
 * worse than no name. The original string is kept as sent otherwise — the greeting does not
 * invent capitals or shorten a real name.
 */
internal fun greetingName(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (trimmed.contains('@')) return null
    if (trimmed.lowercase() in PLACEHOLDER_NAMES) return null
    // A numeric-only "name" is an id the account service leaked into the field.
    if (trimmed.all { it.isDigit() }) return null
    return trimmed
}

/**
 * The full greeting line: `"Good evening, Noah"` when there is a usable name, `"Good evening"`
 * otherwise. Never `"Good evening, "` — the comma is part of the name clause, not the opening.
 */
internal fun greetingLine(part: DayPart, rawName: String?): String {
    val name = greetingName(rawName) ?: return greetingFor(part)
    return "${greetingFor(part)}, $name"
}

/**
 * The greeting's subtitle: a figure the app can actually back, or `null` for no line at all.
 *
 * Only the saved-tracks count qualifies today. The prototype's "new releases from artists you
 * love" needs a per-artist release lookup the feed does not provide; the favourites flow needs an
 * account total the app does not fetch — `likedIds` is what this device has actually loaded and
 * saved, which is a fact worth stating and nothing more. One track says "1 track saved", never
 * "1 tracks".
 */
internal fun greetingSubtitle(savedTrackCount: Int): String? = when {
    savedTrackCount <= 0 -> null
    savedTrackCount == 1 -> "1 track saved"
    else -> "$savedTrackCount tracks saved"
}

/**
 * The greeting when the row above the hero has room for it.
 *
 * Whether the screen has anything to say is a separate question from what it says, so the
 * composable takes an already-decided line and never computes a clock reading itself inside
 * composition — a `LocalTime.now()` read during composition would be recomputed on every
 * recomposition and could flip mid-scroll. [HomeDesignScreen] reads the clock once per entry.
 */
internal data class HomeGreeting(
    val line: String,
    val subtitle: String?,
)

/** The greeting for a given clock time and account state — the one function the screen calls. */
internal fun homeGreeting(time: LocalTime, rawName: String?, savedTrackCount: Int): HomeGreeting =
    HomeGreeting(
        line = greetingLine(dayPart(time), rawName),
        subtitle = greetingSubtitle(savedTrackCount),
    )
