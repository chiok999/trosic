package app.trosic.youtube.potoken

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The instrumented probe. **Skipped unless `TROSIC_YT_LIVE=1`.**
 *
 * ## Why this test exists at all
 *
 * Everything else in the YouTube route is proven by a JVM test, and that is the point of the
 * seam. The token minter is the exception and cannot be faked: it needs a real
 * [android.webkit.WebView], a real bound [android.app.Service], and a second process. A token
 * produced by a stub would prove that the stub works.
 *
 * So this is the only place the minter is ever exercised, and it is deliberately written to be
 * run on a device or an emulator rather than skipped everywhere. It is the acceptance test for
 * P5.
 *
 * ## Why it reports rather than asserts on token content
 *
 * A token is an opaque base64 blob with a short life. Asserting anything about its content
 * would be asserting about Google's implementation. What can be asserted is what matters:
 *
 *  - the service binds and a minter initialises inside a real process;
 *  - two **different** tokens come back, one bound to the visitor and one to the video - a
 *    minter that returns the same string for both looks like success and is the bug that
 *    makes every request silently rejected;
 *  - a token is non-empty and plausibly sized;
 *  - the minter can mint twice from one initialisation, which is the difference between
 *    "works" and "works for a queue".
 */
@RunWith(AndroidJUnit4::class)
class PoTokenInstrumentedProbeTest {

    // Test names here are camelCase rather than the backticked sentences used in the JVM
    // suites. That is not a style choice: this source set is dexed, and DEX versions below 040
    // - which is what minSdk 26 compiles to - reject SimpleNames containing spaces. The failure
    // arrives as
    //
    //   D8: Space characters in SimpleName '...' are not allowed prior to DEX version 040
    //
    // buried under a dexBuilder task exception, which is why it cost several CI rounds to find.

    private val catalog = Json { ignoreUnknownKeys = true }

    private fun liveEnabled(): Boolean {
        // Instrumentation arguments, not System.getenv.
        //
        // This test used to read TROSIC_YT_LIVE from the environment, which cannot work: the
        // test runs in a fresh ART process on the emulator, and that process inherits the
        // device's environment - never the CI runner's. The variable was set correctly in the
        // workflow and never arrived, so the suite reported "Finished 4 tests" for 2 real tests
        // and 2 assumption skips, and a green job proved nothing.
        //
        // Instrumentation arguments are passed through am and are readable here.
        val args = InstrumentationRegistry.getArguments()
        return args.getString("trosicYtLive") == "1" || System.getenv("TROSIC_YT_LIVE") == "1"
    }

    @Test
    fun theMinterProducesTwoDistinctTokensAndCanDoItTwice() {
        assumeTrue("run with -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1", liveEnabled())

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = TrosicTokenProvider(context.applicationContext)
        val httpClient = HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) { json(catalog) }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 60_000
                socketTimeoutMillis = 60_000
            }
        }

        try {
            runBlocking {
                val innerTube = InnerTube(httpClient, logger = InnerTubeLogger.NONE)
                val visitor = innerTube.fetchFreshVisitorData()
                assertTrue(
                    "a visitor id is a precondition for minting; the bootstrap failed",
                    !visitor.isNullOrBlank(),
                )
                println("[YtAttest] visitor acquired: ${visitor!!.length} chars")

                val first = provider.getPoToken(VIDEO_ID, visitor, null)
                assertTrue(
                    "minting returned null - the WebView, the service binding, or the BotGuard " +
                        "challenge failed; check logcat for PoTokenService",
                    first != null,
                )
                println("[YtAttest] mint 1 ok: player=${first!!.playerRequestToken.length} " +
                    "chars video=${first.streamingDataToken.length} chars")

                assertTrue(
                    "the player token and the streaming token must differ - they are bound to " +
                        "different things (visitor vs video), and equal tokens are silently " +
                        "rejected by YouTube",
                    first.playerRequestToken != first.streamingDataToken,
                )
                assertTrue("a PO token is far longer than this", first.playerRequestToken.length > 100)
                assertTrue("a PO token is far longer than this", first.streamingDataToken.length > 100)

                // Minting a second time is what a queue does. A cached answer is fine here;
                // what must not happen is a throw or a hang on the second call.
                val second = provider.getPoToken(VIDEO_ID, visitor, null)
                assertTrue("second mint failed", second != null)
                println("[YtAttest] mint 2 ok (cached or fresh)")

                println("[YtAttest] === conclusion: ATTESTATION WORKS - minter produces usable tokens ===")
            }
        } finally {
            runBlocking { runCatching { provider.close() } }
            httpClient.close()
        }
    }

    /**
     * Rejects a minter that returns the same blob for every identifier.
     *
     * This is separated out because it is the failure mode that looks most like success: a
     * minter wired so the player token is reused as the video token produces a valid-looking
     * token, and the extraction fails later with a message about the client, not about this.
     */
    @Test
    fun tokensForDifferentVideosAreNotIdentical() {
        assumeTrue("run with -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1", liveEnabled())

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = TrosicTokenProvider(context.applicationContext)
        val httpClient = HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) { json(catalog) }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 60_000
                socketTimeoutMillis = 60_000
            }
        }

        try {
            runBlocking {
                val innerTube = InnerTube(httpClient, logger = InnerTubeLogger.NONE)
                val visitor = innerTube.fetchFreshVisitorData()
                assumeTrue("visitor bootstrap failed", !visitor.isNullOrBlank())

                val a = provider.getPoToken(VIDEO_ID, visitor!!, null)
                val b = provider.getPoToken(OTHER_VIDEO_ID, visitor, null)
                assertTrue("first mint returned null", a != null)
                assertTrue("second mint returned null", b != null)

                assertTrue(
                    "two different videos produced the identical streaming token; the token is " +
                        "not actually bound to the video",
                    a!!.streamingDataToken != b!!.streamingDataToken,
                )
                println("[YtAttest] === conclusion: tokens are video-bound, as required ===")
            }
        } finally {
            runBlocking { runCatching { provider.close() } }
            httpClient.close()
        }
    }

    private companion object {
        /** Bohemian Rhapsody - the same id the JVM probe uses, so the two results compare. */
        const val VIDEO_ID = "BSTsnWoslP4"

        /** A different, ordinary track. */
        const val OTHER_VIDEO_ID = "fJ9rUzIMcZQ"
    }
}
