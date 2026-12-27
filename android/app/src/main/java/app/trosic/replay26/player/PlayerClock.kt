package app.trosic.replay26.player

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.trosic.replay26.scenes.Scene
import app.trosic.replay26.scenes.Timeline
import app.trosic.replay26.data.ReplayText

/** The one master clock. Changed on the main thread only; the render thread just reads [position]. */
class PlayerClock(
    initial: Double = 0.0,
    val scenes: List<Scene> = Timeline.SCENES,
    val text: ReplayText = ReplayText.ENGLISH,
) {
    var position by mutableDoubleStateOf(initial.coerceIn(0.0, Timeline.DURATION))
        private set
    /** Finger held down. */
    var held by mutableStateOf(false)
    /** Settings or a system dialog is in front. */
    var covered by mutableStateOf(false)
    /** False while the app is in the background. */
    var visible by mutableStateOf(false)
    /** True once the first frame is on screen. */
    var ready by mutableStateOf(false)
    /** Set when another app takes the audio focus; any tap resumes. */
    var interrupted by mutableStateOf(false)
    /** Counts jumps, so that sound can re-synchronise. */
    var seeks by mutableIntStateOf(0)
        private set

    // Derived, so that the screen only recomposes when these change and not on every frame.
    val ended by derivedStateOf { position >= Timeline.DURATION }
    val running get() = !ended && !held && !covered && !interrupted && visible && ready
    val sceneIndex by derivedStateOf { Timeline.indexAt(position, scenes) }
    val tLocal get() = position - scenes[sceneIndex].start
    val sceneProgress get() = progressOf(sceneIndex)

    /** Fill of one progress segment, 0..1. */
    fun progressOf(index: Int): Float {
        val start = scenes[index].start
        return ((position - start) / (Timeline.end(index, scenes) - start)).coerceIn(0.0, 1.0).toFloat()
    }

    fun seekTo(seconds: Double) {
        position = seconds.coerceIn(0.0, Timeline.DURATION)
        interrupted = false
        seeks++
    }

    fun jumpTo(index: Int) = seekTo(scenes[index.coerceIn(scenes.indices)].start)

    /** Tap on the right: the next scene, or the end state after the last one. */
    fun next() {
        if (ended) return
        if (sceneIndex < scenes.lastIndex) jumpTo(sceneIndex + 1) else seekTo(Timeline.DURATION)
    }

    /** Tap on the left: restart the scene, or go back one if it has only just started. */
    fun previous() = jumpTo(if (tLocal > RESTART_WINDOW) sceneIndex else sceneIndex - 1)

    fun replay() = seekTo(0.0)

    fun advance(seconds: Double) {
        if (running) position = minOf(Timeline.DURATION, position + seconds)
    }

    private companion object {
        const val RESTART_WINDOW = .5
    }
}
