package app.trosic.core.lyrics

/** Parses NetEase YRC rows whose word times are relative to each line's start stamp. */
fun parseYrc(source: String, trackLengthMs: Long? = null): List<LyricsLine> {
    val lines = mutableListOf<LyricsLine>()

    for (raw in source.lineSequence()) {
        val line = raw.trim()
        if (!line.startsWith("[")) continue
        val headerEnd = line.indexOf(']')
        if (headerEnd < 0) continue

        val header = line.substring(1, headerEnd).split(',')
        val startMs = header.getOrNull(0)?.trim()?.toLongOrNull() ?: continue
        val spanMs = header.getOrNull(1)?.trim()?.toLongOrNull()
        val body = line.substring(headerEnd + 1)
        val words = mutableListOf<LyricsWord>()
        val text = StringBuilder()
        var cursor = 0

        while (cursor < body.length) {
            val openAt = body.indexOf('(', cursor)
            if (openAt < 0) {
                text.append(body.substring(cursor))
                break
            }
            text.append(body, cursor, openAt)

            val closeAt = body.indexOf(')', openAt + 1)
            if (closeAt < 0) {
                text.append(body.substring(openAt))
                break
            }

            val fields = body.substring(openAt + 1, closeAt).split(',')
            val offset = fields.getOrNull(0)?.trim()?.toLongOrNull()
            val length = fields.getOrNull(1)?.trim()?.toLongOrNull()
            val nextOpen = body.indexOf('(', closeAt + 1)
            val spoken = body.substring(closeAt + 1, if (nextOpen < 0) body.length else nextOpen)
            text.append(spoken)

            if (offset != null && spoken.trim().isNotEmpty()) {
                words += LyricsWord(
                    startMs = startMs + offset,
                    endMs = length?.takeIf { it > 0 }?.let { startMs + offset + it },
                    text = spoken,
                )
            }
            cursor = if (nextOpen < 0) body.length else nextOpen
        }

        val lineText = text.toString().trim()
        if (lineText.isEmpty()) continue
        lines += LyricsLine(
            startMs = startMs,
            text = lineText,
            endMs = spanMs?.takeIf { it > 0 }?.let { startMs + it },
            words = words,
        )
    }

    return normalizeLines(lines, trackLengthMs)
}
