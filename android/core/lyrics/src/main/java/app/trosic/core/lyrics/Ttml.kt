package app.trosic.core.lyrics

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.Text
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * Apple Music's TTML sheets: syllable timing, background-vocal lanes and songwriters.
 *
 * These are the best lyrics this app can get, which is why the source that serves them is
 * trusted above every other one: Apple times the *syllables* rather than the lines, so a word
 * lights up as it is sung, and a second voice is carried in its own lane instead of being
 * flattened into the text.
 *
 * Ported from the Dart `lib/lyrics/ttml.dart`, which was itself ported from Sonora's
 * `music/src/lyrics/ttml.rs` (GPL-3.0-or-later). A line is a `<p>`, the sung text is a run of
 * timed `<span>`s, `ttm:role="x-bg"` spans are the background vocals, and `ttm:agent` tells the
 * lead singer from a second voice.
 *
 * Parsed with `javax.xml` rather than `android.util.Xml`: both are on a phone, but only this one
 * is on the JVM, and the rule for this module is that its logic runs in unit tests.
 */
data class TtmlSheet(
    val lines: List<LyricsLine>,
    /** False when the sheet carries no timing at all: it can only be shown as plain text. */
    val timed: Boolean,
    val writers: List<String>,
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    val plain: String get() = lines.joinToString("\n") { it.text }
}

/** `ttm:role` values that are not the lead voice singing the line. */
private const val BACKGROUND_ROLE = "x-bg"
private val ASIDE_ROLES = setOf("x-translation", "x-roman")

/**
 * Parses a TTML document, or returns null when it is not parseable.
 *
 * A document with lines but no timing is still a useful answer - [TtmlSheet.timed] says which it
 * is, and the caller shows it as plain text rather than throwing away the only transcription
 * available for the song.
 */
fun parseTtml(xml: String): TtmlSheet? {
    val document = parseXml(xml) ?: return null

    val lines = paragraphs(document).mapNotNull { line(it) }
    if (lines.isEmpty()) return TtmlSheet(emptyList(), timed = false, writers = emptyList())

    val timed = lines.any { it.endMs != null || it.wordTimed }
    return TtmlSheet(
        lines = if (timed) normalizeLines(lines) else lines,
        timed = timed,
        writers = writers(document),
    )
}

/**
 * DOM parse that refuses to resolve anything external.
 *
 * A lyrics sheet comes from a third-party host, so it is untrusted input: a document that could
 * pull in an external entity would turn "fetch lyrics" into a way of reading files off the
 * device. Every hardening flag sits in its own `runCatching` because Android's implementation
 * supports a different subset than the JVM's, and an unsupported flag must not make an otherwise
 * parseable sheet unreadable.
 */
private fun parseXml(xml: String): Document? = try {
    val factory = DocumentBuilderFactory.newInstance()
    runCatching {
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }
    runCatching {
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
    }
    runCatching {
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    }
    // Android's DocumentBuilderFactory throws UnsupportedOperationException from
    // setXIncludeAware() for *any* argument, `false` included (the JVM only throws for `true`).
    // Unguarded, that exception reached the catch below and turned every TTML sheet - lrc.red,
    // Apple Music/Binimum, BetterLyrics, Unison - into "no lyrics" on a phone while every JVM
    // unit test passed. XInclude is off by default on both platforms, so nothing is lost.
    runCatching { factory.isExpandEntityReferences = false }
    runCatching { factory.isXIncludeAware = false }
    // Namespace-unaware on purpose: the attribute then arrives as `ttm:role` and [nameLocal]
    // matches it by the part after the colon, so one parser reads Apple's prefixed sheets and a
    // hand-written one that uses bare attribute names alike.
    factory.isNamespaceAware = false
    factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
} catch (error: Exception) {
    null
}

/** Every `<p>` in document order, matched by local name so a prefix cannot hide one. */
private fun paragraphs(document: Document): List<Element> =
    descendants(document.documentElement).filter { it.nameLocal() == "p" }

private fun writers(document: Document): List<String> =
    descendants(document.documentElement)
        .filter { it.nameLocal() == "songwriter" }
        .mapNotNull { it.innerText().trim().takeIf { name -> name.isNotEmpty() } }

private fun line(paragraph: Element): LyricsLine? {
    val words = sungWords(paragraph)
    val background = backgroundText(paragraph)
    val text = if (words.isEmpty()) spoken(paragraph) else words.joinToString("") { it.text }.trim()
    if (text.isEmpty()) return null

    val start = clockMs(paragraph.attr("begin")) ?: words.firstOrNull()?.startMs ?: 0L
    var end = clockMs(paragraph.attr("end")) ?: words.lastOrNull()?.endMs
    // A sheet that ends a line before it starts is broken, not silent: clamp rather than emit a
    // negative span, which would sort before its own start and hang the highlight on the line.
    if (end != null && end < start) end = start

    return LyricsLine(
        startMs = start,
        text = text,
        endMs = end,
        words = words,
        background = background,
    )
}

/**
 * Every timed word under [parent], skipping background vocals and translations.
 *
 * Loose text immediately after a word belongs to that word: a syllable-timed sheet splits
 * "Hello" into `Hel` + `lo`, and joining them back is what makes the line readable.
 */
private fun sungWords(parent: Element): List<LyricsWord> {
    val words = collectWords(parent)
    // A trailing space on the last word is formatting, not lyrics: the line is trimmed anyway,
    // and leaving it on the word would make the highlight one space wider than the text.
    if (words.isEmpty()) return words
    val last = words.last()
    val trimmed = last.text.trimEnd()
    return if (trimmed == last.text) words else words.dropLast(1) + last.copy(text = trimmed)
}

private fun collectWords(parent: Element): MutableList<LyricsWord> {
    val words = mutableListOf<LyricsWord>()
    for (child in parent.childList()) {
        when (child) {
            is Element -> {
                val role = child.attr("role")
                if (role != null && (role == BACKGROUND_ROLE || role in ASIDE_ROLES)) continue
                if (child.attr("begin") != null) {
                    word(child)?.let { words.add(it) }
                    continue
                }
                words.addAll(sungWords(child))
            }
            is Text -> if (words.isNotEmpty() && child.data.isNotEmpty()) {
                // Loose text belongs to the word before it, but a run of whitespace is the
                // document's own indentation rather than something sung: collapsed to one space,
                // which keeps `<span>Hello</span> <span>world</span>` reading as two words while
                // dropping the newlines a hand-indented sheet puts between them.
                val glue = child.data.replace(WHITESPACE, " ")
                val previous = words.removeAt(words.lastIndex)
                words.add(previous.copy(text = previous.text + glue))
            }
        }
    }
    return words
}

private fun word(span: Element): LyricsWord? {
    val start = clockMs(span.attr("begin")) ?: return null
    val end = clockMs(span.attr("end")) ?: start
    val text = span.innerText()
    if (text.isBlank()) return null
    return LyricsWord(startMs = start, endMs = if (end < start) start else end, text = text)
}

/** The text of every `x-bg` span under [parent], joined into the line's background lane. */
private fun backgroundText(parent: Element): String {
    val parts = mutableListOf<String>()
    fun walk(node: Node) {
        if (node !is Element) return
        if (node.attr("role") == BACKGROUND_ROLE) {
            node.innerText().trim().takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            return
        }
        for (child in node.childList()) walk(child)
    }
    walk(parent)
    return parts.joinToString(" ")
}

/** A paragraph with no timed spans at all: its text, with the non-sung spans left out. */
private fun spoken(paragraph: Element): String {
    val buffer = StringBuilder()
    fun walk(node: Node) {
        when (node) {
            is Text -> buffer.append(node.data)
            is Element -> {
                val role = node.attr("role")
                if (role != null && (role == BACKGROUND_ROLE || role in ASIDE_ROLES)) return
                for (child in node.childList()) walk(child)
            }
        }
    }
    for (child in paragraph.childList()) walk(child)
    return buffer.toString().split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")
}

private fun Element.innerText(): String {
    val buffer = StringBuilder()
    fun walk(node: Node) {
        when (node) {
            is Text -> buffer.append(node.data)
            is Element -> for (child in node.childList()) walk(child)
        }
    }
    for (child in childList()) walk(child)
    return buffer.toString()
}

/** Every element below [root], depth first, in document order. */
private fun descendants(root: Element?): List<Element> {
    if (root == null) return emptyList()
    val result = mutableListOf<Element>()
    fun walk(node: Node) {
        for (child in node.childList()) {
            if (child is Element) {
                result.add(child)
                walk(child)
            }
        }
    }
    walk(root)
    return result
}

/**
 * The child nodes as a list.
 *
 * Not called `childNodes` on purpose: `Node` already exposes `getChildNodes()`, and a Kotlin
 * extension loses to a Java member of the same name, so the obvious spelling would quietly call
 * the platform one and hand back a `NodeList` where a `List<Node>` was wanted.
 */
private fun Node.childList(): List<Node> {
    val children = childNodes
    return (0 until children.length).mapNotNull { children.item(it) }
}

/**
 * An attribute by local name, ignoring the namespace prefix.
 *
 * `xml:id` on an agent has to match `id`, and `ttm:role` has to match `role`, without this parser
 * caring which prefix the sheet picked.
 */
private fun Element.attr(local: String): String? {
    val attributes = attributes ?: return null
    for (i in 0 until attributes.length) {
        val attribute = attributes.item(i) ?: continue
        if (attribute.nodeName.nameLocal() == local) return attribute.nodeValue
    }
    return null
}

/**
 * The part of a qualified name after the colon.
 *
 * Also not called `localName`: `Node.getLocalName()` exists and returns **null** when the
 * document is parsed namespace-unaware, which is exactly how this parser is configured, so
 * shadowing it would have made every element look unnamed and every sheet look empty.
 */
private fun String.nameLocal(): String = substringAfterLast(':', this)

private fun Element.nameLocal(): String = nodeName.nameLocal()

/**
 * A TTML clock value into milliseconds: `00:12.500`, `1:02:03.250` or `12.5s`.
 *
 * Each `:`-separated part is a larger unit, so the parts fold like a base-60 number. A value
 * that is not a clock - or a negative one - is null, which the callers read as "no timing here".
 */
internal fun clockMs(raw: String?): Long? {
    if (raw == null) return null
    var text = raw.trim()
    // Rejected before the fold, because the sign cannot survive it: in "-00:01.000" the "-" is
    // on a part that is then multiplied by 60 and added to the next, so it arrives at the
    // seconds check as a positive 1.0. The Dart has the same hole; a negative stamp means a
    // broken sheet, and reading it as a positive one would put the line in the wrong place.
    if (text.startsWith("-")) return null
    if (text.endsWith("s")) text = text.dropLast(1).trim()
    if (text.isEmpty()) return null

    var seconds = 0.0
    for (part in text.split(':')) {
        val value = part.trim().toDoubleOrNull() ?: return null
        seconds = seconds * 60 + value
    }
    if (!seconds.isFinite() || seconds < 0) return null
    return (seconds * 1000).roundToLong()
}

private val WHITESPACE = Regex("\\s+")
