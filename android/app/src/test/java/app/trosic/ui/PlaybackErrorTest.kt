package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/**
 * The wording a playback failure gets on screen.
 *
 * These are plain JVM tests, which is the point: `:app` had no test source set at all, so
 * everything in it was device-only. Two bugs this cycle - a resolver that was never installed,
 * and a stream-quality read that sat after an early return - were both invisible until someone
 * installed an APK. This is the first logic in the module that CI can actually fail on.
 */
class PlaybackErrorTest {

    @Test
    fun `network failures become human-readable instead of leaking DNS diagnostics`() = run {
        val dns = IOException("Unable to resolve host deezer.example: No address associated with hostname")
        assertEquals(
            "You're offline or the connection failed. Check your internet and try again.",
            describeFailure("playback failed", 2000, dns),
        )
    }

    @Test
    fun `Deezer session failures ask the user to sign in again`() = run {
        assertEquals(
            "Your Deezer session needs attention. Sign in to Deezer again.",
            describeFailure("No session is available", 2000, null),
        )
    }

    @Test
    fun `the cause is what gets shown, not the wrapper`() = run {
        // DeezerDataSource throws a DataSourceException around the real reason, and the wrapper's
        // own message is generic. The useful text is one level down.
        val wrapper = IOException("playback failed", IllegalStateException("Trosic could not resolve this stream"))

        assertEquals(
            "Trosic could not resolve this stream - playback failed (code 2000)",
            describeFailure("playback failed", 2000, wrapper),
        )
    }

    @Test
    fun `the chain is walked until something has a message`() = run {
        val chain = RuntimeException(
            "outer",
            RuntimeException(null, IllegalStateException("the real reason")),
        )

        assertEquals(
            "the real reason - outer (code 2000)",
            describeFailure("outer", 2000, chain),
        )
    }

    @Test
    fun `a blank message is skipped rather than shown as empty`() = run {
        val cause = IllegalStateException("   ")

        assertEquals(
            "summary (code 2000)",
            describeFailure("summary", 2000, cause),
        )
    }

    @Test
    fun `no cause leaves just the summary and the code`() = run {
        assertEquals(
            "summary (code 2000)",
            describeFailure("summary", 2000, null),
        )
    }

    @Test
    fun `a missing summary falls back rather than printing nothing`() = run {
        assertEquals(
            "Playback failed (code 2000)",
            describeFailure(null, 2000, null),
        )
        assertEquals(
            "Playback failed (code 2000)",
            describeFailure("", 2000, null),
        )
    }

    @Test
    fun `a cause that only repeats the summary is not printed twice`() = run {
        // "SOURCE - SOURCE (code 2000)" is worse than either on its own.
        assertEquals(
            "same text (code 2000)",
            describeFailure("same text", 2000, IllegalStateException("same text")),
        )
    }

    @Test
    fun `the media3 code survives every branch`() = run {
        // The code answers a different question than the message does - 2000 is an I/O failure,
        // 2003 a codec one - so it has to be there even when the text reads clearly.
        for (cause in listOf<Throwable?>(null, IllegalStateException("reason"))) {
            val rendered = describeFailure("summary", 2003, cause)
            assertEquals(true, rendered.endsWith("(code 2003)"))
        }
    }
}
