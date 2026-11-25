package app.trosic.youtube

import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.models.YouTubeClient

/**
 * P1 probe. **Temporary — delete once the toolchain wall is confirmed down.**
 *
 * This exists to answer one question on a runner that no local environment here can:
 * does `com.github.MetrolistGroup.innertubex:v0.13.1` resolve from JitPack, and can a
 * Kotlin 2.4.21 compiler read its metadata? Both failures look completely different
 * from here and both are cheap to detect — the artifact 404s, or the compiler says
 * "binary version of its metadata is 2.4.0" — whereas discovering either after 2,000
 * lines of integration means guessing which half is wrong.
 *
 * Deliberately touches real API rather than just a class literal, so the compiler has
 * to resolve generics and default parameters across the module boundary, not merely
 * confirm a name exists:
 *
 *  - [YouTubeClient] is a `data class` whose many defaulted constructor parameters force
 *    the compiler to read the full metadata for the class, including default-value
 *    encoding. A bare `YouTubeClient::class` reference can pass without doing that.
 *  - [InnerTubeExtractor] is referenced by type only. It is an `internal constructor`
 *    whose second public constructor takes an `ExtractionCipherService`, so naming the
 *    type checks that the public supertype graph resolves too.
 *
 * Nothing here is called at runtime, so an unresolved-but-compiling probe still cannot
 * affect the shipped APK. That is also why it lives in the main source set rather than
 * a test set: `assembleRelease` then compiles it too, and R8 has to survive it.
 */
internal object InnertubexProbe {

    /** Forces full metadata decoding of [YouTubeClient] and its defaults. */
    fun clientDefaultsAreReadable(): Boolean =
        runCatching {
            // Constructed with only the three required parameters; every other parameter
            // relies on a default value that lives in the artifact's metadata.
            val client = YouTubeClient(
                clientName = "WEB_REMIX",
                clientVersion = "1.0",
                clientId = "67",
                userAgent = "probe",
            )
            client.clientId == "67" && client.loginSupported == false
        }.getOrDefault(false)

    /** Names the extractor type, which forces its public supertype graph to resolve. */
    fun extractorTypeIsResolvable(): Boolean = InnerTubeExtractor::class.java.name.isNotEmpty()
}
