package app.trosic.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.ui.amll.components.DitherScrim
import app.trosic.ui.amll.components.LyricPlayer
import app.trosic.ui.amll.graphics.AmllBackgroundView
import app.trosic.ui.amll.graphics.AmllColorUtilities
import app.trosic.ui.amll.model.BackgroundRendererMode
import app.trosic.ui.amll.model.PaletteColors
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Full-screen AMLL-style lyrics experience, connected to Trosic's real track and player. */
@Composable
internal fun TrosicLyricsPage(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lookup: LyricsLookup?,
    preferences: LyricsPreferences,
    preview: PreviewSettings,
    onPreview: (PreviewSettings) -> Unit,
    onBack: () -> Unit,
) {
    var showSettings by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    val state = rememberLyrics(
        lookup = lookup,
        trackId = snapshot.nowPlaying.trackId,
        title = snapshot.nowPlaying.title,
        artist = snapshot.nowPlaying.subtitle.orEmpty(),
        durationMs = snapshot.durationMs,
        preferences = preferences,
    )
    val uriHandler = LocalUriHandler.current
    val tickPositionMs = rememberTickingPosition(actions?.controller, snapshot.playing, snapshot.nowPlaying.trackId)
    val positionMs = if (snapshot.playing) tickPositionMs else snapshot.positionMs
    var framePositionMs by remember(snapshot.nowPlaying.trackId) { mutableLongStateOf(positionMs) }

    // Media3 provides coarse position samples; interpolate on display frames like the reference
    // player so karaoke word fills and the spring-focused line stay fluid between those samples.
    LaunchedEffect(snapshot.nowPlaying.trackId, snapshot.playing, positionMs) {
        if (!snapshot.playing) {
            framePositionMs = positionMs
            return@LaunchedEffect
        }
        var firstFrame = 0L
        while (true) {
            withFrameNanos { now ->
                if (firstFrame == 0L) firstFrame = now
                framePositionMs = positionMs + ((now - firstFrame) / 1_000_000L).coerceAtLeast(0L)
            }
        }
    }

    val durationMs = snapshot.durationMs.coerceAtLeast(0L)
    val currentHit = (state as? LyricsUi.Ready)?.hit
    val groups = remember(currentHit) { currentHit?.toStageGroups(durationMs).orEmpty() }
    val displayProgress = if (isScrubbing) scrubProgress else if (durationMs > 0L) {
        (framePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val displayMs = (displayProgress * durationMs).toLong()
    val stagePositionMs = if (isScrubbing) displayMs else framePositionMs
    val seekSliderState = rememberSliderState(value = displayProgress, trackRange = 0f..1f)
    LaunchedEffect(displayProgress, isScrubbing) {
        if (!isScrubbing) seekSliderState.value = displayProgress
    }
    val brandColor = T.c.brand
    val surfaceColor = T.c.s2
    val mutedColor = T.c.t3
    val washColor = T.c.brandWash
    val fallbackPalette = remember(brandColor, surfaceColor, mutedColor, washColor) {
        PaletteColors(brandColor.toArgb(), surfaceColor.toArgb(), mutedColor.toArgb(), washColor.toArgb())
    }
    val paletteColors = rememberAmllPalette(
        coverUrl = snapshot.nowPlaying.coverUrl,
        enabled = preview.lyricsArtworkBackdrop,
        fallback = fallbackPalette,
    )
    val lyricSettings = preview.lyricsVisual.copy(
        rendererMode = BackgroundRendererMode.valueOf(preview.lyricsBackdropStyle.name),
        useCustomPalette = preview.lyricsArtworkBackdrop,
    )
    val renderSettings = if (preview.reduceMotion) {
        lyricSettings.copy(flowSpeed = 0f, enableSpring = false, enableBlur = false, enableScale = false)
    } else lyricSettings
    val settingsCredit = currentHit?.let { hit ->
        hit.attribution?.let { credit ->
            buildString {
                append("Lyrics: ").append(credit.name)
                credit.contributorName?.takeIf(String::isNotBlank)?.let { append(" · ").append(it) }
            }
        } ?: "Lyrics: ${hit.source}"
    }.orEmpty()
    val creditUri = currentHit?.attribution?.url

    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        AmllBackgroundView(
            palette = paletteColors,
            settings = renderSettings,
            hasLyric = groups.isNotEmpty(),
            isPlaying = snapshot.playing,
            modifier = Modifier.fillMaxSize(),
        )
        DitherScrim(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // Reference ControlThumb and compact top chrome, with a small in-app back affordance.
            Row(
                Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 14.dp)
                    .clickable { showSettings = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹", color = Color.White.copy(alpha = .88f), style = TrosicType.lyricsBack,
                    modifier = Modifier.semantics { contentDescription = "Back" }
                        .clickable(onClick = onBack).padding(horizontal = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.width(42.dp).height(Spacing.step5).clip(RoundedCornerShape(Radius.handle))
                        .background(Color(0x2DFFFFFF)),
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(36.dp))
            }

            AnimatedVisibility(visible = showChrome, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DesignCoverImage(
                        snapshot.nowPlaying.coverUrl,
                        Modifier.size(50.dp).clip(RoundedCornerShape(Radius.album)),
                        fallback = {
                            Box(
                                Modifier.fillMaxSize().background(
                                    androidx.compose.ui.graphics.Brush.linearGradient(
                                        listOf(Color(paletteColors.c0), Color(paletteColors.c2)),
                                    ),
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("♫", color = Color.White, style = TrosicType.lyricsCoverGlyph) }
                        },
                        fadeArtworkIn = true,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            snapshot.nowPlaying.title.ifBlank { "Nothing playing" },
                            color = Color.White, style = TrosicType.lyricsTrackTitle,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            snapshot.nowPlaying.subtitle.orEmpty(),
                            color = Color.White.copy(alpha = .60f), style = TrosicType.lyricsTrackArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color(0x22FFFFFF))
                            .clickable { showSettings = true }
                            .semantics { contentDescription = "Lyrics & Background Settings" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(18.dp)) {
                            val stroke = 1.6.dp.toPx()
                            val knobs = listOf(.28f, .68f, .43f)
                            listOf(.18f, .50f, .82f).forEachIndexed { index, y ->
                                val cy = size.height * y
                                drawLine(
                                    Color.White.copy(alpha = .92f),
                                    Offset(0f, cy), Offset(size.width, cy), stroke, StrokeCap.Round,
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 2.3.dp.toPx(),
                                    center = Offset(size.width * knobs[index], cy),
                                )
                            }
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                when (state) {
                    LyricsUi.Loading -> CircularProgressIndicator(color = Color.White)
                    LyricsUi.Disabled -> StageStatus("Lyrics are turned off", "Enable lyrics in Settings to search providers.")
                    LyricsUi.None -> StageStatus("No lyrics found", "Try another provider or track from Lyrics settings.")
                    is LyricsUi.Ready -> when {
                        state.hit.instrumental -> StageStatus("Instrumental", "This track has no vocal lyrics.")
                        groups.isEmpty() && state.hit.plain.isNotBlank() -> PlainLyricsStage(state.hit.plain)
                        groups.isEmpty() -> StageStatus("No timed lyrics", "This result has no timed lines.")
                        else -> LyricPlayer(
                            groups = groups,
                            creditLine = settingsCredit,
                            currentTimeMs = stagePositionMs,
                            isPlaying = snapshot.playing,
                            settings = renderSettings,
                            onSeek = { actions?.seekTo(it) },
                            onBackgroundTap = { showChrome = !showChrome },
                            modifier = Modifier.fillMaxSize(),
                            onCreditClick = creditUri?.let { url -> ({ uriHandler.openUri(url) }) },
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showChrome, enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp),
                ) {
                    if (durationMs > 0L) {
                        Slider(
                            state = seekSliderState,
                            onValueChange = {
                                seekSliderState.value = it
                                isScrubbing = true
                                scrubProgress = it
                            },
                            onValueChangeFinished = {
                                actions?.seekTo((scrubProgress.coerceIn(0f, 1f) * durationMs).toLong())
                                isScrubbing = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White.copy(alpha = .95f),
                                activeTrackColor = Color.White.copy(alpha = .85f),
                                inactiveTrackColor = Color(0x2DFFFFFF),
                            ),
                            modifier = Modifier.height(24.dp),
                            enabled = actions != null,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatLyricsTime(displayMs), color = Color.White.copy(alpha = .45f), style = TrosicType.fullTime)
                            Text("-${formatLyricsTime((durationMs - displayMs).coerceAtLeast(0L))}", color = Color.White.copy(alpha = .45f), style = TrosicType.fullTime)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TransportText("⏮", "Previous track") { actions?.previous() }
                        Spacer(Modifier.width(18.dp))
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(Color(0x26FFFFFF))
                                .semantics { contentDescription = if (snapshot.playing) "Pause" else "Play" }
                                .clickable(enabled = actions != null) { actions?.togglePlay() },
                            contentAlignment = Alignment.Center,
                        ) { Text(if (snapshot.playing) "Ⅱ" else "▶", color = Color.White, style = TrosicType.lyricsTransport) }
                        Spacer(Modifier.width(18.dp))
                        TransportText("⏭", "Next track") { actions?.next() }
                    }
                }
            }
        }
    }

    if (showSettings) {
        LyricsAppearanceSheet(
            settings = lyricSettings,
            palette = paletteColors,
            onSettingsChange = { updated ->
                val legacyStyle = LyricsBackdropStyle.entries.firstOrNull { it.name == updated.rendererMode.name }
                    ?: LyricsBackdropStyle.ISOLATION
                onPreview(
                    preview.copy(
                        lyricsVisual = updated,
                        lyricsBackdropStyle = legacyStyle,
                        lyricsArtworkBackdrop = updated.useCustomPalette,
                    ),
                )
            },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun rememberAmllPalette(coverUrl: String?, enabled: Boolean, fallback: PaletteColors): PaletteColors {
    val context = LocalContext.current
    var palette by remember(coverUrl, enabled, fallback) { mutableStateOf(fallback) }
    LaunchedEffect(coverUrl, enabled, fallback) {
        palette = fallback
        val url = coverUrl?.takeIf { enabled && it.startsWith("https://") } ?: return@LaunchedEffect
        val extracted = withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(48, 48)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
                    ?: return@withContext null
                val bitmap = result.image.toBitmap()
                try {
                    withContext(Dispatchers.Default) {
                        AmllColorUtilities.extractDominantPalette(bitmap, fallback)
                    }
                } finally {
                    bitmap.recycle()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        if (extracted != null) palette = extracted
    }
    return palette
}

@Composable
private fun PlainLyricsStage(plain: String) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        plain.lineSequence().map(String::trim).filter(String::isNotBlank).forEach { line ->
            Text(line, color = Color.White.copy(alpha = .88f), style = TrosicType.lyricsPlainLine)
        }
    }
}

@Composable
private fun TransportText(symbol: String, label: String, onClick: () -> Unit) {
    Text(
        symbol,
        modifier = Modifier.semantics { contentDescription = label }.clickable(onClick = onClick).padding(12.dp),
        color = Color.White.copy(alpha = .85f), style = TrosicType.fullTitle,
    )
}

@Composable
private fun StageStatus(title: String, message: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, style = TrosicType.lyricsErrorTitle)
        Text(message, color = Color.White.copy(alpha = .62f), style = TrosicType.settingSub)
    }
}

private fun formatLyricsTime(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
