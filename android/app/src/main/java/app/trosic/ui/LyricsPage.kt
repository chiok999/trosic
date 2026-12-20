package app.trosic.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.core.lyrics.activeLineAt
import kotlin.math.PI
import kotlin.math.sin

/** Dedicated full-page lyrics destination; independent of the player's artwork-flip face. */
@OptIn(ExperimentalMaterial3Api::class)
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
    var seekFraction by remember(snapshot.nowPlaying.trackId) { mutableStateOf<Float?>(null) }
    val state = rememberLyrics(
        lookup = lookup,
        trackId = snapshot.nowPlaying.trackId,
        title = snapshot.nowPlaying.title,
        artist = snapshot.nowPlaying.subtitle.orEmpty(),
        durationMs = snapshot.durationMs,
        preferences = preferences,
    )
    val uriHandler = LocalUriHandler.current
    val ticking = rememberTickingPosition(actions?.controller, snapshot.playing, snapshot.nowPlaying.trackId)
    val positionMs = if (snapshot.playing) ticking else snapshot.positionMs
    val durationMs = snapshot.durationMs.coerceAtLeast(0L)
    val displayedPositionMs = seekFraction?.takeIf { durationMs > 0L }
        ?.let { (it.coerceIn(0f, 1f) * durationMs).toLong() } ?: positionMs
    val coverPalette = rememberCoverPalette(snapshot.nowPlaying.coverUrl)
    val artworkColors = if (preview.lyricsArtworkBackdrop) coverPalette?.ambientColors().orEmpty() else emptyList()

    TrosicSettingsPage(
        title = "Lyrics",
        onBack = onBack,
        backgroundContent = { LyricsAmbientBackdrop(preview.lyricsBackdropStyle, artworkColors) },
        translucentBackground = true,
        headerAction = {
            TextButton(onClick = { showSettings = true }) { Text("Settings", color = T.c.t1) }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(
                snapshot.nowPlaying.title.ifBlank { "Nothing playing" },
                style = TrosicType.settingTitle,
                color = T.c.t1,
                textAlign = TextAlign.Start,
            )
            Text(
                snapshot.nowPlaying.subtitle.orEmpty(),
                style = TrosicType.settingSub,
                color = T.c.t3,
            )
            when (state) {
                LyricsUi.Disabled -> LyricsPageMessage("Lyrics are turned off", "Enable lyrics in Settings to search providers.")
                LyricsUi.Loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = T.c.brand)
                }
                LyricsUi.None -> LyricsPageMessage("No lyrics found", "Try another provider or track from Lyrics settings.")
                is LyricsUi.Ready -> {
                    val hit = state.hit
                    hit.attribution?.let { credit ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Text(
                                "Source: ${credit.name}",
                                style = TrosicType.settingSub,
                                color = T.c.t2,
                                modifier = Modifier.clickable { uriHandler.openUri(credit.url) },
                            )
                            credit.contributorName?.let { name ->
                                credit.contributorUrl?.let { url ->
                                    Text(
                                        "Contributor: $name",
                                        style = TrosicType.settingSub,
                                        color = T.c.t2,
                                        modifier = Modifier.clickable { uriHandler.openUri(url) },
                                    )
                                }
                            }
                        }
                    }
                    when {
                        hit.instrumental -> LyricsPageMessage("Instrumental", "This track has no vocal lyrics.")
                        hit.synced -> {
                            Text("Synced lyrics · ${hit.source}", style = TrosicType.settingSub, color = T.c.t3)
                            val active = hit.activeLineAt(displayedPositionMs)
                            hit.lines.forEachIndexed { index, line ->
                                val selected = index == active
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(
                                            if (selected) T.c.s2 else T.c.s1,
                                            RoundedCornerShape(Radius.control),
                                        )
                                        .clickable { actions?.seekTo(line.startMs) }
                                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        Text(
                                            lyricsLineAt(line, displayedPositionMs, selected),
                                            style = TrosicType.lyricLine.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) T.c.t1 else T.c.t2,
                                        )
                                        if (line.hasBackground) {
                                            Text(line.background, style = TrosicType.settingSub, color = T.c.t3)
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            Text("Lyrics · ${hit.source}", style = TrosicType.settingSub, color = T.c.t3)
                            val lines = hit.plain.lineSequence().map(String::trim).filter(String::isNotBlank)
                            lines.forEach { line ->
                                Text(line, style = TrosicType.lyricLine, color = T.c.t1)
                            }
                        }
                    }
                }
            }
            if (durationMs > 0L) {
                Slider(
                    value = (seekFraction ?: (positionMs.toFloat() / durationMs.toFloat())).coerceIn(0f, 1f),
                    onValueChange = { seekFraction = it },
                    onValueChangeFinished = {
                        seekFraction?.let { actions?.seekTo((it.coerceIn(0f, 1f) * durationMs).toLong()) }
                        seekFraction = null
                    },
                    enabled = actions != null,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatLyricsTime(displayedPositionMs), style = TrosicType.settingSub, color = T.c.t2)
                    Spacer(Modifier.weight(1f))
                    Text(formatLyricsTime(durationMs), style = TrosicType.settingSub, color = T.c.t3)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { actions?.previous() }, enabled = actions != null) { Text("Previous") }
                TextButton(onClick = { actions?.togglePlay() }, enabled = actions != null) {
                    Text(if (snapshot.playing) "Pause" else "Play", color = T.c.t1)
                }
                TextButton(onClick = { actions?.next() }, enabled = actions != null) { Text("Next") }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            containerColor = T.c.s1,
            contentColor = T.c.t1,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text("Lyrics appearance", style = TrosicType.settingTitle, color = T.c.t1)
                Text(
                    "The backdrop uses the current track's artwork palette. Lyric progress remains independent.",
                    style = TrosicType.settingSub,
                    color = T.c.t3,
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    LyricsBackdropStyle.entries.forEach { style ->
                        FilterChip(
                            selected = preview.lyricsBackdropStyle == style,
                            onClick = { onPreview(preview.copy(lyricsBackdropStyle = style)) },
                            label = { Text(style.label) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text("Artwork colours", style = TrosicType.settingTitle, color = T.c.t1)
                        Text("Use the app theme when turned off", style = TrosicType.settingSub, color = T.c.t3)
                    }
                    Switch(
                        checked = preview.lyricsArtworkBackdrop,
                        onCheckedChange = { onPreview(preview.copy(lyricsArtworkBackdrop = it)) },
                    )
                }
            }
        }
    }
}

private fun formatLyricsTime(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/**
 * Draws low-opacity background layers from artwork swatches. The swatches stay raw in the palette;
 * these rendered layers are separate, and lyric-word progress continues to use solid text ink.
 */
@Composable
private fun LyricsAmbientBackdrop(style: LyricsBackdropStyle, sampledColors: List<Color>) {
    val themeColors = T.c
    val colors = sampledColors.take(4).ifEmpty { listOf(themeColors.brand, themeColors.s2, themeColors.t3, themeColors.brandWash) }
    val phase = if (LocalReduceMotion.current) 0f else {
        val transition = rememberInfiniteTransition(label = "lyricsBackdrop")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "lyricsBackdropPhase",
        )
        animated
    }
    val drift = sin(phase * PI).toFloat()
    Canvas(Modifier.fillMaxSize()) {
        drawRect(themeColors.bg)
        val w = size.width
        val h = size.height
        when (style) {
            LyricsBackdropStyle.ISOLATION -> {
                val centers = listOf(
                    Offset(w * (.12f + .04f * drift), h * (.12f + .025f * drift)),
                    Offset(w * (.88f - .035f * drift), h * (.22f + .03f * drift)),
                    Offset(w * (.2f + .03f * drift), h * (.78f - .025f * drift)),
                    Offset(w * (.82f - .04f * drift), h * (.86f - .03f * drift)),
                )
                centers.forEachIndexed { index, center ->
                    val color = colors[index % colors.size].copy(alpha = .28f)
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color, Color.Transparent), center, maxOf(w, h) * .52f),
                        radius = maxOf(w, h) * .52f,
                        center = center,
                    )
                }
            }
            LyricsBackdropStyle.TITANIUM -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors.map { it.copy(alpha = .22f) },
                        start = Offset(w * .05f * drift, h * (.15f + .03f * drift)),
                        end = Offset(w * (1f - .05f * drift), h * (.82f - .03f * drift)),
                    ),
                )
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = .08f), Color.Transparent),
                        start = Offset(w * .1f, h * .45f),
                        end = Offset(w * .9f, h * .58f),
                    ),
                )
            }
            LyricsBackdropStyle.MESH -> {
                val centers = listOf(
                    Offset(w * .5f, h * (.1f + .04f * drift)),
                    Offset(w * (.08f + .04f * drift), h * .48f),
                    Offset(w * (.92f - .04f * drift), h * .62f),
                    Offset(w * .48f, h * (.94f - .04f * drift)),
                )
                centers.forEachIndexed { index, center ->
                    val color = colors[index % colors.size].copy(alpha = .25f)
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color, Color.Transparent), center, maxOf(w, h) * .62f),
                        radius = maxOf(w, h) * .62f,
                        center = center,
                    )
                }
            }
        }
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, themeColors.bg.copy(alpha = .64f)),
                startY = h * .58f,
                endY = h,
            ),
        )
    }
}

@Composable
private fun lyricsLineAt(
    line: app.trosic.core.lyrics.LyricsLine,
    positionMs: Long,
    activeLine: Boolean,
): AnnotatedString {
    val primary = T.c.t1
    val secondary = T.c.t2
    return buildAnnotatedString {
        val words = line.words
        if (words.isEmpty() || words.joinToString("") { it.text }.trim() != line.text.trim()) {
            withStyle(SpanStyle(color = if (activeLine) primary else secondary)) { append(line.text) }
            return@buildAnnotatedString
        }
        words.forEachIndexed { index, word ->
            val end = word.endMs ?: words.getOrNull(index + 1)?.startMs ?: line.endMs ?: (word.startMs + 800L)
            val singing = positionMs >= word.startMs && positionMs < end
            withStyle(
                SpanStyle(
                    color = if (singing) primary else secondary,
                    fontWeight = if (singing) FontWeight.Bold else FontWeight.Normal,
                ),
            ) { append(word.text) }
        }
    }
}

@Composable
private fun LyricsPageMessage(title: String, detail: String) {
    Column(
        Modifier.fillMaxSize().padding(vertical = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TrosicType.settingTitle, color = T.c.t1, textAlign = TextAlign.Center)
        Text(detail, style = TrosicType.settingSub, color = T.c.t3, textAlign = TextAlign.Center)
    }
}
