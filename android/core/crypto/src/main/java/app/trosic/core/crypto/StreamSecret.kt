package app.trosic.core.crypto

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The 16-byte XOR secret mixed into every Deezer track key.
 *
 * Deezer ships it in the web player's JavaScript bundle. A copy of the current value is also
 * hardcoded in [DeezerCrypto]; this object tries to learn a newer one at runtime, validates it
 * against the published MD5 pin, and falls back to the known-good constant on *any* failure. A
 * secret rotation must degrade to a warning and working playback, never to silence.
 *
 * The parser is deliberately plain string scanning: it needs to work on Android and on the JVM
 * unit tests without pulling in a regex or HTML dependency.
 */
object StreamSecret {
    const val WEB_PLAYER = "https://www.deezer.com/en/channels/explore/"
    const val SECRET_MD5 = "7ebf40da848f4a0fb3cc56ddbe6c2d09"
    const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64; rv:142.0) Gecko/20100101 Firefox/142.0"

    /** Last known good value; identical to `DeezerCrypto`'s fallback. */
    val FALLBACK: ByteArray = "g4el58wc0zvf9na1".toByteArray(Charsets.US_ASCII)

    @Volatile
    private var cached: ByteArray? = null

    /** Fetch once per process. Cheap after the first call, including when offline. */
    @Synchronized
    fun fetch(): ByteArray {
        cached?.let { return it }
        val found = runCatching { extract() }.getOrNull()?.takeIf(::isValid) ?: FALLBACK
        cached = found
        return found
    }

    /** Testable seam: install an already-fetched value without another HTTP request. */
    @Synchronized
    fun remember(secret: ByteArray?) {
        cached = if (secret != null && isValid(secret)) secret.copyOf() else null
    }

    fun isValid(secret: ByteArray): Boolean =
        secret.size == 16 && md5Hex(secret).equals(SECRET_MD5, ignoreCase = true)

    private fun extract(): ByteArray? {
        val html = get(WEB_PLAYER)
        val bundle = findBundle(html) ?: return null
        val js = get(bundle)
        val first = findHalf(js, 0x61, 0x67) ?: return null
        val second = findHalf(js, 0x31, 0x34) ?: return null
        return ByteArray(16) { i ->
            if (i % 2 == 0) first[i / 2] else second[i / 2]
        }
    }

    /** Walk back from `app-web` to the nearest https URL that ends in `.js`. */
    internal fun findBundle(html: String): String? {
        var rest = html
        while (true) {
            val at = rest.indexOf("app-web")
            if (at < 0) return null
            val from = rest.lastIndexOf("https://", at)
            val tail = if (from >= 0) rest.substring(from) else ""
            val end = tail.indexOf('"')
            if (from >= 0 && end > 0) {
                val url = tail.substring(0, end)
                if (url.endsWith(".js")) return url
            }
            rest = rest.substring(at + "app-web".length)
        }
    }

    /** Find the first 8-byte, URL-encoded hex array running from [first] to [last]. */
    internal fun findHalf(source: String, first: Byte, last: Byte): ByteArray? {
        val needle = "0x%02x%%2C".format(first)
        val terminator = "0x%02x".format(last)
        var rest = source
        while (true) {
            val at = rest.indexOf(needle)
            if (at < 0) return null
            val bytes = parseHalf(rest.substring(at), terminator)
            rest = rest.substring(at + needle.length)
            if (bytes != null && bytes.size == 8) return bytes
        }
    }

    internal fun parseHalf(candidate: String, terminator: String): ByteArray? {
        val end = candidate.indexOf(terminator).takeIf { it >= 0 } ?: return null
        val window = candidate.substring(0, end + terminator.length)
        // 8 bytes, each written as "0xNN%2C"; a longer window matched a later terminator.
        if (window.length > 8 * "0xNN%2C".length) return null
        val bytes = window.split("%2C").map {
            it.removePrefix("0x").toIntOrNull(16)?.toByte() ?: return null
        }
        return bytes.reversed().toByteArray()
    }

    private fun md5Hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        return MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { b ->
            val value = b.toInt() and 0xFF
            "${digits[value ushr 4]}${digits[value and 0x0F]}"
        }
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (connection.responseCode !in 200..299) {
                throw IOException("stream secret source answered HTTP ${connection.responseCode}")
            }
            return connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
