package app.trosic.ui

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.Month
import java.util.Locale

internal enum class ReplayYearSlide {
    OPENER,
    MINUTES,
    BUSIEST_DAY,
    LISTENING_HOURS,
    TOP_GENRE,
    TOP_ARTIST,
    TOP_ARTISTS,
    SONG_OF_YEAR,
    TOP_SONGS,
    TOP_ALBUMS,
    MONTHS,
    DISCOVERY,
    SUMMARY;

    /** Per-card reveal beats and palette turns from the supplied upgraded Replay year model. */
    val revealAtMs: Long
        get() = when (this) {
            TOP_ARTIST -> 3_400L
            SONG_OF_YEAR -> 3_000L
            OPENER -> 1_200L
            else -> 1_600L
        }

    val hue: Float
        get() = REPLAY_HUES[ordinal]

    private companion object {
        val REPLAY_HUES = floatArrayOf(0f, 40f, 75f, 120f, 160f, 205f, 235f, 270f, 300f, 330f, 20f, 100f, 180f)
    }
}

internal data class ReplayMonthTop(
    val month: Int,
    val item: ReplayRankedItem,
)

internal data class ReplayYearStory(
    val year: Int,
    val records: List<ReplayListen>,
    val summary: ReplaySummary,
    val dayMinutes: Map<LocalDate, Long>,
    val hourPlays: List<Int>,
    val busiestDay: LocalDate?,
    val busiestDayMinutes: Long,
    val busiestDaySong: ReplayRankedItem?,
    val peakHour: Int?,
    val listeningPersonality: String?,
    val monthTops: List<ReplayMonthTop>,
    val albums: Int,
    val slides: List<ReplayYearSlide>,
)

internal fun formatReplayHour(hour: Int): String =
    java.time.LocalTime.of(hour.coerceIn(0, 23), 0)
        .format(java.time.format.DateTimeFormatter.ofPattern("h a", Locale.getDefault()))

internal fun replayYearShown(today: LocalDate = LocalDate.now()): Int? =
    today.year.takeIf { today.month == Month.DECEMBER }

internal fun replayYearStory(
    records: List<ReplayListen>,
    year: Int,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): ReplayYearStory? {
    val included = records.filter { record ->
        if (record.playedAtEpochMs < 0L) return@filter false
        val date = Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).toLocalDate()
        date.year == year && date <= today
    }
    if (included.isEmpty()) return null

    val summary = replaySummary(included, ReplayRange.ALL_TIME, today, zone)
    val dayGroups = included.groupBy { Instant.ofEpochMilli(it.playedAtEpochMs).atZone(zone).toLocalDate() }
    val dayMinutes = dayGroups.mapValues { (_, plays) -> plays.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } / 60L }
    val busiestEntry = dayGroups.maxByOrNull { (_, plays) -> plays.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } }
    val busiestDay = busiestEntry?.key
    val busiestDayMinutes = busiestEntry?.value?.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() }?.div(60L) ?: 0L
    val busiestDaySong = busiestEntry?.value?.let(::rankedSongs)?.firstOrNull()
    val hourPlays = MutableList(24) { 0 }
    included.forEach { record ->
        val hour = Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).hour
        hourPlays[hour] = hourPlays[hour] + 1
    }
    val peakHour = hourPlays.indices.maxByOrNull { hourPlays[it] }
    val listeningPersonality = listeningPersonality(hourPlays)
    val monthTops = included.groupBy { YearMonth.from(Instant.ofEpochMilli(it.playedAtEpochMs).atZone(zone)) }
        .toSortedMap()
        .mapNotNull { (month, plays) -> rankedSongs(plays).firstOrNull()?.let { ReplayMonthTop(month.monthValue, it) } }
    val albumCount = included.mapNotNull { it.albumId?.takeIf(String::isNotBlank) ?: it.albumTitle?.takeIf(String::isNotBlank) }.distinct().size
    val slides = buildList {
        add(ReplayYearSlide.OPENER)
        add(ReplayYearSlide.MINUTES)
        if (busiestDay != null) add(ReplayYearSlide.BUSIEST_DAY)
        if (peakHour != null && listeningPersonality != null) add(ReplayYearSlide.LISTENING_HOURS)
        if (summary.topGenres.isNotEmpty()) add(ReplayYearSlide.TOP_GENRE)
        if (summary.topArtists.isNotEmpty()) add(ReplayYearSlide.TOP_ARTIST)
        if (summary.topArtists.size >= 3) add(ReplayYearSlide.TOP_ARTISTS)
        if (summary.topSongs.isNotEmpty()) add(ReplayYearSlide.SONG_OF_YEAR)
        if (summary.topSongs.size >= 3) add(ReplayYearSlide.TOP_SONGS)
        if (summary.topAlbums.isNotEmpty()) add(ReplayYearSlide.TOP_ALBUMS)
        if (monthTops.size >= 2) add(ReplayYearSlide.MONTHS)
        add(ReplayYearSlide.DISCOVERY)
        add(ReplayYearSlide.SUMMARY)
    }
    return ReplayYearStory(
        year = year,
        records = included,
        summary = summary,
        dayMinutes = dayMinutes,
        hourPlays = hourPlays,
        busiestDay = busiestDay,
        busiestDayMinutes = busiestDayMinutes,
        busiestDaySong = busiestDaySong,
        peakHour = peakHour,
        listeningPersonality = listeningPersonality,
        monthTops = monthTops,
        albums = albumCount,
        slides = slides,
    )
}

private fun rankedSongs(records: List<ReplayListen>): List<ReplayRankedItem> = records
    .groupBy { it.trackId }
    .map { (_, matches) ->
        val first = matches.first()
        ReplayRankedItem(
            name = first.title,
            detail = first.artistNames.joinToString(", "),
            plays = matches.size,
            artworkUrl = first.artworkUrl,
        )
    }
    .sortedWith(compareByDescending<ReplayRankedItem> { it.plays }.thenBy { it.name.lowercase(Locale.ROOT) })

private fun listeningPersonality(hours: List<Int>): String? {
    val total = hours.sum()
    if (total <= 0) return null
    fun share(range: IntRange) = range.sumOf { hours.getOrElse(it) { 0 } }.toDouble() / total
    val night = share(22..23) + share(0..3)
    val morning = share(5..9)
    val evening = share(17..21)
    val daytime = share(10..16)
    return when {
        night >= 0.30 -> "Night Owl"
        morning >= 0.30 -> "Early Riser"
        evening >= 0.40 -> "Golden Hour"
        daytime >= 0.50 -> "Daytime Drifter"
        else -> "Around the Clock"
    }
}
