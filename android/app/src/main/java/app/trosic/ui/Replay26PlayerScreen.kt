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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import app.trosic.replay26.ui.ShareExport
import app.trosic.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import android.widget.Toast
import java.util.concurrent.atomic.AtomicReference

@Composable
internal fun Replay26PlayerScreen(
    data: app.trosic.replay26.data.ReplayData,
    hapticsEnabled: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val settings = remember { Settings(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var sharingScene by remember { mutableStateOf(false) }
    val scenes = remember(data) { Timeline.scenes(data) }
    val clock = rememberSaveable(data, saver = Saver({ it.position }, { PlayerClock(it, scenes, data.text) })) {
        PlayerClock(scenes = scenes, text = data.text)
    }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var artwork by remember(data) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    var artworkReady by remember(data) { mutableStateOf(false) }
    val cues = remember(data) { hapticCues(data) }
    val reducedMotion = LocalReduceMotion.current || settings.reduceMotion
    // Direct handle used to poke the render loop on clock transitions. AndroidView's
    // update block cannot be trusted for that (see the snapshotFlow effect below),
    // so the screen keeps its own reference to the created FilmView.
    val filmRef = remember { AtomicReference<FilmView?>(null) }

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
                // Advance by real elapsed time, capped only against pathological gaps.
                // Dropping a >250ms slice here froze the film whenever frames ran
                // slower than 4fps: the clock never moved, so FilmView kept seeing
                // an unchanged `position` and repainted nothing. Pauses, holds,
                // backgrounding and seeks already stop this loop via clock.running.
                clock.advance(delta.coerceIn(0.0, 5.0))
                if (clock.position > before) feel(cues.between(before, clock.position))
            }
        }
    }
    // Revival path for the render loop: poke requestFrame on every clock
    // transition that should show a frame (position moving, pause/resume, tap
    // seeks, cover/visibility flips). AndroidView.update cannot be trusted for
    // this: Compose skips the node when its memoized lambdas are unchanged,
    // which is how the picture stayed frozen on frame 1 while the clock, the
    // progress bar and the soundtrack advanced invisibly.
    LaunchedEffect(clock) {
        snapshotFlow { clock.position to clock.running }.collect {
            filmRef.get()?.requestFrame()
        }
    }
    LaunchedEffect(reducedMotion) {
        filmRef.get()?.let { film ->
            film.reducedMotion = reducedMotion
            film.requestFrame()
        }
    }

    LaunchedEffect(clock.seeks) { if (clock.seeks > 0) feel(Haptic.TAP) }
    BackHandler(enabled = true, onBack = onClose)
    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    val activeScene = clock.scenes[clock.sceneIndex]
    val narration = sceneNarration(data, activeScene.id)
    val sceneDescription = stringResource(R.string.replay_scene_title, data.year % 100, clock.text.sceneTitle(activeScene.id), narration)
    val playerState = stringResource(when {
        clock.ended -> R.string.replay_finished
        clock.held || clock.interrupted -> R.string.replay_paused
        else -> R.string.replay_playing
    })
    val restartLabel = stringResource(R.string.replay_restart)
    val transportLabel = stringResource(if (clock.running) R.string.replay_pause else R.string.replay_resume)
    val soundLabel = stringResource(if (!muted && settings.sound) R.string.replay_mute else R.string.replay_unmute)
    val shareSceneLabel = stringResource(R.string.replay_share_scene)
    val sceneNumber = clock.sceneIndex + 1
    val shareSceneTitle = stringResource(R.string.replay_share_scene_title, data.brand, data.title, sceneNumber)
    val closeLabel = stringResource(R.string.replay_close)
    val preparingLabel = stringResource(R.string.replay_preparing)
    val pausedLabel = stringResource(if (clock.interrupted) R.string.replay_paused_resume else R.string.replay_paused)
    val fallbackLabel = stringResource(
        R.string.replay_render_fallback,
        data.year % 100,
        data.minutes,
        data.artists.firstOrNull()?.takeUnless { it.isPlaceholder }?.name.orEmpty(),
        data.songs.firstOrNull()?.title.orEmpty(),
    )

    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).statusBarsPadding().navigationBarsPadding()
            .semantics {
                contentDescription = sceneDescription
                stateDescription = playerState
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
                    RoundIcon(restartLabel, "↻", onClick = clock::replay)
                } else {
                    RoundIcon(transportLabel, if (clock.running) "Ⅱ" else "▶") {
                        val wasRunning = clock.running
                        if (clock.interrupted) clock.interrupted = false
                        clock.held = wasRunning
                    }
                }
                val soundEnabled = !muted && settings.sound
                RoundIcon(soundLabel, if (soundEnabled) "♫" else "♪", Modifier.padding(start = 6.dp)) {
                    if (settings.sound) muted = !muted else settings.sound = true
                }
                GearButton({ settingsOpen = true }, Modifier.padding(start = 6.dp))
                RoundIcon(shareSceneLabel, if (sharingScene) "…" else "↑", Modifier.padding(start = 6.dp)) {
                    if (!sharingScene) {
                        sharingScene = true
                        val sceneTime = clock.position
                        scope.launch {
                            try {
                                val file = ShareExport.renderScene(
                                    context.applicationContext, data, sceneTime, reducedMotion, artwork, sceneNumber,
                                )
                                ShareExport.share(
                                    context, file,
                                    shareSceneTitle,
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Toast.makeText(context, R.string.replay_scene_error, Toast.LENGTH_SHORT).show()
                            } finally {
                                sharingScene = false
                            }
                        }
                    }
                }
                RoundIcon(closeLabel, "×", Modifier.padding(start = 6.dp), onClose)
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
                        factory = { ctx -> FilmView(ctx, data, clock, artwork) { failed = true }.also { filmRef.set(it) } },
                        modifier = Modifier.fillMaxSize(),
                        update = { film ->
                            film.reducedMotion = reducedMotion
                            film.requestFrame()
                        },
                    )
                } else {
                    BasicText(
                        preparingLabel,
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
                        pausedLabel,
                        Modifier.align(Alignment.Center).clip(RoundedCornerShape(Radius.full))
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .62f)).padding(horizontal = 24.dp, vertical = 14.dp),
                        style = TrosicType.pageTitle.copy(color = androidx.compose.ui.graphics.Color.White),
                    )
                }
                if (failed) {
                    BasicText(
                        fallbackLabel,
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

@Composable
private fun sceneNarration(data: app.trosic.replay26.data.ReplayData, sceneId: String): String = when (sceneId) {
    "01_every_single_day" -> stringResource(R.string.replay_narration_days, data.activeDaysLabel)
    "02_minutes" -> stringResource(R.string.replay_narration_duration, data.listenDurationLabel)
    "03_biggest_day" -> stringResource(R.string.replay_narration_biggest_day, data.biggestDay.label, data.biggestDayMinutes)
    "04_peak_hour" -> stringResource(R.string.replay_narration_peak_hour, data.peakHourLabel, data.listenerTypeSentence)
    "05_genres" -> stringResource(
        R.string.replay_narration_genres,
        data.genres.take(3).joinToString { "${it.name}, ${it.percent}%" },
    )
    "06_artist_countdown" -> stringResource(
        R.string.replay_narration_artists,
        data.artists.filterNot { it.isPlaceholder }.joinToString { it.name },
    )
    "07_top_artist" -> stringResource(
        R.string.replay_narration_top_artist,
        data.artists.firstOrNull()?.takeUnless { it.isPlaceholder }?.name.orEmpty(),
        data.topArtistMinutes,
    )
    "08_top_song" -> data.songs.firstOrNull()?.let {
        stringResource(R.string.replay_narration_top_song, it.title, it.artist, it.plays,
            data.text[if (it.plays == 1) "play" else "plays"].lowercase())
    }.orEmpty()
    "09_top_five_songs" -> stringResource(R.string.replay_narration_top_songs, data.songs.joinToString { it.title })
    "10_month_by_month" -> stringResource(R.string.replay_narration_months,
        data.months.joinToString { "${it.full}, ${it.song}" })
    "11_your_library" -> stringResource(R.string.replay_narration_library,
        data.totals.songs, data.totals.albums, data.totals.artists)
    else -> stringResource(R.string.replay_narration_summary, data.minutes, data.activeDaysLabel)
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
