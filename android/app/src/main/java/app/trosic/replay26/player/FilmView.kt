package app.trosic.replay26.player

import android.annotation.SuppressLint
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

private const val MAX_RENDER_WIDTH = 900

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

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceIn(2, MAX_RENDER_WIDTH)
        val h = (w * 16 / 9).coerceAtLeast(2)
        texture.setDefaultBufferSize(w, h)
        loop = RenderLoop(Surface(texture), w, h).also { it.start() }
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
        private val surface: Surface, private val width: Int, private val height: Int,
    ) : Choreographer.FrameCallback {
        private val thread = HandlerThread("replay26-gl")
        private lateinit var handler: Handler
        private var egl: EglSession? = null
        private var painter: FilmPainter? = null
        private var drawnAt = -1.0
        private var drawnReduced = false

        fun start() {
            thread.start()
            handler = Handler(thread.looper)
            handler.post {
                try {
                    val assets = Assets(context.applicationContext, data, artwork)
                    egl = EglSession(surface)
                    painter = FilmPainter(assets, assets.createRenderer(width, height, 1024))
                    Choreographer.getInstance().postFrameCallback(this)
                } catch (e: Exception) {
                    Log.e("Replay26", "Cannot start the renderer", e)
                    post(onFailure)
                }
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            val painter = painter ?: return
            val t = clock.position
            val reduced = reducedMotion
            if (t != drawnAt || reduced != drawnReduced) {
                painter.paint(t, reduced)
                egl?.swap()
                if (drawnAt < 0) post { clock.ready = true }
                drawnAt = t
                drawnReduced = reduced
            }
            Choreographer.getInstance().postFrameCallback(this)
        }

        fun shutdown() {
            clock.ready = false
            handler.post {
                Choreographer.getInstance().removeFrameCallback(this)
                painter = null
                egl?.release()
                egl = null
                surface.release()
            }
            thread.quitSafely()
            thread.join(2000)
        }
    }
}
