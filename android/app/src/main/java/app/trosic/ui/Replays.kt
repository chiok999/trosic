package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

internal enum class ReplayRange(val label: String) {
    THIS_WEEK("This week"),
    THIS_MONTH("This month"),
    THIS_YEAR("This year"),
    ALL_TIME("All time"),
}

internal data class ReplayRankedItem(
    val name: String,
    val detail: String,
    val plays: Int,
    val artworkUrl: String?,
    /** Accessible explanation when this is representative track art rather than an artist portrait. */
    val artworkDescription: String? = null,
)

internal data class ReplaySummary(
    val minutesListened: Long,
    val plays: Int,
    val songs: Int,
    val artists: Int,
    val topSongs: List<ReplayRankedItem>,
    val topArtists: List<ReplayRankedItem>,
    val topAlbums: List<ReplayRankedItem>,
    val topGenres: List<ReplayRankedItem>,
)

/** Deezer genre IDs are saved with the album; labels are display metadata, never replay data. */
private val deezerGenreLabels = mapOf(
    116 to "Rap / Hip Hop",
    122 to "Reggaeton",
    152 to "Rock",
    113 to "Dance",
    165 to "R&B",
    85 to "Alternative",
    186 to "Christian",
    106 to "Electro",
    466 to "Folk",
    144 to "Reggae",
    129 to "Jazz",
    84 to "Country",
    67 to "Salsa",
    65 to "Traditional Mexicano",
    98 to "Classical",
    173 to "Films / Games",
    464 to "Metal",
    169 to "Soul & Funk",
    132 to "Pop",
)

internal fun replaySummary(
    records: List<ReplayListen>,
    range: ReplayRange,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    weekStartsOn: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek,
): ReplaySummary {
    val start = when (range) {
        ReplayRange.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStartsOn))
        ReplayRange.THIS_MONTH -> today.withDayOfMonth(1)
        ReplayRange.THIS_YEAR -> today.withDayOfYear(1)
        ReplayRange.ALL_TIME -> null
    }
    val included = records.filter { record ->
        if (record.playedAtEpochMs < 0L) return@filter false
        val date = Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).toLocalDate()
        date <= today && (start == null || date >= start)
    }
    val duration = included.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() }
    return ReplaySummary(
        minutesListened = duration / 60L,
        plays = included.size,
        songs = included.map { it.trackId }.filter(String::isNotBlank).distinct().size,
        artists = included.flatMap { it.artistNames }.map(String::trim).filter(String::isNotBlank).distinct().size,
        topSongs = rankReplayItems(
            included,
            key = { it.trackId.takeIf(String::isNotBlank) },
            name = { it.title },
            detail = { it.artistNames.joinToString(", ") },
            artwork = { it.artworkUrl },
        ),
        topArtists = rankArtistItems(included),
        topAlbums = rankReplayItems(
            included,
            key = { it.albumId?.takeIf(String::isNotBlank) ?: it.albumTitle?.takeIf(String::isNotBlank) },
            name = { it.albumTitle.orEmpty() },
            detail = { it.artistNames.joinToString(", ") },
            artwork = { it.artworkUrl },
        ),
        topGenres = rankReplayItems(
            included,
            key = { it.genreId?.takeIf { id -> id > 0 }?.toString() },
            name = { listen ->
                listen.genreId?.let { id -> deezerGenreLabels[id] ?: "Genre $id" }.orEmpty()
            },
            detail = { "" },
            artwork = { null },
        ),
    )
}

internal fun replayArtistMonogram(name: String): String = name.trim()
    .split(Regex("\\s+"))
    .asSequence()
    .mapNotNull { word -> word.codePoints().findFirst().orElse(-1).takeIf { it >= 0 } }
    .take(2)
    .map { String(Character.toChars(it)).uppercase(Locale.ROOT) }
    .joinToString("")

private fun rankArtistItems(records: List<ReplayListen>): List<ReplayRankedItem> {
    val artistRecords = records.flatMap { record ->
        record.artistNames.mapNotNull { rawName ->
            val name = rawName.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            name to record
        }.distinctBy { it.first }
    }
    return artistRecords.groupBy({ it.first }, { it.second })
        .map { (name, matches) ->
            val representative = matches.asSequence()
                .mapNotNull { record -> record.artworkUrl?.takeIf(String::isNotBlank)?.let { it to record } }
                .groupBy({ it.first }, { it.second })
                .entries
                .sortedWith(compareByDescending<Map.Entry<String, List<ReplayListen>>> { it.value.size }.thenBy { it.key })
                .firstOrNull()
            val coverSource = representative?.value?.minByOrNull { it.title.lowercase(Locale.ROOT) }
            ReplayRankedItem(
                name = name,
                detail = "",
                plays = matches.size,
                artworkUrl = representative?.key,
                artworkDescription = coverSource?.let {
                    "Track cover for ${it.title}, representing artist $name"
                } ?: "Monogram avatar for artist $name",
            )
        }
        .sortedWith(compareByDescending<ReplayRankedItem> { it.plays }.thenBy { it.name.lowercase(Locale.ROOT) })
        .take(5)
}

private fun rankReplayItems(
    records: List<ReplayListen>,
    key: (ReplayListen) -> String?,
    name: (ReplayListen) -> String,
    detail: (ReplayListen) -> String,
    artwork: (ReplayListen) -> String?,
): List<ReplayRankedItem> = records.mapNotNull { record ->
    key(record)?.let { it to record }
}.groupBy({ it.first }, { it.second })
    .mapNotNull { (_, matches) ->
        val label = matches.firstNotNullOfOrNull { name(it).trim().takeIf(String::isNotBlank) } ?: return@mapNotNull null
        ReplayRankedItem(
            name = label,
            detail = matches.firstNotNullOfOrNull { detail(it).trim().takeIf(String::isNotBlank) }.orEmpty(),
            plays = matches.size,
            artworkUrl = matches.firstNotNullOfOrNull(artwork),
        )
    }
    .sortedWith(compareByDescending<ReplayRankedItem> { it.plays }.thenBy { it.name.lowercase(Locale.ROOT) })
    .take(5)

@Composable
internal fun TrosicReplaySettingsPage(
    onBack: () -> Unit,
    history: List<ReplayListen>,
    onReset: () -> Unit,
) {
    var range by remember { mutableStateOf(ReplayRange.THIS_WEEK) }
    TrosicSettingsPage(title = "Replay · ${range.label}", onBack = onBack) {
        ReplaysContent(history = history, range = range, onRange = { range = it }, onReset = onReset)
    }
}

@Composable
private fun ReplaysContent(
    history: List<ReplayListen>,
    range: ReplayRange,
    onRange: (ReplayRange) -> Unit,
    onReset: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }
    val summary = remember(history, range) { replaySummary(history, range) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            ReplayRange.entries.forEach { choice ->
                val selected = choice == range
                Text(
                    choice.label,
                    style = TrosicType.settingSub,
                    color = if (selected) T.c.onBrand else T.c.t2,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.full))
                        .background(if (selected) T.c.brandFill else T.c.s1)
                        .border(1.dp, if (selected) T.c.brandFill else T.c.line, RoundedCornerShape(Radius.full))
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onRange(choice) })
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ReplayMetric("Minutes listened", summary.minutesListened.toString(), Modifier.weight(1f))
            ReplayMetric("Plays", summary.plays.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ReplayMetric("Songs", summary.songs.toString(), Modifier.weight(1f))
            ReplayMetric("Artists", summary.artists.toString(), Modifier.weight(1f))
        }
        if (summary.plays == 0) {
            Text(
                if (history.isEmpty()) "Your Replay will appear here after you listen to music."
                else "No listening saved for ${range.label.lowercase()} yet.",
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.md),
            )
        }
        ReplayListSection("Top songs", summary.topSongs)
        ReplayArtistSection(summary.topArtists)
        ReplayListSection("Top albums", summary.topAlbums)
        ReplayListSection(
            "Top genres",
            summary.topGenres,
            emptyMessage = "Genre details aren’t available for these plays yet.",
        )
        Text(
            "A play is saved after its qualifying listen threshold. Minutes count measured time while playback is active; older records may reflect the earlier capped rule.",
            style = TrosicType.settingSub,
            color = T.c.t3,
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Counted on this device", style = TrosicType.settingSub, color = T.c.t3)
            Text(
                "Reset Replay data",
                style = TrosicType.settingSub,
                color = T.c.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.control))
                    .clickable(role = Role.Button) { confirmReset = true }
                    .padding(horizontal = Spacing.sm, vertical = Spacing.md)
                    .semantics { contentDescription = "Reset Replay data" },
            )
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset Replay data?") },
            text = { Text("This removes Replay records saved on this device. It does not clear your recently played list.") },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; onReset() }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ReplayMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.card))
            .background(T.c.s1)
            .border(1.dp, T.c.line, RoundedCornerShape(Radius.card))
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(value, style = TrosicType.pageTitle, color = T.c.t1)
        Text(label, style = TrosicType.settingSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ReplayListSection(
    title: String,
    items: List<ReplayRankedItem>,
    emptyMessage: String = "No saved plays in this range yet.",
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(title, style = TrosicType.sectionTitle, color = T.c.t1)
        if (items.isEmpty()) {
            Text(emptyMessage, style = TrosicType.settingSub, color = T.c.t3)
        } else {
            items.forEachIndexed { index, item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    item.artworkUrl?.let { url ->
                        val art = designArt(item.name)
                        DesignCoverImage(
                            url = url,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(Radius.small)),
                            fallback = {
                                Box(Modifier.size(44.dp).background(art.color), contentAlignment = Alignment.Center) {
                                    Text(item.name.take(1).uppercase(), style = TrosicType.miniArt, color = art.onColor())
                                }
                            },
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.detail.isNotBlank()) Text(item.detail, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${item.plays}", style = TrosicType.rowSub, color = T.c.t2, modifier = Modifier.semantics { contentDescription = "${item.plays} plays" })
                }
                if (index != items.lastIndex) Spacer(Modifier.fillMaxWidth().height(1.dp).background(T.c.line))
            }
        }
    }
}

@Composable
private fun ReplayArtistSection(items: List<ReplayRankedItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text("Top artists", style = TrosicType.sectionTitle, color = T.c.t1)
        if (items.isEmpty()) {
            Text("No saved plays in this range yet.", style = TrosicType.settingSub, color = T.c.t3)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items.forEach { item ->
                    Column(
                        Modifier.widthIn(max = 84.dp).semantics { contentDescription = "Top artist ${item.name}" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        val art = designArt(item.name)
                        Box(
                            Modifier.size(64.dp).clip(CircleShape).background(art.color)
                                .semantics { contentDescription = item.artworkDescription ?: "Monogram avatar for artist ${item.name}" },
                            contentAlignment = Alignment.Center,
                        ) {
                            DesignCoverImage(item.artworkUrl, Modifier.fillMaxSize(), fallback = {
                                Text(replayArtistMonogram(item.name), style = TrosicType.artistInitials, color = art.onColor())
                            })
                        }
                        Text(item.name, style = TrosicType.rowSub, color = T.c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
