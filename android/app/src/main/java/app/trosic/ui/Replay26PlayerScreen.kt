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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val cues = remember(data) { hapticCues(data) }
    val reducedMotion = LocalReduceMotion.current || settings.reduceMotion

    LaunchedEffect(data) { artwork = loadReplay26Artwork(context, data) }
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
        if (haptic == null || !hapticsEnabled || !settings.haptics || reducedMotion) return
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
            .semantics { contentDescription = "Trosic Replay ${data.year}, ${Timeline.SCENES[clock.sceneIndex].title}" },
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val fitsHeight = maxWidth / maxHeight > 9f / 16f
            Box(
                Modifier
                    .then(if (fitsHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(androidx.compose.ui.graphics.Color(0xFF0E0D14)),
            ) {
                keyArtwork(artwork) {
                    AndroidView(
                        factory = { FilmView(it, data, clock, artwork) { failed = true } },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.reducedMotion = reducedMotion },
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
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val soundEnabled = !muted && settings.sound
                    RoundIcon(if (soundEnabled) "Mute sound" else "Unmute sound", if (soundEnabled) "♫" else "♪") {
                        if (settings.sound) muted = !muted else settings.sound = true
                    }
                    GearButton({ settingsOpen = true }, Modifier.padding(start = 8.dp))
                    RoundIcon("Close Replay", "×", Modifier.padding(start = 8.dp), onClose)
                }
                SceneProgress(clock, Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 18.dp).padding(top = 62.dp))
                if (failed) {
                    BasicText(
                        "This device can't draw the 3D Replay (OpenGL ES 3.0 is required).",
                        Modifier.align(Alignment.Center).padding(28.dp),
                        style = TextStyle(color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp),
                    )
                }
                if (clock.ended) {
                    EndActions(
                        data = data,
                        clock = clock,
                        reducedMotion = reducedMotion,
                        artwork = artwork,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
                    )
                }
            }
        }
        if (settingsOpen) SettingsPanel(settings) { settingsOpen = false }
    }
}

@Composable
private fun RoundIcon(label: String, glyph: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(40.dp).clip(CircleShape)
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .22f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(glyph, style = TextStyle(color = androidx.compose.ui.graphics.Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun keyArtwork(artwork: Map<String, android.graphics.Bitmap>, content: @Composable () -> Unit) {
    // Recreate the GL context once the real cover images have loaded; until then the scene uses
    // deterministic procedural artwork, so the story is still ready offline or on a slow network.
    androidx.compose.runtime.key(artwork) { content() }
}
