package app.trosic.playback

/**
 * Who may control playback.
 *
 * The service is declared `android:exported="true"` because that is not optional for a media
 * session: Android Auto, Automotive OS, Wear, the media notification, Bluetooth/headset buttons
 * and Assistant all live in other processes and bind by intent. But exported means *any*
 * installed app can bind too, and media3's default answer is to accept every controller - so
 * without a policy, any app on the phone could read what is playing, change the queue, and send
 * play/pause/seek. The manifest cannot help here: there is no single `android:permission` that
 * every one of those system hosts holds, so a `permission` attribute would break Auto and Wear
 * while an absent one leaves the door open.
 *
 * So the decision is made per controller, in one pure function, which is why it can be tested on
 * the JVM. `MediaSession.ControllerInfo` cannot be constructed outside a running session, so the
 * three things the decision actually depends on - the caller's uid, its package, and whether
 * media3 marked it trusted - are passed in as values.
 *
 * Two of the accepted cases are not obvious, and getting either wrong breaks a shipped feature:
 *
 * - **`UNKNOWN_UID` (-1).** media3 synthesizes the caller in two places where it genuinely cannot
 *   know who is asking: `MediaSessionService.onBind` for a legacy `MediaBrowserCompat` (which is
 *   the path Android Auto's browser uses), and `createFallbackMediaButtonCaller` for a media
 *   button intent that arrives without a component name - a headset or Bluetooth button waking a
 *   killed service. Both arrive with `UNKNOWN_PID`/`UNKNOWN_UID` and `isPackageNameVerified`
 *   false. Refusing them would mean the headset button does nothing once the process has been
 *   killed, and that Auto sees no session at all. On the real binder path this value cannot occur:
 *   there the uid is `Binder.getCallingUid()`, so -1 is only ever media3's own synthesis.
 * - **The package name is never matched.** It is a field of the controller's connection request,
 *   and media3 only marks it verified after checking it belongs to the calling uid - so trusting
 *   it directly would mean trusting whatever a caller wrote in a Bundle. The uid is the authority
 *   here; the package name is not used to grant access at all.
 *
 * Deliberately *not* a hardcoded allowlist of car and watch package names: that goes stale and is
 * wrong on OEM builds. `isTrusted` already covers the system controllers through
 * MEDIA_CONTENT_CONTROL and the system uid.
 *
 * What this does **not** close, and cannot: the legacy `MediaBrowserCompat` path. media3 builds
 * that caller itself with an unknown uid and package, so there is no identity to check - and it is
 * the same path Android Auto uses. Closing it is not possible without breaking Auto, so the
 * decision here is to close the modern `MediaController`/`MediaBrowser` path (which any app can
 * use, and which is what media3 documents) and to leave the legacy bridge as media3 designed it.
 */
internal object MediaControllerPolicy {

    /** Android's own uid for a privileged system process. */
    const val SYSTEM_UID = 1000

    /**
     * media3's "the caller could not be identified", used for the legacy-browser bind and for a
     * media button intent with no component. See the class comment.
     */
    const val UNKNOWN_UID = -1

    /**
     * @param ownUid this app's uid, from `Process.myUid()`
     * @param callerUid the controller's uid
     * @param trusted media3's verdict from `ControllerInfo.isTrusted()`
     */
    fun allows(
        ownUid: Int,
        callerUid: Int,
        trusted: Boolean,
    ): Boolean {
        // Our own UI, and our own car/watch-process controllers.
        if (callerUid == ownUid) return true
        // Synthesized by media3 because the caller could not be identified: the legacy browser
        // bind (Android Auto) and a component-less media button. Never happens on the binder path.
        if (callerUid == UNKNOWN_UID) return true
        // System UI, Bluetooth, Assistant, Auto, Wear: marked trusted by media3 because they hold
        // MEDIA_CONTENT_CONTROL or run as the system uid.
        if (trusted) return true
        if (callerUid == SYSTEM_UID) return true
        // Anything else is a third-party app and is refused.
        return false
    }
}
