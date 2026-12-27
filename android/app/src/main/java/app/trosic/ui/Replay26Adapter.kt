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
import app.trosic.replay26.data.ReplayText
import app.trosic.replay26.data.Song
import app.trosic.replay26.data.Totals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Month as CalendarMonth
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private val replayPalette = listOf("#ff5a5f", "#08a69d", "#2f5bff", "#f5c400", "#09a85b")

/** Map Trosic's locally recorded history into the complete, fixed-timeline Replay26 film. */
internal fun replay26Data(story: ReplayYearStory, text: ReplayText = ReplayText.ENGLISH): ReplayData {
    val rankedArtists = story.summary.topArtists.take(5)
    val artists = buildList {
        rankedArtists.forEachIndexed { index, item ->
            add(Artist("artist$index", item.name, replayPalette[index % replayPalette.size], item.artworkUrl))
        }
        while (size < 5) {
            val index = size
            add(Artist("missing$index", text["artist_placeholder"], replayPalette[index % replayPalette.size], isPlaceholder = true))
        }
    }

    val rankedSongs = story.summary.topSongs.take(5)
    val songs = if (rankedSongs.isNotEmpty()) {
        rankedSongs.mapIndexed { index, item ->
            Song(item.name, item.detail.ifBlank { text["unknown_artist"] }, item.plays.coerceAtLeast(1), "song$index", item.artworkUrl)
        }
    } else {
        val groups = story.records.groupBy { it.trackId.ifBlank { it.title.trim().lowercase(Locale.ROOT) } }
            .values.sortedWith(compareByDescending<List<ReplayListen>> { it.size }.thenBy { it.firstOrNull()?.title.orEmpty() })
        groups.take(5).mapIndexed { index, listens ->
            val first = listens.first()
            Song(first.title.ifBlank { text["unknown_track"] }, first.artistNames.joinToString(", ").ifBlank { text["unknown_artist"] },
                listens.size, "song$index", listens.firstNotNullOfOrNull { it.artworkUrl })
        }.ifEmpty {
            listOf(Song(text["your_replay"], "Trosic", 1, "song0"))
        }
    }

    val genreTotal = story.records.count { it.genreId != null && it.genreId > 0 }.coerceAtLeast(1)
    val genres = story.summary.topGenres.take(5).mapIndexed { index, item ->
        Genre(item.name, (item.plays * 100.0 / genreTotal).roundToInt(), replayPalette[index % replayPalette.size])
    }
    val monthTops = story.monthTops.associateBy { it.month }
    val months = (1..12).map { month ->
        val top = monthTops[month]?.item
        Month(
            abbr = CalendarMonth.of(month).getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()).uppercase(Locale.getDefault()),
            full = CalendarMonth.of(month).getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()),
            song = top?.name ?: text["nothing_played"],
            colour = replayPalette[(month - 1) % replayPalette.size],
            artworkUrl = top?.artworkUrl,
        )
    }

    val topArtist = story.summary.topArtists.firstOrNull()
    val artistMinutes = if (topArtist == null) 0 else story.records
        .filter { record -> record.artistNames.any { it.equals(topArtist.name, ignoreCase = true) } }
        .sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } / 60L

    val zone = ZoneId.systemDefault()
    val dailyMinutes = MutableList(java.time.Year.of(story.year).length()) { 0 }
    story.dayMinutes.forEach { (date, minutes) ->
        if (date.year == story.year) dailyMinutes[date.dayOfYear - 1] = minutes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
    val monthlyMinutes = MutableList(12) { 0L }
    story.records.forEach { listen ->
        if (listen.playedAtEpochMs >= 0L) {
            val date = Instant.ofEpochMilli(listen.playedAtEpochMs).atZone(zone).toLocalDate()
            if (date.year == story.year) monthlyMinutes[date.monthValue - 1] += listen.durationSeconds.coerceAtLeast(0)
        }
    }
    val firstDate = story.records.minOfOrNull { it.playedAtEpochMs }?.takeIf { it >= 0L }
        ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val albumArtworkUrls = replayAlbumArtworkUrls(story)

    return ReplayData(
        brand = "Trosic",
        title = text.format("title_year", story.year % 100),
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
        listenerType = story.listeningPersonality ?: text["music_listener"],
        topAlbum = story.summary.topAlbums.firstOrNull()?.name ?: text["album_unavailable"],
        dailyMinutes = dailyMinutes,
        monthlyMinutes = monthlyMinutes.map { (it / 60L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() },
        albumArtworkUrls = albumArtworkUrls,
        activeDays = story.dayMinutes.size,
        dataStartLabel = firstDate?.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d", Locale.getDefault())),
        text = text,
    )
}

/** Pick the most-played real covers first, then any album/month covers available in the year. */
internal fun replayAlbumArtworkUrls(story: ReplayYearStory): List<String> {
    val trackCovers = story.records
        .groupBy { it.trackId.ifBlank { it.title.trim().lowercase(Locale.ROOT) } }
        .values
        .sortedWith(compareByDescending<List<ReplayListen>> { it.size }
            .thenBy { it.firstOrNull()?.title.orEmpty().lowercase(Locale.ROOT) })
        .mapNotNull { plays -> plays.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) } }
    val albumCovers = story.summary.topAlbums.mapNotNull { it.artworkUrl?.takeIf(String::isNotBlank) }
    val monthCovers = story.monthTops.mapNotNull { it.item.artworkUrl?.takeIf(String::isNotBlank) }
    return (trackCovers + albumCovers + monthCovers).distinct().take(12)
}

/** Build stable texture-name-to-URL mappings; month art wins in its own month, real covers fill gaps. */
internal fun replay26ArtworkSources(data: ReplayData): Map<String, String> = buildMap {
    data.artists.forEach { artist -> artist.artworkUrl?.takeIf(String::isNotBlank)?.let { put("artist_${artist.key}", it) } }
    data.songs.forEach { song -> song.artworkUrl?.takeIf(String::isNotBlank)?.let { put("cover_${song.coverKey}", it) } }
    data.months.forEachIndexed { index, month ->
        month.artworkUrl?.takeIf(String::isNotBlank)?.let { put("album_${index.toString().padStart(2, '0')}", it) }
    }
    val albumUrls = (data.albumArtworkUrls + data.months.mapNotNull { it.artworkUrl })
        .filterNotNull().filter(String::isNotBlank).distinct()
    if (albumUrls.isNotEmpty()) {
        for (index in 0 until 12) {
            val key = "album_${index.toString().padStart(2, '0')}"
            if (!containsKey(key)) put(key, albumUrls[index % albumUrls.size])
        }
    }
}

/** Fetch the real Deezer/local artwork used by the 3D texture array; absent art gets a deterministic stand-in. */
internal suspend fun loadReplay26Artwork(context: Context, data: ReplayData): Map<String, Bitmap> = withContext(Dispatchers.IO) {
    val urls = replay26ArtworkSources(data)
    val loader = SingletonImageLoader.get(context.applicationContext)
    coroutineScope {
        urls.map { (name, url) ->
            async {
                val bitmap = try {
                    withTimeoutOrNull(5_000) {
                        val request = ImageRequest.Builder(context.applicationContext).data(url)
                            .size(512, 512).allowHardware(false).build()
                        val image = (loader.execute(request) as? SuccessResult)?.image ?: return@withTimeoutOrNull null
                        image.toBitmap()
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                bitmap?.let { name to it }
            }
        }.awaitAll().filterNotNull().toMap()
    }
}
