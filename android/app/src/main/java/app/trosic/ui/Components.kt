package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.Track
import coil3.compose.SubcomposeAsyncImage

/**
 * Small composable pieces shared by the native screens.
 *
 * Nothing here fetches and nothing here holds state: the presenter decides what is on screen,
 * these draw it. Durations come from the model ([Track.durationString]) rather than being
 * re-formatted here, so the native and the Dart UIs cannot disagree about how a length reads.
 */

/**
 * Cover art, with a music note where Deezer has no picture.
 *
 * [SubcomposeAsyncImage] rather than plain `AsyncImage` so the placeholder is a real composable:
 * a blank square looks like a rendering bug, a note looks like a placeholder.
 */
@Composable
fun CoverArt(
    url: String?,
    size: Dp?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
) {
    val shape = RoundedCornerShape(cornerRadius ?: size?.times(0.06f) ?: 16.dp)
    val imageModifier = modifier
        .then(size?.let { Modifier.size(it) } ?: Modifier)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceVariant)
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        modifier = imageModifier,
        contentScale = ContentScale.Crop,
        loading = {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(
                    modifier = Modifier.size((size ?: 160.dp) / 4),
                    strokeWidth = 2.dp,
                )
            }
        },
        error = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Icon(
                    imageVector = IconMusicNote,
                    contentDescription = null,
                    modifier = Modifier.size((size ?: 160.dp) / 3),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        },
    )
}

/** Feed artwork sized like the reference: compact artist portraits, Flow moods and album cards. */
@Composable
fun Tile(
    item: HomePageItem,
    onClick: () -> Unit,
    width: Dp? = null,
    artHeight: Dp? = null,
) {
    val circular = item.type == HomePageItemType.ARTIST || item.type == HomePageItemType.FLOW
    val tileWidth = width ?: when (item.type) {
        HomePageItemType.ARTIST -> 104.dp
        HomePageItemType.FLOW -> 68.dp
        else -> 146.dp
    }
    val imageWidth = when {
        width == null && item.type == HomePageItemType.ARTIST -> 96.dp
        width == null && item.type == HomePageItemType.FLOW -> 64.dp
        else -> tileWidth
    }
    val imageHeight = artHeight ?: imageWidth
    val shape = if (circular) CircleShape else RoundedCornerShape(16.dp)
    val isPrimaryFlow = item.type == HomePageItemType.FLOW && item.title?.equals("Flow", ignoreCase = true) == true
    val fallbackColor = item.channel?.backgroundColor?.let { Color(it) } ?: when {
        isPrimaryFlow -> Color(0xFFA238FF)
        item.type == HomePageItemType.FLOW -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Column(
        modifier = Modifier
            .width(tileWidth)
            .then(if (item.isOpenable) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = if (circular) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .size(imageWidth, imageHeight)
                .align(Alignment.CenterHorizontally)
                .clip(shape)
                .background(fallbackColor)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f), shape)
                .then(
                    if (item.type == HomePageItemType.FLOW && !isPrimaryFlow) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), CircleShape)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                CoverArt(
                    url = item.imageUrl,
                    size = null,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = if (circular) minOf(imageWidth, imageHeight) / 2 else 16.dp,
                )
            } else if (item.type == HomePageItemType.ARTIST) {
                val initials = item.title.orEmpty()
                    .trim()
                    .split(Regex("\\s+"))
                    .filter { it.isNotEmpty() }
                    .take(2)
                    .mapNotNull { it.firstOrNull()?.toString() }
                    .joinToString("")
                    .uppercase()
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Icon(
                    imageVector = IconMusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(minOf(tileWidth, imageHeight) / 3),
                    tint = when {
                        isPrimaryFlow -> Color.White
                        item.type == HomePageItemType.FLOW -> MaterialTheme.colorScheme.primary
                        item.channel?.backgroundColor != null -> Color.White.copy(alpha = 0.74f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.74f)
                    },
                )
            }

            if (item.isOpenable && !circular) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = IconPlay,
                        contentDescription = "Open ${item.title.orEmpty()}",
                        modifier = Modifier.size(15.dp),
                        tint = Color.White,
                    )
                }
            }
        }
        Spacer(Modifier.height(if (circular) 7.dp else 8.dp))
        Text(
            text = item.title?.takeIf { it.isNotBlank() } ?: "Untitled",
            style = if (circular) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (circular) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
        item.subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = if (circular) 10.sp else 12.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (circular) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Two-row horizontal-grid cards, kept compact like the live Deezer mixes carousel. */
@Composable
fun CompactFeedTile(item: HomePageItem, onClick: () -> Unit) {
    val fallbackColor = item.channel?.backgroundColor?.let { Color(it) }
        ?: MaterialTheme.colorScheme.surfaceVariant
    Row(
        modifier = Modifier
            .width(265.dp)
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(fallbackColor)
            .then(if (item.isOpenable) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                CoverArt(url = item.imageUrl, size = null, modifier = Modifier.fillMaxSize(), cornerRadius = 9.dp)
            } else {
                Icon(IconMusicNote, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title?.takeIf { it.isNotBlank() } ?: "Untitled",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * One track row.
 *
 * `active` marks the row that is playing; `busy` shows a spinner while the track is being
 * resolved, because the gap between the tap and the first sample is a second or two on a cold
 * cache and reads as a dead button otherwise.
 */
@Composable
fun TrackRow(
    track: Track,
    active: Boolean,
    busy: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    val artist = track.artistString
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(vertical = 6.dp, horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(url = track.albumArt?.full, size = 46.dp, cornerRadius = 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title ?: "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            if (artist != null) {
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text(
                text = track.durationString ?: "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * One search or library row: art, two lines, and a tap.
 *
 * Deliberately not [Tile] - a grid of 150dp squares is right for a home page and hopeless for
 * a list of fifty results, where the user is scanning titles rather than covers.
 */
@Composable
fun ResultRow(
    title: String?,
    subtitle: String?,
    imageUrl: String?,
    circle: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (circle) {
            Box(modifier = Modifier.size(46.dp).clip(CircleShape)) {
                CoverArt(url = imageUrl, size = 46.dp)
            }
        } else {
            CoverArt(url = imageUrl, size = 46.dp, cornerRadius = 8.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title ?: "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle ?: "",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the player and the mini player show, read from the media item so it survives a reload. */
data class NowPlaying(
    val trackId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val coverUrl: String? = null,
)

/** Compact, always-available transport above the bottom navigation. */
@Composable
fun MiniPlayer(
    item: NowPlaying,
    playing: Boolean,
    progress: Float,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
) {
    val shape = RoundedCornerShape(17.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clickable(onClick = onExpand)
                .padding(start = 9.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(url = item.coverUrl, size = 42.dp, cornerRadius = 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface),
            ) {
                Icon(
                    imageVector = if (playing) IconPause else IconPlay,
                    contentDescription = if (playing) "Pause" else "Play",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.background,
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                Icon(
                    IconNext,
                    contentDescription = "Next track",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
