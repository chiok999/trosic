package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** Dedicated full-page lyrics destination; independent of the player's artwork-flip face. */
@Composable
internal fun TrosicLyricsPage(
    snapshot: PlayerSnapshot,
    actions: PlayerActions?,
    lookup: LyricsLookup?,
    preferences: LyricsPreferences,
    onBack: () -> Unit,
) {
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

    TrosicSettingsPage(title = "Lyrics", onBack = onBack) {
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
                            val active = hit.activeLineAt(positionMs)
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
                                            lyricsLineAt(line, positionMs, selected),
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
            Spacer(Modifier.height(Spacing.lg))
        }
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
