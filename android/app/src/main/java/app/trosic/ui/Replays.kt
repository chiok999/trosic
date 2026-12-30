package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.trosic.R
import app.trosic.replay26.data.ReplayText
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

internal enum class ReplayRange(val labelRes: Int) {
    THIS_WEEK(R.string.replay_range_week),
    THIS_MONTH(R.string.replay_range_month),
    THIS_YEAR(R.string.replay_range_year),
    ALL_TIME(R.string.replay_range_all),
}

/** Which part of the Replay page a Home replay card opens it on. */
internal enum class ReplayLanding { MINUTES, SONGS, ARTISTS, ALBUMS }

internal data class ReplayRankedItem(
    val name: String,
    val detail: String,
    val plays: Int,
    /** Listening minutes behind this rank — the Home cards' detail lines quote it. */
    val minutes: Long = 0,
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

/** Deezer genre IDs are saved with the album; localized names are display metadata. */
internal fun replaySummary(
    records: List<ReplayListen>,
    range: ReplayRange,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    weekStartsOn: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek,
    text: ReplayText = ReplayText.ENGLISH,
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
        topArtists = rankArtistItems(included, text),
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
                listen.genreId?.let(text::genreLabel).orEmpty()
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

private fun rankArtistItems(records: List<ReplayListen>, text: ReplayText): List<ReplayRankedItem> {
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
                minutes = matches.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } / 60L,
                artworkUrl = representative?.key,
                artworkDescription = coverSource?.let {
                    text.format("artist_cover_accessibility", it.title, name)
                } ?: text.format("artist_monogram_accessibility", name),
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
            minutes = matches.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() } / 60L,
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
    /** Cards open the page on All time — the range their figures were dealt from. */
    initialRange: ReplayRange = ReplayRange.THIS_WEEK,
    /** Section to bring into view on open (a Home card tap); null leaves the page at its top. */
    landing: ReplayLanding? = null,
) {
    var range by remember { mutableStateOf(initialRange) }
    val rangeLabel = stringResource(range.labelRes)
    val title = stringResource(R.string.replay_settings_title, rangeLabel)
    TrosicSettingsPage(title = title, onBack = onBack, translucentBackground = true, backgroundContent = { SettingsBackdrop() }) {
        ReplaysContent(
            history = history, range = range, onRange = { range = it }, onReset = onReset, landing = landing,
        )
    }
}

@Composable
private fun ReplaysContent(
    history: List<ReplayListen>,
    range: ReplayRange,
    onRange: (ReplayRange) -> Unit,
    onReset: () -> Unit,
    landing: ReplayLanding? = null,
) {
    val context = LocalContext.current
    val text = remember(context) { ReplayText.from(context) }
    var confirmReset by remember { mutableStateOf(false) }
    val summary = remember(history, range, text) { replaySummary(history, range, text = text) }
    // A Home card tap lands the page on the chart the card summarises. bringIntoViewRequester
    // works inside the settings page's own verticalScroll, so no scroll state has to be shared.
    val minutesRequester = remember { BringIntoViewRequester() }
    val songsRequester = remember { BringIntoViewRequester() }
    val artistsRequester = remember { BringIntoViewRequester() }
    val albumsRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(landing) {
        val requester = when (landing) {
            ReplayLanding.MINUTES -> minutesRequester
            ReplayLanding.SONGS -> songsRequester
            ReplayLanding.ARTISTS -> artistsRequester
            ReplayLanding.ALBUMS -> albumsRequester
            null -> null
        } ?: return@LaunchedEffect
        withFrameNanos { }
        requester.bringIntoView()
    }
    val resetDataLabel = stringResource(R.string.replay_reset_data)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            ReplayRange.entries.forEach { choice ->
                val selected = choice == range
                Text(
                    stringResource(choice.labelRes),
                    style = TrosicType.settingSub,
                    color = if (selected) T.c.onBrand else T.c.t2,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.full))
                        .background(if (selected) T.c.brandFill else T.c.glassFill)
                        .border(1.dp, if (selected) T.c.brandFill else T.c.glassHairline, RoundedCornerShape(Radius.full))
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onRange(choice) })
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                )
            }
        }
        Box(Modifier.bringIntoViewRequester(minutesRequester)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ReplayMetric(stringResource(R.string.replay_copy_minutes_listened), summary.minutesListened.toString(), Modifier.weight(1f))
            ReplayMetric(stringResource(R.string.replay_metric_plays), summary.plays.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ReplayMetric(stringResource(R.string.replay_metric_songs), summary.songs.toString(), Modifier.weight(1f))
            ReplayMetric(stringResource(R.string.replay_metric_artists), summary.artists.toString(), Modifier.weight(1f))
        }
        }
        if (summary.plays == 0) {
            Text(
                if (history.isEmpty()) stringResource(R.string.replay_empty_history)
                else stringResource(R.string.replay_empty_range, stringResource(range.labelRes).lowercase()),
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.md),
            )
        }
        Box(Modifier.bringIntoViewRequester(songsRequester)) { ReplayListSection(stringResource(R.string.replay_section_top_songs), summary.topSongs, stringResource(R.string.replay_empty_plays)) }
        Box(Modifier.bringIntoViewRequester(artistsRequester)) { ReplayArtistSection(summary.topArtists) }
        Box(Modifier.bringIntoViewRequester(albumsRequester)) { ReplayListSection(stringResource(R.string.replay_section_top_albums), summary.topAlbums, stringResource(R.string.replay_empty_plays)) }
        ReplayListSection(
            stringResource(R.string.replay_section_top_genres),
            summary.topGenres,
            emptyMessage = stringResource(R.string.replay_empty_genres),
        )
        Text(
            stringResource(R.string.replay_history_note),
            style = TrosicType.settingSub,
            color = T.c.t3,
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.replay_counted_device), style = TrosicType.settingSub, color = T.c.t3)
            Text(
                stringResource(R.string.replay_reset_data),
                style = TrosicType.settingSub,
                color = T.c.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.control))
                    .clickable(role = Role.Button) { confirmReset = true }
                    .padding(horizontal = Spacing.sm, vertical = Spacing.md)
                    .semantics { contentDescription = resetDataLabel },
            )
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.replay_reset_title)) },
            text = { Text(stringResource(R.string.replay_reset_message)) },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; onReset() }) { Text(stringResource(R.string.replay_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.replay_cancel)) }
            },
        )
    }
}

@Composable
private fun ReplayMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.card))
            .background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.card))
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
    emptyMessage: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(title, style = TrosicType.sectionTitle, color = T.c.t1)
        if (items.isEmpty()) {
            Text(emptyMessage, style = TrosicType.settingSub, color = T.c.t3)
        } else {
            items.forEachIndexed { index, item ->
                val playCountDescription = stringResource(R.string.replay_play_count_accessibility, item.plays)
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
                    Text("${item.plays}", style = TrosicType.rowSub, color = T.c.t2, modifier = Modifier.semantics { contentDescription = playCountDescription })
                }
                if (index != items.lastIndex) Spacer(Modifier.fillMaxWidth().height(1.dp).background(T.c.line))
            }
        }
    }
}

@Composable
private fun ReplayArtistSection(items: List<ReplayRankedItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.replay_copy_top_artists), style = TrosicType.sectionTitle, color = T.c.t1)
        if (items.isEmpty()) {
            Text(stringResource(R.string.replay_empty_plays), style = TrosicType.settingSub, color = T.c.t3)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                items.forEach { item ->
                    val artistDescription = stringResource(R.string.replay_top_artist_accessibility, item.name)
                    val monogramDescription = item.artworkDescription
                        ?: stringResource(R.string.replay_artist_monogram_accessibility, item.name)
                    Column(
                        Modifier.widthIn(max = 84.dp).semantics { contentDescription = artistDescription },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        val art = designArt(item.name)
                        Box(
                            Modifier.size(64.dp).clip(CircleShape).background(art.color)
                                .semantics { contentDescription = monogramDescription },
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
