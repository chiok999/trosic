package app.trosic.core.lyrics

import app.trosic.core.deezer.HttpRequest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class OkHttpLyricsHttpTest {
    @Test
    fun `executes a GET and converts the OkHttp response to the shared HTTP model`() {
        val seen = AtomicReference<okhttp3.Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                seen.set(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body("{\"ok\":true}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val response = OkHttpLyricsHttp(client).execute(
            HttpRequest(
                method = "GET",
                url = "https://lyrics.example.test/search?q=hello",
                headers = mapOf(
                    "Accept" to "application/json",
                    "User-Agent" to LYRICS_USER_AGENT,
                ),
            ),
        )

        assertEquals("GET", seen.get().method)
        assertEquals("application/json", seen.get().header("Accept"))
        assertEquals(LYRICS_USER_AGENT, seen.get().header("User-Agent"))
        assertEquals(200, response.status)
        assertEquals("{\"ok\":true}", response.body)
        assertEquals(listOf("application/json"), response.headersNamed("content-type"))
    }

    @Test
    fun `rejects non GET methods because the selected lyrics references use GET`() {
        val client = OkHttpClient()

        assertThrows(IllegalArgumentException::class.java) {
            OkHttpLyricsHttp(client).execute(HttpRequest("POST", "https://lyrics.example.test", body = "{}"))
        }
    }
}
