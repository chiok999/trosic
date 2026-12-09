package app.trosic.core.deezer

/**
 * Decodes the HTML entities Deezer stores in its own catalogue text.
 *
 * Deezer's titles, names and descriptions are HTML-escaped at the source and the web player
 * decodes them in the browser, so a raw `J&#039;ai` or `Tom &amp; Jerry` is correct JSON and
 * wrong text. Sonora does the same on every string it reads (`wire::plain` passes each one
 * through `escape::unescape`), for the same reason: nothing upstream unescapes, so whoever
 * reads the field has to.
 *
 * Deliberately not `android.text.Html` or `HtmlCompat`: this lives in a pure-Kotlin core
 * module that is unit-tested on the JVM, and pulling in an Android class would make the file
 * untestable off-device. The entity table is small because the set Deezer actually emits is
 * small - numeric references plus a handful of named ones - and an unknown entity is left
 * exactly as it arrived rather than mangled.
 *
 * The function is idempotent for text with no entities, so it can be applied at every read
 * without a guard.
 */
object Html {

    /**
     * The named entities Deezer's catalogue uses. Latin-1 punctuation dominates: Deezer's
     * own song titles lean heavily on `&apos;`/`&#039;` and non-breaking spaces.
     */
    private val NAMED: Map<String, String> = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to "\u00A0",
        "ensp" to "\u2002",
        "emsp" to "\u2003",
        "thinsp" to "\u2009",
        "ndash" to "\u2013",
        "mdash" to "\u2014",
        "hellip" to "\u2026",
        "lsquo" to "\u2018",
        "rsquo" to "\u2019",
        "ldquo" to "\u201C",
        "rdquo" to "\u201D",
        "laquo" to "\u00AB",
        "raquo" to "\u00BB",
        "bull" to "\u2022",
        "middot" to "\u00B7",
        "copy" to "\u00A9",
        "reg" to "\u00AE",
        "trade" to "\u2122",
        "deg" to "\u00B0",
        "times" to "\u00D7",
        "divide" to "\u00F7",
        "euro" to "\u20AC",
        "pound" to "\u00A3",
        "yen" to "\u00A5",
        "cent" to "\u00A2",
        "sect" to "\u00A7",
        "para" to "\u00B6",
        "dagger" to "\u2020",
        "Dagger" to "\u2021",
        "frac12" to "\u00BD",
        "frac14" to "\u00BC",
        "sup2" to "\u00B2",
        "sup3" to "\u00B3",
        "aacute" to "\u00E1",
        "Aacute" to "\u00C1",
        "agrave" to "\u00E0",
        "Agrave" to "\u00C0",
        "acirc" to "\u00E2",
        "Acirc" to "\u00C2",
        "auml" to "\u00E4",
        "Auml" to "\u00C4",
        "atilde" to "\u00E3",
        "Atilde" to "\u00C3",
        "aring" to "\u00E5",
        "Aring" to "\u00C5",
        "aelig" to "\u00E6",
        "AElig" to "\u00C6",
        "ccedil" to "\u00E7",
        "Ccedil" to "\u00C7",
        "eacute" to "\u00E9",
        "Eacute" to "\u00C9",
        "egrave" to "\u00E8",
        "Egrave" to "\u00C8",
        "ecirc" to "\u00EA",
        "Ecirc" to "\u00CA",
        "euml" to "\u00EB",
        "Euml" to "\u00CB",
        "iacute" to "\u00ED",
        "Iacute" to "\u00CD",
        "igrave" to "\u00EC",
        "Igrave" to "\u00CC",
        "icirc" to "\u00EE",
        "Icirc" to "\u00CE",
        "iuml" to "\u00EF",
        "Iuml" to "\u00CF",
        "ntilde" to "\u00F1",
        "Ntilde" to "\u00D1",
        "oacute" to "\u00F3",
        "Oacute" to "\u00D3",
        "ograve" to "\u00F2",
        "Ograve" to "\u00D2",
        "ocirc" to "\u00F4",
        "Ocirc" to "\u00D4",
        "ouml" to "\u00F6",
        "Ouml" to "\u00D6",
        "otilde" to "\u00F5",
        "Otilde" to "\u00D5",
        "oslash" to "\u00F8",
        "Oslash" to "\u00D8",
        "uacute" to "\u00FA",
        "Uacute" to "\u00DA",
        "ugrave" to "\u00F9",
        "Ugrave" to "\u00D9",
        "ucirc" to "\u00FB",
        "Ucirc" to "\u00DB",
        "uuml" to "\u00FC",
        "Uuml" to "\u00DC",
        "yacute" to "\u00FD",
        "szlig" to "\u00DF",
        "thorn" to "\u00FE",
        "THORN" to "\u00DE",
        "eth" to "\u00F0",
        "ETH" to "\u00D0",
    )

    /**
     * Decodes every entity in [text]. Anything unrecognised - including a bare `&` and a
     * trailing `&amp` with no semicolon - is left untouched, so this never damages text that
     * happens to contain an ampersand for its own reasons.
     */
    fun unescape(text: String?): String? {
        if (text == null) return null
        val start = text.indexOf('&')
        if (start < 0) return text
        val out = StringBuilder(text.length)
        out.append(text, 0, start)
        var at = start
        while (at < text.length) {
            val c = text[at]
            if (c != '&') {
                out.append(c)
                at++
                continue
            }
            val end = text.indexOf(';', at + 1)
            // A reference is short. A ';' hundreds of characters away belongs to some other
            // sentence, not to this ampersand, so refuse rather than swallow it.
            if (end < 0 || end - at > MAX_ENTITY_LENGTH) {
                out.append(c)
                at++
                continue
            }
            val body = text.substring(at + 1, end)
            val decoded = decode(body)
            if (decoded == null) {
                // Unknown entity: emit it exactly as it arrived.
                out.append(text, at, end + 1)
            } else {
                out.append(decoded)
            }
            at = end + 1
        }
        return out.toString()
    }

    /** One reference body, without the `&` and `;`. Null when it is not one we know. */
    private fun decode(body: String): String? {
        if (body.isEmpty()) return null
        if (body[0] == '#') {
            val digits = body.substring(1)
            val code = when {
                digits.startsWith("x", ignoreCase = true) ->
                    digits.substring(1).toIntOrNull(HEX_RADIX)
                else -> digits.toIntOrNull()
            } ?: return null
            return if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else null
        }
        return NAMED[body]
    }

    /** Longer than any real named entity, short enough not to reach across a sentence. */
    private const val MAX_ENTITY_LENGTH = 32

    private const val HEX_RADIX = 16
}
