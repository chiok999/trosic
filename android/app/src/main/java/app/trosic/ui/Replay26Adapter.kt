package app.trosic.ui

import android.content.Context
import android.graphics.Bitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import app.trosic.replay26.data.Artist
import app.trosic.replay26.data.BiggestDay
import app.trosic.replay26.data.Genre
import app.trosic.replay26.data.Month
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.data.Song
import app.trosic.replay26.data.Totals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Month as CalendarMonth
import java.util.Locale

private val replayPalette = listOf("#ff5a5f", "#08a69d", "#2f5bff", "#f5c400", "#09a85b")

/** Map Trosic's locally recorded history into the complete, fixed-timeline Replay26 film. */
internal fun replay26Data(story: ReplayYearStory): ReplayData {
    val rankedArtists = story.summary.topArtists.take(5)
    val artists = buildList {
        rankedArtists.forEachIndexed { index, item ->
            add(Artist("artist$index", item.name, replayPalette[index % replayPalette.size], item.artworkUrl))
        }
        while (size < 5) {
            val index = size
            add(Artist("missing$index", "Not enough history", replayPalette[index % replayPalette.size]))
        }
    }

    val rankedSongs = story.summary.topSongs.take(5)
    val songs = if (rankedSongs.isNotEmpty()) {
        rankedSongs.mapIndexed { index, item ->
            Song(item.name, item.detail.ifBlank { "Unknown artist" }, item.plays.coerceAtLeast(1), "song$index", item.artworkUrl)
        }
    } else {
        val groups = story.records.groupBy { it.trackId.ifBlank { it.title.trim().lowercase(Locale.ROOT) } }
            .values.sortedWith(compareByDescending<List<ReplayListen>> { it.size }.thenBy { it.firstOrNull()?.title.orEmpty() })
        groups.take(5).mapIndexed { index, listens ->
            val first = listens.first()
            Song(first.title.ifBlank { "Unknown track" }, first.artistNames.joinToString(", ").ifBlank { "Unknown artist" },
                listens.size, "song$index", listens.firstNotNullOfOrNull { it.artworkUrl })
        }.ifEmpty {
            listOf(Song("Your Replay", "Trosic", 1, "song0"))
        }
    }

    val genreTotal = story.summary.topGenres.sumOf { it.plays }.coerceAtLeast(1)
    val genres = story.summary.topGenres.take(5).mapIndexed { index, item ->
        Genre(item.name, (item.plays * 100.0 / genreTotal).toInt(), replayPalette[index % replayPalette.size])
    }
    val monthTops = story.monthTops.associateBy { it.month }
    val months = (1..12).map { month ->
        val top = monthTops[month]?.item
        Month(
            abbr = CalendarMonth.of(month).getDisplayName(java.time.format.TextStyle.SHORT, Locale.US).uppercase(Locale.US),
            full = CalendarMonth.of(month).getDisplayName(java.time.format.TextStyle.FULL, Locale.US),
            song = top?.name ?: "No repeat data",
            colour = replayPalette[(month - 1) % replayPalette.size],
        )
    }

    val topArtist = story.summary.topArtists.firstOrNull()
    val artistMinutes = if (topArtist == null) 0 else story.records
        .filter { record -> record.artistNames.any { it.equals(topArtist.name, ignoreCase = true) } }
        .sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } / 60L

    return ReplayData(
        brand = "Trosic",
        title = "Replay ${story.year % 100}",
        year = story.year,
        minutes = story.summary.minutesListened.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        biggestDay = story.busiestDay?.let { BiggestDay(it.monthValue, it.dayOfMonth) } ?: BiggestDay(1, 1),
        biggestDayMinutes = story.busiestDayMinutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        peakHour = story.peakHour ?: 12,
        hours = story.hourPlays,
        genres = genres,
        artists = artists,
        songs = songs,
        months = months,
        totals = Totals(story.summary.songs, story.albums, story.summary.artists),
        topArtistMinutes = artistMinutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        listenerType = story.listeningPersonality ?: "Music listener",
        topAlbum = story.summary.topAlbums.firstOrNull()?.name ?: "Album data unavailable",
        callToAction = "Keep listening with Trosic",
    )
}

/** Fetch the real Deezer/local artwork used by the 3D texture array; absent art gets a deterministic stand-in. */
internal suspend fun loadReplay26Artwork(context: Context, data: ReplayData): Map<String, Bitmap> = withContext(Dispatchers.IO) {
    val urls = buildMap {
        data.artists.forEach { artist -> artist.artworkUrl?.takeIf(String::isNotBlank)?.let { put("artist_${artist.key}", it) } }
        data.songs.forEach { song -> song.artworkUrl?.takeIf(String::isNotBlank)?.let { put("cover_${song.coverKey}", it) } }
    }
    val loader = SingletonImageLoader.get(context.applicationContext)
    urls.mapNotNull { (name, url) ->
        try {
            val request = ImageRequest.Builder(context.applicationContext).data(url).size(512, 512).allowHardware(false).build()
            val image = (loader.execute(request) as? SuccessResult)?.image ?: return@mapNotNull null
            name to image.toBitmap()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }.toMap()
}
