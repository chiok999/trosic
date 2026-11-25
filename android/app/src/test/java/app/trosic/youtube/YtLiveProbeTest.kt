package app.trosic.youtube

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
 */
class YtLiveProbeTest {

    private val enabled: Boolean = System.getenv("TROSIC_YT_LIVE") == "1"

    @Test
    fun `live probe - bootstrap, search, resolve, and measure throughput`() = runBlocking {
        assumeTrue("set TROSIC_YT_LIVE=1 to run the live probe", enabled)

        val report = StringBuilder()
        fun say(line: String) {
            report.appendLine(line)
            println("[YtProbe] $line")
        }

        say("=== Trosic YouTube live probe ===")

        val music = YouTubeMusic.create()
        try {
            // 1. Anonymous bootstrap. A failure here is not fatal to the probe - a request
            //    without a visitor id can still succeed - but it is worth knowing.
            val bootstrapped = runCatching {
                music.ensureSession()
                true
            }
            say("bootstrap: ${if (bootstrapped.getOrElse { false }) "ok" else "FAILED (${bootstrapped.exceptionOrNull()?.javaClass?.simpleName})"}")

            // 2. Catalogue. WEB_REMIX is expected to need no token for browse/search.
            val tracks = runCatching { music.catalog.searchSongs("bohemian rhapsody", 5) }
            if (tracks.isFailure) {
                say("search: FAILED ${tracks.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message}" }}")
                // Report and return: without a video id there is nothing to resolve.
                say("=== conclusion: catalogue unavailable; latency/parsing needs investigation ===")
                assertTrue("could not reach YouTube at all", false)
                return@runBlocking
            }
            val found = tracks.getOrThrow()
            say("search: ${found.size} result(s)")
            found.take(3).forEach {
                say("  - ${it.videoId} | ${it.title} | artists=${it.artists} | ${it.durationSeconds}s")
            }
            if (found.isEmpty()) {
                say("=== conclusion: search parsed to zero rows - either an empty result or a shape change ===")
                return@runBlocking
            }

            // 3. Stream resolution. This is the fork: plain URL, ciphered, or SABR.
            val videoId = found.first().videoId
            val spec = runCatching { music.streamResolver.resolve(videoId) }
            if (spec.isFailure) {
                val e = spec.exceptionOrNull()
                say("resolve: FAILED ${e?.let { "${it::class.simpleName}: ${it.message}" }}")
                when {
                    e?.message?.contains("SABR", ignoreCase = true) == true ->
                        say("=== conclusion: SABR only - needs the SABR protocol, not a token ===")
                    e?.message?.contains("ciphered", ignoreCase = true) == true ->
                        say("=== conclusion: CIPHERED - next work is ExtractionCipherService, not player wiring ===")
                    else ->
                        say("=== conclusion: availability or network problem, not necessarily structural ===")
                }
                return@runBlocking
            }

            val stream = spec.getOrThrow()
            say("resolve: ok via ${stream.clientProfile}")
            say("  host=${runCatching { URL(stream.url).host }.getOrDefault("?")}")
            say("  mime=${stream.mimeType} expires=${stream.expiresAt}")
            say("  headers=${stream.headers.keys.sorted()}")

            // 4. Throughput. Range-gated on purpose: adaptive formats reject whole-file GETs,
            //    and an untransformed n parameter shows up here as a trickle rather than a flag.
            val probeBytes = measureRangeFetch(stream, MAX_PROBE_BYTES, say)
            when {
                probeBytes == null -> say("fetch: FAILED (see status above)")
                probeBytes < MIN_PLAUSIBLE_BYTES -> say("fetch: SHORT READ - likely a rejected or throttled request")
                else -> say("=== conclusion: PLAYABLE - resolve returned a plain URL and it served bytes ===")
            }
        } finally {
            music.close()
        }
    }

    /**
     * Reads at most [maxBytes] from the stream with exactly the headers the player will send,
     * and reports the rate.
     *
     * A range request, because adaptive formats are range-gated and a whole-file GET can be
     * refused outright. The rate is the interesting number: roughly 50 KB/s means the `n`
     * parameter was not transformed.
     */
    private fun measureRangeFetch(
        spec: YtStreamSpec,
        maxBytes: Int,
        say: (String) -> Unit,
    ): Int? = runCatching {
        val connection = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Range", "bytes=0-${maxBytes - 1}")
            spec.headers.forEach { (k, v) -> setRequestProperty(k, v) }
            instanceFollowRedirects = true
        }
        try {
            val status = connection.responseCode
            say("fetch: HTTP $status (content-length=${connection.getHeaderField("Content-Length")})")
            if (status !in 200..299) {
                say("  body: ${connection.errorStream?.readBytes()?.decodeToString()?.take(200)}")
                return@runCatching null
            }

            val started = System.nanoTime()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            connection.inputStream.use { input ->
                while (total < maxBytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (read <= 0) break
                    total += read
                }
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            val kbPerSecond = if (elapsedMs > 0) total.toLong() * 1000 / elapsedMs / 1024 else -1
            say("  read=$total bytes in ${elapsedMs}ms (~${kbPerSecond} KB/s)")
            total
        } finally {
            connection.disconnect()
        }
    }.getOrElse {
        say("fetch: exception ${it::class.simpleName}: ${it.message}")
        null
    }

    private companion object {
        /** Small enough to be quick, large enough for a rate to mean something. */
        const val MAX_PROBE_BYTES = 256 * 1024

        /** Below this, the request did not really stream - a rejected or near-empty body. */
        const val MIN_PLAUSIBLE_BYTES = 64 * 1024
    }
}
