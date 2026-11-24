package app.trosic.core.deezer

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Write a small JSON document so a crash leaves either the old bytes or the new ones.
 *
 * `settings.json` holds the ARL: a process killed halfway through `writeText` truncates it and
 * signs the user out with no explanation. `playback.json` is read by the activity while the
 * service writes it and can be left half-written the same way. Writing to a sibling temp file,
 * flushing it to disk, and renaming it over the target makes each write all-or-nothing on the
 * same filesystem; POSIX rename is atomic and never exposes a partially written target.
 *
 * JVM-only on purpose: it lives beside the pure file formats so its behaviour is unit-tested,
 * while :app supplies the directories and the Android `Context`.
 */
object AtomicFile {

    private val sequence = AtomicInteger()

    fun write(file: File, text: String) {
        val dir = file.absoluteFile.parentFile ?: error("No parent directory for ${file.path}")
        if (!dir.isDirectory && !dir.mkdirs()) error("Cannot create ${dir.path}")
        val tmp = File(dir, ".${file.name}.${sequence.incrementAndGet()}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(file)) error("Could not replace ${file.name} atomically")
        } finally {
            // A successful rename moved the file; a failed write must not leave debris behind.
            tmp.delete()
        }
    }
}
