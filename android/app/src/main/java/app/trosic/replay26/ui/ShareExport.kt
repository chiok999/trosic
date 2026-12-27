package app.trosic.replay26.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import androidx.core.graphics.withClip
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES30
import android.net.Uri
import androidx.core.graphics.createBitmap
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

/** Renders portrait, square-summary, or individual-scene PNGs for sharing and saving. */
object ShareExport {
    private const val WIDTH = 1080
    private const val HEIGHT = 1920
    private const val CARD_TIME = 71.0
    private const val SQUARE = 1080
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "replay26-export") }.asCoroutineDispatcher()
    val fileName = "${Timeline.SCENES.last().id}.png"

    @SuppressLint("UseKtx")
    suspend fun render(
        context: Context,
        data: ReplayData,
        reducedMotion: Boolean,
        artwork: Map<String, Bitmap> = emptyMap(),
    ): File = renderFilm(context, data, CARD_TIME, reducedMotion, artwork, "summary")

    /** Export the currently selected scene as a full-resolution portrait image. */
    @SuppressLint("UseKtx")
    suspend fun renderScene(
        context: Context,
        data: ReplayData,
        time: Double,
        reducedMotion: Boolean,
        artwork: Map<String, Bitmap> = emptyMap(),
        sceneNumber: Int,
    ): File = renderFilm(context, data, time.coerceIn(0.0, Timeline.DURATION), reducedMotion, artwork, "scene-$sceneNumber")

    @SuppressLint("UseKtx")
    private suspend fun renderFilm(
        context: Context,
        data: ReplayData,
        time: Double,
        reducedMotion: Boolean,
        artwork: Map<String, Bitmap>,
        suffix: String,
    ): File = withContext(dispatcher) {
        val assets = Assets(context, data, artwork)
        val egl = EglSession(null, WIDTH, HEIGHT)
        val bitmap = try {
            FilmPainter(assets, assets.createRenderer(WIDTH, HEIGHT, 2048)).paint(time, reducedMotion)
            val pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            val glError = GLES30.glGetError()
            check(glError == GLES30.GL_NO_ERROR) { "Replay export glReadPixels failed: 0x${glError.toString(16)}" }
            val upsideDown = createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            try {
                upsideDown.copyPixelsFromBuffer(pixels)
                Bitmap.createBitmap(upsideDown, 0, 0, WIDTH, HEIGHT, Matrix().apply { preScale(1f, -1f) }, false)
            } finally {
                upsideDown.recycle()
            }
        } finally {
            egl.release()
        }
        try {
            val dir = File(context.cacheDir, "replay26-share").apply { mkdirs() }
            File(dir, "replay26-$suffix.png").also { file ->
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** A square 1080 px social card with real Replay totals, top artist, and top song. */
    suspend fun renderSquareSummary(
        context: Context,
        data: ReplayData,
        artwork: Map<String, Bitmap> = emptyMap(),
    ): File = withContext(dispatcher) {
        val bitmap = createBitmap(SQUARE, SQUARE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.shader = LinearGradient(0f, 0f, SQUARE.toFloat(), SQUARE.toFloat(),
                intArrayOf(Color.rgb(18, 15, 39), Color.rgb(89, 22, 71), Color.rgb(18, 15, 39)), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, SQUARE.toFloat(), SQUARE.toFloat(), paint)
            paint.shader = null
            val bold = Typeface.createFromAsset(context.assets, "replay26/fonts/Montserrat.ttf")
            val display = Typeface.createFromAsset(context.assets, "replay26/fonts/Anton-Regular.ttf")
            fun text(value: String, x: Float, baseline: Float, size: Float, face: Typeface, colour: Int = Color.WHITE) {
                paint.color = colour
                paint.typeface = face
                paint.textSize = size
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(value, x, baseline, paint)
            }
            text(String.format(java.util.Locale.getDefault(), data.text["square_title"], data.year), 64f, 92f, 30f, bold, Color.rgb(255, 220, 103))
            text(data.minutes.toString(), 54f, 350f, 246f, display)
            text(data.text["square_minutes"], 68f, 410f, 28f, bold, Color.rgb(255, 220, 103))

            val artist = data.artists.firstOrNull()?.takeIf { !it.isPlaceholder }
            val artistArt = artist?.let { artwork["artist_${it.key}"] }
            if (artistArt != null) {
                val box = RectF(690f, 135f, 1016f, 461f)
                val path = Path().apply { addRoundRect(box, 28f, 28f, Path.Direction.CW) }
                canvas.withClip(path) {
                    val shader = BitmapShader(artistArt, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    val scale = maxOf(box.width() / artistArt.width, box.height() / artistArt.height)
                    shader.setLocalMatrix(Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(box.left + (box.width() - artistArt.width * scale) / 2f,
                            box.top + (box.height() - artistArt.height * scale) / 2f)
                    })
                    paint.shader = shader
                    drawRect(box, paint)
                    paint.shader = null
                }
            } else {
                paint.color = Color.argb(90, 255, 255, 255)
                canvas.drawRoundRect(690f, 135f, 1016f, 461f, 28f, 28f, paint)
            }
            text(artist?.name ?: data.text["music_listener"], 68f, 510f, 48f, bold)
            text(data.text["square_artist"], 68f, 552f, 22f, bold, Color.rgb(255, 220, 103))

            val baseline = 716f
            val stats = listOf(
                data.activeDays.toString() to data.text["square_active_days"],
                data.totals.songs.toString() to data.text["square_songs"],
                data.totals.artists.toString() to data.text["square_artists"],
            )
            stats.forEachIndexed { index, (value, label) ->
                val x = 68f + index * 335f
                paint.color = Color.argb(64, 255, 255, 255)
                canvas.drawRoundRect(x, 605f, x + 300f, 795f, 20f, 20f, paint)
                text(value, x + 22f, baseline, 54f, display)
                text(label, x + 22f, 760f, 20f, bold, Color.rgb(255, 220, 103))
            }

            val topSong = data.songs.firstOrNull()
            text(data.text["square_song"], 68f, 890f, 24f, bold, Color.rgb(255, 220, 103))
            text(topSong?.title?.take(35) ?: "", 68f, 958f, 42f, bold)
            text(topSong?.artist?.take(52) ?: "", 68f, 1008f, 26f, bold, Color.LTGRAY)
            val out = File(context.cacheDir, "replay26-share").apply { mkdirs() }
            File(out, "replay26-square-${data.year}.png").also { file ->
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        } finally {
            bitmap.recycle()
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
