package app.trosic.replay26.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.core.graphics.createBitmap
import android.net.Uri
import android.opengl.GLES30
import androidx.core.content.FileProvider
import app.trosic.replay26.data.ReplayData
import app.trosic.replay26.render.Assets
import app.trosic.replay26.render.EglSession
import app.trosic.replay26.render.FilmPainter
import app.trosic.replay26.scenes.Timeline
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/** Renders the finished summary card as a 1080 x 1920 PNG, then shares or saves it. */
object ShareExport {
    private const val WIDTH = 1080
    private const val HEIGHT = 1920

    /** A moment of scene 12 at which every block of the card has settled. */
    private const val CARD_TIME = 71.0

    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "replay26-export") }.asCoroutineDispatcher()

    val fileName = "${Timeline.SCENES.last().id}.png"

    @SuppressLint("UseKtx")
    suspend fun render(
        context: Context,
        data: ReplayData,
        reducedMotion: Boolean,
        artwork: Map<String, Bitmap> = emptyMap(),
    ): File = withContext(dispatcher) {
        val assets = Assets(context, data, artwork)
        val egl = EglSession(null, WIDTH, HEIGHT)
        val bitmap = try {
            FilmPainter(assets, assets.createRenderer(WIDTH, HEIGHT, 2048)).paint(CARD_TIME, reducedMotion)
            val pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            val glError = GLES30.glGetError()
            check(glError == GLES30.GL_NO_ERROR) { "Replay export glReadPixels failed: 0x${glError.toString(16)}" }
            val upsideDown = createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            upsideDown.copyPixelsFromBuffer(pixels)
            Bitmap.createBitmap(upsideDown, 0, 0, WIDTH, HEIGHT, Matrix().apply { preScale(1f, -1f) }, false)
        } finally {
            egl.release()
        }
        val dir = File(context.cacheDir, "replay26-share").apply { mkdirs() }
        File(dir, fileName).also { file ->
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }

    fun share(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, uri)
        context.startActivity(Intent.createChooser(send, title))
    }

    /** Copies the rendered card to the document the user picked. */
    suspend fun save(context: Context, file: File, target: Uri) = withContext(dispatcher) {
        checkNotNull(context.contentResolver.openOutputStream(target)) { "Cannot open $target" }
            .use { out -> file.inputStream().use { it.copyTo(out) } }
    }
}
