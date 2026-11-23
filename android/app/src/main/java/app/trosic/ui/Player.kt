package app.trosic.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.trosic.core.lyrics.LyricsLookup
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The full-screen player.
 *
 * The layout follows the mobile reference: a full-bleed gradient taken from the artwork, the
 * cover as large as the space allows, a hairline seek bar, and a transport row whose play
 * button is a solid white circle. The control *semantics* come from the desktop client, which
 * has had longer to get them right: shuffle and repeat are both toggles with a visible on-state,
 * repeat cycles off -> all -> one -> off, and there is no stop button because pause is stop.
 *
 * Every control here drives something real. The reference designs also carry a sleep timer, a
 * device picker and a share button; none of those exist in this app, and a control that cannot
 * work is worse than no control, so they are absent rather than greyed out.
 */
@Composable
internal fun NowPlayingScreen(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lyrics: LyricsLookup?,
    onClose: () -> Unit,
) {
    // Two flags rather than one, because the reference treats lyrics and the queue as independent
    // panels and neither is the default: with both closed the artwork gets the whole middle of
    // the screen, which is the point of opening the player at all.
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    val positionMs = rememberTickingPosition(actions?.controller, snapshot.playing)
    val gradient = rememberArtworkGradient(snapshot.nowPlaying.coverUrl)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradient))
            .systemBarsPadding(),
    ) {
        PlayerHeader(
            subtitle = snapshot.nowPlaying.subtitle,
            hasTrack = snapshot.hasItem,
            onClose = onClose,
        )

        // The artwork absorbs every difference between a small phone and a large one, so the
        // fixed-height blocks below always fit.
        ArtworkPane(
            url = snapshot.nowPlaying.coverUrl,
            enabled = actions != null,
            onSwipeLeft = { actions?.next() },
            onSwipeRight = { actions?.previous() },
            modifier = Modifier.weight(1f),
        )

        TrackInfo(nowPlaying = snapshot.nowPlaying, hasTrack = snapshot.hasItem)

        // A failed stream and a paused one are otherwise identical: the transport sits still and
        // nothing says why. This is the line that would have named "no Deezer resolver
        // installed" on the device instead of leaving an infinite spinner to guess at.
        snapshot.error?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                color = FailureText,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        SeekBar(
            positionMs = positionMs,
            durationMs = snapshot.durationMs,
            enabled = actions != null && snapshot.durationMs > 0L,
            onSeek = { actions?.seekTo(it) },
        )
        Spacer(Modifier.height(16.dp))

        TransportRow(snapshot = snapshot, actions = actions)

        Spacer(Modifier.height(24.dp))
        PanelToggles(
            showLyrics = showLyrics,
            showQueue = showQueue,
            onLyrics = {
                showLyrics = !showLyrics
                if (showLyrics) showQueue = false
            },
            onQueue = {
                showQueue = !showQueue
                if (showQueue) showLyrics = false
            },
        )

        if (showLyrics) {
            LyricsPanel(
                // Recomputed per track, not per tick: the panel asks once and then only reads
                // the position it is handed.
                state = rememberLyrics(
                    lookup = lyrics,
                    trackId = snapshot.nowPlaying.trackId,
                    title = snapshot.nowPlaying.title,
                    artist = snapshot.nowPlaying.subtitle ?: "",
                    durationMs = snapshot.durationMs,
                ),
                positionMs = positionMs,
                onSeek = { actions?.seekTo(it) },
                modifier = Modifier.weight(1f),
            )
        } else if (showQueue) {
            QueueList(snapshot = snapshot, actions = actions)
        }

        Spacer(Modifier.height(12.dp))
    }
}

// --------------------------------------------------------------------------- chrome

/**
 * Close, a caption, and a balancing spacer.
 *
 * The reference puts a "playing from playlist" line here. This app starts a queue from a plain
 * list tap and never carries the source name into the session, so there is no honest value to
 * print - the artist stands in until it does.
 */
@Composable
private fun PlayerHeader(subtitle: String?, hasTrack: Boolean, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(IconClose, contentDescription = "Close player", tint = OnArtwork)
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "NOW PLAYING",
                color = OnArtworkMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
            )
            Text(
                text = when {
                    !subtitle.isNullOrBlank() -> subtitle
                    hasTrack -> ""
                    else -> "Nothing playing"
                },
                color = OnArtwork,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Balances the close button so the caption stays optically centred.
        Spacer(Modifier.size(48.dp))
    }
}

/**
 * The cover, as large as the remaining space allows, and the swipe target for skipping.
 *
 * Swiping is the gesture the reference uses for next and previous, and it is the one worth
 * keeping on a phone: it is reachable one-handed at the centre of the screen, where the
 * transport's skip buttons are not.
 */
@Composable
private fun ArtworkPane(
    url: String?,
    enabled: Boolean,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        // The reference sizes the cover to the width minus its margins and caps it at 400, so a
        // tablet does not get a metre of album art. Whichever axis is shorter wins.
        val side = minOf(maxWidth, maxHeight).coerceAtMost(400.dp)

        // Accumulated across the drag and acted on once at the end, so a slow deliberate swipe
        // and a flick both land on a single skip rather than a burst of them.
        var drag by remember { mutableStateOf(0f) }
        val scale by animateFloatAsState(
            targetValue = if (abs(drag) > 24f) 0.94f else 1f,
            label = "artworkSwipe",
        )

        Box(
            modifier = Modifier
                .size(side)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (enabled) {
                        Modifier.pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { drag = 0f },
                                onDragEnd = {
                                    if (drag < -120f) onSwipeLeft() else if (drag > 120f) onSwipeRight()
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { _, amount -> drag += amount }
                        }
                    } else {
                        Modifier
                    },
                )
                .shadow(elevation = 24.dp, shape = RoundedCornerShape(4.dp))
                .clip(RoundedCornerShape(4.dp)),
        ) {
            // 4dp rather than CoverArt's proportional default: at this size the proportional
            // radius is over 20dp, and the reference is deliberately near-square.
            CoverArt(url = url, size = side, cornerRadius = 4.dp)
        }
    }
}

@Composable
private fun TrackInfo(nowPlaying: NowPlaying, hasTrack: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
    ) {
        Text(
            text = if (hasTrack) nowPlaying.title else "Nothing playing",
            color = OnArtwork,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = nowPlaying.subtitle ?: "",
            color = OnArtworkMuted,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// --------------------------------------------------------------------------- seek bar

/**
 * The timeline: a 3dp hairline, a thumb that grows while it is being dragged, and the clock on
 * either side.
 *
 * The right-hand clock doubles as the reference's "show time left" switch - tapping it flips
 * between the track length and what remains, which is the reading most people want while
 * something is actually playing.
 */
@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    var showRemaining by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var trackSize by remember { mutableStateOf(IntSize.Zero) }

    val known = durationMs > 0L
    val fraction = (dragFraction ?: if (known) positionMs.toFloat() / durationMs else 0f)
        .coerceIn(0f, 1f)
    val thumbDp by animateFloatAsState(
        targetValue = if (dragging) 14f else 10f,
        label = "seekThumb",
    )

    fun seekAt(x: Float) {
        if (!enabled || trackSize.width <= 0) return
        val at = (x / trackSize.width).coerceIn(0f, 1f)
        dragFraction = at
        onSeek((at * durationMs).toLong())
    }

    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        // The visible bar is 3dp; the hit area is 24dp, because a 3dp target cannot be grabbed
        // by a thumb and a slider that is hard to grab does not get used.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .onSizeChanged { trackSize = it }
                .then(
                    if (enabled) {
                        Modifier
                            .pointerInput(durationMs) {
                                detectTapGestures { offset -> seekAt(offset.x) }
                            }
                            .pointerInput(durationMs) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        dragging = true
                                        seekAt(offset.x)
                                    },
                                    onDragEnd = {
                                        dragging = false
                                        dragFraction = null
                                    },
                                    onDragCancel = {
                                        dragging = false
                                        dragFraction = null
                                    },
                                ) { change, _ -> seekAt(change.position.x) }
                            }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(SeekTrack),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(OnArtwork),
            )
            if (known) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .size(thumbDp.dp)
                            .clip(CircleShape)
                            .background(OnArtwork),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatClock(positionMs / 1000),
                color = OnArtworkMuted,
                fontSize = 11.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    !known -> ""
                    showRemaining ->
                        "-" + formatClock((durationMs - positionMs).coerceAtLeast(0L) / 1000)
                    else -> formatClock(durationMs / 1000)
                },
                color = OnArtworkMuted,
                fontSize = 11.sp,
                modifier = Modifier.then(
                    if (known) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures { showRemaining = !showRemaining }
                        }
                    } else {
                        Modifier
                    },
                ),
            )
        }
    }
}

// --------------------------------------------------------------------------- transport

/**
 * Shuffle - previous - play - next - repeat.
 *
 * The order is the desktop client's, which is also the reference's once its sleep timer is
 * swapped for repeat. Both toggles announce their state the same way: the accent tint plus a dot
 * under the icon, so an on-state reads at a glance rather than only on a second look.
 */
@Composable
private fun TransportRow(snapshot: PlayerSnapshot, actions: PlayerActions?) {
    val live = actions != null && snapshot.hasItem
    val accent = MaterialTheme.colorScheme.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportToggle(
            icon = IconShuffle,
            label = if (snapshot.shuffle) "Shuffle on" else "Shuffle off",
            on = snapshot.shuffle,
            enabled = live,
            accent = accent,
            onClick = { actions?.toggleShuffle() },
        )

        IconButton(onClick = { actions?.previous() }, enabled = live) {
            Icon(
                IconPrevious,
                contentDescription = "Previous track",
                tint = if (live) OnArtwork else OnArtworkDisabled,
                modifier = Modifier.size(28.dp),
            )
        }

        PlayButton(playing = snapshot.playing, enabled = live, onClick = { actions?.togglePlay() })

        IconButton(onClick = { actions?.next() }, enabled = live) {
            Icon(
                IconNext,
                contentDescription = "Next track",
                tint = if (live) OnArtwork else OnArtworkDisabled,
                modifier = Modifier.size(28.dp),
            )
        }

        TransportToggle(
            icon = if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) IconRepeatOne else IconRepeat,
            label = when (snapshot.repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repeat one"
                Player.REPEAT_MODE_ALL -> "Repeat all"
                else -> "Repeat off"
            },
            on = snapshot.repeatMode != Player.REPEAT_MODE_OFF,
            enabled = live,
            accent = accent,
            onClick = { actions?.cycleRepeat() },
        )
    }
}

/** A shuffle or repeat button: accent tint and a dot when on, muted when off. */
@Composable
private fun TransportToggle(
    icon: ImageVector,
    label: String,
    on: Boolean,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> OnArtworkDisabled
            on -> accent
            else -> OnArtworkMuted
        },
        label = "transportTint",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (on && enabled) accent else Color.Transparent),
        )
    }
}

/**
 * The play/pause circle.
 *
 * Solid white with the glyph knocked out in a dark tone, which is what keeps it legible over a
 * gradient that changes with every track. It scales down while pressed, because this is the one
 * control on the screen that gets tapped without looking.
 *
 * `clickable` with a null indication rather than a raw gesture detector: the reference's press
 * animation is the visual feedback, but the node still needs real semantics for TalkBack.
 */
@Composable
private fun PlayButton(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        label = "playPress",
    )

    Box(
        modifier = Modifier
            .size(68.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (enabled) OnArtwork else OnArtworkDisabled)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (playing) IconPause else IconPlay,
            contentDescription = if (playing) "Pause" else "Play",
            tint = GlyphOnWhite,
            modifier = Modifier.size(28.dp),
        )
    }
}

/**
 * The lyrics and queue switches, which take the place of the reference's device and share row.
 *
 * Those two are the panels the desktop client puts on the right of its player bar, and they are
 * the ones this app can actually open.
 */
@Composable
private fun PanelToggles(
    showLyrics: Boolean,
    showQueue: Boolean,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PanelToggle(
            icon = IconLyrics,
            label = "Lyrics",
            on = showLyrics,
            accent = accent,
            onClick = onLyrics,
        )
        PanelToggle(
            icon = IconQueue,
            label = "Queue",
            on = showQueue,
            accent = accent,
            onClick = onQueue,
        )
    }
}

@Composable
private fun PanelToggle(
    icon: ImageVector,
    label: String,
    on: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (on) accent else OnArtworkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

// --------------------------------------------------------------------------- artwork tint

/** Foreground over the artwork-derived gradient. Fixed, because the gradient is not. */
private val OnArtwork = Color(0xFFFFFFFF)
private val OnArtworkMuted = Color(0xB3FFFFFF)
private val OnArtworkDisabled = Color(0x59FFFFFF)
private val SeekTrack = Color(0x4DFFFFFF)

/**
 * Readable over an arbitrary artwork gradient, which is why this is not the app's error red:
 * `#FF6B6B` disappears against a warm sleeve.
 */
private val FailureText = Color(0xFFFFD9A0)

/** The reference's teal, used until the artwork has loaded or when there is none. */
private val FallbackGradient = listOf(Color(0xFF246F6A), Color(0xFF1F3A3A), Color(0xFF152E2B))

/** The dark tone the play glyph is knocked out in. */
private val GlyphOnWhite = Color(0xFF152E2B)

/** How many pixels a side the artwork is sampled down to before its colour is taken. */
private const val SWATCH = 12

/**
 * Builds the background gradient from the cover.
 *
 * The reference notes that a real app picks the top colour from the artwork rather than
 * hard-coding it, and that is the change that makes the screen feel like it belongs to the track
 * instead of to the app.
 *
 * Sampling runs on a thumbnail and off the main thread. Any failure - no artwork yet, a drawable
 * with no intrinsic size, a recycled bitmap - falls back to the reference palette, so the screen
 * is never left unstyled while an album loads.
 */
@Composable
private fun rememberArtworkGradient(url: String?): List<Color> {
    val state = rememberAsyncImagePainter(model = url).state
    var gradient by remember(url) { mutableStateOf(FallbackGradient) }

    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Success) {
            val sampled = withContext(Dispatchers.Default) { gradientFrom(state.result.drawable) }
            gradient = sampled ?: FallbackGradient
        }
    }
    return gradient
}

/**
 * One dominant tone, turned into three stops: lit at the top, near-black at the bottom.
 *
 * Drawn into a copy of the drawable rather than the cached one: `setBounds` mutates, and the
 * same drawable is what Coil paints on screen.
 */
private fun gradientFrom(source: Drawable): List<Color>? {
    val width = source.intrinsicWidth
    val height = source.intrinsicHeight
    if (width <= 0 || height <= 0) return null
    val drawable = source.constantState?.newDrawable()?.mutate() ?: return null

    return try {

        val swatch = Bitmap.createBitmap(SWATCH, SWATCH, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, SWATCH, SWATCH)
        drawable.draw(Canvas(swatch))

        var r = 0L
        var g = 0L
        var b = 0L
        for (y in 0 until SWATCH) {
            for (x in 0 until SWATCH) {
                val pixel = swatch.getPixel(x, y)
                r += (pixel shr 16) and 0xFF
                g += (pixel shr 8) and 0xFF
                b += pixel and 0xFF
            }
        }
        swatch.recycle()

        val count = (SWATCH * SWATCH).toLong()
        val avgR = (r / count).toFloat()
        val avgG = (g / count).toFloat()
        val avgB = (b / count).toFloat()

        // An averaged cover is usually muddy, so lift the chroma back out of it: without this a
        // grey-and-white sleeve produces a grey screen.
        val luma = 0.299f * avgR + 0.587f * avgG + 0.114f * avgB
        fun saturate(value: Float): Int =
            (luma + (value - luma) * 1.45f).coerceIn(0f, 255f).roundToInt()

        val top = Color(saturate(avgR), saturate(avgG), saturate(avgB))
        listOf(top, darken(top, 0.42f), darken(top, 0.16f))
    } catch (t: Throwable) {
        null
    }
}

private fun darken(color: Color, factor: Float): Color =
    Color(color.red * factor, color.green * factor, color.blue * factor)
