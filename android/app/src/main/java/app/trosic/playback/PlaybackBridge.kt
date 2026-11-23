package app.trosic.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * Bridges the Flutter side to the media3 session (docs/audio-migration.md §5).
 *
 * One method channel for commands and one event channel for state, both speaking plain maps —
 * see [PlaybackMessages]. Deliberately hand-written rather than generated: codegen cannot run
 * in every environment that has to build this app, and the surface is small enough that a
 * generator would cost more than it saves.
 *
 * The controller connects lazily. Nothing binds the service until [attach], which the Dart
 * side only calls once native playback is switched on, so a normal launch is unaffected.
 */
class PlaybackBridge(
    private val context: Context,
    private val engine: FlutterEngine,
) :
    MethodChannel.MethodCallHandler,
    EventChannel.StreamHandler,
    Player.Listener {

    private val main = Handler(Looper.getMainLooper())
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var sink: EventChannel.EventSink? = null
    private var attached = false
    private var pendingCalls = mutableListOf<MethodCall>()

    /** Registers the channels. Cheap: it does not touch the service. */
    fun registerChannels() {
        MethodChannel(engine.dartExecutor.binaryMessenger, METHODS).setMethodCallHandler(this)
        EventChannel(engine.dartExecutor.binaryMessenger, EVENTS).setStreamHandler(this)
    }

    fun release() {
        stopTicker()
        controller?.removeListener(this)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        attached = false
    }

    // ------------------------------------------------------------------ channel plumbing

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        sink = events
        emitState()
    }

    override fun onCancel(arguments: Any?) {
        sink = null
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        if (call.method == "attach") {
            attach(result)
            return
        }
        val player = controller
        if (player == null) {
            // Commands that arrive before the controller is ready are replayed rather than
            // dropped: the Dart engine calls attach() and setQueue() in the same microtask.
            if (attached) {
                pendingCalls.add(call)
                result.success(null)
            } else {
                result.error("not_attached", "PlaybackBridge.attach() has not been called", null)
            }
            return
        }
        dispatch(player, call, result)
    }

    private fun attach(result: MethodChannel.Result) {
        val existing = controller
        if (existing != null) {
            result.success(null)
            return
        }
        attached = true
        val token = SessionToken(
            context,
            ComponentName(context, PlaybackService::class.java),
        )
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val player = runCatching { future.get() }.getOrNull()
            if (player == null) {
                result.error("no_session", "Could not connect to the playback service", null)
                return@addListener
            }
            controller = player
            player.addListener(this)
            val queued = pendingCalls.toList()
            pendingCalls.clear()
            queued.forEach { dispatch(player, it, ImmediateResult()) }
            emitState()
            emitNowPlaying()
            emitQueue()
            result.success(null)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun dispatch(player: MediaController, call: MethodCall, result: MethodChannel.Result) {
        try {
            when (call.method) {
                "play" -> player.play()
                "pause" -> player.pause()
                "stop" -> {
                    player.pause()
                    player.seekTo(0)
                }

                "seek" -> player.seekTo((call.argument<Number>("positionMs") ?: 0).toLong())
                "skipNext" -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                "skipPrevious" -> if (player.hasPreviousMediaItem()) {
                    player.seekToPreviousMediaItem()
                } else {
                    player.seekTo(0)
                }

                "skipToIndex" -> {
                    val index = call.argument<Int>("index") ?: 0
                    if (index in 0 until player.mediaItemCount) player.seekToDefaultPosition(index)
                }

                "setQueue" -> {
                    val items = PlaybackMessages.toMediaItemList(call.argument<List<*>>("items"))
                    val index = (call.argument<Int>("index") ?: 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
                    player.setMediaItems(items, index, 0L)
                    player.prepare()
                }

                "addToQueue" -> player.addMediaItems(
                    PlaybackMessages.toMediaItemList(call.argument<List<*>>("items")),
                )

                "insertNext" -> {
                    val items = PlaybackMessages.toMediaItemList(call.argument<List<*>>("items"))
                    var at = player.currentMediaItemIndex + 1
                    items.forEach { player.addMediaItem(at++, it) }
                }

                "removeAt" -> {
                    val index = call.argument<Int>("index") ?: -1
                    if (index in 0 until player.mediaItemCount) player.removeMediaItem(index)
                }

                "move" -> {
                    val from = call.argument<Int>("from") ?: -1
                    val to = call.argument<Int>("to") ?: -1
                    if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount) {
                        player.moveMediaItem(from, to)
                    }
                }

                "clearQueue" -> player.clearMediaItems()
                "setRepeat" -> player.repeatMode = PlaybackMessages.repeatToPlayerMode(call.argument<String>("mode"))
                "setShuffle" -> player.shuffleModeEnabled = call.argument<Boolean>("enabled") ?: false
                "getState" -> {
                    result.success(PlaybackMessages.stateToMap(player))
                    return
                }

                // The equalizer attaches to the Android audio session, which the controller
                // API does not expose, so it is asked of the service as a custom command.
                // Answered asynchronously; null means "no output yet, ask again later".
                "audioSessionId" -> {
                    val future = player.sendCustomCommand(
                        SessionCommand(PlaybackService.ACTION_AUDIO_SESSION_ID, Bundle.EMPTY),
                        Bundle.EMPTY,
                    )
                    future.addListener({
                        val sessionResult = runCatching { future.get() }.getOrNull()
                        val id = sessionResult?.extras?.getInt(PlaybackService.KEY_AUDIO_SESSION_ID, 0) ?: 0
                        result.success(if (id == 0) null else id)
                    }, ContextCompat.getMainExecutor(context))
                    return
                }

                // The visualizer and the equalizer intent are still not wired. Answering
                // "false" rather than throwing keeps the old engine's callers working.
                "startVisualizer", "stopVisualizer", "openEqualizer" -> {
                    result.success(false)
                    return
                }

                else -> {
                    result.notImplemented()
                    return
                }
            }
            result.success(null)
        } catch (error: Exception) {
            result.error("playback_error", error.message, null)
        }
    }

    // ------------------------------------------------------------------ events

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAYER_ERROR,
                Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
            )
        ) {
            emitState()
            emitNowPlaying()
            emitQueue()
        }
        syncTicker()
    }

    private fun emitState() {
        val player = controller ?: return
        sink?.success(PlaybackMessages.stateToMap(player) + ("type" to PlaybackMessages.TYPE_STATE))
    }

    private fun emitNowPlaying() {
        val player = controller ?: return
        val item = player.currentMediaItem
        sink?.success(
            mapOf(
                "type" to PlaybackMessages.TYPE_NOW_PLAYING,
                "item" to item?.let(PlaybackMessages::toMap),
            ),
        )
    }

    private fun emitQueue() {
        val player = controller ?: return
        sink?.success(PlaybackMessages.queueToMap(player) + ("type" to PlaybackMessages.TYPE_QUEUE))
    }

    // Position does not change with an event, so while playing the state is re-sent twice a
    // second: enough for a progress bar without waking the main thread on every frame.
    private fun syncTicker() {
        if (controller?.isPlaying == true) startTicker() else stopTicker()
    }

    private val tick = object : Runnable {
        override fun run() {
            emitState()
            if (controller?.isPlaying == true) main.postDelayed(this, TICK_MS)
        }
    }

    private fun startTicker() {
        stopTicker()
        main.postDelayed(tick, TICK_MS)
    }

    private fun stopTicker() {
        main.removeCallbacks(tick)
    }

    /** Results for calls that were replayed after the controller became available. */
    private class ImmediateResult : MethodChannel.Result {
        override fun success(result: Any?) = Unit

        override fun error(errorCode: String, errorMessage: String?, errorDetails: Any?) {
            android.util.Log.w("PlaybackBridge", "replayed call failed: $errorCode $errorMessage")
        }

        override fun notImplemented() = Unit
    }

    companion object {
        const val METHODS = "app.trosic/playback"
        const val EVENTS = "app.trosic/playback_events"
        private const val TICK_MS = 500L
    }
}
