package app.trosic.downloads

import app.trosic.core.lyrics.LyricsLine
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadPathsTest {

    @Test
    fun `blank segments fall back instead of naming empty folders`() {
        assertEquals("Unknown artist", DownloadPaths.sanitizeSegment(null, "Unknown artist"))
        assertEquals("Unknown album", DownloadPaths.sanitizeSegment("   ", "Unknown album"))
        assertEquals("Unknown title", DownloadPaths.sanitizeSegment("...", "Unknown title"))
        assertEquals(
            "Music/Trosic/Unknown artist/Unknown album",
            DownloadPaths.musicRelativePath(null, null),
        )
    }

    @Test
    fun `path separators and filesystem-hostile characters are flattened`() {
        assertEquals(
            "AC DC Back in Black",
            DownloadPaths.sanitizeSegment("AC/DC: Back*In?Black", "Unknown"),
        )
        assertEquals(
            "Music/Trosic/Crosby Stills/Deja Vu",
            DownloadPaths.musicRelativePath("Crosby/Stills", "Deja Vu"),
        )
    }

    @Test
    fun `whitespace collapses and dotted edges trim`() {
        assertEquals(
            "Pink Floyd",
            DownloadPaths.sanitizeSegment("  Pink   Floyd  ", "Unknown"),
        )
        assertEquals("Wait", DownloadPaths.sanitizeSegment("..Wait..", "Unknown"))
    }

    @Test
    fun `very long segments are capped`() {
        val cleaned = DownloadPaths.sanitizeSegment("a".repeat(300), "Unknown")

        assertEquals(120, cleaned.length)
    }

    @Test
    fun `the served format wins over the requested quality for the extension`() {
        assertEquals("flac", DownloadPaths.audioExtension("FLAC", 3))
        assertEquals("mp3", DownloadPaths.audioExtension("MP3_320", 9))
        assertEquals("mp3", DownloadPaths.audioExtension("MP3_128", 1))
    }

    @Test
    fun `an unsaid format falls back to the requested quality`() {
        assertEquals("flac", DownloadPaths.audioExtension(null, 9))
        assertEquals("mp3", DownloadPaths.audioExtension(null, 3))
        assertEquals("mp3", DownloadPaths.audioExtension("", 1))
    }

    @Test
    fun `mime types follow the extension players expect`() {
        assertEquals("audio/flac", DownloadPaths.mimeForExtension("flac"))
        assertEquals("audio/mpeg", DownloadPaths.mimeForExtension("mp3"))
        assertEquals("audio/mpeg", DownloadPaths.mimeForExtension("MP3"))
    }

    @Test
    fun `file names share one sanitised stem for audio and lyrics`() {
        assertEquals("Hello World.mp3", DownloadPaths.audioFileName("Hello/World", "mp3"))
        assertEquals("Hello World.lrc", DownloadPaths.lrcFileName("Hello/World"))
        assertEquals("Unknown title.mp3", DownloadPaths.audioFileName(null, "mp3"))
    }

    @Test
    fun `lrc rendering stamps total minutes and centiseconds`() {
        val lrc = DownloadPaths.renderLrc(
            lines = listOf(
                LyricsLine(startMs = 0, text = "First"),
                LyricsLine(startMs = 1_234, text = "Second"),
                LyricsLine(startMs = 65_000, text = "After a minute"),
                LyricsLine(startMs = 3_661_500, text = "Past the hour"),
            ),
            title = "Song",
            artist = "Singer",
            album = "Record",
        )

        assertEquals(
            "[ti:Song]\n" +
                "[ar:Singer]\n" +
                "[al:Record]\n" +
                "[by:Trosic]\n" +
                "[00:00.00]First\n" +
                "[00:01.23]Second\n" +
                "[01:05.00]After a minute\n" +
                "[61:01.50]Past the hour\n",
            lrc,
        )
    }

    @Test
    fun `lrc rendering flattens embedded newlines and clamps negative starts`() {
        val lrc = DownloadPaths.renderLrc(
            lines = listOf(LyricsLine(startMs = -5, text = "one\ntwo")),
            title = null,
            artist = null,
            album = null,
        )

        assertEquals("[by:Trosic]\n[00:00.00]one two\n", lrc)
    }
}
