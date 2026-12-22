package app.trosic

import app.trosic.core.stream.DeezerStreamUri

/**
 * Whether a kept track can be played with no network at all.
 *
 * The reason this is possible: [app.trosic.core.crypto.DeezerCrypto.trackKey] derives the
 * decryption key from the track id and the fallback secret alone, so it needs no session, no
 * `TRACK_TOKEN` and no signed URL. Everything a vault hit still needs from a resolve is the id
 * the CDN served and whether the bytes are sealed - and both are recorded in the vault's index
 * when the entry is written.
 *
 * This function is deliberately pure and separate from [DeezerDataSource]. That class can only
 * be driven with an Android `DataSpec`, which a JVM test cannot construct, so the decision is
 * put where it can be proven rather than trusted. The wiring in the data source is one call.
 *
 * Sonora draws the same line: a provider's `offline_playback` is built from the stored sign-in
 * alone (`crates/deezer/src/lib.rs:184`), and its vault answers `find` from the file and the
 * facts sealed beside it (`crates/music/src/vault.rs:375`).
 */
object OfflineLookup {

    /** What the vault needs to answer, and what the data source needs to open it. */
    data class Hit(
        val stream: ResolvedStream,
        val file: java.io.File,
    )

    /**
     * The stream to open for [uri] from the vault alone, or null when it must be resolved.
     *
     * Null in every case where a guess would be worse than a request: an unknown track, an
     * entry written by a build that did not record the served id, or a track the listener asked
     * for at a different quality than the one kept. Serving the wrong quality silently is the
     * failure this guards, which is why `quality` is compared rather than ignored.
     *
     * The URI's own `streamTrackId` is not used: it is what the app *asked* for, and Deezer's
     * fallback rule means the entry may hold a different id's bytes. The index records the id
     * that was actually served, and that is the one the key belongs to.
     */
    fun hit(vault: SealedStreamCache, uri: DeezerStreamUri, requirePinned: Boolean = false): Hit? {
        val (entry, file) = vault.lookup(uri.trackId) ?: return null
        if (requirePinned && !entry.pinned) return null
        if (!entry.encrypted) return null
        if (entry.effectiveId.isBlank()) return null
        // A kept copy at another quality is not the copy that was asked for.
        if (entry.quality != 0 && entry.quality != uri.quality) return null
        return Hit(
            stream = ResolvedStream(
                url = "",
                encrypted = true,
                quality = entry.quality,
                effectiveTrackId = entry.effectiveId,
                format = entry.format,
            ),
            file = file,
        )
    }
}
