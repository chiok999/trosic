package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.ui.amll.components.DitherScrim
import app.trosic.ui.amll.components.LyricPlayer
import app.trosic.ui.amll.graphics.AmllBackgroundView
import app.trosic.ui.amll.graphics.AmllColorUtilities
import app.trosic.ui.amll.model.PaletteColors
import app.trosic.ui.amll.model.PaletteLibrary
import androidx.compose.ui.res.stringResource
import app.trosic.R
import app.trosic.ui.lyricsshare.LyricsPickBar
import app.trosic.ui.lyricsshare.LyricsShareRequest
import app.trosic.ui.lyricsshare.LyricsShareSheet
import app.trosic.ui.lyricsshare.rememberLyricsPicker

/** New dedicated AMLL-based lyrics destination, replacing the previous generic lyrics page. */
@Composable
internal fun AmllLyricsScreen(
    snapshot: PlayerSnapshot,
    coverUrl: String? = snapshot.nowPlaying.coverUrl,
    actions: PlayerActions?,
    lookup: LyricsLookup?,
    preferences: LyricsPreferences,
    preview: PreviewSettings,
    onPreview: (PreviewSettings) -> Unit,
    onBack: () -> Unit,
) {
    var showSettings by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    BackHandler(onBack = onBack)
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
    // Untimed lyrics are shareable too, as untimed groups: the picture is the
    // words in order, with no pretended timing behind the sweep.
    val plainGroups = remember(currentHit) {
        if (currentHit == null || currentHit.instrumental) emptyList() else currentHit.toPlainStageGroups()
    }
    val shareGroups = if (groups.isNotEmpty()) groups else plainGroups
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
    val washColor = T.c.brandWash.compositeOver(T.c.bg)
    val fallbackPalette = remember(brandColor, surfaceColor, mutedColor, washColor) {
        PaletteColors(brandColor.toArgb(), surfaceColor.toArgb(), mutedColor.toArgb(), washColor.toArgb())
    }
    val lyricSettings = preview.lyricsVisual
    val selectedPalette = PaletteLibrary.resolve(lyricSettings.selectedPalettePresetId, lyricSettings.customPalettes)
    val usesAlbumPalette = selectedPalette?.id == PaletteLibrary.ALBUM_ID || selectedPalette == null
    val albumPalette = rememberAmllPalette(
        coverUrl = coverUrl,
        enabled = usesAlbumPalette,
        fallback = fallbackPalette,
    )
    val basePalette = if (usesAlbumPalette) albumPalette else selectedPalette.colors
    val paletteColors = remember(basePalette, lyricSettings.paletteBrightness, lyricSettings.paletteSaturation) {
        AmllColorUtilities.adjustPalette(basePalette, lyricSettings.paletteBrightness, lyricSettings.paletteSaturation)
    }
    // Album corners are toned by lyricStop to hold white at 3:1 each, so white
    // ink is safe on every corner — picking ink by average brightness left the
    // bright corner unreadable on covers with both light and dark corners.
    // Presets keep the luminance-chosen ink, and so does the no-artwork
    // fallback palette (albumPalette is that very object until a cover lands).
    val stageInk = if (usesAlbumPalette && albumPalette !== fallbackPalette) {
        Color.White
    } else {
        Color(AmllColorUtilities.lyricInkColor(paletteColors, lyricSettings.rendererMode))
    }
    var shareRequest by remember { mutableStateOf<LyricsShareRequest?>(null) }
    var wasPlayingBeforePreview by remember { mutableStateOf(false) }
    val lyricPicker = rememberLyricsPicker(
        groups = shareGroups,
        title = snapshot.nowPlaying.title,
        artist = snapshot.nowPlaying.subtitle.orEmpty(),
        artworkUrl = coverUrl,
        palette = paletteColors,
        onCard = { shareRequest = it },
        streamUriProvider = {
            actions?.controller?.currentMediaItem?.localConfiguration?.uri?.toString()
        },
        trackKey = snapshot.nowPlaying.trackId,
        currentMediaId = {
            actions?.controller?.currentMediaItem?.mediaId
        },
    )
    BackHandler(enabled = lyricPicker.picking) { lyricPicker.cancel() }
    val compositionKey = "${snapshot.nowPlaying.trackId}:${selectedPalette?.id ?: PaletteLibrary.ALBUM_ID}"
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
            compositionKey = compositionKey,
            settings = renderSettings,
            hasLyric = groups.isNotEmpty(),
            isPlaying = snapshot.playing,
            modifier = Modifier.fillMaxSize(),
        )
        DitherScrim(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // Keep both top controls above spring-translated lyric lines. LyricPlayer draws after
            // this header and its pointer handlers span the lyric viewport, so a line overscrolled
            // into the toolbar must never steal these touches.
            Box(
                Modifier.fillMaxWidth()
                    .height(48.dp)
                    .zIndex(3f)
                    .pointerInput(onBack) {
                        var downwardDrag = 0f
                        var dismissed = false
                        detectVerticalDragGestures(
                            onDragStart = {
                                downwardDrag = 0f
                                dismissed = false
                            },
                            onVerticalDrag = { change, dragAmount ->
                                if (!dismissed) {
                                    change.consume()
                                    downwardDrag = (downwardDrag + dragAmount).coerceAtLeast(0f)
                                    if (downwardDrag >= 32.dp.toPx()) {
                                        dismissed = true
                                        onBack()
                                    }
                                }
                            },
                            onDragEnd = { downwardDrag = 0f },
                            onDragCancel = { downwardDrag = 0f },
                        )
                    }
                    .semantics { contentDescription = "Close full-page lyrics" }
                    .clickable(role = Role.Button, onClickLabel = "Close lyrics", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.width(42.dp).height(Spacing.step5).clip(RoundedCornerShape(Radius.handle))
                        .background(Color(0x66FFFFFF)),
                )
            }

            AnimatedVisibility(
                visible = showChrome,
                modifier = Modifier.zIndex(3f),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(Radius.full))
                            .background(Color.White.copy(alpha = 0.15f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(Radius.full))
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DesignCoverImage(
                            coverUrl,
                            Modifier.size(50.dp).shadow(12.dp, RoundedCornerShape(Radius.album))
                                .clip(RoundedCornerShape(Radius.album)),
                            fallback = {
                                Box(
                                    Modifier.fillMaxSize().background(
                                        androidx.compose.ui.graphics.Brush.linearGradient(
                                            listOf(Color(paletteColors.c0), Color(paletteColors.c2)),
                                        ),
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = IconLyrics,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            fadeArtworkIn = true,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                snapshot.nowPlaying.title.ifBlank { "Nothing playing" },
                                color = Color.White,
                                style = TrosicType.lyricsTrackTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                snapshot.nowPlaying.subtitle.orEmpty(),
                                color = Color.White.copy(alpha = 0.78f),
                                style = TrosicType.lyricsTrackArtist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    IconButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(
                            Modifier.size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.15f))
                                .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = IconSettings,
                                contentDescription = "Lyrics & Background Settings",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    if (shareGroups.isNotEmpty() && currentHit?.instrumental != true) {
                        Spacer(Modifier.width(10.dp))
                        IconButton(
                            onClick = {
                                if (lyricPicker.picking) lyricPicker.cancel() else lyricPicker.beginPicking()
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(
                                Modifier.size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.15f))
                                    .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (lyricPicker.picking) IconClose else IconShare,
                                    contentDescription = stringResource(R.string.lyrics_share_title),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                when (state) {
                    LyricsUi.Loading -> CircularProgressIndicator(color = stageInk)
                    LyricsUi.Disabled -> StageStatus("Lyrics are turned off", "Enable lyrics in Settings to search providers.", stageInk)
                    LyricsUi.None -> StageStatus("No lyrics found", "Try another provider or track from Lyrics settings.", stageInk)
                    is LyricsUi.Ready -> when {
                        state.hit.instrumental -> StageStatus("Instrumental", "This track has no vocal lyrics.", stageInk)
                        groups.isEmpty() && state.hit.plain.isNotBlank() -> PlainLyricsStage(
                            plain = state.hit.plain,
                            ink = stageInk,
                            picking = lyricPicker.picking,
                            picks = lyricPicker.picks,
                            onLineTap = { lyricPicker.toggle(it) },
                            onLineLongPress = { lyricPicker.pick(it) },
                        )
                        groups.isEmpty() -> StageStatus("No timed lyrics", "This result has no timed lines.", stageInk)
                        else -> LyricPlayer(
                            groups = groups,
                            creditLine = settingsCredit,
                            picking = lyricPicker.picking,
                            picks = lyricPicker.picks,
                            onLineTap = { lyricPicker.toggle(it) },
                            onLineLongPress = { lyricPicker.pick(it) },
                            currentTimeMs = stagePositionMs,
                            isPlaying = snapshot.playing,
                            settings = renderSettings,
                            lyricColor = stageInk,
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
                                thumbColor = stageInk.copy(alpha = .95f),
                                activeTrackColor = stageInk.copy(alpha = .85f),
                                inactiveTrackColor = stageInk.copy(alpha = .18f),
                            ),
                            modifier = Modifier.height(24.dp),
                            enabled = actions != null,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatLyricsTime(displayMs), color = stageInk.copy(alpha = .58f), style = TrosicType.fullTime)
                            Text("-${formatLyricsTime((durationMs - displayMs).coerceAtLeast(0L))}", color = stageInk.copy(alpha = .58f), style = TrosicType.fullTime)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { actions?.previous() }, enabled = actions != null) {
                            Icon(IconPrevious, contentDescription = "Previous track", tint = stageInk.copy(alpha = .90f), modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(18.dp))
                        IconButton(
                            onClick = { actions?.togglePlay() },
                            enabled = actions != null,
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(stageInk.copy(alpha = .14f)),
                        ) {
                            Icon(
                                imageVector = if (snapshot.playing) IconPause else IconPlay,
                                contentDescription = if (snapshot.playing) "Pause" else "Play",
                                tint = stageInk,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(Modifier.width(18.dp))
                        IconButton(onClick = { actions?.next() }, enabled = actions != null) {
                            Icon(IconNext, contentDescription = "Next track", tint = stageInk.copy(alpha = .90f), modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    }

    if (lyricPicker.picking) {
        Box(Modifier.fillMaxSize()) {
            LyricsPickBar(
                shareEnabled = lyricPicker.picks.isNotEmpty(),
                onCancel = { lyricPicker.cancel() },
                onShare = { lyricPicker.share() },
                pickedCount = lyricPicker.pickedCount,
                budgetFraction = lyricPicker.budgetFraction,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp).padding(bottom = Spacing.hero + Spacing.xl40), // clears the tab bar (96dp)
            )
        }
    }

    shareRequest?.let { request ->
        LyricsShareSheet(
            request = request,
            onDismiss = { shareRequest = null },
            pickerLines = shareGroups.map { it.mainLine.fullText },
            pickedIndices = lyricPicker.picks,
            onToggleLine = { index ->
                // The sheet edits the same pick the panel made: toggle it,
                // then re-issue the request. Dropping the last picked line
                // leaves nothing to share, so the sheet closes instead.
                val wasPicked = index in lyricPicker.picks
                lyricPicker.toggle(index)
                if (wasPicked && lyricPicker.picks.isEmpty()) {
                    shareRequest = null
                } else {
                    lyricPicker.share()
                }
            },
            trackDurationMs = durationMs,
            onPreviewAudioStart = {
                // The preview sounds the clip itself, so the song under it
                // pauses — and only a song that was playing comes back.
                wasPlayingBeforePreview = snapshot.playing
                runCatching { actions?.controller?.pause() }
            },
            onPreviewAudioStop = {
                if (wasPlayingBeforePreview) {
                    wasPlayingBeforePreview = false
                    runCatching { actions?.controller?.play() }
                }
            },
        )
    }

    if (showSettings) {
        LyricsAppearanceSheet(
            settings = lyricSettings,
            palette = paletteColors,
            onSettingsChange = { updated -> onPreview(preview.copy(lyricsVisual = updated)) },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun rememberAmllPalette(coverUrl: String?, enabled: Boolean, fallback: PaletteColors): PaletteColors {
    // Both player and lyrics consume the same bounded cache and the same sampled swatches. The
    // shared loader also accepts local artwork URIs and keeps Coil-owned bitmaps untouched.
    val entry = rememberCoverPalette(coverUrl.takeIf { enabled })
    // Each corner toned to hold white text at 3:1 (large lyric type) — the raw
    // swatches could leave a whole corner unreadable under any single ink.
    // The brightness/saturation sliders still apply afterwards, by choice.
    val swatches = entry?.artworkColors.orEmpty().map(::lyricStop)
    if (swatches.size < 4) return fallback
    return remember(entry) {
        // Preserve AMLL's established diagonal corner placement while sharing the same four stops.
        PaletteColors(
            c0 = Color(swatches[2].r, swatches[2].g, swatches[2].b).toArgb(),
            c1 = Color(swatches[0].r, swatches[0].g, swatches[0].b).toArgb(),
            c2 = Color(swatches[3].r, swatches[3].g, swatches[3].b).toArgb(),
            c3 = Color(swatches[1].r, swatches[1].g, swatches[1].b).toArgb(),
        )
    }
}

@Composable
private fun PlainLyricsStage(
    plain: String,
    ink: Color,
    picking: Boolean = false,
    picks: Set<Int> = emptySet(),
    onLineTap: (Int) -> Unit = {},
    onLineLongPress: (Int) -> Unit = {},
) {
    val lines = remember(plain) {
        plain.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        lines.forEachIndexed { index, line ->
            val isPicked = index in picks
            Text(
                text = line,
                color = ink.copy(alpha = if (isPicked) 1f else .88f),
                style = TrosicType.lyricsPlainLine,
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.control))
                    .background(if (isPicked) ink.copy(alpha = 0.16f) else Color.Transparent)
                    .combinedClickable(
                        onClick = { onLineTap(index) },
                        onLongClick = { onLineLongPress(index) },
                    )
                    .semantics { selected = isPicked }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun StageStatus(title: String, message: String, ink: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = ink, style = TrosicType.lyricsErrorTitle)
        Text(message, color = ink.copy(alpha = .68f), style = TrosicType.settingSub)
    }
}

private fun formatLyricsTime(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
