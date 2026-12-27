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
        context.filesDir.listFiles { file -> file.name.startsWith("trosic-replays-") && file.name.endsWith(".jsonl") }
            ?.forEach(File::delete)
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
        val scope = "deezer:account-a:owner"
        store.recordReplayListen(scope, listen)
        store.recordReplayListen(scope, listen.copy(playedAtEpochMs = timestamp + 86_400_000L))

        val reloaded = TrosicPreviewStore(context)
        assertEquals(2, reloaded.readReplayHistory(scope).size)
        assertEquals(listOf("Aster", "Nova"), reloaded.readReplayHistory(scope).first().artistNames)
        assertEquals(132, reloaded.readReplayHistory(scope).first().genreId)
        assertEquals(203, reloaded.readReplayHistory(scope).first().durationSeconds)
        assertEquals("recent-1", reloaded.readHistory().single().id)

        reloaded.clearReplayHistory(scope)
        assertEquals(emptyList<ReplayListen>(), reloaded.readReplayHistory(scope))
        assertEquals("recent-1", reloaded.readHistory().single().id)
    }

    @Test
    fun replayHistoryIsSeparatedByAccountAndFamilyProfileAndResetIsScoped() {
        val store = TrosicPreviewStore(context)
        val base = ReplayListen(
            trackId = "track-a", title = "Song", artistNames = listOf("Artist"),
            albumId = null, albumTitle = null, genreId = null, artworkUrl = null,
            durationSeconds = 120, playedAtEpochMs = 1_750_000_000_000L,
        )
        val owner = "deezer:account-a:owner"
        val profile = "deezer:account-a:profile-7"
        val otherAccount = "deezer:account-b:owner"
        store.recordReplayListen(owner, base)
        store.recordReplayListen(profile, base.copy(trackId = "track-profile"))
        store.recordReplayListen(otherAccount, base.copy(trackId = "track-b"))

        assertEquals(listOf("track-a"), store.readReplayHistory(owner).map { it.trackId })
        assertEquals(listOf("track-profile"), store.readReplayHistory(profile).map { it.trackId })
        assertEquals(listOf("track-b"), store.readReplayHistory(otherAccount).map { it.trackId })

        store.clearReplayHistory(owner)
        assertEquals(emptyList<ReplayListen>(), store.readReplayHistory(owner))
        assertEquals(listOf("track-profile"), store.readReplayHistory(profile).map { it.trackId })
        assertEquals(listOf("track-b"), store.readReplayHistory(otherAccount).map { it.trackId })
    }

    @Test
    fun versionTwoCheckpointsUpsertTheSamePlaybackSession() {
        val store = TrosicPreviewStore(context)
        val scope = "deezer:checkpoint:owner"
        val base = ReplayListen(
            trackId = "track-42", title = "Song", artistNames = listOf("Artist"),
            albumId = "album", albumTitle = "Record", genreId = 132, artworkUrl = null,
            durationSeconds = 30, playedAtEpochMs = 1_750_000_000_000L,
            sessionId = "session-1", schemaVersion = 2, replayScope = scope,
        )
        store.recordReplayListen(scope, base)
        store.recordReplayListen(scope, base.copy(durationSeconds = 45))
        val result = store.readReplayHistory(scope)
        assertEquals(1, result.size)
        assertEquals(45, result.single().durationSeconds)
        assertEquals(2, result.single().schemaVersion)
        assertEquals("session-1", result.single().sessionId)
    }

    @Test
    fun localDeviceHistoryDoesNotLeakIntoDeezerAccountHistory() {
        val store = TrosicPreviewStore(context)
        val local = ReplayListen(
            trackId = "content://media/external/audio/media/7", title = "Local song",
            artistNames = listOf("Local artist"), albumId = null, albumTitle = null, genreId = null,
            artworkUrl = null, durationSeconds = 120, playedAtEpochMs = 1_750_000_000_000L,
        )
        val account = "deezer:account-a:owner"
        store.recordReplayListen("local-device", local)
        store.recordReplayListen(account, local.copy(trackId = "42"))

        assertEquals(listOf(local.trackId), store.readReplayHistory("local-device").map { it.trackId })
        assertEquals(listOf("42"), store.readReplayHistory(account).map { it.trackId })
    }

    @Test
    fun unscopedLegacyHistoryIsNotAssignedToAnyAccount() {
        val legacy = File(context.filesDir, "trosic-replays.jsonl")
        val oldRecord = "{\"trackId\":\"legacy\",\"title\":\"Old play\",\"playedAt\":1}\n"
        legacy.writeText(oldRecord)

        val history = TrosicPreviewStore(context).readReplayHistory("deezer:account-a:owner")

        assertEquals(emptyList<ReplayListen>(), history)
        assertEquals(oldRecord, legacy.readText())
    }

    private fun replayFile(scope: String): File {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        return File(context.filesDir, "trosic-replays-$digest.jsonl")
    }

    @Test
    fun historyCacheDoesNotResurrectADeletedFileOrHideExternalReplacement() {
        val scope = "deezer:cache-refresh:owner"
        val store = TrosicPreviewStore(context)
        val initial = ReplayListen(
            trackId = "before", title = "Before", artistNames = listOf("Artist"),
            albumId = null, albumTitle = null, genreId = null, artworkUrl = null,
            durationSeconds = 45, playedAtEpochMs = 1_750_000_000_000L,
        )
        store.recordReplayListen(scope, initial)
        assertEquals(listOf("before"), store.readReplayHistory(scope).map { it.trackId })

        val file = replayFile(scope)
        file.delete()
        assertEquals(emptyList<ReplayListen>(), store.readReplayHistory(scope))
        file.writeText("{\"trackId\":\"after\",\"title\":\"After\",\"playedAt\":1750000000000}\n")
        assertEquals(listOf("after"), store.readReplayHistory(scope).map { it.trackId })
    }

    @Test
    fun malformedReplayEntriesAreIgnoredInsteadOfBecomingStats() {
        val scope = "deezer:malformed:owner"
        replayFile(scope).writeText(
            "{\"trackId\":\"\",\"playedAt\":1}\n" +
                "{\"trackId\":\"ok\",\"title\":\"Song\",\"playedAt\":2}\n",
        )

        val records = TrosicPreviewStore(context).readReplayHistory(scope)
        assertEquals(1, records.size)
        assertNull(records.single().albumTitle)
        assertEquals("Song", records.single().title)
    }
}
