package app.trosic.ui

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ReplayHistoryStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun clearPreferences() {
        context.getSharedPreferences("trosic.prototype", 0).edit().clear().commit()
        File(context.filesDir, "trosic-replays.jsonl").delete()
    }

    @Test
    fun replayEventsPersistRepeatPlaysAndResetWithoutErasingRecentHistory() {
        val store = TrosicPreviewStore(context)
        val timestamp = Instant.parse("2025-06-11T10:15:30Z").toEpochMilli()
        val listen = ReplayListen(
            trackId = "track-7",
            title = "Morning Light",
            artistNames = listOf("Aster", "Nova"),
            albumId = "album-2",
            albumTitle = "First Album",
            genreId = 132,
            artworkUrl = "https://example.test/cover.jpg",
            durationSeconds = 203,
            playedAtEpochMs = timestamp,
        )

        store.remember(RecentListen("recent-1", "Recent", "Aster", null, 100))
        store.recordReplayListen(listen)
        store.recordReplayListen(listen.copy(playedAtEpochMs = timestamp + 86_400_000L))

        val reloaded = TrosicPreviewStore(context)
        assertEquals(2, reloaded.readReplayHistory().size)
        assertEquals(listOf("Aster", "Nova"), reloaded.readReplayHistory().first().artistNames)
        assertEquals(132, reloaded.readReplayHistory().first().genreId)
        assertEquals(203, reloaded.readReplayHistory().first().durationSeconds)
        assertEquals("recent-1", reloaded.readHistory().single().id)

        reloaded.clearReplayHistory()
        assertEquals(emptyList<ReplayListen>(), reloaded.readReplayHistory())
        assertEquals("recent-1", reloaded.readHistory().single().id)
    }

    @Test
    fun malformedReplayEntriesAreIgnoredInsteadOfBecomingStats() {
        File(context.filesDir, "trosic-replays.jsonl").writeText(
            "{\"trackId\":\"\",\"playedAt\":1}\n" +
                "{\"trackId\":\"ok\",\"title\":\"Song\",\"playedAt\":2}\n",
        )

        val records = TrosicPreviewStore(context).readReplayHistory()
        assertEquals(1, records.size)
        assertNull(records.single().albumTitle)
        assertEquals("Song", records.single().title)
    }
}
