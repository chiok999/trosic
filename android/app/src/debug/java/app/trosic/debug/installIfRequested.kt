package app.trosic.debug

import app.trosic.BuildConfig
import app.trosic.core.deezer.DeezerApi

/**
 * Points the app at the fixture, but only when the build asked for it.
 *
 * Called from `MainActivity.onCreate` before anything can authorize. In a release build this file
 * does not exist (it is in the debug source set) and the call site is a no-op there, so a release
 * APK cannot reach the fixture even by accident.
 *
 * `BuildConfig.FIXTURE_GATEWAY` is generated from the Gradle property of the same name, which means
 * the decision is made at build time and is visible in the artifact: you can tell a fixture APK
 * from a real one by asking it.
 *
 * Two things have to be true for a screenshot of Home to happen, and the second one is easy to
 * miss:
 *
 *  1. **The client's transport is the fixture**, so the handshake and the home page come from
 *     canned bodies instead of the network.
 *  2. **The credential the *presenter* reads exists.** `BrowsePresenter.start()` decides between
 *     Home and the login screen from `settings.arl` - the file on disk - and only then puts it on
 *     the client. Setting `api.arl` alone leaves that file empty, `start()` returns `SignedOut`, and
 *     the screenshot is of the login screen. So the fixture writes its placeholder credential
 *     through the same path a real sign-in uses.
 *
 * [arm] and [disarm] are separate because of when they may run: arming happens before the
 * presenter is built, disarming happens when the process is going away. They are in this file
 * rather than in `MainActivity` so that all the fixture's reach is in the debug source set and
 * `tools/check_fixture_isolation.py` can find it.
 */
internal fun installFixtureGatewayIfRequested(api: DeezerApi, arm: (String) -> Unit, onSignOut: () -> Unit) {
    if (!BuildConfig.FIXTURE_GATEWAY) return
    api.installTransport(FixtureHttp())
    arm(FixtureGateway.ARL)
    FixtureGateway.onSignOut = onSignOut
}

/**
 * Removes every trace of the fixture run, so the *next* launch is an ordinary one.
 *
 * This matters more than it looks. A real sign-out wipes the stored ARL, and if a fixture run left
 * its placeholder behind, the next normal launch would find a credential that no server has ever
 * issued, try to authorize with it against the real gateway, and land on the login screen with an
 * "expired ARL" message about an account that never existed. Worse, it would look like a real
 * account had been signed in and then broken.
 *
 * Called from `MainActivity.onDestroy`; a no-op in every release build.
 */
internal fun clearFixtureIfRequested() {
    if (!BuildConfig.FIXTURE_GATEWAY) return
    FixtureGateway.onSignOut?.invoke()
    FixtureGateway.onSignOut = null
}
