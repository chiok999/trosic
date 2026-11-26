package app.trosic.ui

import app.trosic.StreamInfoLog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLine
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.activeLineAt
import kotlinx.coroutines.flow.firstOrNull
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
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.Center).fillMaxSize().widthIn(max = 430.dp).zIndex(60f),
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
        val colors = T.c
        val art = designArt(snapshot.nowPlaying.title)
        val currentId = snapshot.nowPlaying.trackId
        val active = actions != null && snapshot.hasItem

        Column(
            Modifier.fillMaxSize()
                .background(T.c.bg)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 22.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PlayerIconButton("down", "Minimise player", onClose)
                Text("NOW PLAYING", style = TrosicType.fullLabel, color = T.c.t3, maxLines = 1)
                PlayerIconButton("share", "Share track", onShare)
            }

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
                            .clip(RoundedCornerShape(24.dp)).background(art.color)
                            .drawBehind {
                                val diameter = size.width * .78f
                                val circleX = size.width + size.width * .22f - diameter / 2f
                                val circleY = -size.height * .18f + diameter / 2f
                                drawCircle(
                                    if (art.light) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .14f),
                                    diameter / 2f,
                                    Offset(circleX, circleY),
                                )
                            }
                            .padding(20.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        DesignCoverImage(
                            snapshot.nowPlaying.coverUrl,
                            Modifier.fillMaxSize(),
                            fallback = {},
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
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            rotationY = 180f
                            alpha = if (flipDegrees > 90f) 1f else 0f
                        },
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(snapshot.nowPlaying.title.ifBlank { "Nothing playing" }, style = TrosicType.fullTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(snapshot.nowPlaying.subtitle.orEmpty(), style = TrosicType.fullArtist, color = T.c.t2, modifier = Modifier.padding(top = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    StreamInfoLog.get(currentId)?.format?.let { format ->
                        Text(format, style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                    }
                }
                PlayerIconButton(
                    icon = "heart",
                    description = if (liked) "Remove from favourites" else "Add to favourites",
                    onClick = onLike,
                    size = 42.dp,
                    tint = if (liked) T.c.brand else T.c.t2,
                    filled = liked,
                )
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.fillMaxWidth().height(24.dp).onSizeChanged { seekSize = it }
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
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val trackHeight = 4.dp.toPx()
                    val y = size.height / 2f
                    drawRoundRect(
                        color = colors.s3,
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(size.width, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    drawRoundRect(
                        color = colors.brand,
                        topLeft = Offset(0f, y - trackHeight / 2f),
                        size = Size(size.width * actualFraction, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f),
                    )
                    if (snapshot.durationMs > 0L) {
                        val radius = 7.dp.toPx()
                        val x = (size.width * actualFraction).coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
                        drawCircle(colors.shadow, radius, Offset(x, y + 1.dp.toPx()))
                        drawCircle(colors.rangeThumb, radius, Offset(x, y))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatClock(positionMs / 1000L), style = TrosicType.fullTime, color = T.c.t3, maxLines = 1)
                Text(
                    if (snapshot.durationMs > 0L) formatClock(snapshot.durationMs / 1000L) else "0:00",
                    style = TrosicType.fullTime,
                    color = T.c.t3,
                    maxLines = 1,
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(top = 8.dp).height(62.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerTransportButton("shuffle", 46.dp, active = snapshot.shuffle, enabled = active, onClick = { actions?.toggleShuffle() })
                PlayerTransportButton("prev", 56.dp, enabled = active, filled = true, iconSize = 26.dp, onClick = { actions?.previous() })
                Box(
                    Modifier.size(62.dp).clip(CircleShape).background(T.c.t1).pressScale(.93f, { actions?.togglePlay() }, enabled = active),
                    contentAlignment = Alignment.Center,
                ) {
                    TrosicIcon(
                        if (snapshot.playing) "pause" else "play",
                        size = 26.dp,
                        tint = T.c.bg,
                        filled = true,
                        modifier = if (snapshot.playing) Modifier else Modifier.offset(x = 3.dp),
                        contentDescription = if (snapshot.playing) "Pause" else "Play",
                    )
                }
                PlayerTransportButton("next", 56.dp, enabled = active, filled = true, iconSize = 26.dp, onClick = { actions?.next() })
                // The glyph has to follow the mode. cycleRepeat() walks OFF -> ALL -> ONE, and
                // this button drew the plain "repeat" glyph in all three, so "repeat all" and
                // "repeat one" looked identical and the mode could not be read off the control.
                PlayerTransportButton(
                    if (snapshot.repeatMode == Player.REPEAT_MODE_ONE) "repeat_one" else "repeat",
                    46.dp,
                    active = snapshot.repeatMode != Player.REPEAT_MODE_OFF,
                    enabled = active,
                    onClick = { actions?.cycleRepeat() },
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).drawBehind {
                    drawLine(colors.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                }.padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Active is the brand accent; inactive is the same tint as the queue and clock
                // beside it. It used to be t2 while they took the t1 default, so with lyrics off
                // the mic was visibly lighter than the two icons next to it - which reads as
                // "disabled" rather than "off".
                PlayerIconButton("lyrics", "Lyrics", onClick = { showLyrics = !showLyrics }, size = 44.dp, tint = if (showLyrics) T.c.brand else T.c.t1)
                PlayerIconButton("list", "Open queue", onQueue, size = 44.dp)
                if (onCast != null) PlayerIconButton("cast", "Output device", onCast, size = 44.dp)
                PlayerIconButton("clock", "Sleep timer", onSleep, size = 44.dp)
            }
        }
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(T.c.s1).padding(horizontal = 22.dp, vertical = 26.dp),
    ) {
        when (state) {
            LyricsUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = T.c.brand, strokeWidth = 2.dp)
            }
            LyricsUi.None -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No lyrics found for this track", style = TrosicType.settingSub, color = T.c.t3, textAlign = TextAlign.Center)
            }
            is LyricsUi.Ready -> {
                val hit = state.hit
                when {
                    hit.instrumental -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("This track is instrumental", style = TrosicType.settingSub, color = T.c.t3, textAlign = TextAlign.Center)
                    }
                    hit.synced -> SyncedPlayerLyrics(hit, positionMs, onSeek)
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        hit.plain.lines().forEach { line ->
                            Text(line, style = TrosicType.lyricLine, color = T.c.t3)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedPlayerLyrics(hit: LyricsHit, positionMs: Long, onSeek: (Long) -> Unit) {
    val active = hit.activeLineAt(positionMs)
    val listState = rememberLazyListState()
    // Reduced motion means no animation anywhere, lyrics included. This was the one animation in
    // the app that ignored the preference: every other one goes through designMotionDuration,
    // which returns 0 when reduced, while this scrolled fully animated regardless.
    val reduceMotion = LocalReduceMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Half the card above and below, so the first and last line can reach the middle too.
        // Without it the list simply stops at the end and the last lines stay pinned low, which is
        // the bottom half of the same bug as an active line stuck at the top.
        val inset = maxHeight / 2f
        // Keyed on the index alone. `positionMs` ticks several times a second, and `hit` is a data
        // class that only changes when a new sheet arrives - keying on the latter meant a
        // recomposition carrying an equal-but-new instance restarted the scroll mid-flight, which
        // is half of why the screen would not settle.
        LaunchedEffect(active) {
            if (active < 0) return@LaunchedEffect
            centerActiveLine(listState, active, animated = !reduceMotion, inset = inset)
        }
        // The card fades at its two edges, over the outer 12% at each end. The middle 76% is
        // untouched, so the lines above and below the active one keep their full colour.
        //
        // The previous version sized this at half the card, which covered the whole viewport: the
        // active line was legible only because it happened to sit at the centre where the gradient
        // reached zero, and every other line was washed towards white. That is why only one line
        // could be read - the fade, not the line colours.
        //
        // At 12% of the card each, neither overlay can reach the centre where the active line sits,
        // so even a line wrapped taller than one row is clear of both by construction.
        //
        // Both are drawn BEFORE the list. Drawn after, they would sit on top of the lyrics and wash
        // them out; the effect wanted is a card that dissolves at its edges, which means the overlay
        // must be underneath the text and above the card background, not above the text.
        //
        // pointerInput(Unit) {} because a Box with a background is hit-testable and would otherwise
        // swallow taps meant for the lyrics drawn over it.
        val fade = maxHeight * .12f
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(T.c.s1, T.c.s1.copy(alpha = 0f)))),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fade).pointerInput(Unit) {}
                .background(Brush.verticalGradient(listOf(T.c.s1.copy(alpha = 0f), T.c.s1))),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = inset, bottom = inset),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(hit.lines) { index, line ->
                val color = when (index) {
                    active -> T.c.t1
                    active + 1 -> T.c.t2
                    else -> T.c.t3
                }
                // One Text per line, with the words coloured individually when the provider gave
                // word timings. A single Text is what makes wrapping safe: the highlight is a span
                // over a range of the same laid-out text, so it flows across a row break by
                // construction. Composing the line out of several Text/Row widgets would break at
                // the wrap, which is the defect this is written to avoid.
                Text(
                    text = line.highlighted(positionMs, color, T.c.t1),
                    style = TrosicType.lyricLine,
                    // A lyric wraps to as many rows as it needs. Truncating it with an ellipsis hid
                    // the rest of the line being sung, which is the one thing this screen is for.
                    // softWrap is Text's default and is left explicit so a later tidy-up cannot
                    // quietly make it a single row again.
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth().pressScale(.98f, { onSeek(line.startMs) }),
                )
            }
        }
    }
}

/**
 * The line's text with anything already sung drawn in the active colour.
 *
 * Only does anything when the provider supplied word timings; otherwise the whole line takes
 * [baseColor] and behaves exactly as before. That is deliberate - most sheets are line-synced, and
 * a line-synced sheet has no honest way to say which word is being sung, so the line stays whole
 * rather than having a guessed boundary invented for it.
 *
 * Returning an AnnotatedString rather than composing several Text widgets is what keeps this
 * correct across a wrapped row: the spans index into one laid-out paragraph, so a word that begins
 * on the first row and ends on the second is still one span. [sung] is the colour for words whose
 * start has passed.
 */
private fun LyricsLine.highlighted(positionMs: Long, baseColor: Color, sung: Color): AnnotatedString {
    if (words.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            val isSung = positionMs >= word.startMs
            if (isSung) {
                withStyle(SpanStyle(color = sung)) { append(word.text) }
            } else {
                append(word.text)
            }
            // Providers usually keep their own separators inside the word text. When they do not,
            // a space between words stops the line collapsing into one unreadable run.
            if (index != words.lastIndex && !word.text.endsWith(" ") && !words[index + 1].text.startsWith(" ")) {
                append(" ")
            }
        }
    }
}

/**
 * Bring [index] to the vertical middle of the lyrics list, in one scroll.
 *
 * `scrollToItem(i, offset)` places item i's START at `inset - offset` in viewport coordinates:
 * a positive offset is a forward scroll, which moves the item up. To centre a line of height h in
 * a viewport of height V its start must sit at (V - h)/2, so the offset to pass is
 * `inset - (V - h)/2`. The content padding is exactly V/2, so this reduces to h/2 - the general
 * form is kept because it says why.
 *
 * This replaced a version that measured `item.offset` after scrolling and applied a correction
 * with the sign inverted. Each of its two passes pushed the line *further* from the centre (about
 * 11dp, then 23dp) and every line change repeated it, so the lyrics appeared to jump and never
 * settle. The lesson is in the shape of the fix: compute the target position, do not iteratively
 * correct towards one.
 *
 * The height has to be read for the line being centred, because a lyric that wraps to three rows
 * is three times as tall as its neighbour - a fixed offset centres a one-row lyric and leaves a
 * three-row one sitting low.
 */
private suspend fun centerActiveLine(
    state: LazyListState,
    index: Int,
    animated: Boolean,
    inset: androidx.compose.ui.unit.Dp,
) {
    val viewport = state.layoutInfo.viewportSize.height
    if (viewport <= 0) return
    val itemHeight = state.layoutInfo.visibleItemsInfo
        .firstOrNull { it.index == index }
        ?.size
        ?: 0
    val offset = (inset.value - (viewport - itemHeight) / 2f).roundToInt()
    if (animated) {
        state.animateScrollToItem(index, offset)
    } else {
        state.scrollToItem(index, offset)
    }

    // The height above is only known when the line has already been laid out. After a seek across
    // several lines it often has not been, so itemHeight is 0, the offset collapses to 0, and the
    // line lands at the TOP of the card instead of the middle - which looks exactly like the
    // highlight being on the wrong line. Wait for the layout that includes this index, then centre
    // it again with the real height. Suspended, so it cannot spin: the snapshot fires once per
    // frame and only while the index is missing.
    if (itemHeight > 0) return
    val measured = snapshotFlow { state.layoutInfo.visibleItemsInfo }
        .firstOrNull { items -> items.any { it.index == index && it.size > 0 } }
        ?.firstOrNull { it.index == index }
        ?: return
    val settled = (inset.value - (viewport - measured.size) / 2f).roundToInt()
    if (animated) state.animateScrollToItem(index, settled) else state.scrollToItem(index, settled)
}
