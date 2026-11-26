package app.trosic.youtube

/**
 * A socket that records the raw request line and headers it receives.
 *
 * ## Why this instead of `com.sun.net.httpserver`
 *
 * That class lives in the JDK's `jdk.httpserver` module, which the Android unit-test
 * toolchain does not put on the classpath - importing it fails to compile with
 * `Unresolved reference 'sun'`. A plain `java.net.ServerSocket` is available everywhere and is
 * actually better for this purpose: it sees the bytes on the wire, so a header sent twice or
 * with unexpected casing is visible, where an HTTP server implementation would have merged or
 * normalised it before the test could look.
 *
 * It speaks just enough HTTP to answer one request and close:
 *
 * - replies `206 Partial Content` with a `Content-Range` when a `Range` header is present,
 * - replies `200 OK` with the whole body otherwise.
 */
internal class RecordingHttpServer(
    private val bodySize: Int = 4096,
) : AutoCloseable {

    private val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
    private val thread = Thread { serve() }.apply { isDaemon = true; start() }

    /** The request line and headers of the last request, as received. */
    @Volatile
    var lastRequestLine: String = ""

    @Volatile
    var lastHeaders: List<Pair<String, String>> = emptyList()

    val url: String
        get() = "http://127.0.0.1:${server.localPort}/audio"

    private fun header(name: String): String? =
        lastHeaders.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second

    private fun serve() {
        while (!server.isClosed) {
            val socket =
                try {
                    server.accept()
                } catch (_: Exception) {
                    return
                }
            socket.use {
                runCatching { answer(it) }
            }
        }
    }

    private fun answer(socket: java.net.Socket) {
        val input = socket.getInputStream().bufferedReader()
        lastRequestLine = input.readLine().orEmpty()
        val headers = mutableListOf<Pair<String, String>>()
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers += line.substring(0, colon).trim() to line.substring(colon + 1).trim()
            }
        }
        lastHeaders = headers

        val body = ByteArray(bodySize) { (it % 251).toByte() }
        val range = headers.firstOrNull { it.first.equals("Range", ignoreCase = true) }?.second
        val output = socket.getOutputStream()

        if (range != null && range.startsWith("bytes=")) {
            val spec = range.removePrefix("bytes=").split("-")
            val start = spec.getOrNull(0)?.toIntOrNull() ?: 0
            val end = spec.getOrNull(1)?.toIntOrNull()?.coerceAtMost(body.size - 1) ?: (body.size - 1)
            val slice = body.copyOfRange(start, end + 1)
            output.write(
                (
                    "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Range: bytes $start-$end/${body.size}\r\n" +
                        "Content-Length: ${slice.size}\r\n" +
                        "Connection: close\r\n\r\n"
                ).toByteArray(),
            )
            output.write(slice)
        } else {
            output.write(
                (
                    "HTTP/1.1 200 OK\r\n" +
                        "Content-Length: ${body.size}\r\n" +
                        "Connection: close\r\n\r\n"
                ).toByteArray(),
            )
            output.write(body)
        }
        output.flush()
    }

    override fun close() {
        runCatching { server.close() }
        runCatching { thread.join(500) }
    }
}
