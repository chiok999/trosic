package app.trosic.replay26.player

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.render.Assets
import app.trosic.replay26.render.EglSession
import app.trosic.replay26.render.FilmPainter
import app.trosic.replay26.scenes.Timeline

private const val LOW_RAM_RENDER_WIDTH = 900
private const val CAPABLE_RENDER_WIDTH = 1080

/** TextureView that paints the clock's current instant on its own GL thread. */
@SuppressLint("ViewConstructor")
internal class FilmView(
    context: Context,
    private val data: ReplayData,
    private val clock: PlayerClock,
    private val artwork: Map<String, Bitmap> = emptyMap(),
    private val onFailure: () -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {

    @Volatile var reducedMotion = false
    private var loop: RenderLoop? = null

    fun requestFrame() = loop?.requestFrame()

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val lowRam = activityManager.isLowRamDevice
        val renderCap = if (lowRam) LOW_RAM_RENDER_WIDTH else CAPABLE_RENDER_WIDTH
        val w = width.coerceIn(2, renderCap)
        val h = (w * 16 / 9).coerceAtLeast(2)
        texture.setDefaultBufferSize(w, h)
        val textureSize = if (lowRam) 256 else Assets.HIGH_TEXTURE_SIZE
        loop = RenderLoop(Surface(texture), w, h, textureSize).also { it.start() }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        onSurfaceTextureDestroyed(texture)
        onSurfaceTextureAvailable(texture, width, height)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        loop?.shutdown()
        loop = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    private inner class RenderLoop(
        private val surface: Surface, private val width: Int, private val height: Int, private val textureSize: Int,
    ) : Choreographer.FrameCallback {
        private val thread = HandlerThread("replay26-gl")
        private lateinit var handler: Handler
        private var egl: EglSession? = null
        private var painter: FilmPainter? = null
        private var drawnAt = -1.0
        private var drawnReduced = false
        private var drawnSceneIndex = -1
        private var failed = false
        private var framePosted = false
        private var reducedWake: Runnable? = null

        fun requestFrame() {
            if (!::handler.isInitialized) return
            handler.post {
                reducedWake?.let(handler::removeCallbacks)
                reducedWake = null
                if (!framePosted) {
                    framePosted = true
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }

        private fun postNextFrame() {
            if (!framePosted) {
                framePosted = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        private fun scheduleReducedWake(sceneIndex: Int, position: Double) {
            reducedWake?.let(handler::removeCallbacks)
            val nextStart = clock.scenes.getOrNull(sceneIndex + 1)?.start ?: Timeline.DURATION
            val delayMs = ((nextStart - position) * 1_000.0).toLong().coerceAtLeast(1L)
            reducedWake = Runnable {
                reducedWake = null
                if (clock.running) postNextFrame()
            }.also { handler.postDelayed(it, delayMs) }
        }

        private fun fail(error: Throwable) {
            if (failed) return
            failed = true
            Log.e("Replay26", "Renderer failed; switching to the static Replay summary", error)
            Choreographer.getInstance().removeFrameCallback(this)
            framePosted = false
            reducedWake?.let(handler::removeCallbacks)
            reducedWake = null
            painter = null
            try {
                egl?.release()
            } catch (releaseError: Throwable) {
                Log.w("Replay26", "Could not release the failed renderer", releaseError)
            }
            egl = null
            post(onFailure)
        }

        fun start() {
            thread.start()
            handler = Handler(thread.looper)
            handler.post {
                try {
                    val assets = Assets(context.applicationContext, data, artwork, textureSize)
                    egl = EglSession(surface)
                    painter = FilmPainter(assets, assets.createRenderer(width, height, if (textureSize <= 256) 768 else 1024))
                    postNextFrame()
                } catch (error: Throwable) {
                    fail(error)
                }
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            framePosted = false
            try {
                val activePainter = painter ?: return
                val t = clock.position
                val reduced = reducedMotion
                val sceneIndex = Timeline.indexAt(t, clock.scenes)
                val fading = reduced && sceneIndex > 0 && t - clock.scenes[sceneIndex].start <= .22
                val changed = if (reduced) {
                    sceneIndex != drawnSceneIndex || (fading && t != drawnAt) || reduced != drawnReduced
                } else t != drawnAt || reduced != drawnReduced
                if (changed) {
                    activePainter.paint(t, reduced)
                    check(egl?.swap() == true) { "eglSwapBuffers failed" }
                    if (drawnAt < 0) post { clock.ready = true }
                    drawnAt = t
                    drawnReduced = reduced
                    drawnSceneIndex = sceneIndex
                }
                if (clock.running) {
                    if (reduced && !fading) scheduleReducedWake(sceneIndex, t) else postNextFrame()
                } else {
                    reducedWake?.let(handler::removeCallbacks)
                    reducedWake = null
                }
            } catch (error: Throwable) {
                fail(error)
            }
        }

        fun shutdown() {
            clock.ready = false
            if (::handler.isInitialized) {
                handler.post {
                    Choreographer.getInstance().removeFrameCallback(this)
                    framePosted = false
                    reducedWake?.let(handler::removeCallbacks)
                    reducedWake = null
                    painter = null
                    try {
                        egl?.release()
                    } catch (releaseError: Throwable) {
                        Log.w("Replay26", "Could not release renderer during shutdown", releaseError)
                    }
                    egl = null
                    surface.release()
                }
                thread.quitSafely()
            } else {
                thread.quitSafely()
                surface.release()
            }
        }
    }
}
