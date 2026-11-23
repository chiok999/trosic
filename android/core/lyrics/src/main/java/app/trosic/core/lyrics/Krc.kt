package app.trosic.core.lyrics

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * The two word-timed Asian sheet formats, and the wrapper KuGou ships them in.
 *
 * ```
 * KuGou KRC   [start,duration]<offset,duration,0>word<...>word
 * NetEase YRC [start,duration](offset,duration,0)word(...)word
 * ```
 *
 * One line per lyric line, and the word times are *relative to the line*, not absolute - which
 * is why every word adds the line's own start back on. Ported from Sonora's
 * `music/src/kugou/mod.rs` and `music/src/netease/mod.rs` (GPL-3.0-or-later); the Dart twin was
 * `lib/lyrics/krc.dart`.
 */

fun parseKrc(source: String, trackLengthMs: Long? = null): List<LyricsLine> =
    parseTimedWords(source, '<', '>', trackLengthMs)

fun parseYrc(source: String, trackLengthMs: Long? = null): List<LyricsLine> =
    parseTimedWords(source, '(', ')', trackLengthMs)

fun parseTimedWords(
    source: String,
    open: Char,
    close: Char,
    trackLengthMs: Long? = null,
): List<LyricsLine> {
    val lines = mutableListOf<LyricsLine>()

    for (raw in source.split('\n')) {
        val line = raw.trim()
        if (!line.startsWith("[")) continue
        val headerEnd = line.indexOf(']')
        if (headerEnd < 0) continue

        val header = line.substring(1, headerEnd).split(',')
        val startMs = header.getOrNull(0)?.trim()?.toLongOrNull()
            // Metadata lines look like [ti:…] or [id:…]: same brackets, no number.
            ?: continue
        val spanMs = header.getOrNull(1)?.trim()?.toLongOrNull()

        val body = line.substring(headerEnd + 1)
        val words = mutableListOf<LyricsWord>()
        val buffer = StringBuilder()
        var cursor = 0

        while (cursor < body.length) {
            val openAt = body.indexOf(open, cursor)
            if (openAt < 0) {
                buffer.append(body.substring(cursor))
                break
            }
            buffer.append(body, cursor, openAt)

            val closeAt = body.indexOf(close, openAt + 1)
            if (closeAt < 0) {
                buffer.append(body.substring(openAt))
                break
            }

            val fields = body.substring(openAt + 1, closeAt).split(',')
            val at = fields.getOrNull(0)?.trim()?.toLongOrNull()
            val length = fields.getOrNull(1)?.trim()?.toLongOrNull()

            val nextOpen = body.indexOf(open, closeAt + 1)
            val wordText = body.substring(closeAt + 1, if (nextOpen < 0) body.length else nextOpen)
            buffer.append(wordText)

            // A syllable with no offset cannot be highlighted, and a blank one is a separator
            // between two sung phrases rather than a word.
            if (at != null && wordText.trim().isNotEmpty()) {
                words.add(
                    LyricsWord(
                        startMs = startMs + at,
                        endMs = if (length != null && length > 0) startMs + at + length else null,
                        text = wordText,
                    ),
                )
            }

            cursor = if (nextOpen < 0) body.length else nextOpen
        }

        val text = buffer.toString().trim()
        if (text.isEmpty()) continue

        lines.add(
            LyricsLine(
                startMs = startMs,
                text = text,
                endMs = if (spanMs != null && spanMs > 0) startMs + spanMs else null,
                words = words,
            ),
        )
    }

    return normalizeLines(lines, trackLengthMs)
}

/** KuGou's fixed XOR key. Not a secret: it is in every client that reads KRC. */
private val KRC_CIPHER = intArrayOf(
    0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
    0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69,
)

/**
 * The `content` field of `lyrics.kugou.com/download` as text.
 *
 * base64 → drop the 4-byte header → XOR with [KRC_CIPHER] → inflate → UTF-8. Every step fails
 * often enough on real traffic to be worth naming, and the answer to all of them is null: one
 * unreadable sheet among a candidate's two is not a failed lookup.
 */
fun unpackKrc(content: String): String? {
    val packed = try {
        Base64.getDecoder().decode(content)
    } catch (error: IllegalArgumentException) {
        return null
    }
    if (packed.size <= 4) return null

    val plain = ByteArray(packed.size - 4)
    for (i in plain.indices) {
        plain[i] = (packed[i + 4].toInt() xor KRC_CIPHER[i % KRC_CIPHER.size]).toByte()
    }

    val inflater = Inflater()
    try {
        inflater.setInput(plain)
        val out = ByteArrayOutputStream(plain.size * 4)
        val chunk = ByteArray(4096)
        while (!inflater.finished()) {
            val read = try {
                inflater.inflate(chunk)
            } catch (error: DataFormatException) {
                return null
            }
            if (read == 0) {
                // Nothing more to inflate and nothing left to feed it: a truncated payload.
                if (inflater.needsInput() || inflater.needsDictionary()) return null
                continue
            }
            out.write(chunk, 0, read)
        }
        // Not `out.toString(Charsets.UTF_8)`: that overload is an Android API 33 member, so on
        // a device this app still supports it is a NoSuchMethodError, not a compile error.
        return String(out.toByteArray(), Charsets.UTF_8)
    } finally {
        inflater.end()
    }
}
