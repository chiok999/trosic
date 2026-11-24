package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.core.deezer.HomePageItem
import app.trosic.core.deezer.HomePageItemType
import app.trosic.core.deezer.Track
import coil.compose.SubcomposeAsyncImage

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
fun CoverArt(url: String?, size: Dp, modifier: Modifier = Modifier, cornerRadius: Dp? = null) {
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius ?: size * 0.06f))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentScale = ContentScale.Crop,
        loading = {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
                CircularProgressIndicator(modifier = Modifier.size(size / 4), strokeWidth = 2.dp)
            }
        },
        error = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(size)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Icon(
                    imageVector = IconMusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(size / 3),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        },
    )
}

/** A home-page tile: art on top, title and subtitle under it. */
@Composable
fun Tile(item: HomePageItem, onClick: () -> Unit) {
    // Read once into locals: these are computed properties, so the compiler will not smart
    // cast them across the null check, and reading them twice would run the getter twice.
    val subtitle = item.subtitle
    val canOpen = when (item.type) {
        HomePageItemType.FLOW -> item.flow != null
        HomePageItemType.SMARTTRACKLIST -> item.smartTrackList?.let {
            !it.id.isNullOrBlank() || it.tracks.isNotEmpty()
        } == true
        HomePageItemType.PLAYLIST -> !item.playlist?.id.isNullOrBlank()
        HomePageItemType.ARTIST -> !item.artist?.id.isNullOrBlank()
        HomePageItemType.CHANNEL -> !item.channel?.target.isNullOrBlank()
        HomePageItemType.ALBUM -> !item.album?.id.isNullOrBlank()
        HomePageItemType.SHOW -> !item.show?.id.isNullOrBlank()
    }
    Column(
        modifier = Modifier
            .width(150.dp)
            .then(if (canOpen) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (item.type == HomePageItemType.ARTIST) {
            Box(modifier = Modifier.size(150.dp).clip(CircleShape)) {
                CoverArt(url = item.imageUrl, size = 150.dp)
            }
        } else {
            CoverArt(url = item.imageUrl, size = 150.dp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title ?: "",
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
            .padding(vertical = 8.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(url = track.albumArt?.full, size = 44.dp)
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
            .padding(vertical = 8.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (circle) {
            Box(modifier = Modifier.size(48.dp).clip(CircleShape)) {
                CoverArt(url = imageUrl, size = 48.dp)
            }
        } else {
            CoverArt(url = imageUrl, size = 48.dp)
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onExpand)
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(url = item.coverUrl, size = 42.dp, cornerRadius = 8.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onTogglePlay) {
                Icon(
                    imageVector = if (playing) IconPause else IconPlay,
                    contentDescription = if (playing) "Pause" else "Play",
                )
            }
            IconButton(onClick = onNext) {
                Icon(IconNext, contentDescription = "Next track")
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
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
