package app.trosic.youtube

import com.metrolist.innertubex.extraction.potoken.parseAttestationInterpreterUrl
import com.metrolist.innertubex.extraction.potoken.parseWebPageAttestationContext
import com.metrolist.innertubex.extraction.potoken.requireTrustedAttestationInterpreterUrl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * The live probe. **Skipped unless `TROSIC_YT_LIVE=1`.**
 *
 * Everything shipped so far is verified only against captured response shapes. This is the
 * first code that talks to YouTube, and it exists to answer three questions that no amount of
 * reading settled:
 *
 *  1. Does the anonymous `visitorData` bootstrap work from this app's ktor/OkHttp stack?
 *  2. Does WEB_REMIX return catalogue data anonymously, or does search want a token too?
 *  3. Does TVHTML5 hand back a plain audio URL, a ciphered one, or SABR? This decides
 *     whether the next piece of work is player wiring or the cipher service.
 *
 * It also measures throughput on a range request. That is not decoration: an untransformed
 * `n` parameter is the difference between a normal stream and a 50 KB/s trickle, and it is
 * only observable as a rate, never as a flag in the response.
 *
 * ## Why it is opt-in
 *
 * A test that needs the public internet has no business in a suite that must be
 * deterministic. Left in the normal run it would fail on a runner with no egress, or on the
 * morning Google changes a shape, and either would look like a regression in Trosic. So it
 * is gated: absent the environment variable it reports as skipped and asserts nothing.
 *
 * It deliberately does **not** assert on what YouTube returned. The point is to report, and
 * a probe that fails when it finds something interesting is a probe that hides its findings
 * in a stack trace. It fails only when it cannot reach YouTube at all, which is a real
 * configuration problem worth going red for.
 *
 * ## Why the stages are separate functions
 *
 * The first draft was one long `runBlocking` body with early `return`s and a lambda passed
 * as an argument. That produced three compile errors in three CI round trips - a plain
 * `return` inside a lambda, a `say(...)` invocation where a function reference was meant -
 * none of which a compiler here could catch, because this sandbox has no JDK.
 *
 * So the structure is deliberately boring: small functions that return a value, no early
 * exits, no lambdas crossing a boundary. When the compiler cannot run locally, the cheapest
 * thing is code with nothing in it to be wrong about.
 */
class YtLiveProbeTest {

    private val enabled: Boolean = System.getenv("TROSIC_YT_LIVE") == "1"

    private val report = StringBuilder()

    private fun say(line: String) {
        report.append(line).append('\n')
        println("[YtProbe] $line")
    }

    @Test
    fun `live probe`() {
        assumeTrue("set TROSIC_YT_LIVE=1 to run the live probe", enabled)
        say("=== Trosic YouTube live probe ===")
        val attempt = runCatching { runBlocking { probeCatalogueAndResolve() } }
        val error = attempt.exceptionOrNull()
        if (error != null) {
            reportThrowable(error)
            throw error
        }
    }

    /**
     * Prints a throwable and its causes line by line.
     *
     * This exists because the runner's stack trace is not readable from here - the job log
     * redirects to a blob host this agent cannot reach, so the only text that survives is
     * what the probe prints itself. An exception thrown out of the test body would be
     * captured by Gradle and lost; an exception described in `[YtProbe]` lines reaches the
     * annotations.
     */
    private fun reportThrowable(error: Throwable) {
        say("=== probe aborted ===")
        say("${describe(error)}")
        error.stackTrace.take(15).forEach { frame -> say("  at $frame") }
        var cause = error.cause
        var depth = 0
        while (cause != null && depth < 4) {
            say("caused by ${describe(cause)}")
            cause.stackTrace.take(10).forEach { frame -> say("    at $frame") }
            cause = cause.cause
            depth++
        }
    }

    /**
     * Runs the four stages, each of which reports and returns a value rather than exiting.
     *
     * `resolved` is the state machine: a failure at any stage stops the later ones by being
     * null, which is what an early `return` was doing before - only without the lambda rules.
     */
    private suspend fun probeCatalogueAndResolve() {
        say("stage: create client")
        // The token-free path on purpose. A JVM unit test has no WebView and no Service, and
        // more importantly this is the baseline P4 measured: if the probe only ever ran with
        // an attestation minter, a regression in the minter would read as a content problem.
        val built = runCatching { YouTubeMusic.createWithoutAttestation() }
        val music = built.getOrNull()
        if (music == null) {
            say("create: FAILED ${describe(built.exceptionOrNull())}")
            say("=== conclusion: the innertubex client could not even be constructed ===")
            reportThrowable(built.exceptionOrNull() ?: IllegalStateException("create returned null"))
            throw built.exceptionOrNull() ?: IllegalStateException("create returned null")
        }
        say("create: ok")
        try {
            reportBootstrap(music)
            reportAttestationHttp(music.visitorDataForProbe())

            val tracks = reportSearch(music)
            if (tracks.isEmpty()) {
                say("=== stop: no tracks to resolve ===")
            } else {
                val spec = reportResolve(music, tracks.first().videoId)
                if (spec != null) {
                    reportFetch(spec)
                } else {
                    say("=== stop: nothing to fetch ===")
                }
            }
        } finally {
            music.close()
        }
    }

    private suspend fun reportBootstrap(music: YouTubeMusic) {
        val outcome = runCatching { music.ensureSession() }
        if (outcome.isSuccess) {
            say("bootstrap: ok")
        } else {
            // Not fatal: a request without a visitor id can still succeed, and that
            // distinction is worth reporting rather than failing on.
            say("bootstrap: failed (${describe(outcome.exceptionOrNull())})")
        }
    }

    /**
     * Proves the three attestation stages that are **plain HTTP**, without a WebView.
     *
     * The minter needs a real WebView for the BotGuard program itself, which is why it has an
     * instrumented test. But everything before that is ordinary requests, and if any of them
     * stops working the minter fails for a reason that has nothing to do with JavaScript. This
     * runs them in CI, on every push, for the cost of three round trips.
     *
     * The stages, in the order the minter does them:
     *  1. Fetch a watch page and parse the paired BotGuard challenge and event id.
     *  2. Read the challenge's interpreter URL and check it is one of the trusted hosts.
     *  3. Download that interpreter and confirm it is actually JavaScript.
     *
     * What this cannot prove: that the challenge runs, that JNN issues an integrity token, or
     * that a PO token comes out. Those are the instrumented test's job.
     */
    private fun reportAttestationHttp(visitorData: String?) {
        say("attest-1: fetching a watch page for a challenge")
        val page = fetchWatchPage(visitorData)
        if (page == null) {
            say("  FAILED (no page)")
            say("=== conclusion: ATTESTATION HTTP BROKEN at stage 1 - the minter cannot start ===")
            return
        }
        say("  page: ${page.length} chars")

        val context = runCatching { parseWebPageAttestationContext(page) }
        val attestation = context.getOrNull()
        if (attestation == null) {
            say("  FAILED to parse a challenge: ${describe(context.exceptionOrNull())}")
            say("=== conclusion: PAGE SHAPE CHANGED - no paired challenge/event id in the page ===")
            return
        }
        say("  challenge: ${attestation.challenge.length} chars, eventId: ${attestation.eventId.length} chars")

        val urlAttempt = runCatching { parseAttestationInterpreterUrl(attestation.challenge) }
        val rawUrl = urlAttempt.getOrNull()
        if (rawUrl == null) {
            say("  FAILED to read the interpreter URL: ${describe(urlAttempt.exceptionOrNull())}")
            say("=== conclusion: CHALLENGE SHAPE CHANGED - no interpreter URL in it ===")
            return
        }
        say("  interpreter: ${rawUrl.take(80)}")

        val trusted = runCatching { requireTrustedAttestationInterpreterUrl(rawUrl) }
        if (trusted.isFailure) {
            say("  REJECTED as untrusted: ${describe(trusted.exceptionOrNull())}")
            say("=== conclusion: HOST ALLOWLIST STALE - the interpreter moved to a new host ===")
            return
        }
        say("  interpreter host is trusted")

        val script = fetchText(trusted.getOrNull()!!, MAX_INTERPRETER_BYTES)
        if (script == null) {
            say("  FAILED to download the interpreter")
            say("=== conclusion: ATTESTATION HTTP BROKEN at stage 3 - interpreter unreachable ===")
            return
        }
        say("  interpreter: ${script.length} chars, javascript=${script.contains("function") }")
        say("=== conclusion: ATTESTATION HTTP OK - challenge, allowlist and interpreter all work ===")
    }

    /** A watch page with the same visitor header and consent cookie the minter sends. */
    private fun fetchWatchPage(visitorData: String?): String? {
        val url = "https://www.youtube.com/watch?v=$ATTEST_VIDEO_ID"
        val attempt = runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", WATCH_PAGE_UA)
            connection.setRequestProperty("Accept", "text/html")
            if (visitorData != null) connection.setRequestProperty("X-Goog-Visitor-Id", visitorData)
            connection.setRequestProperty("Cookie", "SOCS=CAI")
            val status = connection.responseCode
            say("  watch page HTTP $status")
            val body = if (status in 200..299) readCapped(connection, MAX_WATCH_PAGE_BYTES) else ""
            connection.disconnect()
            body.takeIf { it.isNotBlank() }
        }
        if (attempt.isFailure) say("  watch page exception ${describe(attempt.exceptionOrNull())}")
        return attempt.getOrNull()
    }

    private fun fetchText(url: String, cap: Int): String? {
        val attempt = runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", WATCH_PAGE_UA)
            val status = connection.responseCode
            say("  interpreter HTTP $status")
            val body = if (status in 200..299) readCapped(connection, cap) else ""
            connection.disconnect()
            body.takeIf { it.isNotBlank() }
        }
        if (attempt.isFailure) say("  interpreter exception ${describe(attempt.exceptionOrNull())}")
        return attempt.getOrNull()
    }

    private fun readCapped(connection: HttpURLConnection, cap: Int): String {
        val buffer = ByteArray(64 * 1024)
        val out = java.io.ByteArrayOutputStream()
        connection.inputStream.use { input ->
            while (out.size() < cap) {
                val read = input.read(buffer, 0, minOf(buffer.size, cap - out.size()))
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
        }
        return out.toString("UTF-8")
    }

    private suspend fun reportSearch(music: YouTubeMusic): List<YtTrack> {
        val outcome = runCatching { music.catalog.searchSongs("bohemian rhapsody", 5) }
        val tracks = outcome.getOrNull()
        if (tracks == null) {
            say("search: FAILED ${describe(outcome.exceptionOrNull())}")
            say("=== conclusion: catalogue unreachable; network or wiring, not parsing ===")
            assertTrue("could not reach YouTube at all", false)
            return emptyList()
        }
        say("search: ${tracks.size} result(s)")
        tracks.take(3).forEach { track ->
            say("  - ${track.videoId} | ${track.title} | artists=${track.artists} | ${track.durationSeconds}s")
        }
        if (tracks.isEmpty()) {
            say("=== conclusion: zero rows - empty result or a shape change ===")
        }
        return tracks
    }

    private suspend fun reportResolve(music: YouTubeMusic, videoId: String): YtStreamSpec? {
        val outcome = runCatching { music.streamResolver.resolve(videoId) }
        val spec = outcome.getOrNull()
        if (spec == null) {
            classifyResolveFailure(outcome.exceptionOrNull())
            return null
        }
        say("resolve: ok via ${spec.clientProfile}")
        say("  host=${runCatching { URL(spec.url).host }.getOrDefault("?")}")
        say("  mime=${spec.mimeType} expires=${spec.expiresAt}")
        say("  headers=${spec.headers.keys.sorted()}")
        // These two decide how the player is wired, not whether it works. A bounded range
        // that the player does not respect reads as a stall part-way through a track.
        say("  url=${spec.url.take(120)}")
        return spec
    }

    /** The three outcomes that mean different next steps, told apart by message. */
    private fun classifyResolveFailure(error: Throwable?) {
        val message = error?.message.orEmpty()
        say("resolve: FAILED ${describe(error)}")
        // The per-client trail. Without this every failure is the same sentence; with it a
        // sweep of token-gate refusals and a sweep of expired configs are told apart in one
        // line each, and they call for completely different work.
        val trail = (error as? YtPlaybackException)?.attempts.orEmpty()
        if (trail.isEmpty()) {
            say("  (no client attempts recorded)")
        } else {
            say("  clients tried, in order:")
            trail.forEach { line -> say("    $line") }
        }
        // Classified from the client trail, not from the message. The message is a
        // human-readable summary chosen by the resolver; the trail is what actually happened,
        // and it is the only thing that can tell a token gap from a content gap.
        val tokenGated = trail.count { line -> line.contains("PO-token provider unavailable") }
        val loginRequired = trail.count { line -> line.contains("LOGIN_REQUIRED") }
        val shapeEmpty = trail.count { line -> line.contains("response_shape:") && line.contains("sabr=absent") }
        when {
            // A profile was selected and answered, but the response carried no media at all.
            // That is not a token problem - the gate let it through.
            shapeEmpty > 0 ->
                say("=== conclusion: CONTENT/REGION - a client was let through and YouTube returned no media ===")
            // Every profile that could have served this needs a token this app cannot mint.
            tokenGated > 0 && tokenGated >= trail.size / 2 ->
                say("=== conclusion: TOKEN GATE - $tokenGated profiles refused for a missing PO token; needs a minter, not a different profile ===")
            loginRequired > 0 && loginRequired >= trail.size / 2 ->
                say("=== conclusion: LOGIN REQUIRED - YouTube now wants an account for this content ===")
            message.contains("SABR", ignoreCase = true) ->
                say("=== conclusion: SABR only - needs the SABR protocol, not a token ===")
            else ->
                say("=== conclusion: see the trail above; no single cause dominates ===")
        }
    }

    private fun reportFetch(spec: YtStreamSpec) {
        val bytes = measureRangeFetch(spec)
        if (bytes == null) {
            say("fetch: FAILED (status above)")
        } else if (bytes < MIN_PLAUSIBLE_BYTES) {
            say("fetch: SHORT READ - likely rejected or throttled")
        } else {
            say("=== conclusion: PLAYABLE - plain URL, and it served bytes ===")
        }
    }

    /**
     * Reads at most [MAX_PROBE_BYTES] with exactly the headers the player will send.
     *
     * A range request, because adaptive formats are range-gated and a whole-file GET can be
     * refused outright. The rate is the interesting number: roughly 50 KB/s means the `n`
     * parameter was not transformed.
     */
    private fun measureRangeFetch(spec: YtStreamSpec): Int? {
        val attempt = runCatching {
            val connection = URL(spec.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Range", "bytes=0-${MAX_PROBE_BYTES - 1}")
            spec.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }

            var total = 0
            try {
                val status = connection.responseCode
                say("fetch: HTTP $status (content-length=${connection.getHeaderField("Content-Length")})")
                if (status < 200 || status > 299) {
                    say("  body: ${connection.errorStream?.readBytes()?.decodeToString()?.take(200)}")
                } else {
                    total = readUpTo(connection)
                }
            } finally {
                connection.disconnect()
            }
            total
        }
        val bytes = attempt.getOrNull()
        if (bytes == null) {
            say("fetch: exception ${describe(attempt.exceptionOrNull())}")
        }
        return bytes
    }

    /** Streams up to the cap and reports the observed rate. */
    private fun readUpTo(connection: HttpURLConnection): Int {
        val buffer = ByteArray(64 * 1024)
        var total = 0
        val started = System.nanoTime()
        connection.inputStream.use { input ->
            while (total < MAX_PROBE_BYTES) {
                val wanted = minOf(buffer.size, MAX_PROBE_BYTES - total)
                val read = input.read(buffer, 0, wanted)
                if (read <= 0) {
                    break
                }
                total += read
            }
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        val rate = if (elapsedMs > 0) total.toLong() * 1000 / elapsedMs / 1024 else -1
        say("  read=$total bytes in ${elapsedMs}ms (~$rate KB/s)")
        return total
    }

    private fun describe(error: Throwable?): String =
        if (error == null) "unknown" else "${error::class.simpleName}: ${error.message}"

    private companion object {
        /** Small enough to be quick, large enough for a rate to mean something. */
        const val MAX_PROBE_BYTES = 256 * 1024

        /** Below this the request did not really stream - a rejected or near-empty body. */
        const val MIN_PLAUSIBLE_BYTES = 64 * 1024

        /** The same video the instrumented test mints against, so the two results compare. */
        const val ATTEST_VIDEO_ID = "BSTsnWoslP4"

        const val MAX_WATCH_PAGE_BYTES = 4 * 1024 * 1024
        const val MAX_INTERPRETER_BYTES = 8 * 1024 * 1024

        /** The UA the minter sends for the watch page and the interpreter download. */
        const val WATCH_PAGE_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
