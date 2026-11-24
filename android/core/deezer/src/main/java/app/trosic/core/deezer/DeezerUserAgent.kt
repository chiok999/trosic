package app.trosic.core.deezer

/**
 * One browser identity for every Deezer host.
 *
 * The gateway, the media broker and the legacy Java client used to send three different,
 * years-old Chrome strings. A consistent modern identity is both less suspicious and easier to
 * diagnose when a handshake starts failing.
 */
object DeezerUserAgent {
    const val VALUE =
        "Mozilla/5.0 (X11; Linux x86_64; rv:142.0) Gecko/20100101 Firefox/142.0"
}
