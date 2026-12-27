package app.trosic.ui

import app.trosic.replay26.engine.Mesh
import app.trosic.replay26.engine.SceneContext
import app.trosic.replay26.scenes.Timeline
import app.trosic.replay26.ReplayCues
import app.trosic.replay26.player.hapticCues
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Replay26AdapterTest {
    private fun record(id: String, day: String, artist: String, album: String, genre: Int?, artworkUrl: String? = null) = ReplayListen(
        trackId = id,
        title = "Track $id",
        artistNames = listOf(artist),
        albumId = album,
        albumTitle = album,
        genreId = genre,
        artworkUrl = artworkUrl,
        durationSeconds = 600,
        playedAtEpochMs = LocalDate.parse(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
    )

    @Test
    fun `adapts real year data without inventing missing ranks`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story)

        assertEquals(2026, data.year)
        assertEquals(300, data.minutes)
        assertEquals("Track song-a", data.songs.first().title)
        assertEquals(2, data.genres.size)
        assertTrue(Timeline.wipeCues(data).any { it.cut == ReplayCues.GENRES })
        assertEquals(5, data.artists.size) // the 3 actual artists plus explicit “not enough history” slots
        assertEquals(2, data.artists.count { it.name == "Not enough history" })
        assertEquals(12, data.months.size)
        assertEquals(24, data.hours.size)
        assertEquals(3, data.totals.artists)
        assertEquals(60, data.dailyMinutes[LocalDate.of(2026, 1, 5).dayOfYear - 1])
        assertEquals(0, data.dailyMinutes[LocalDate.of(2026, 1, 8).dayOfYear - 1])
        assertEquals(0, data.dailyMinutes.last()) // the future December 31 record is excluded
        assertEquals(280, data.monthlyMinutes[0])
        assertEquals(10, data.monthlyMinutes[1])
        assertEquals(10, data.monthlyMinutes[2])
        assertEquals(100, data.genres.sumOf { it.percent })
        assertTrue(data.months.drop(3).all { it.song == "Nothing played" })
    }

    @Test
    fun `uses the next available real cover when the five most played songs have no art`() {
        val topSongs = listOf("a", "b", "c", "d", "e")
        val coverUrl = "https://art.example/less-played-track.jpg"
        val history = (0 until 5).flatMap { round ->
            (topSongs + "z").mapIndexed { index, id ->
                val date = LocalDate.of(2026, 1, 1).plusDays(((round + index) % 7).toLong()).toString()
                record(
                    id = id,
                    day = date,
                    artist = "Artist",
                    album = if (id == "z") "" else "Shared album",
                    genre = 132,
                    artworkUrl = coverUrl.takeIf { id == "z" && round == 0 },
                )
            }
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story)

        assertTrue(data.songs.take(5).all { it.artworkUrl == null })
        assertEquals(listOf(coverUrl), data.albumArtworkUrls)
        val sources = replay26ArtworkSources(data)
        for (index in 0 until 12) {
            assertEquals(coverUrl, sources["album_${index.toString().padStart(2, '0')}"])
        }
    }

    @Test
    fun `month-specific art keeps its slot while real covers fill the other album slots`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story).copy(
            albumArtworkUrls = listOf("https://art.example/fallback.jpg"),
            months = replay26Data(story).months.mapIndexed { index, month ->
                if (index == 2) month.copy(artworkUrl = "https://art.example/march.jpg") else month
            },
        )
        val sources = replay26ArtworkSources(data)

        assertEquals("https://art.example/march.jpg", sources["album_02"])
        assertEquals("https://art.example/fallback.jpg", sources["album_00"])
        assertEquals("https://art.example/march.jpg", sources["album_11"])
    }

    @Test
    fun `genre chapter and its cues are omitted when no genre data exists`() {
        val history = listOf(record("song-a", "2026-01-05", "Artist A", "Album A", null))
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story)
        val scenes = Timeline.scenes(data)

        assertEquals(11, scenes.size)
        assertTrue(scenes.none { it.id == "05_genres" })
        assertEquals("04_peak_hour", scenes[3].id)
        val genreCueTimes = listOf(
            app.trosic.replay26.ReplayCues.GENRE_HEADLINE,
            app.trosic.replay26.ReplayCues.GENRE_BUBBLE_FIRST,
            app.trosic.replay26.ReplayCues.GENRE_BUBBLE_SECOND,
            app.trosic.replay26.ReplayCues.GENRE_BUBBLE_THIRD,
            app.trosic.replay26.ReplayCues.GENRE_BUBBLE_FOURTH,
            app.trosic.replay26.ReplayCues.GENRE_BUBBLE_FIFTH,
        )
        assertTrue(hapticCues(data).none { cue -> genreCueTimes.any { it == cue.time } })
        assertFalse(Timeline.wipeCues(data).any { it.cut == app.trosic.replay26.ReplayCues.GENRES })
        assertTrue(Timeline.frame(26.0, SceneContext(data)).tiles.isNotEmpty())
    }

    @Test
    fun `peak hour holds its pose instead of exiting to a blank screen when genres are omitted`() {
        val history = listOf(record("song-a", "2026-01-05", "Artist A", "Album A", null))
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val data = replay26Data(story)
        assertTrue(data.genres.isEmpty())

        // 28s is inside the omitted genre chapter's window (25.75-31.95), where the
        // peak-hour scene is still on screen. Its bars must still be standing (the
        // peak hour's bar is over 3 units tall when held), not exited to floor slivers.
        val frame = Timeline.frame(28.0, SceneContext(data))
        assertTrue(frame.tiles.any { it.mesh != Mesh.FLOOR && it.s.y > .5 })
    }

    @Test
    fun `wipe cue sheet matches every animated cut except the two punch-only cuts`() {
        val cutStarts = Timeline.SCENES.drop(1).filter { it.cut }.map { it.start }
            .filterNot { it == app.trosic.replay26.ReplayCues.MINUTES || it == app.trosic.replay26.ReplayCues.LIBRARY }

        assertEquals(cutStarts, Timeline.WIPES.map { it.cut })
    }

    @Test
    fun `all twelve 3d scenes build from the adapted Trosic history`() {
        val history = listOf(
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-a", "2026-01-05", "Artist A", "Album A", 132),
            record("song-b", "2026-02-06", "Artist B", "Album B", 152),
            record("song-c", "2026-03-07", "Artist C", "Album C", 132),
        ) + (0 until 26).map { index ->
            record("extra-$index", "2026-01-${(index % 7 + 1).toString().padStart(2, '0')}", "Artist A", "Album A", 132)
        }
        val story = requireNotNull(replayYearStory(history, 2026, LocalDate.of(2026, 12, 17), ZoneOffset.UTC))
        val context = SceneContext(replay26Data(story))

        val frames = (Timeline.SCENES.map { it.start } + 71.0).map { Timeline.frame(it, context) }
        assertEquals(13, frames.size)
        assertTrue(frames.all { frame -> frame.tiles.all { it.p.x.isFinite() && it.s.x.isFinite() && it.r.y.isFinite() } })
        assertFalse(context.data.songs.isEmpty())
    }
}
