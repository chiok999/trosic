package app.trosic.ui
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.trosic.R
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * The Home wallet: BitChord's four headline Replay cards, dealt on Home in place of the old
 * hero. One fact per card — minutes listened, top song, top artist, top album — each tapped
 * through to the Replay page at the chart it summarises.
 *
 * The fills are the approved muted set, mixed per card (warm where the figure is, cool where
 * artwork sits), deliberately flat: no mesh wash, no gradient, no glow. The wordmark and the
 * soundwave glyph are plain #F5F5F7 at 95% — the card is an artefact, not an advert.
 */

internal enum class ReplayCardKind { MINUTES, TOP_SONG, TOP_ARTIST, TOP_ALBUM }

internal data class ReplayHeroCardData(
    val kind: ReplayCardKind,
    val value: String,
    /** The artist line for the song and album cards; blank where it does not apply. */
    val artist: String,
    val plays: Int,
    /** Listening minutes behind this card's figure (the card's own total for MINUTES). */
    val minutes: Long,
    val artworkUrl: String?,
    /** `MM/YY` of the first counted listen, or null when history has no date to give. */
    val sinceLabel: String?,
    /** MINUTES only: listening share by weekday, Monday first, each in 0..1. */
    val sparkline: List<Float> = emptyList(),
    val landing: ReplayLanding,
)

/** `38 min`, `1h 5m`, `2h` — the detail-line duration the cards quote. */
internal fun formatCardDuration(minutes: Long): String {
    val hours = minutes / 60
    val remaining = minutes % 60
    return when {
        hours > 0 && remaining > 0 -> "${hours}h ${remaining}m"
        hours > 0 -> "${hours}h"
        else -> "$minutes min"
    }
}

/**
 * Deals the four headline cards from the whole counted history (All time), in navigation order:
 * minutes, song, artist, album. A category with nothing in it is left out rather than shown
 * empty — a Replay of loose singles has no album chart, and a card reading "—" is worse than
 * three cards. No counted listens at all deals no cards: Home simply starts at its feed.
 */
internal fun replayHeroCards(
    records: List<ReplayListen>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): List<ReplayHeroCardData> {
    val summary = replaySummary(records, ReplayRange.ALL_TIME, today, zone)
    if (summary.plays == 0) return emptyList()
    val included = records.filter { record ->
        if (record.playedAtEpochMs < 0L) return@filter false
        Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).toLocalDate() <= today
    }
    val since = included.minOfOrNull { it.playedAtEpochMs }?.let { epoch ->
        val month = YearMonth.from(Instant.ofEpochMilli(epoch).atZone(zone))
        String.format(Locale.ROOT, "%02d/%02d", month.monthValue, month.year % 100)
    }
    // Listening minutes by weekday (Monday first), normalised to the busiest day with a floor
    // so a quiet weekday still shows a bar. This is the minutes card's sparkline data.
    val weekdayMinutes = LongArray(7)
    included.forEach { record ->
        val day = Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).dayOfWeek.value - 1
        weekdayMinutes[day] += record.durationSeconds.coerceAtLeast(0).toLong()
    }
    val busiest = weekdayMinutes.max()
    val sparkline = weekdayMinutes.map { minutes ->
        if (busiest > 0) maxOf(minutes.toFloat() / busiest.toFloat(), 0.15f) else 0.35f
    }
    return buildList {
        add(
            ReplayHeroCardData(
                kind = ReplayCardKind.MINUTES,
                value = NumberFormat.getIntegerInstance(locale).format(summary.minutesListened),
                artist = "",
                plays = summary.plays,
                minutes = summary.minutesListened,
                artworkUrl = null,
                sinceLabel = since,
                sparkline = sparkline,
                landing = ReplayLanding.MINUTES,
            ),
        )
        summary.topSongs.firstOrNull()?.let { top ->
            add(
                ReplayHeroCardData(
                    kind = ReplayCardKind.TOP_SONG,
                    value = top.name,
                    artist = top.detail,
                    plays = top.plays,
                    minutes = top.minutes,
                    artworkUrl = top.artworkUrl,
                    sinceLabel = since,
                    landing = ReplayLanding.SONGS,
                ),
            )
        }
        summary.topArtists.firstOrNull()?.let { top ->
            add(
                ReplayHeroCardData(
                    kind = ReplayCardKind.TOP_ARTIST,
                    value = top.name,
                    artist = "",
                    plays = top.plays,
                    minutes = top.minutes,
                    artworkUrl = top.artworkUrl,
                    sinceLabel = since,
                    landing = ReplayLanding.ARTISTS,
                ),
            )
        }
        summary.topAlbums.firstOrNull()?.let { top ->
            add(
                ReplayHeroCardData(
                    kind = ReplayCardKind.TOP_ALBUM,
                    value = top.name,
                    artist = top.detail,
                    plays = top.plays,
                    minutes = top.minutes,
                    artworkUrl = top.artworkUrl,
                    sinceLabel = since,
                    landing = ReplayLanding.ALBUMS,
                ),
            )
        }
    }
}

private fun cardFill(kind: ReplayCardKind): Color = when (kind) {
    // The approved mix: warm umber carries the headline figure, matte black lets the song
    // artwork sit loudest, sage and pewter alternate through the row.
    ReplayCardKind.MINUTES -> Color(0xFF3A3530)
    ReplayCardKind.TOP_SONG -> Color(0xFF161618)
    ReplayCardKind.TOP_ARTIST -> Color(0xFF2D322E)
    ReplayCardKind.TOP_ALBUM -> Color(0xFF3C4047)
}

private val CARD_SHAPE = RoundedCornerShape(Radius.card)
private val CARD_INK = Color(0xFFF5F5F7)

/**
 * The wallet row, auto-scrolling left to right and looping. Auto-advance pauses while the
 * row is being dragged or settling, then resumes from wherever it rests. Cards that dealt
 * out (a category with no listens) are simply absent, so the loop is over what is dealt.
 */
@Composable
internal fun ReplayCardCarousel(
    cards: List<ReplayHeroCardData>,
    contentPadding: PaddingValues,
    onOpen: (ReplayLanding) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (cards.isEmpty()) return
    val listState = rememberLazyListState()
    val currentCards by rememberUpdatedState(cards)
    // Auto-advance for as long as the row is composed, on a stable key reading
    // the latest dealt cards through updated state, so a fresh history list can
    // never restart the timer. A drag pauses the advance until the row settles
    // (snap included), then it resumes from wherever the row rests. Reduced
    // motion deliberately does not gate this: with system animations off, the
    // gate read true for good and silenced the row — the card turn is the
    // headline the user asked for.
    LaunchedEffect(Unit) {
        while (true) {
            delay(4_000L)
            val size = currentCards.size
            if (size < 2) continue
            if (listState.isScrollInProgress) {
                snapshotFlow { listState.isScrollInProgress }.first { !it }
            }
            val next = (listState.firstVisibleItemIndex + 1) % size
            try {
                listState.animateScrollToItem(next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The dealt set changed mid-flight; the next tick recomputes.
            }
        }
    }
    LazyRow(
        modifier = modifier,
        state = listState,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
    ) {
        items(cards, key = { it.kind }) { card ->
            ReplayHeroCardView(card) { onOpen(card.landing) }
        }
    }
}

@Composable
private fun ReplayHeroCardView(
    card: ReplayHeroCardData,
    onClick: () -> Unit,
) {
    val fill = cardFill(card.kind)
    val label = when (card.kind) {
        ReplayCardKind.MINUTES -> stringResource(R.string.replay_copy_minutes_listened)
        ReplayCardKind.TOP_SONG -> stringResource(R.string.replay_card_top_song)
        ReplayCardKind.TOP_ARTIST -> stringResource(R.string.replay_card_top_artist)
        ReplayCardKind.TOP_ALBUM -> stringResource(R.string.replay_copy_top_album)
    }
    val playsText = pluralStringResource(R.plurals.replay_card_plays, card.plays, card.plays)
    val detail = when (card.kind) {
        ReplayCardKind.MINUTES -> "$playsText · ${stringResource(R.string.replay_range_all)}"
        ReplayCardKind.TOP_SONG -> listOfNotNull(
            card.artist.takeIf { it.isNotBlank() },
            playsText,
        ).joinToString(" · ")
        ReplayCardKind.TOP_ARTIST -> "${formatCardDuration(card.minutes)} · $playsText"
        ReplayCardKind.TOP_ALBUM -> listOfNotNull(
            card.artist.takeIf { it.isNotBlank() },
            formatCardDuration(card.minutes),
        ).joinToString(" · ")
    }
    val description = stringResource(R.string.replay_card_description, label, card.value, detail)
    Box(
        Modifier
            .width(300.dp)
            .aspectRatio(1.586f)
            .clip(CARD_SHAPE)
            .background(fill)
            .border(1.dp, Color.White.copy(alpha = 0.08f), CARD_SHAPE)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
    ) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(
                    "TROSIC",
                    style = TrosicType.replayCardWordmark,
                    color = CARD_INK.copy(alpha = 0.95f),
                )
                Spacer(Modifier.weight(1f))
                SoundwaveGlyph(
                    Modifier.width(27.dp),
                    color = CARD_INK.copy(alpha = 0.95f),
                )
            }
            Spacer(Modifier.weight(1f))
            Column {
                Text(
                    label.uppercase(Locale.ROOT),
                    style = TrosicType.replayCardLabel,
                    color = CARD_INK.copy(alpha = 0.62f),
                    maxLines = 1,
                )
                Text(
                    card.value,
                    style = TrosicType.replayCardValue,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    detail,
                    style = TrosicType.replayCardDetail,
                    color = CARD_INK.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (card.kind) {
                ReplayCardKind.MINUTES -> SparklineAsset(card.sparkline)
                ReplayCardKind.TOP_SONG -> CoverAsset(card.artworkUrl, circle = false)
                ReplayCardKind.TOP_ARTIST -> CoverAsset(card.artworkUrl, circle = true)
                ReplayCardKind.TOP_ALBUM -> AlbumAsset(card.artworkUrl, fill)
            }
        }
        card.sinceLabel?.let { since ->
            Text(
                "SINCE $since",
                style = TrosicType.replayCardSince,
                color = CARD_INK.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
            )
        }
    }
}

/**
 * The brand soundwave, drawn from the app's own launcher mark rather than a
 * hand copy: six bars between two dots over the shallow dome arc, cropped to
 * its bounds and tinted [color] — the same mark the lyric cards stamp. A drawn
 * copy curved the arc the wrong way (smile instead of dome) and missed the end
 * dots; the asset cannot drift from the icon the launcher shows.
 */
@Composable
private fun SoundwaveGlyph(
    modifier: Modifier = Modifier,
    color: Color,
) {
    val context = LocalContext.current
    val mark = remember(context) { cardGlyphMark(context) }
    if (mark == null) {
        Box(modifier)
        return
    }
    Canvas(modifier.aspectRatio(mark.bounds.width().toFloat() / mark.bounds.height().coerceAtLeast(1))) {
        drawImageRect(
            image = mark.image,
            srcOffset = IntOffset(mark.bounds.left, mark.bounds.top),
            srcSize = IntSize(mark.bounds.width(), mark.bounds.height()),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            colorFilter = ColorFilter.tint(color),
        )
    }
}

private class CardGlyphMark(val image: ImageBitmap, val bounds: Rect)

/** Decoded and cropped once per process — every card face shares the one mark. */
@Volatile
private var cachedCardGlyph: CardGlyphMark? = null

private fun cardGlyphMark(context: Context): CardGlyphMark? {
    cachedCardGlyph?.let { return it }
    val bitmap = runCatching {
        BitmapFactory.decodeResource(context.resources, R.drawable.launcher_monochrome)
    }.getOrNull() ?: return null
    if (bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) return null
    // One bulk read, then a stepped scan for the visible bounds (the lyric
    // painter's glyphMark does the same): the crop is what lets a 432px icon
    // asset sit at card size without shrinking the mark into its padding.
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    var minX = bitmap.width
    var minY = bitmap.height
    var maxX = -1
    var maxY = -1
    val step = 2
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            if ((pixels[y * bitmap.width + x] ushr 24) != 0) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            x += step
        }
        y += step
    }
    val bounds = if (maxX >= 0) {
        Rect(minX, minY, maxX + step, maxY + step)
    } else {
        Rect(0, 0, bitmap.width, bitmap.height)
    }
    return CardGlyphMark(bitmap.asImageBitmap(), bounds).also { cachedCardGlyph = it }
}

/** Seven weekday bars, 48x40dp: the busiest day in full white, the rest at 90%. */
@Composable
private fun SparklineAsset(bars: List<Float>) {
    val peak = bars.indices.maxByOrNull { bars[it] } ?: -1
    Row(
        Modifier
            .width(48.dp)
            .height(40.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        bars.forEachIndexed { index, fraction ->
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight(fraction.coerceIn(0.05f, 1f))
                    .clip(RoundedCornerShape(Radius.full))
                    .background(
                        if (index == peak) Color.White else CARD_INK.copy(alpha = 0.9f),
                    ),
            )
        }
    }
}

@Composable
private fun CoverAsset(url: String?, circle: Boolean) {
    val shape = if (circle) CircleShape else RoundedCornerShape(Radius.artwork)
    Box(
        Modifier
            .size(48.dp)
            .clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        DesignCoverImage(url, Modifier.fillMaxSize()) {
            if (circle) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.07f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon(
                        "user",
                        size = 24.dp,
                        tint = CARD_INK.copy(alpha = 0.8f),
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF26262B)),
                )
            }
        }
        if (!circle) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(Radius.artwork)),
            )
        }
    }
}

@Composable
private fun AlbumAsset(url: String?, fill: Color) {
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(Radius.artwork)),
        contentAlignment = Alignment.Center,
    ) {
        DesignCoverImage(url, Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(Radius.artwork)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(34.dp)) {
                    val radius = size.minDimension / 2f
                    drawCircle(color = CARD_INK.copy(alpha = 0.8f), radius = radius)
                    drawCircle(
                        color = fill.copy(alpha = 0.55f),
                        radius = radius * 0.78f,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(
                        color = fill.copy(alpha = 0.55f),
                        radius = radius * 0.58f,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(color = fill, radius = radius * 0.34f)
                }
            }
        }
    }
}
