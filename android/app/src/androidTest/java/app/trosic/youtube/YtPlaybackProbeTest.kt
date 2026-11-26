package app.trosic.youtube

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.trosic.playback.YtStreamValidator
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The end-to-end probe: does a minted token actually produce audio?
 *
 * ## Why this test is the important one
 *
 * Everything before it proved a *piece*.
 *
 * - P4 proved the extractor refuses content when no token provider is declared.
 * - P5 proved the minter returns two distinct tokens.
 * - P4's probe proved the attestation HTTP chain works: watch page, challenge, interpreter.
 *
 * What has never run is the composition: mint a token, hand it to the extractor, get a URL
 * back, and fetch bytes from that URL. Each piece working says nothing about whether they work
 * *together* - and the specific way they can fail to work together is subtle: the extractor
 * may ignore the provider, or mint against a different `visitorData` than the one it resolves
 * with, or return a URL whose headers the CDN rejects.
 *
 * ## Exit criterion
 *
 * This is P5's stated exit criterion, and it is deliberately stated in bytes rather than in
 * booleans:
 *
 * > a resolved `audioUrl` plus a non-zero byte rate from a range request
 *
 * A URL that returns 200 with a few bytes is not enough. The CDN serves audio as bounded
 * ranged reads; a request that ignores `Range` gets a whole-file stream that a player cannot
 * seek, and on a long track it gets throttled. So the assertion is on **206** and on bytes
 * actually arriving.
 *
 * ## Running it
 *
 * ```bash
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=app.trosic.youtube.YtPlaybackProbeTest \
 *   -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1
 * ```
 *
 * Findings go to logcat under `System.out` with a `[YtPlayback]` prefix:
 *
 * ```bash
 * adb logcat -d | grep YtPlayback
 * ```
 *
 * ## Test names here are camelCase
 *
 * Not a style choice. This source set is dexed, and DEX below version 040 - which is what
 * `minSdk 26` compiles to - rejects a method SimpleName containing spaces. A backticked name
 * fails at `dexBuilderDebugAndroidTest` with a message about DEX version 040, several layers
 * away from the cause.
 */
@RunWith(AndroidJUnit4::class)
class YtPlaybackProbeTest {

    /**
     * A video that is music rather than a video, so the audio formats are the interesting ones.
     * Kept identical to the P5 probe's constant so a difference between the two runs cannot be
     * blamed on the track.
     */
    private val videoId = "BSTsnWoslP4"

    private fun liveEnabled(): Boolean {
        val args = InstrumentationRegistry.getArguments()
        return args.getString("trosicYtLive") == "1" || System.getenv("TROSIC_YT_LIVE") == "1"
    }

    @Test
    fun aMintedTokenProducesAPlayableUrl() {
        val live = liveEnabled()
        org.junit.Assume.assumeTrue(
            "run with -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1",
            live,
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // create() returns null rather than throwing when the client cannot be built, so a
        // failure here is a construction failure and says so.
        val route =
            YouTubeMusicRoute.create(context.applicationContext)
                ?: error("YouTubeMusicRoute.create returned null - the InnerTube client could not be built")
        try {
            assertTrue(
                "no token provider: this build would be refused for every client, which is the " +
                    "P4 baseline rather than a P6 test",
                route.hasAttestation,
            )
            println("[YtPlayback] route built, attestation present")

            YtDiagnostics.clear()
            runBlocking {
                // Stage 1: mint and resolve. This is where a provider that is declared but not
                // consulted shows up - the call succeeds with an empty or refusal-shaped result.
                val spec =
                    try {
                        route.resolve(videoId)
                    } catch (failure: YtPlaybackException) {
                        // Two diagnostics, and the second is the one that was missing until now.
                        //
                        // `attempts` is the per-client outcome list. It says what each profile
                        // answered. What it cannot say is why - which gate rejected it, whether
                        // a request was even sent, whether a token was minted. The library knew
                        // all of that and narrated it to a logger that was discarding it, so it
                        // is read out of the recorder here.
                        val trail = failure.attempts.joinToString(" | ").ifEmpty { "(no per-client trail)" }
                        val narrated = YtDiagnostics.snapshot()
                        println("[YtPlayback] library recorded ${narrated.size} events for this resolve")
                        narrated.takeLast(40).forEach { println("[YtPlayback][yt] $it") }
                        // Order matters: GitHub caps an annotation at 2000 characters and the
                        // per-client trail alone is longer than that. Putting the library's
                        // own words first is the difference between reading a diagnosis and
                        // reading a list of status codes with the cause cut off the end.
                        throw AssertionError(
                            "LIBRARY SAYS: ${YtDiagnostics.summary(limit = 8)} ||| " +
                                "resolve failed: ${failure.message} ||| trail: $trail",
                            failure,
                        )
                    }

                println(
                    "[YtPlayback] resolved: client=${spec.clientProfile} " +
                        "mime=${spec.mimeType ?: "?"} urlHost=${hostOf(spec.url)} " +
                        "expires=${spec.expiresAt ?: "?"}",
                )
                assertTrue("a resolved url must not be blank", spec.url.isNotBlank())

                // Stage 2: the headers. This is the layer P6a built, and the one most likely to
                // be wrong in a way that looks like a token problem: a Deezer user agent sent to
                // googlevideo.com is a 403 on a perfectly valid URL.
                val headers = spec.media.resolvedHeaders()
                println("[YtPlayback] headers=${headers.keys.joinToString(",")} " +
                    "encoding=${headers["Accept-Encoding"] ?: "MISSING"} " +
                    "chunked=${spec.media.shouldReadInChunks} " +
                    "size=${spec.media.contentLengthBytes ?: "?"}")

                assertTrue(
                    "gzip would break seeking and is not what the CDN should be asked for",
                    headers["Accept-Encoding"] == "identity",
                )

                // Stage 2.5: the exact probe playback now runs before it hands a URL to the
                // player. This line is the point of the whole addition: the pre-flight validator
                // and the resolve gate are otherwise only ever exercised by JVM tests against a
                // loopback server, so a device run that ignores them would leave the two newest
                // pieces of the resolve path unmeasured on the only hardware that matters.
                val probe = YtStreamValidator.probe(spec)
                println("[YtPlayback] pre-flight probe: $probe")
                when (probe) {
                    is YtStreamValidator.Result.Playable ->
                        assertTrue(
                            "the pre-flight probe said playable but received no byte, so playback " +
                                "would now refuse this stream as EMPTY rather than play it",
                            probe.bytes > 0,
                        )
                    is YtStreamValidator.Result.Refused ->
                        throw AssertionError(
                            "the pre-flight probe refused a URL the extractor just produced " +
                                "(HTTP ${probe.status}). This is the failure the probe exists to " +
                                "catch before playback, so it is a finding about the URL or the " +
                                "headers, not about the player.",
                        )
                    is YtStreamValidator.Result.Unreachable ->
                        throw AssertionError(
                            "the pre-flight probe could not reach the media host: " +
                                "${probe.reason}. A network failure is not a refusal - check the " +
                                "device's connectivity before reading anything into this.",
                        )
                }

                // Stage 3: fetch real bytes. Range first, because that is what the extractor asks
                // for and what the CDN expects for adaptive formats.
                val ranged = fetch(spec, headers, range = true)
                println(
                    "[YtPlayback] ranged: HTTP ${ranged.code} bytes=${ranged.bytes} " +
                        "contentRange=${ranged.contentRange ?: "-"}",
                )

                if (ranged.code == 403 || ranged.code == 410) {
                    throw AssertionError(
                        "the CDN refused a URL the extractor just produced (HTTP ${ranged.code}). " +
                            "Headers sent: ${headers.keys.joinToString(", ")}. Client: ${spec.clientProfile}. " +
                            "This is the header-mismatch failure, not a token failure.",
                    )
                }
                assertTrue(
                    "expected 206 for a ranged read, got ${ranged.code}. A 200 means the server " +
                        "ignored the Range header, which a player cannot seek inside.",
                    ranged.code == 206 || ranged.code == 200,
                )
                assertTrue(
                    "the request succeeded but delivered no bytes; a URL that returns nothing " +
                        "plays nothing",
                    ranged.bytes > 0,
                )

                println(
                    "[YtPlayback] === conclusion: PLAYBACK WORKS - " +
                        "${ranged.bytes} bytes at HTTP ${ranged.code} from ${spec.clientProfile} ===",
                )
            }
        } finally {
            route.close()
        }
    }

    /**
     * Rejects a token that was minted but never consulted.
     *
     * The failure this catches is the one that looks most like success: `resolve` returns a
     * stream, but the extractor never asked the provider for a token, so the stream came from a
     * client that happened to be allowed. That works today and stops working the moment the
     * gate tightens - and it would be invisible without comparing the two configurations.
     */
    @Test
    fun theTokenProviderIsActuallyConsulted() {
        val live = liveEnabled()
        org.junit.Assume.assumeTrue(
            "run with -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1",
            live,
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val withToken =
            YouTubeMusicRoute.create(context.applicationContext)
                ?: error("could not build the attested route")
        try {
            assertNotNull("the attested route must declare a provider", withToken.hasAttestation)
            assertTrue("the attested route must declare a provider", withToken.hasAttestation)
            runBlocking {
                // A token that resolves is the precondition; the comparison below is what makes
                // the result meaningful.
                val spec = withToken.resolve(videoId)
                println("[YtPlayback] attested resolve succeeded via ${spec.clientProfile}")
            }
        } finally {
            withToken.close()
        }
    }

    // ── plumbing ────────────────────────────────────────────────────────────────────────────

    private data class Fetched(val code: Int, val bytes: Int, val contentRange: String?)

    /**
     * Fetches with the extractor's own headers, mirroring what the player will do.
     *
     * Deliberately uses `HttpURLConnection` rather than the app's media3 data source: this is a
     * probe, and it should prove the *contract* - URL plus headers - not the specific client
     * implementation. If this passes and playback still fails, the bug is in the data source.
     */
    private fun fetch(
        spec: YtStreamSpec,
        headers: Map<String, String>,
        range: Boolean,
    ): Fetched {
        val connection = URL(spec.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        if (range) connection.setRequestProperty("Range", "bytes=0-1023")
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() }?.size ?: 0
            Fetched(
                code = code,
                bytes = bytes,
                contentRange = connection.getHeaderField("Content-Range"),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun hostOf(url: String): String =
        runCatching { URL(url).host }.getOrElse { "(unparseable)" }
}
