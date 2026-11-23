package app.trosic.core.deezer

import java.security.MessageDigest

/** Deezer refused the credentials, and said why. The type is what the login screen switches on. */
class DeezerLoginException(
    val type: String,
    val detail: Any? = null,
) : Exception(if (detail == null) "DeezerLoginException: $type" else "DeezerLoginException: $type\nCaused by: $detail")

/**
 * Turns an email and password into an ARL, ported from `lib/api/deezer_login.dart`.
 *
 * An ARL is the only credential the rest of the app needs, so this is the whole of the login:
 *
 *  1. ask the gateway anonymously, which sets `sid`;
 *  2. post the credentials to `connect.deezer.com`, which sets the auth cookies and answers
 *     with an access token that is then thrown away;
 *  3. ask `user.getArl` with those cookies, which answers with the ARL.
 *
 * All three hops are required and all three depend on the cookies from the one before, which
 * is why the jar lives on this object rather than being per request. It returns null - rather
 * than an empty string, as the Dart did - when no ARL came back, and throws
 * [DeezerLoginException] when Deezer named a reason, so the screen can say "wrong password"
 * instead of "login failed".
 *
 * @param clientId the app id from `lib/.env` (`DEEZER_CLIENT_ID`).
 */
class DeezerLogin(
    private val clientId: String,
    private val clientSecret: String,
    private val http: Http = UrlConnectionHttp(),
) {

    private val cookies = CookieJar()

    suspend fun getArlByEmailAndPassword(email: String, password: String): String? {
        cookies.reset()

        // Hop 1: an anonymous call purely to be handed a sid.
        cookies.absorb(http.execute(HttpRequest("GET", "$GW_LIGHT?method=$METHOD_USER_DATA&input=3&api_version=1.0&api_token=null")))

        val accessToken = getAccessToken(email, password)
        if (accessToken.isNullOrEmpty()) return null

        // Hop 3: the cookies from hop 2 are what make this answer with an ARL.
        val response = http.execute(
            HttpRequest(
                "GET",
                "$GW_LIGHT?method=user.getArl&input=3&api_version=1.0&api_token=null",
                headers = headers(),
            ),
        )
        val arl = response.json()?.optString("results")
        return if (arl.isNullOrEmpty()) null else arl
    }

    private fun getAccessToken(email: String, password: String): String? {
        val hashedPassword = md5(password)
        val hash = md5("$clientId$email$hashedPassword$clientSecret")
        val url = "$OAUTH?app_id=${encodeQueryComponent(clientId)}" +
            "&login=${encodeQueryComponent(email)}" +
            "&password=${encodeQueryComponent(hashedPassword)}" +
            "&hash=${encodeQueryComponent(hash)}"

        val response = http.execute(HttpRequest("GET", url, headers = headers()))
        cookies.absorb(response)

        val body = response.json() ?: throw DeezerLoginException("invalid_response", response.body.take(200))
        val error = body.optObject("error")
        if (error != null) {
            throw DeezerLoginException(error.optString("type") ?: "unknown", error.optString("message"))
        }
        return body.optString("access_token")
    }

    private fun headers(): Map<String, String> {
        val result = LinkedHashMap(DEFAULT_HEADERS)
        cookies.headerValue()?.let { result["Cookie"] = it }
        return result
    }

    companion object {
        const val GW_LIGHT = DeezerApi.GW_LIGHT
        const val METHOD_USER_DATA = DeezerApi.METHOD_USER_DATA
        private const val OAUTH = "https://connect.deezer.com/oauth/user_auth.php"

        /**
         * The web client's UA, not the gateway one. These two hosts are picky in different
         * ways, and using one UA for both is how a login starts failing with no change here.
         */
        val DEFAULT_HEADERS = linkedMapOf(
            "User-Agent" to
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/67.0.3396.99 Safari/537.36",
            "X-User-IP" to "1.1.1.1",
            "x-deezer-client-ip" to "1.1.1.1",
            "Accept" to "*/*",
        )

        internal fun md5(value: String): String =
            MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
