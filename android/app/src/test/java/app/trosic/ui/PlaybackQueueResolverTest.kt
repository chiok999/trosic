package app.trosic.ui

import app.trosic.core.deezer.StreamSource
import app.trosic.core.deezer.Track
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueResolverTest {
    @Test
    fun `resolves every missing queue item and keeps collection order`() = runBlocking {
        val input = listOf(track("a", playable = true), track("b"), track("c"), track("d"))
        val resolvedIds = mutableListOf<String?>()

        val result = resolvePlaybackQueueTracks(
            tracks = input,
            selectedTrackId = "c",
            isPlayable = ::isPlayable,
        ) { track ->
            resolvedIds += track.id
            track.withCredentials()
        }

        assertEquals(setOf("b", "c", "d"), resolvedIds.toSet())
        assertEquals(listOf("a", "b", "c", "d"), result.map { it.id })
        assertEquals(listOf(true, true, true, true), result.map(::isPlayable))
    }

    @Test
    fun `drops an unavailable neighbor but preserves the selected track`() = runBlocking {
        val input = listOf(track("a"), track("selected"), track("c"))

        val result = resolvePlaybackQueueTracks(
            tracks = input,
            selectedTrackId = "selected",
            isPlayable = ::isPlayable,
        ) { track ->
            if (track.id == "a") error("neighbor is unavailable")
            track.withCredentials()
        }

        assertEquals(listOf("selected", "c"), result.map { it.id })
    }

    @Test
    fun `fails the tap if the selected track cannot be resolved`() {
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                resolvePlaybackQueueTracks(
                    tracks = listOf(track("selected")),
                    selectedTrackId = "selected",
                    isPlayable = ::isPlayable,
                ) { error("selected track is unavailable") }
            }
        }
    }

    @Test
    fun `home track rows and artist popular pass their whole collections`() {
        val source = File("src/main/java/app/trosic/ui/DesignScreens.kt").readText()
        val homeTrackDispatcher = source.substringAfter("fun openHomeItem(item: HomePageItem)")
            .substringBefore("LaunchedEffect((state as? BrowseState.Detail)?.id)")
        val artistDispatcher = source.substringAfter("is BrowseState.ArtistPage -> ArtistDesignScreen(")
            .substringBefore("onAlbum = { id -> presenter.openAlbum(id) }")
        val detailDispatcher = source.substringAfter("is BrowseState.Detail -> DetailDesignScreen(")
            .substringBefore("is BrowseState.PublicGenrePage -> PublicGenreDesignScreen(")
        val trackTap = source.substringAfter("fun playTrack(track: Track")
            .substringBefore("fun setFavourite(")

        assertTrue(homeTrackDispatcher.contains("section.items.any { it === item }"))
        assertTrue(homeTrackDispatcher.contains(".items.orEmpty().mapNotNull { it.track }"))
        assertTrue(artistDispatcher.contains("current.topTracks.filter"))
        assertTrue(artistDispatcher.contains("playTrack(track,"))
        assertTrue(detailDispatcher.contains("playTrack(track, current.tracks)"))
        assertTrue(trackTap.contains("resolvePlaybackQueueTracks("))
        assertTrue(trackTap.contains("resolve = { candidate -> presenter.resolvePlaybackTrack(candidate) }"))
    }

    private fun track(id: String, playable: Boolean = false) = Track(
        id = id,
        playbackDetails = if (playable) credentials() else null,
    )

    private fun Track.withCredentials() = copy(playbackDetails = credentials())

    private fun credentials() = StreamSource(
        md5Origin = "0123456789abcdef",
        mediaVersion = "1",
        trackToken = "token",
    )

    private fun isPlayable(track: Track) = track.playbackDetails?.isComplete == true
}
