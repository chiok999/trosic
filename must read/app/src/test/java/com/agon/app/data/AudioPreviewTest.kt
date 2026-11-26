package com.agon.app.data

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AudioPreviewTest {
    private val track = Track("fJ9rUzIMcZQ", "Bohemian Rhapsody", "Queen")
    private fun result(title: String = "Bohemian Rhapsody", artist: String = "Queen", url: String = "https://audio-ssl.itunes.apple.com/preview.m4a") = buildJsonObject {
        put("results", buildJsonArray { add(buildJsonObject { put("trackName", title); put("artistName", artist); put("previewUrl", url); put("trackViewUrl", "https://music.apple.com/us/album/test") }) })
    }
    @Test fun `matches the selected recording and keeps provider metadata`() {
        val preview = findAudioPreview(result(), track)!!
        assertEquals("Queen", preview.artist)
        assertEquals("Bohemian Rhapsody", preview.title)
        assertTrue(preview.url.startsWith("https://audio-ssl.itunes.apple.com/"))
    }
    @Test fun `does not play another song or a tribute artist`() {
        assertNull(findAudioPreview(result(title = "Another Song"), track))
        assertNull(findAudioPreview(result(artist = "Queen Tribute"), track))
    }
    @Test fun `does not substitute live or remixed recordings`() {
        assertNull(findAudioPreview(result(title = "Bohemian Rhapsody (Live Aid)"), track))
        assertNull(findAudioPreview(result(title = "Bohemian Rhapsody (Remix)"), track))
    }
    @Test fun `rejects insecure or untrusted preview sources`() {
        listOf("http://audio-ssl.itunes.apple.com/clip", "https://audio-ssl.itunes.apple.com.evil.test/clip", "https://evil.test/clip", "file:///tmp/audio", "https://user@audio-ssl.itunes.apple.com/clip").forEach { assertNull(findAudioPreview(result(url = it), track)) }
    }
    @Test fun `removes only official video annotations for matching`() {
        assertNotNull(findAudioPreview(result(), track.copy(title = "Bohemian Rhapsody (Official Video)")))
    }
    @Test fun `missing metadata is unavailable not a fabricated stream`() {
        assertNull(findAudioPreview(Json.parseToJsonElement("{}"), track))
        assertNull(findAudioPreview(result(artist = ""), track.copy(artist = "")))
    }
    @Test fun `recorded live provider response contains a matching playable URL`() {
        val raw = javaClass.classLoader!!.getResourceAsStream("preview_search.json")!!.bufferedReader().use { it.readText() }
        val preview = findAudioPreview(Json.parseToJsonElement(raw), track)
        assertNotNull(preview)
        assertEquals("Bohemian Rhapsody", preview!!.title)
        assertEquals("Queen", preview.artist)
    }
}
