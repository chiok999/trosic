package app.trosic.replay26.data

import java.time.Month as CalendarMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

data class Genre(val name: String, val percent: Int, val colour: String)

/** [key] picks the artwork `artist_<key>`. */
data class Artist(val key: String, val name: String, val colour: String, val artworkUrl: String? = null)

/** [coverKey] picks the artwork `cover_<key>`. */
data class Song(val title: String, val artist: String, val plays: Int, val coverKey: String, val artworkUrl: String? = null)

data class Month(val abbr: String, val full: String, val song: String, val colour: String)

data class Totals(val songs: Int, val albums: Int, val artists: Int)

/** [month] is 1-12. */
data class BiggestDay(val month: Int, val day: Int) {
    val label get() = "$day " + CalendarMonth.of(month).getDisplayName(TextStyle.FULL, Locale.US)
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
    val callToAction: String,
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

    val dailyAverage get() = (minutes / 365.0).roundToInt()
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
}

fun hourLabel(hour: Int) = "${if (hour % 12 == 0) 12 else hour % 12} ${if (hour < 12) "AM" else "PM"}"
