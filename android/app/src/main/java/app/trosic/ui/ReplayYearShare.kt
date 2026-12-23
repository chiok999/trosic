package app.trosic.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

internal suspend fun shareReplayCard(
    context: Context,
    story: ReplayYearStory,
    slide: ReplayYearSlide,
) {
    val text = replayCardShareText(story, slide)
    val image = withContext(Dispatchers.IO) {
        val artwork = loadReplayShareArtwork(context, replayShareArtworkUrl(story, slide))
        val bitmap = replayCardBitmap(story, slide, artwork)
        val directory = File(context.cacheDir, "replay-share").apply { mkdirs() }
        directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        val file = File(directory, "replay-${story.year}-${slide.name.lowercase(Locale.ROOT)}-${System.currentTimeMillis()}.png")
        try {
            FileOutputStream(file).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not encode Replay card" }
            }
        } finally {
            bitmap.recycle()
        }
        file
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", image)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, "$text\n\nTrosic Replay ’${(story.year % 100).toString().padStart(2, '0')}")
        clipData = android.content.ClipData.newUri(context.contentResolver, "Trosic Replay", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share your Replay"))
}

private suspend fun loadReplayShareArtwork(context: Context, url: String?): Bitmap? {
    if (url.isNullOrBlank()) return null
    return try {
        val request = ImageRequest.Builder(context).data(url).size(640, 640).allowHardware(false).build()
        (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

private fun replayShareArtworkUrl(story: ReplayYearStory, slide: ReplayYearSlide): String? = when (slide) {
    ReplayYearSlide.OPENER, ReplayYearSlide.MINUTES, ReplayYearSlide.DISCOVERY ->
        story.summary.topSongs.firstOrNull()?.artworkUrl ?: story.summary.topAlbums.firstOrNull()?.artworkUrl
    ReplayYearSlide.BUSIEST_DAY -> story.busiestDaySong?.artworkUrl
    ReplayYearSlide.TOP_ARTIST, ReplayYearSlide.TOP_ARTISTS -> story.summary.topArtists.firstOrNull()?.artworkUrl
    ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> story.summary.topSongs.firstOrNull()?.artworkUrl
    ReplayYearSlide.TOP_ALBUMS -> story.summary.topAlbums.firstOrNull()?.artworkUrl
    ReplayYearSlide.MONTHS -> story.monthTops.firstOrNull()?.item?.artworkUrl
    ReplayYearSlide.LISTENING_HOURS, ReplayYearSlide.TOP_GENRE -> null
    ReplayYearSlide.SUMMARY -> story.summary.topArtists.firstOrNull()?.artworkUrl
        ?: story.summary.topSongs.firstOrNull()?.artworkUrl
}

private fun replayCardShareText(story: ReplayYearStory, slide: ReplayYearSlide): String {
    val summary = story.summary
    return when (slide) {
        ReplayYearSlide.OPENER -> "My ${story.year} music story on Trosic."
        ReplayYearSlide.MINUTES -> "I listened to ${summary.minutesListened} minutes of music and played ${summary.plays} times in ${story.year}."
        ReplayYearSlide.BUSIEST_DAY -> "My biggest music day in ${story.year} was ${story.busiestDay?.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))}: ${story.busiestDayMinutes} minutes."
        ReplayYearSlide.LISTENING_HOURS -> "I'm a ${story.listeningPersonality ?: "music listener"} — my peak listening hour was ${story.peakHour?.let(::formatReplayHour) ?: "unknown"}."
        ReplayYearSlide.TOP_GENRE -> "My top genres in ${story.year}: ${summary.topGenres.take(3).joinToString { it.name }}."
        ReplayYearSlide.TOP_ARTIST -> "My top artist in ${story.year} was ${summary.topArtists.firstOrNull()?.name ?: "my soundtrack"}."
        ReplayYearSlide.TOP_ARTISTS -> "My top artists in ${story.year}: ${summary.topArtists.take(5).joinToString { it.name }}."
        ReplayYearSlide.SONG_OF_YEAR -> "My song of the year was ${summary.topSongs.firstOrNull()?.name ?: "a favorite"}."
        ReplayYearSlide.TOP_SONGS -> "My most-played songs in ${story.year}: ${summary.topSongs.take(5).joinToString { it.name }}."
        ReplayYearSlide.TOP_ALBUMS -> "My most-played albums in ${story.year}: ${summary.topAlbums.take(5).joinToString { it.name }}."
        ReplayYearSlide.MONTHS -> "My ${story.year} month-by-month soundtrack is waiting in Trosic Replay."
        ReplayYearSlide.DISCOVERY -> "In ${story.year}, I explored ${buildList { if (summary.songs > 0) add("${summary.songs} songs"); if (summary.artists > 0) add("${summary.artists} artists"); if (story.albums > 0) add("${story.albums} albums") }.joinToString(", ")}."
        ReplayYearSlide.SUMMARY -> "My ${story.year} Replay: ${summary.minutesListened} minutes, ${summary.plays} plays, top artist ${summary.topArtists.firstOrNull()?.name ?: "my soundtrack"}."
    }
}

private fun replayCardBitmap(story: ReplayYearStory, slide: ReplayYearSlide, artwork: Bitmap?): Bitmap {
    val bitmap = createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val colors = slide.visualSpec.fallbackArgb.take(3).map { it.toInt() }.toIntArray()
    val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 1080f, 1920f, colors, null, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, 1080f, 1920f, background)
    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(850f, 350f, 850f, intArrayOf(0x66FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }
    canvas.drawCircle(850f, 350f, 850f, glow)
    val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, 1920f, intArrayOf(0x08000000, 0x52000000), null, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, 1080f, 1920f, shade)

    val white = 0xFFFFFFFF.toInt()
    val muted = 0xCCFFFFFF.toInt()
    val eyebrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 31f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = white; textSize = 88f; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL); setShadowLayer(20f, 0f, 8f, 0x50000000) }
    val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 43f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = white; textSize = 34f; typeface = Typeface.create("sans-serif-bold", Typeface.NORMAL) }
    canvas.drawText("TROSIC   ·   REPLAY ’${(story.year % 100).toString().padStart(2, '0')}", 82f, 122f, brandPaint)
    canvas.drawRoundRect(82f, 164f, 998f, 171f, 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF })
    artwork?.let { cover ->
        val bounds = RectF(678f, 218f, 998f, 538f)
        val cropScale = maxOf(bounds.width() / cover.width, bounds.height() / cover.height)
        val cropWidth = (bounds.width() / cropScale).toInt().coerceAtLeast(1)
        val cropHeight = (bounds.height() / cropScale).toInt().coerceAtLeast(1)
        val source = Rect(
            ((cover.width - cropWidth) / 2).coerceAtLeast(0),
            ((cover.height - cropHeight) / 2).coerceAtLeast(0),
            ((cover.width + cropWidth) / 2).coerceAtMost(cover.width),
            ((cover.height + cropHeight) / 2).coerceAtMost(cover.height),
        )
        val mask = Path().apply { addRoundRect(bounds, 34f, 34f, Path.Direction.CW) }
        canvas.withClip(mask) {
            drawBitmap(cover, source, bounds, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        canvas.drawRoundRect(bounds, 34f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x77FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 3f
        })
    }

    val (label, title, details) = cardCopy(story, slide)
    canvas.drawText(label.uppercase(), 82f, 560f, eyebrow)
    val titleLines = wrap(title, titlePaint, 900f).take(4)
    var y = 710f
    titleLines.forEach { line ->
        canvas.drawText(line, 82f, y, titlePaint)
        y += 105f
    }
    y += 28f
    wrap(details, detailPaint, 880f).take(6).forEach { line ->
        canvas.drawText(line, 86f, y, detailPaint)
        y += 63f
    }
    val summary = story.summary
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44FFFFFF; strokeWidth = 2f }
    canvas.drawLine(82f, 1560f, 998f, 1560f, linePaint)
    val stats = "${summary.minutesListened} MINUTES     ·     ${summary.plays} PLAYS"
    val statPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = white; textSize = 30f; typeface = Typeface.create("sans-serif-bold", Typeface.NORMAL) }
    canvas.drawText(stats, 82f, 1640f, statPaint)
    canvas.drawText("YOUR YEAR IN MUSIC", 82f, 1780f, eyebrow)
    canvas.drawText("TROSIC", 82f, 1850f, brandPaint)
    return bitmap
}

private fun cardCopy(story: ReplayYearStory, slide: ReplayYearSlide): Triple<String, String, String> {
    val summary = story.summary
    return when (slide) {
        ReplayYearSlide.OPENER -> Triple("YOUR YEAR IN MUSIC", story.year.toString(), "The songs and moments that made your year.")
        ReplayYearSlide.MINUTES -> Triple("TIME WELL SPENT", "${summary.minutesListened} minutes", "${summary.plays} plays · ${summary.songs} songs · ${summary.artists} artists")
        ReplayYearSlide.BUSIEST_DAY -> Triple("YOUR BIGGEST DAY", story.busiestDay?.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d")) ?: "Your busiest day", "${story.busiestDayMinutes} minutes of music${story.busiestDaySong?.name?.let { " · led by $it" }.orEmpty()}")
        ReplayYearSlide.LISTENING_HOURS -> Triple("WHEN MUSIC FINDS YOU", story.listeningPersonality ?: "Your listening rhythm", "Your peak hour was ${story.peakHour?.let(::formatReplayHour) ?: "not available"}.")
        ReplayYearSlide.TOP_GENRE -> Triple("YOUR SOUND THIS YEAR", summary.topGenres.firstOrNull()?.name ?: "Your genres", summary.topGenres.take(5).joinToString(" · ") { it.name })
        ReplayYearSlide.TOP_ARTIST -> Triple("YOUR TOP ARTIST", summary.topArtists.firstOrNull()?.name ?: "Your soundtrack", "${summary.topArtists.firstOrNull()?.plays ?: 0} plays this year")
        ReplayYearSlide.TOP_ARTISTS -> Triple("YOUR TOP ARTISTS", summary.topArtists.firstOrNull()?.name ?: "Your favorites", summary.topArtists.take(5).joinToString(" · ") { it.name })
        ReplayYearSlide.SONG_OF_YEAR -> Triple("YOUR SONG OF THE YEAR", summary.topSongs.firstOrNull()?.name ?: "Your favorite song", summary.topSongs.firstOrNull()?.detail.orEmpty())
        ReplayYearSlide.TOP_SONGS -> Triple("MOST-PLAYED SONGS", summary.topSongs.firstOrNull()?.name ?: "Your soundtrack", summary.topSongs.take(5).joinToString(" · ") { it.name })
        ReplayYearSlide.TOP_ALBUMS -> Triple("ALBUMS YOU LIVED IN", summary.topAlbums.firstOrNull()?.name ?: "Your albums", summary.topAlbums.take(5).joinToString(" · ") { it.name })
        ReplayYearSlide.MONTHS -> Triple("MONTH BY MONTH", story.monthTops.firstOrNull()?.item?.name ?: "Your year in songs", story.monthTops.joinToString(" · ") { "${java.time.Month.of(it.month).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())}: ${it.item.name}" })
        ReplayYearSlide.DISCOVERY -> Triple("THIS YEAR YOU EXPLORED", "${summary.songs} songs", buildList { if (summary.artists > 0) add("${summary.artists} artists"); if (story.albums > 0) add("${story.albums} albums") }.joinToString(" · "))
        ReplayYearSlide.SUMMARY -> Triple("YOUR ${story.year} REPLAY", summary.topArtists.firstOrNull()?.name ?: "A year in music", "${summary.minutesListened} minutes · ${summary.plays} plays · ${summary.songs} songs")
    }
}

private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    text.split(Regex("\\s+")).forEach { word ->
        val candidate = if (line.isEmpty()) word else "$line $word"
        if (line.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
            lines += line
            line = word
        } else line = candidate
    }
    if (line.isNotEmpty()) lines += line
    return lines
}
