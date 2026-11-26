package app.trosic.youtube

import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.InnerTubeLogEvent

/**
 * Keeps the extractor's own explanation of what it did.
 *
 * ## Why this exists
 *
 * The library emits a diagnosis at every step it takes, and every logger in this app was
 * `InnerTubeLogger.NONE`. So when a resolve failed, all that survived was a joined string of
 * status codes:
 *
 * ```
 * VISIONOS -> playability:UNPLAYABLE | WEB_REMIX -> playability:LOGIN_REQUIRED | ...
 * ```
 *
 * That tells you *what* each profile answered and nothing about *why* - which gate rejected
 * it, whether a request was even sent, whether a token was minted for it. The library knew.
 * It said so. Nobody was listening.
 *
 * ## What it is not
 *
 * Not a debug flag that changes behaviour. The logger only observes. Leaving it wired in
 * production is deliberate: the one question that matters most on a real phone - "why did this
 * particular track fail for this particular user" - is answerable from a ring buffer and
 * from nothing else, because the failure happens on a device nobody is watching.
 *
 * ## Privacy
 *
 * Event details are line-level diagnostics: client ids, gate names, status codes, timings.
 * This class does not inspect or filter them, and it should stay that way - if a future event
 * ever carries a URL or a cookie, that is a bug in the library's logging, and filtering it
 * here would hide it rather than fix it. The buffer is bounded and in-memory: it never touches
 * disk and never leaves the process except through a probe that asks for it.
 */
internal object YtDiagnostics {

    private const val CAPACITY = 300

    private val lines = ArrayDeque<String>(CAPACITY)

    /** A monotonically increasing count, so a caller can tell whether anything was logged. */
    @Volatile
    var recorded: Int = 0
        private set

    val isEmpty: Boolean
        get() = lines.isEmpty()

    /** The most recent lines, oldest first. */
    fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

    /** A one-line summary for an annotation, where length matters. */
    fun summary(limit: Int = 6): String =
        snapshot().takeLast(limit).joinToString(" | ").ifEmpty { "(logger recorded nothing)" }

    fun clear() {
        synchronized(lines) {
            lines.clear()
        }
    }

    private fun record(line: String) {
        synchronized(lines) {
            if (lines.size >= CAPACITY) lines.removeFirst()
            lines.addLast(line)
        }
        recorded++
    }

    /**
     * Builds a logger bound to this buffer.
     *
     * One instance per client is fine - they all write to the same buffer, and a resolve that
     * spans two clients is easier to read in one place than split across two.
     */
    fun logger(): InnerTubeLogger = InnerTubeLogger { event -> record(format(event)) }

    /**
     * Flattens an event into one line.
     *
     * Structured fields are preferred over [InnerTubeLogEvent.message] where they exist,
     * because the message is prose and the fields are the machine-readable half - and the
     * fields are what a grep can act on.
     */
    private fun format(event: InnerTubeLogEvent): String {
        val details =
            event.details.entries
                .joinToString(" ") { (key, value) -> "$key=$value" }
        return buildString {
            append(event.level.name.padEnd(5))
            append(' ')
            append(event.tag)
            event.mediaId?.let { id -> append('[').append(id).append(']') }
            append(": ")
            append(event.message)
            if (details.isNotEmpty()) append(" { ").append(details).append(" }")
        }
    }
}
