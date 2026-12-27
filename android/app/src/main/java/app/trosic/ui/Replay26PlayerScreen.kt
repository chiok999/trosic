package app.trosic.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import app.trosic.replay26.audio.SoundtrackEffect
import app.trosic.replay26.player.FilmView
import app.trosic.replay26.player.Haptic
import app.trosic.replay26.player.PlayerClock
import app.trosic.replay26.player.between
import app.trosic.replay26.player.hapticCues
import app.trosic.replay26.scenes.Timeline
import app.trosic.replay26.ui.EndActions
import app.trosic.replay26.ui.GearButton
import app.trosic.replay26.ui.SceneProgress
import app.trosic.replay26.ui.Settings
import app.trosic.replay26.ui.SettingsPanel

@Composable
internal fun Replay26PlayerScreen(
    data: app.trosic.replay26.data.ReplayData,
    hapticsEnabled: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val settings = remember { Settings(context.applicationContext) }
    val clock = rememberSaveable(saver = Saver({ it.position }, { PlayerClock(it) })) { PlayerClock() }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var artwork by remember(data) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    var artworkReady by remember(data) { mutableStateOf(false) }
    val cues = remember(data) { hapticCues(data) }
    val reducedMotion = LocalReduceMotion.current || settings.reduceMotion

    LaunchedEffect(data) {
        artworkReady = false
        try {
            artwork = loadReplay26Artwork(context, data)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            artwork = emptyMap()
        }
        artworkReady = true
    }
    LifecycleStartEffect(clock) {
        clock.visible = true
        onStopOrDispose {
            clock.visible = false
            clock.held = false
        }
    }
    SideEffect {
        clock.covered = settingsOpen
        view.keepScreenOn = clock.running
    }
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    if (!muted && settings.sound) SoundtrackEffect(clock)

    fun feel(haptic: Haptic?) {
        if (haptic == null || !hapticsEnabled || !settings.haptics) return
        view.performHapticFeedback(
            when (haptic) {
                Haptic.TICK -> HapticFeedbackConstants.CLOCK_TICK
                Haptic.TAP -> HapticFeedbackConstants.CONTEXT_CLICK
                Haptic.SLAM -> HapticFeedbackConstants.LONG_PRESS
            },
        )
    }

    LaunchedEffect(clock, clock.running) {
        if (!clock.running) return@LaunchedEffect
        var last = 0L
        while (clock.running) {
            withFrameNanos { now ->
                val delta = if (last == 0L) 0.0 else (now - last) / 1e9
                last = now
                val before = clock.position
                clock.advance(if (delta > .25) 0.0 else delta)
                if (clock.position > before) feel(cues.between(before, clock.position))
            }
        }
    }
    LaunchedEffect(clock.seeks) { if (clock.seeks > 0) feel(Haptic.TAP) }
    BackHandler(enabled = true, onBack = onClose)
    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).statusBarsPadding().navigationBarsPadding()
            .semantics {
                contentDescription = "Trosic Replay ${data.year}. ${Timeline.SCENES[clock.sceneIndex].title}. ${sceneNarration(data, clock.sceneIndex)}"
                stateDescription = when {
                    clock.ended -> "Finished"
                    clock.held || clock.interrupted -> "Paused"
                    else -> "Playing"
                }
                liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            SceneProgress(clock, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            Row(
                Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (clock.ended) {
                    RoundIcon("Replay", "↻", onClick = clock::replay)
                } else {
                    RoundIcon(if (clock.running) "Pause Replay" else "Resume Replay", if (clock.running) "Ⅱ" else "▶") {
                        val wasRunning = clock.running
                        if (clock.interrupted) clock.interrupted = false
                        clock.held = wasRunning
                    }
                }
                val soundEnabled = !muted && settings.sound
                RoundIcon(if (soundEnabled) "Mute sound" else "Unmute sound", if (soundEnabled) "♫" else "♪", Modifier.padding(start = 6.dp)) {
                    if (settings.sound) muted = !muted else settings.sound = true
                }
                GearButton({ settingsOpen = true }, Modifier.padding(start = 6.dp))
                RoundIcon("Close Replay", "×", Modifier.padding(start = 6.dp), onClose)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val fitsHeight = maxWidth / maxHeight > 9f / 16f
            Box(
                Modifier
                    .then(if (fitsHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(Radius.card))
                    .background(androidx.compose.ui.graphics.Color(0xFF0E0D14)),
            ) {
                if (artworkReady) {
                    AndroidView(
                        factory = { FilmView(it, data, clock, artwork) { failed = true } },
                        modifier = Modifier.fillMaxSize(),
                        update = { film ->
                            film.reducedMotion = reducedMotion
                            film.requestFrame()
                        },
                    )
                } else {
                    BasicText(
                        "Preparing your Replay…",
                        Modifier.align(Alignment.Center).padding(24.dp),
                        style = TrosicType.settingSub.copy(color = androidx.compose.ui.graphics.Color.White),
                    )
                }
                Box(
                    Modifier.fillMaxSize().pointerInput(clock) {
                        detectTapGestures(
                            onPress = {
                                clock.held = true
                                tryAwaitRelease()
                                clock.held = false
                            },
                            onLongPress = {},
                            onTap = { point ->
                                if (clock.interrupted) clock.interrupted = false
                                else if (point.x < size.width * .3f) clock.previous() else clock.next()
                            },
                        )
                    },
                )
                if (clock.held || clock.interrupted) {
                    BasicText(
                        if (clock.interrupted) "Paused · tap resume" else "Paused",
                        Modifier.align(Alignment.Center).clip(RoundedCornerShape(Radius.full))
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .62f)).padding(horizontal = 24.dp, vertical = 14.dp),
                        style = TrosicType.pageTitle.copy(color = androidx.compose.ui.graphics.Color.White),
                    )
                }
                if (failed) {
                    BasicText(
                        "Replay ${data.year} · ${data.minutes} minutes of music · ${data.artists.firstOrNull()?.name.orEmpty()} · ${data.songs.firstOrNull()?.title.orEmpty()}\n\nThis device can't draw the 3D Replay, so here's the static summary instead.",
                        Modifier.align(Alignment.Center).padding(28.dp),
                        style = TrosicType.settingSub.copy(color = androidx.compose.ui.graphics.Color.White),
                    )
                }
                if (clock.ended) {
                    EndActions(
                        data = data,
                        clock = clock,
                        reducedMotion = reducedMotion,
                        artwork = artwork,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Spacing.step22),
                    )
                }
            }
        }
        }
        if (settingsOpen) SettingsPanel(settings) { settingsOpen = false }
    }
}

private fun sceneNarration(data: app.trosic.replay26.data.ReplayData, scene: Int): String = when (scene) {
    0 -> "You listened on ${data.activeDaysLabel} this year."
    1 -> "You listened for ${data.listenDurationLabel}."
    2 -> "Your busiest day was ${data.biggestDay.label}, with ${data.biggestDayMinutes} minutes."
    3 -> "Your peak listening hour was ${data.peakHourLabel}. ${data.listenerTypeSentence}"
    4 -> data.genres.take(3).joinToString(prefix = "Your leading genres were ") { "${it.name}, ${it.percent} percent" }
    5 -> "Your top artists include ${data.artists.filterNot { it.name == "Not enough history" }.joinToString { it.name }}."
    6 -> "Your top artist was ${data.artists.firstOrNull()?.name.orEmpty()}, with ${data.topArtistMinutes} minutes."
    7 -> data.songs.firstOrNull()?.let { "Your most played song was ${it.title} by ${it.artist}, played ${it.plays} ${if (it.plays == 1) "time" else "times"}." }.orEmpty()
    8 -> "Your top songs were ${data.songs.joinToString { it.title }}."
    9 -> "Month by month: ${data.months.joinToString { "${it.full}, ${it.song}" }}."
    10 -> "Your library includes ${data.totals.songs} songs, ${data.totals.albums} albums, and ${data.totals.artists} artists."
    else -> "Your Replay summary: ${data.minutes} minutes of music across ${data.activeDaysLabel}."
}

@Composable
private fun RoundIcon(label: String, glyph: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape)
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .22f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(glyph, style = TrosicType.pageTitle.copy(color = androidx.compose.ui.graphics.Color.White))
    }
}
