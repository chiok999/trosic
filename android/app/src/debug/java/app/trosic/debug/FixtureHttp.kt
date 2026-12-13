package app.trosic.debug

import app.trosic.core.deezer.Http
import app.trosic.core.deezer.HttpRequest
import app.trosic.core.deezer.HttpResponse

/**
 * The [Http] seam, answered from [FixtureGateway] instead of the network.
 *
 * This is the whole of the fixture's reach: it implements the one interface that
 * `:core:deezer` calls to talk to the world and returns canned bodies from it. Everything above -
 * session handling, cookie jar, `rawAuthorize`, `HomePageSection.fromPrivateJson`, the presenter,
 * the Flow feature, the grids, the rails, the player - runs completely unmodified. That is what
 * makes a screenshot of it worth anything: it is a screenshot of the real UI, not of a preview
 * composable that shares no code with it.
 *
 * Anything it does not recognise answers an empty gateway envelope rather than a fake success.
 * A call this fixture cannot answer must look like a section with nothing in it, not like a
 * fabricated result - otherwise the screenshot would show content no code ever fetched.
 *
 * Lives in `src/debug`, so it is not in any release build, and it is bound only when the build is
 * asked for it. See [installIfRequested].
 */
internal class FixtureHttp : Http {

    override fun execute(request: HttpRequest): HttpResponse = when (FixtureGateway.classify(request.url)) {
        FixtureGateway.Call.HANDSHAKE -> {
            val method = request.url.substringAfter("method=", "").substringBefore('&')
            // The ping and getUserData are separate steps of one handshake and the app needs both:
            // without the SESSION the CSRF token that follows is bound to nothing, which is the
            // failure `rawAuthorize` documents at length.
            val body = if (method == "deezer.ping") FixtureGateway.PING else FixtureGateway.USER_DATA
            ok(body)
        }
        FixtureGateway.Call.HOME -> ok(FixtureGateway.HOME)
        // Not a failure: an empty envelope is exactly what a gateway says when a row has nothing
        // in it, and the screens already render that honestly.
        FixtureGateway.Call.OTHER -> ok("""{"results":{},"error":[]}""")
    }

    private fun ok(body: String) = HttpResponse(200, body, emptyMap())

    companion object {
        /**
         * The property a build passes to opt in.
         *
         * Mirrored into `BuildConfig` by `app/build.gradle`, which reads the same Gradle property,
         * so the two cannot disagree: this constant is what the guard checks and BuildConfig is
         * what the field is generated from.
         */
        const val PROPERTY = "trosic.fixture"
    }
}
