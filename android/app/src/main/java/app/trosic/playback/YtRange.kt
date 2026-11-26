package app.trosic.playback

import app.trosic.youtube.YtMediaRequest

/**
 * The ranged-read arithmetic, kept separate from Android so it can be tested on the JVM.
 *
 * This is four lines of arithmetic guarding two failure modes that are both silent:
 *
 * - **Off by one too long** → the CDN answers 416, the open fails, and playback dies on a
 *   perfectly good URL.
 * - **Off by one too short** → the read ends one byte early, the player re-opens at the wrong
 *   position, and the track skips or clicks.
 *
 * Neither throws where a test would notice. Both are decidable without a device, so they are
 * decided here.
 */
object YtRange {

    /**
     * The number of bytes to ask for starting at [position], or `null` to read unbounded.
     *
     * `null` is the normal case for a progressive stream: the extractor did not ask for
     * bounded ranges and there is nothing to enforce.
     */
    fun wantedLength(media: YtMediaRequest, position: Long): Long? {
        if (!media.shouldReadInChunks) return null
        val total = media.contentLengthBytes ?: return null
        if (total <= 0L) return null
        if (position >= total) return null
        val chunk = media.chunkSizeBytes()
        val remaining = total - position
        // The final chunk is whatever is left, not a full chunk: asking for more than the file
        // holds is a 416.
        return chunk.coerceAtMost(remaining)
    }

    /** The last byte index a request for [length] bytes at [position] covers. */
    fun endByte(position: Long, length: Long): Long = position + length - 1
}
