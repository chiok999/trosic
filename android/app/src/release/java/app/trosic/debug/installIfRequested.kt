package app.trosic.debug

import app.trosic.core.deezer.DeezerApi

/**
 * The release build's half of the fixture seam: nothing at all.
 *
 * The debug source set has the real one. Keeping both files with the same names and signatures is
 * what lets `MainActivity` call them unconditionally - one call site, and the build type decides
 * which bodies exist. A release APK therefore contains no fixture code, no fixture constants and no
 * branch that a stray property could flip.
 *
 * These are deliberately the versions that do nothing rather than versions that throw: a guard that
 * crashed would make every release launch depend on a debug detail.
 */
internal fun installFixtureGatewayIfRequested(api: DeezerApi, arm: (String) -> Unit, onSignOut: () -> Unit) {
    // Intentionally empty. See doc comment.
}

/** The release counterpart of the fixture teardown. Nothing to tear down. */
internal fun clearFixtureIfRequested() {
    // Intentionally empty. See doc comment.
}
