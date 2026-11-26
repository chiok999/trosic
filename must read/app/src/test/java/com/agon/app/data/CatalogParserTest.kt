package com.agon.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CatalogParserTest {
    private fun row(id: String = "fJ9rUzIMcZQ", extra: String = "", title: String = "A real track") = """
        {"musicResponsiveListItemRenderer":{
            "playlistItemData":{"videoId":"$id"},
            "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[
                    {"text":"First artist","navigationEndpoint":{"browseEndpoint":{"browseId":"UCfirst"}}},
                    {"text":" & "},
                    {"text":"Second artist","navigationEndpoint":{"browseEndpoint":{"browseId":"UCsecond"}}},
                    {"text":" • "},
                    {"text":"An album","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREalbum"}}},
                    {"text":" • "},{"text":"5:55"}
                ]}}}
            ],
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.test/small.jpg"},{"url":"https://example.test/large.jpg"}]}}}
            $extra
        }}
    """.trimIndent()
    @Test fun `keeps collaborative artists and excludes album`() {
        val track = parseTracks(Json.parseToJsonElement(row())).single()
        assertEquals("First artist, Second artist", track.artist)
        assertEquals("5:55", track.duration)
        assertEquals("A real track", track.title)
        assertEquals("https://example.test/large.jpg", track.artwork)
    }
    @Test fun `deduplicates nested shelves by video identity`() {
        val payload = """{"shelves":[${row()}, {"nested":${row()}}]}"""
        assertEquals(1, parseTracks(Json.parseToJsonElement(payload)).size)
    }
    @Test fun `malformed rows do not remove good rows`() {
        val payload = """[{}, {"musicResponsiveListItemRenderer":{"flexColumns":[]}}, ${row()}]"""
        assertEquals(1, parseTracks(Json.parseToJsonElement(payload)).size)
    }
    @Test fun `artist browse rows and invalid IDs are excluded`() {
        assertTrue(parseTracks(Json.parseToJsonElement(row(id = "invalid!"))).isEmpty())
        assertTrue(parseTracks(Json.parseToJsonElement("""{"musicResponsiveListItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"UCtest"}}}}""")).isEmpty())
    }
    @Test fun `blank titles are excluded`() {
        assertTrue(parseTracks(Json.parseToJsonElement(row(title = ""))).isEmpty())
    }
    @Test fun `empty response is an empty catalogue not invented tracks`() {
        assertTrue(parseTracks(Json.parseToJsonElement("{}" )).isEmpty())
    }
    @Test fun `live recorded anonymous response returns real music rows`() {
        val source = javaClass.classLoader!!.getResourceAsStream("anonymous_search.json")!!.bufferedReader().use { it.readText() }
        val tracks = parseTracks(Json.parseToJsonElement(source))
        assertTrue("Captured anonymous search should contain songs", tracks.isNotEmpty())
        assertTrue(tracks.all { it.title.isNotBlank() && it.id.length == 11 })
        assertTrue(tracks.any { it.artist.contains("Khruangbin", ignoreCase = true) })
        assertEquals(tracks.size, tracks.map { it.id }.toSet().size)
    }
    @Test fun `limits result size to a bounded list`() {
        val rows = (1..40).joinToString(",") { row(id = it.toString().padStart(11, 'a')) }
        assertEquals(24, parseTracks(Json.parseToJsonElement("[$rows]")).size)
    }
}
