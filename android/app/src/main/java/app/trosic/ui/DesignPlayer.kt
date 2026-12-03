package app.trosic.ui

import app.trosic.StreamInfoLog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLine
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.activeLineAt
import kotlin.math.pow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** Full-screen overlay matching the prototype's constrained, shrinking artwork player. */
@Composable
internal fun BoxScope.TrosicFullPlayer(
    visible: Boolean,
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lyrics: LyricsLookup?,
    liked: Boolean,
    onClose: () -> Unit,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    onShare: () -> Unit,
    onSleep: () -> Unit,
    onCast: (() -> Unit)?,
    onPrevious: () -> Unit = {},
    onPlayPause: () -> Unit = {},
    onNext: () -> Unit = {},
    /** Tapped artist name → artist id to open. Null when artist names are not tappable. */
    onArtistTap: ((String) -> Unit)? = null,
    /** (artist id, artist name) pairs for the currently playing track, from Deezer data. */
    artists: List<Pair<String, String>> = emptyList(),
    /** Album title, shown next to the artist as "Artist • Album". */
    albumTitle: String = "",
) {
        AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.Center)
            .fillMaxSize()
            .widthIn(max = 430.dp)
            .zIndex(60f),
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(designMotionDuration(420), easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(designMotionDuration(420), easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ),
    ) {
        val positionMs = rememberTickingPosition(actions?.controller, snapshot.playing)
        val lyricState = rememberLyrics(
            lookup = lyrics,
            trackId = snapshot.nowPlaying.trackId,
            title = snapshot.nowPlaying.title,
            artist = snapshot.nowPlaying.subtitle.orEmpty(),
            durationMs = snapshot.durationMs,
        )
        var showLyrics by remember(snapshot.nowPlaying.trackId) { mutableStateOf(false) }
        var seekFraction by remember(snapshot.nowPlaying.trackId) { mutableStateOf<Float?>(null) }
        var seekSize by remember { mutableStateOf(IntSize.Zero) }
        val actualFraction = if (snapshot.durationMs > 0L) {
            (seekFraction ?: positionMs.toFloat() / snapshot.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val flipDegrees by animateFloatAsState(
            targetValue = if (showLyrics) 180f else 0f,
            animationSpec = tween(designMotionDuration(550), easing = CubicBezierEasing(.3f, .8f, .3f, 1f)),
            label = "playerFlip",
        )
        val density = LocalDensity.current
        val art = designArt(snapshot.nowPlaying.title)
        val currentId = snapshot.nowPlaying.trackId
        val active = actions != null && snapshot.hasItem

        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFFF3F3F5))
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 36.dp, end = 36.dp, top = 18.dp, bottom = 20.dp),
        ) {
            // Top row: title left, heart right
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    snapshot.nowPlaying.title.ifBlank { "Nothing playing" }.uppercase(),
                    style = TextStyle(
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1D1B2B),
                        lineHeight = 38.sp,
                    ),
                    maxLines = 1,
                )
                PlayerIconButton(
                    icon = "heart",
                    description = if (liked) "Remove from favourites" else "Add to favourites",
                    onClick = onLike,
                    size = 30.dp,
                    tint = Color(0xFF2D2269),
                    filled = liked,
                )
            }

            // Artist line below title: "Artist • Album"
            val artistParts = mutableListOf<String>()
            if (artists.isNotEmpty()) {
                artistParts.add(artists.joinToString(", ") { it.second })
            } else {
                val subtitle = snapshot.nowPlaying.subtitle.orEmpty()
                if (subtitle.isNotBlank()) artistParts.add(subtitle)
            }
            if (albumTitle.isNotBlank()) artistParts.add(albumTitle)
            val artistLine = artistParts.joinToString(" • ")
            if (artistLine.isNotBlank()) {
                Text(
                    artistLine,
                    style = TextStyle(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Normal,
                        color = Color(0xFF1D1B2B),
                        lineHeight = 23.sp,
                    ),
                    modifier = Modifier.padding(top = 44.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Format badge pill
            Box(
                Modifier
                    .size(115.dp, 28.dp)
                    .background(Color(0xFFDDDAEF))
                    .clip(RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "MP3 128 kbps",
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        color = Color(0xFF1D1B2B),
                    ),
                )
            }

            // Spacer before artwork
            Spacer(Modifier.height(24.dp))

            // Artwork (unchanged from original)
            BoxWithConstraints(
                Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                val sizeModifier = Modifier.widthIn(max = 272.dp).fillMaxWidth()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                Box(
                    sizeModifier.graphicsLayer {
                        rotationY = flipDegrees
                        cameraDistance = 12f * density.density
                    },
                ) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer { alpha = if (flipDegrees <= 90f) 1f else 0f }
                            .clip(RoundedCornerShape(24.dp)).background(art.color).artCircle(art)
                            .padding(20.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        DesignCoverImage(
                            snapshot.nowPlaying.coverUrl,
                            Modifier.fillMaxSize(),
                            fallback = { },
                        )
                        Text(
                            snapshot.nowPlaying.title.uppercase(),
                            style = TrosicType.playerCoverLabel,
                            color = art.onColor(),
                            modifier = Modifier.fillMaxWidth(.70f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PlayerLyricsFace(
                        state = lyricState,
                        positionMs = positionMs,
                        onSeek = { actions?.seekTo(it) },
                        art = art,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            rotationY = 180f
                            alpha = if (flipDegrees > 90f) 1f else 0f
                        },
                    )
                }
            }

            // Spacer before progress bar
            Spacer(Modifier.height(24.dp))

            // Progress bar
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .onSizeChanged { seekSize = it }
                    .pointerInput(currentId, snapshot.durationMs, seekSize) {
                        detectTapGestures { point ->
                            val duration = snapshot.durationMs
                            if (duration > 0 && seekSize.width > 0) {
                                val fraction = (point.x / seekSize.width).coerceIn(0f, 1f)
                                actions?.seekTo((fraction * duration).toLong())
                            }
                        }
                    }
                    .pointerInput(currentId, snapshot.durationMs, seekSize) {
                        detectHorizontalDragGestures(
                            onDragStart = { point ->
                                if (snapshot.durationMs > 0L && seekSize.width > 0) {
                                    seekFraction = (point.x / seekSize.width).coerceIn(0f, 1f)
                                    actions?.seekTo((seekFraction!! * snapshot.durationMs).toLong())
                                }
                            },
                            onDragEnd = { seekFraction = null },
                            onDragCancel = { seekFraction = null },
                        ) { change, _ ->
                            if (snapshot.durationMs > 0L && seekSize.width > 0) {
                                val fraction = (change.position.x / seekSize.width).coerceIn(0f, 1f)
                                seekFraction = fraction
                                actions?.seekTo((fraction * snapshot.durationMs).toLong())
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val trackHeight = 4.5f
                    val y = size.height / 2f
                    val fullWidth = size.width
                    val fillWidth = fullWidth * actualFraction
                    // Unplayed track
                    drawRoundRect(
                        color = Color(0xFFE5E3EC),
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(fullWidth, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    // Completed track
                    drawRoundRect(
                        color = Color(0xFF312668),
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(fillWidth.coerceAtLeast(0f), trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    // Thumb
                    if (snapshot.durationMs > 0L) {
                        val thumbX = fillWidth.coerceIn(0f, fullWidth)
                        drawCircle(
                            color = Color(0xFF2D2269),
                            radius = 8f,
                            center = Offset(thumbX, y),
                        )
                    }
                }
            }

            // Times
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    formatClock(positionMs / 1000L),
                    style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                )
                Text(
                    if (snapshot.durationMs > 0L) formatClock(snapshot.durationMs / 1000L) else "0:00",
                    style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                )
            }

            // Controls row: shuffle, prev, pause, next, repeat
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                PlayerIconButton(
                    icon = "shuffle",
                    description = "Shuffle",
                    onClick = { actions?.toggleShuffle() ?: Unit },
                    size = 32.dp,
                    tint = Color(0xFF2D2269),
                )
                PlayerIconButton(
                    icon = "prev",
                    description = "Previous track",
                    onClick = onPrevious,
                    size = 26.dp,
                    tint = Color(0xFF1D1B2B),
                )
                Box(
                    Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2D2269))
                        .pressScale(.92f, { onPlayPause() }),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon(
                        icon = "pause",
                        size = 26.dp,
                        tint = Color.White,
                        filled = true,
                    )
                }
                PlayerIconButton(
                    icon = "next",
                    description = "Next track",
                    onClick = onNext,
                    size = 26.dp,
                    tint = Color(0xFF1D1B2B),
                )
                PlayerIconButton(
                    icon = "repeat",
                    description = "Repeat",
                    onClick = { actions?.cycleRepeat() ?: Unit },
                    size = 28.dp,
                    tint = Color(0xFF1D1B2B),
                )
            }

            // Bottom tool row: Lyrics, Queue, Timer, Devices
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.align(Alignment.CenterHorizontally)) {
                    PlayerIconButton(
                        icon = "lyrics",
                        description = "Lyrics",
                        onClick = { showLyrics = !showLyrics },
                        size = 26.dp,
                        tint = Color(0xFF2D2269),
                    )
                    Text(
                        "Lyrics",
                        style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                    )
                }
                Column(Modifier.align(Alignment.CenterHorizontally)) {
                    PlayerIconButton(
                        icon = "list",
                        description = "Open queue",
                        onClick = onQueue,
                        size = 26.dp,
                        tint = Color(0xFF1D1B2B),
                    )
                    Text(
                        "Queue",
                        style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                    )
                }
                Column(Modifier.align(Alignment.CenterHorizontally)) {
                    PlayerIconButton(
                        icon = "clock",
                        description = "Timer",
                        onClick = onSleep,
                        size = 26.dp,
                        tint = Color(0xFF1D1B2B),
                    )
                    Text(
                        "Timer",
                        style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                    )
                }
                Column(Modifier.align(Alignment.CenterHorizontally)) {
                    PlayerIconButton(
                        icon = "cast",
                        description = "Devices",
                        onClick = { onCast?.invoke() ?: Unit },
                        size = 26.dp,
                        tint = Color(0xFF2D2269),
                    )
                    Text(
                        "Devices",
                        style = TextStyle(fontSize = 14.sp, color = Color(0xFF555555)),
                    )
                }
            }

            // Home indicator
            Box(
                Modifier
                    .size(175.dp, 7.dp)
                    .background(Color.Black)
                    .clip(RoundedCornerShape(3.5.dp)),
                contentAlignment = Alignment.Center,
            )
        }
    }
@Composable
private fun PlayerIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    tint: Color = T.c.t1,
    filled: Boolean = false,
) {
    Box(Modifier.size(size).clip(CircleShape).pressScale(.92f, onClick), contentAlignment = Alignment.Center) {
        TrosicIcon(icon, size = 20.dp, tint = tint, filled = filled, contentDescription = description)
    }
}

@Composable
private fun PlayerTransportButton(
    icon: String,
    width: androidx.compose.ui.unit.Dp,
    active: Boolean = false,
    enabled: Boolean,
    filled: Boolean = false,
    iconSize: androidx.compose.ui.unit.Dp = 23.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(width, 56.dp).clip(CircleShape)
            .pressScale(.92f, onClick, enabled = enabled),
        contentAlignment = Alignment.Center,
    ) {
        TrosicIcon(icon, size = iconSize, tint = when {
            active -> T.c.brand
            // "Disabled" is the third-grey tint and means "you cannot use this". Shuffle and
            // repeat are always usable; when they are simply switched off they belong in the
            // normal secondary tone. Listing "repeat" alone here also missed "repeat_one", so
            // repeat-one in its off state would have been tinted as if it were inert.
            !enabled -> T.c.t3
            else -> T.c.t1
        }, filled = filled, contentDescription = icon.replace('_', ' '))
    }
}

@Composable
private fun PlayerLyricsFace(
    state: LyricsUi,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    art: DesignArt,
    modifier: Modifier = Modifier,
) {
    // Relative luminance of the frame colour (WCAG definition, sRGB), used to pick text
    // colour with sufficient contrast on all 8 DESIGN_PALETTE colours.
    fun Color.relativeLuminance(): Float {
        fun lin(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * lin(red / 255f) + 0.7152f * lin(green / 255f) + 0.0722f * lin(blue / 255f)
    }
    val bgLum = art.color.relativeLuminance()
    val activeTextColor = if (bgLum > 0.1791f) Color.Black else Color.White
    val inactiveTextColor = activeTextColor.copy(alpha = 0.8f)
    val cardColor = art.color
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(cardColor).artCircle(art).padding(horizontal = 22.dp, vertical = 26.dp),
    ) {
        when (state) {
            LyricsUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = T.c.brand, strokeWidth = 2.dp)
            }
            LyricsUi.None -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No lyrics found for this track", style = TrosicType.settingSub, color = activeTextColor, textAlign = TextAlign.Center)
            }
            is LyricsUi.Ready -> {
                val hit = state.hit
                when {
                    hit.instrumental -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("This track is instrumental", style = TrosicType.settingSub, color = activeTextColor, textAlign = TextAlign.Center)
                    }
                    hit.synced -> SyncedPlayerLyrics(hit, positionMs, onSeek, activeTextColor, inactiveTextColor, cardColor)
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        hit.plain.lines().forEach { line ->
                            Text(line, style = TrosicType.lyricLine, color = inactiveTextColor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedPlayerLyrics(
    hit: LyricsHit,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    activeTextColor: Color,
    inactiveTextColor: Color,
    fadeColor: Color,
) {
    val active = hit.activeLineAt(positionMs)
    val listState = rememberLazyListState()
    // Reduced motion means no animation anywhere, lyrics included. Every other animation in the
    // app goes through designMotionDuration, which returns 0 when reduced; this scrolled fully
    // animated regardless, which was the one place the preference was ignored.
    val reduceMotion = LocalReduceMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Half the card above and below, so the first and last lines can also reach the middle.
        // Without it the list stops at the last line and the last lines can never be centred.
        val inset = maxHeight / 2f
        // The same padding in PIXELS. The scroll API speaks pixels: `viewportSize` and item sizes
        // from `LazyListState.layoutInfo` are px, so the padding has to be px too before it enters
        // the arithmetic. Converting here, once, is what stops the two units meeting again.
        val insetPx = with(LocalDensity.current) { inset.toPx() }
        // Scroll when the active index changes, and when the sheet itself changes.
        //
        // Keyed on `identity` - a value that differs for every new sheet - rather than on `hit`.
        // `LyricsHit` is a data class, so two different tracks whose sheets happen to compare equal
        // are indistinguishable by `==`, and keying on the object would restart the scroll on every
        // recomposition that rebuilt an equal one. Keying on a monotone identity gets the intent
        // exactly: a new sheet re-centres from the start, an equal one never does.
        //
        // Without that second key the scroll survives a track change whose first active index
        // matches the previous track's, because `active` alone does not change - and the new
        // sheet is then rendered at the old sheet's offset, with the live line off-centre. That is
        // reachable by skipping tracks, which is exactly when nobody is looking for a layout bug.
        // The padding is part of the key as well: it changes when the card resizes - a rotation,
        // or a font-scale change big enough to move the card's height. The offset that centres a
        // line is computed from the padding, so without this a resize leaves the line off-centre
        // by half the height delta until the active index happens to change. The key is the pixel
        // value, not the Dp: the padding can also move without its Dp changing, when the display
        // density changes, and it is the pixel value the offset is actually built from.
        val identity = remember(hit) { nextLyricSheetIdentity() }
        LaunchedEffect(identity, active, insetPx) {
            if (active < 0) return@LaunchedEffect
            centerActiveLine(listState, active, animated = !reduceMotion, insetPx = insetPx)
        }
        // The card fades at its two edges, over the outer 12% at each end, leaving the middle 76%
        // untouched so the lines above and below the active one keep their full colour.
        //
        // Declared BEFORE the list, so the text draws over the overlay. Declared after, the
        // gradient sits on top of the lyrics and washes them out - which is what made every line
        // but the active one unreadable in 1.8.4.
        //
        // At 12% of the card each, neither overlay can reach the centre where the active line
        // sits, so even a line wrapped taller than one row is clear of both.
        //
        // pointerInput(Unit) {} because a Box with a background is hit-testable and would
        // otherwise swallow taps meant for the lyrics drawn over it.
        val fade = maxHeight * .12f
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(fadeColor, fadeColor.copy(alpha = 0f)))),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(fadeColor.copy(alpha = 0f), fadeColor))),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = inset, bottom = inset),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(hit.lines) { index, line ->
                // Exactly one index is active, and it comes only from the playback position
                // compared against line timestamps - `active`, computed once above from
                // `hit.activeLineAt(positionMs)`. Nothing about layout, measurement or scrolling
                // participates in this decision.
                val isActive = index == active
                val color = when {
                    // Active: dark, and word-highlighted. Inactive: grey, whether the line has been
                    // sung or is still to come - a lyric sheet highlights what is being sung now,
                    // not what has already gone past.
                    isActive -> activeTextColor
                    else -> inactiveTextColor
                }
                Text(
                    // One Text per line, with words coloured individually when the provider gave
                    // word timings. A single Text is what makes the highlight survive wrapping:
                    // the spans index into one laid-out paragraph, so a word that begins on one row
                    // and ends on the next is still a single span. Composing a line out of several
                    // Text widgets would break at exactly that point.
                    //
                    // Only the active line is word-highlighted. On any other line the highlight
                    // would be showing where the playback head has already passed, which is
                    // precisely the noise that made every line look active.
                    text = if (isActive) {
                        line.highlighted(positionMs, activeTextColor)
                    } else {
                        AnnotatedString(line.text)
                    },
                    style = TrosicType.lyricLine,
                    color = color,
                    // A lyric wraps to as many rows as it needs. An ellipsis here hid the rest of
                    // the line being sung, which is the one thing this screen exists for.
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth().pressScale(.98f, { onSeek(line.startMs) }),
                )
            }
        }
    }
}

/**
 * A value that is different for every lyric sheet this process is shown.
 *
 * Used only as a composition key, so its value is never rendered and never compared beyond `==`.
 * A counter rather than `System.identityHashCode` or a timestamp: an int cannot collide the way a
 * hash can, and it does not depend on the clock, so two sheets created in the same millisecond are
 * still distinct.
 */
/**
 * How long the centring waits for the active line to be measured before scrolling with the height
 * it has. Short on purpose: one or two frames is a layout pass, and anything longer would be a
 * stall the user can feel. It exists so a line that is never measured cannot hang the card.
 */
private const val MEASURE_TIMEOUT_MS = 250L

private val lyricSheetCounter = java.util.concurrent.atomic.AtomicInteger(0)

private fun nextLyricSheetIdentity(): Int = lyricSheetCounter.incrementAndGet()

/**
 * The active line with the words already sung drawn darker.
 *
 * Only ever called for the active line, and only does anything when the provider supplied word
 * timings; otherwise the line reads exactly as its own colour. That is deliberate - most sheets are
 * line-synced, and a line-synced sheet has no honest way to say which word is being sung, so the
 * line stays whole rather than having a boundary invented for it.
 *
 * Returns an AnnotatedString rather than composing several Text widgets, which is what keeps it
 * correct across a wrapped row: the spans index into one laid-out paragraph.
 */
private fun LyricsLine.highlighted(positionMs: Long, sung: Color): AnnotatedString {
    if (words.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (positionMs >= word.startMs) {
                withStyle(SpanStyle(color = sung)) { append(word.text) }
            } else {
                append(word.text)
            }
            // Providers usually keep their own separators inside the word text. When they do not,
            // a space between words stops the line collapsing into one unreadable run.
            if (index != words.lastIndex &&
                !word.text.endsWith(" ") &&
                !words[index + 1].text.startsWith(" ")
            ) {
                append(" ")
            }
        }
    }
}

/**
 * Bring [index] to the vertical middle of the lyrics list.
 *
 * Model: with content padding `top = insetPx`, an item's top in viewport coordinates is
 * `insetPx - scrollOffset`, and a POSITIVE offset scrolls forward, which moves the item UP.
 *
 * To put the item's centre at the viewport centre its top must be at `(V - h) / 2`. That is
 * `(V - h) / 2 - insetPx` below where it would sit with no offset, so the offset needed is
 * `insetPx - (V - h) / 2`. Because the padding is half the viewport, that reduces to `h / 2`:
 * always positive, and proportional to the line's own height. A wrapped three-row line scrolls
 * half again as far as a two-row one, which is exactly right.
 *
 * EVERY quantity here is in PIXELS. `viewportSize` and item `size` are px, so the padding must be
 * px too - passing it as a Dp and reading `.value` mixes the two and the offset comes up short by
 * `insetPx - insetDp`, which at density 2 is half the padding. That was v1.8.6's shipped
 * behaviour: the formula was right and the units were not, so the line sat most of the way low
 * with the arithmetic looking correct on paper. The parameter is called `insetPx` for that reason.
 *
 * The height has to be the line's own measured height, not a fixed row height: a lyric that wraps
 * to three rows is three times as tall as its neighbour.
 */
private suspend fun centerActiveLine(
    state: LazyListState,
    index: Int,
    animated: Boolean,
    insetPx: Float,
) {
    // Bounds first: a seek past either end of the sheet must land on the last or first line, not
    // on an index the list does not have.
    if (index < 0 || index >= state.layoutInfo.totalItemsCount) return

    // Wait for the viewport rather than giving up on it. On the first frames after the sheet is
    // shown `viewportSize` is 0, and returning here would leave the active line uncentred for as
    // long as that track plays - this effect only re-runs when the active index changes, so there
    // is no second chance. That is one mechanism behind a line sitting low in the card.
    val viewport = snapshotFlow { state.layoutInfo.viewportSize.height }
        .firstOrNull { it > 0 }
        ?: return

    // The height is usually NOT known yet: the target of a seek is outside the laid-out window,
    // and LazyColumn only measures what is on screen. So scroll once with the best height there
    // is - 0 if unknown - and then refine. That order matters. Waiting for the height before the
    // first scroll cannot work, because the scroll is what brings the line into view in the first
    // place; it would time out on every seek across more than a screenful and land the line half
    // its height low, which is the bug this release exists to fix.
    val known = state.layoutInfo.visibleItemsInfo
        .firstOrNull { it.index == index }
        ?.size
        ?: 0
    val offset = (insetPx - (viewport - known) / 2f).roundToInt()
    if (animated) {
        state.animateScrollToItem(index, offset)
    } else {
        state.scrollToItem(index, offset)
    }

    // Now it is on screen and measured, so the offset can be computed exactly. Refine only when
    // that changes the answer: the first scroll is already correct whenever the height was known
    // (ordinary playback, where the active line has been visible for a while), and a second
    // animation for an unchanged offset is a visible double motion for nothing.
    //
    // The timeout is the loop breaker, not the expected path. If the line genuinely never gets a
    // size - a zero-height line, or a layout that settles without it - the first scroll stands
    // rather than leaving the card unresponsive.
    val measured = withTimeoutOrNull(MEASURE_TIMEOUT_MS) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo }
            .firstOrNull { items -> items.any { it.index == index && it.size > 0 } }
            ?.firstOrNull { it.index == index }
    } ?: return
    val settled = (insetPx - (viewport - measured.size) / 2f).roundToInt()
    if (settled == offset) return
    if (animated) state.animateScrollToItem(index, settled) else state.scrollToItem(index, settled)
}

/** Draws the top-right shine circle on any surface that uses [art] as its frame colour. Used by
 * both the artwork box and the lyrics card so both frames match exactly. */
internal fun Modifier.artCircle(art: DesignArt): Modifier = this.drawBehind {
    val diameter = size.width * .78f
    val circleX = size.width + size.width * .22f - diameter / 2f
    val circleY = -size.height * .18f + diameter / 2f
    drawCircle(
        if (art.light) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .14f),
        diameter / 2f,
        Offset(circleX, circleY),
    )
}
