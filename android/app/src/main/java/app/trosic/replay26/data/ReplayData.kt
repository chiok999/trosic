package app.trosic.replay26.data

import java.time.Month as CalendarMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

data class Genre(val name: String, val percent: Int, val colour: String)

/** [key] picks the artwork `artist_<key>`. */
data class Artist(
    val key: String,
    val name: String,
    val colour: String,
    val artworkUrl: String? = null,
    val isPlaceholder: Boolean = false,
)

/** [coverKey] picks the artwork `cover_<key>`. */
data class Song(val title: String, val artist: String, val plays: Int, val coverKey: String, val artworkUrl: String? = null)

data class Month(val abbr: String, val full: String, val song: String, val colour: String, val artworkUrl: String? = null)

data class Totals(val songs: Int, val albums: Int, val artists: Int)

/** [month] is 1-12. */
data class BiggestDay(val month: Int, val day: Int) {
    val label get() = "$day " + CalendarMonth.of(month).getDisplayName(TextStyle.FULL, Locale.getDefault())
}

/** Everything the film says. Scenes read numbers and names only from here. */
data class ReplayData(
    val brand: String,
    val title: String,
    val year: Int,
    val minutes: Int,
    val biggestDay: BiggestDay,
    val biggestDayMinutes: Int,
    val peakHour: Int,
    /** Relative listening per hour, midnight first. */
    val hours: List<Int>,
    /** Largest first. */
    val genres: List<Genre>,
    /** Number one first. */
    val artists: List<Artist>,
    /** Number one first. */
    val songs: List<Song>,
    val months: List<Month>,
    val totals: Totals,
    val topArtistMinutes: Int,
    val listenerType: String,
    val topAlbum: String,
    /** Minutes by day-of-year; empty entries are genuine zero-listening days. */
    val dailyMinutes: List<Int> = emptyList(),
    /** Actual monthly minutes, January first. */
    val monthlyMinutes: List<Int> = emptyList(),
    /** Real album/track cover URLs used to fill the album texture bank. */
    val albumArtworkUrls: List<String?> = emptyList(),
    /** Number of distinct days with recorded listening, for a meaningful daily average. */
    val activeDays: Int = 0,
    /** First included day, for truthful coverage copy. */
    val dataStartLabel: String? = null,
    /** Resource-backed user-facing copy for the device locale. */
    val text: ReplayText = ReplayText.ENGLISH,
) {
    init {
        require(year in 1000..9999) { "year must have four digits" }
        require(peakHour in 0..23) { "peakHour must be 0..23" }
        require(hours.size == 24 && hours.max() > 0) { "24 hourly values are required" }
        // The fixed visual choreography uses five artist slots; missing entries are explicit
        // placeholders. Genres and songs remain data-backed and may be fewer than five.
        require(genres.size <= 5) { "at most 5 genres are supported" }
        require(artists.size == 5) { "five artist slots are required" }
        require(songs.isNotEmpty() && songs.all { it.plays > 0 }) { "at least one played song is required" }
        require(months.size == 12) { "exactly 12 months are required" }
    }

    val dailyAverage get() = if (activeDays > 0) (minutes / activeDays.toDouble()).roundToInt() else 0
    val daysNonStop get() = minutes / 1440.0

    /** "33½" when the fraction is in [0.25, 0.75), otherwise the rounded number. */
    val daysNonStopLabel: String
        get() {
            val whole = floor(daysNonStop).toInt()
            val fraction = daysNonStop - whole
            if (fraction >= .25 && fraction < .75) return if (whole > 0) "$whole½" else "½"
            return daysNonStop.roundToInt().toString()
        }

    val peakHourLabel get() = hourLabel(peakHour)
    val listenerTypeLabel: String get() = when (listenerType) {
        "Early Riser" -> text["listener_early"]
        "Around the Clock" -> text["listener_clock"]
        "Golden Hour" -> text["listener_golden"]
        "Night Owl" -> text["listener_night"]
        "Daytime Drifter" -> text["listener_daytime"]
        else -> text["music_listener"]
    }
    val listenerTypeSentence: String get() = when (listenerType) {
        "Early Riser" -> text["person_early"]
        "Around the Clock" -> text["person_clock"]
        "Golden Hour" -> text["person_golden"]
        "Night Owl" -> text["person_night"]
        "Daytime Drifter" -> text["person_daytime"]
        else -> text["person_default"]
    }
    val listenDurationLabel: String get() = when {
        minutes >= 1440 -> String.format(Locale.getDefault(), text[if (daysNonStopLabel == "1") "duration_day" else "duration_days"], daysNonStopLabel)
        minutes >= 60 -> String.format(Locale.getDefault(), text[if (minutes / 60 == 1) "duration_hour" else "duration_hours"], minutes / 60)
        else -> String.format(Locale.getDefault(), text[if (minutes == 1) "duration_minute" else "duration_minutes"], minutes)
    }
    val listenDurationShortLabel: String get() = when {
        minutes >= 1440 -> String.format(Locale.getDefault(), text["short_days"], daysNonStopLabel)
        minutes >= 60 -> String.format(Locale.getDefault(), text["short_hours"], minutes / 60)
        else -> String.format(Locale.getDefault(), text["short_minutes"], minutes)
    }
    val activeDaysLabel: String get() = String.format(Locale.getDefault(), text[if (activeDays == 1) "active_day" else "active_days"], activeDays)
}

fun hourLabel(hour: Int) = java.time.LocalTime.of(hour.coerceIn(0, 23), 0)
    .format(java.time.format.DateTimeFormatter.ofPattern("h a", Locale.getDefault()))
