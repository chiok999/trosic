package app.trosic.playback

import app.trosic.youtube.YtMediaRequest
import app.trosic.youtube.YtStreamSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Classifying what the CDN said.
 *
 * The distinction this class exists to draw is refusal versus unreachability, and within refusal
 * which statuses are worth another client. Getting `206` wrong loses playback that works;
 * getting `403` wrong either gives up on a video another client could serve, or retries a video
 * that no client can serve.
 */
class YtStreamValidatorTest {

    private fun spec(url: String = "https://rr1.googlevideo.com/videoplayback?x=1"): YtStreamSpec =
        YtStreamSpec(
            url = url,
            headers = mapOf("User-Agent" to "Firefox/140", "Accept" to "*/*"),
            expiresAt = null,
            mimeType = "audio/webm",
            clientProfile = "TVHTML5_SIMPLY",
            media = YtMediaRequest(headers = mapOf("User-Agent" to "Firefox/140")),
        )

    @Test
    fun `206 is playable - it is the expected answer to a ranged read`() {
        val result = YtStreamValidator.classify(206)
        assertTrue(result is YtStreamValidator.Result.Playable)
        assertEquals(206, (result as YtStreamValidator.Result.Playable).status)
    }

    @Test
    fun `200 is playable - a server may ignore the range and send the body anyway`() {
        // Treating 200 as failure would reject a stream the player reads perfectly well.
        assertTrue(YtStreamValidator.classify(200) is YtStreamValidator.Result.Playable)
    }

    @Test
    fun `403 is refused and carries its code, because 403 is a routing decision`() {
        val result = YtStreamValidator.classify(403)
        assertEquals(403, (result as YtStreamValidator.Result.Refused).status)
    }

    @Test
    fun `410 is refused - the media is gone, not misrouted`() {
        assertEquals(410, (YtStreamValidator.classify(410) as YtStreamValidator.Result.Refused).status)
    }

    @Test
    fun `429 is refused - rate limiting is not the client's fault`() {
        assertEquals(429, (YtStreamValidator.classify(429) as YtStreamValidator.Result.Refused).status)
    }

    @Test
    fun `404 is refused`() {
        assertTrue(YtStreamValidator.classify(404) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `500 is refused - a server error means the probe learned nothing about routing`() {
        assertTrue(YtStreamValidator.classify(500) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `302 is not playable - an unfollowed redirect is not content`() {
        // If a redirect ever survives to here, something is wrong with the request; calling it
        // playable would hand the player a URL that answers with a header and no bytes.
        assertTrue(YtStreamValidator.classify(302) is YtStreamValidator.Result.Refused)
    }

    @Test
    fun `the probe sends exactly the headers playback sends, plus Range`() {
        val headers = YtStreamValidator.probeHeaders(spec())

        assertEquals("bytes=0-1", headers["Range"])
        assertEquals("Firefox/140", headers["User-Agent"])
        assertEquals("the request's own header set must survive", "*/*", headers["Accept"])
    }

    @Test
    fun `the probe never overrides a header the request already set`() {
        val withAcceptEncoding =
            YtStreamSpec(
                url = "https://rr1.googlevideo.com/videoplayback",
                headers = emptyMap(),
                expiresAt = null,
                mimeType = null,
                clientProfile = "WEB_REMIX",
                media = YtMediaRequest(headers = mapOf("Accept-Encoding" to "identity")),
            )
        // Media hosts answer gzip-compressed bodies badly for ranged reads; whatever the request
        // decided must be what goes on the wire.
        assertEquals("identity", YtStreamValidator.probeHeaders(withAcceptEncoding)["Accept-Encoding"])
    }

    @Test
    fun `the probe adds Range without disturbing the rest of the request`() {
        val base = YtMediaRequest(headers = mapOf("User-Agent" to "Firefox/140")).resolvedHeaders()
        val probed = YtStreamValidator.probeHeaders(spec())

        assertEquals(
            "every header playback sends must also be probed",
            base.keys - setOf("Range"),
            probed.keys - setOf("Range"),
        )
    }
}
