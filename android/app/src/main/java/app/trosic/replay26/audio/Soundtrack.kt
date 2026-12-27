package app.trosic.replay26.audio

import android.content.Context
import java.io.File

/** Supplies the pre-rendered 72-second backing track bundled with Replay. */
internal object Soundtrack {
    private const val ASSET = "replay26/soundtrack.wav"
    private const val WAV_LENGTH_BYTES = 6_350_444L

    /** Copy the packaged PCM soundtrack to cache once; playback never synthesizes audio at runtime. */
    fun file(context: Context): File {
        val target = File(context.cacheDir, "replay26/soundtrack-v3.wav")
        if (target.isFile && target.length() == WAV_LENGTH_BYTES) return target
        target.parentFile?.mkdirs()
        val temporary = File(target.path + ".tmp")
        context.assets.open(ASSET).use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
        check(temporary.length() == WAV_LENGTH_BYTES) { "Replay soundtrack asset copied incompletely" }
        check(temporary.renameTo(target)) { "Could not install Replay soundtrack in cache" }
        return target
    }
}
