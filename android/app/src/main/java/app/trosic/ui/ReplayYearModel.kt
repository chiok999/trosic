package app.trosic.ui

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.Month
import java.util.Locale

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
)

internal fun formatReplayHour(hour: Int): String =
    java.time.LocalTime.of(hour.coerceIn(0, 23), 0)
        .format(java.time.format.DateTimeFormatter.ofPattern("h a", Locale.getDefault()))

internal fun replayYearShown(today: LocalDate = LocalDate.now()): Int? = when (today.month) {
    Month.DECEMBER -> today.year
    Month.JANUARY -> today.year - 1
    else -> null
}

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
    val activeDays = included.asSequence()
        .map { Instant.ofEpochMilli(it.playedAtEpochMs).atZone(zone).toLocalDate() }
        .distinct()
        .count()
    // Avoid presenting a statistically confident annual personality from a handful of plays.
    if (included.size < 30 || activeDays < 7) return null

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
            artworkUrl = matches.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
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
