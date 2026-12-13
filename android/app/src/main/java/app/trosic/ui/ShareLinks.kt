package app.trosic.ui

/**
 * The public Deezer page for a track, or null when the id does not name one.
 *
 * The app carried `"https://www.deezer.com/track/$id"` inline at two share sites, and the id in
 * that slot is not always a Deezer track id. Three shapes actually reach it:
 *
 *  - **A podcast episode.** `episodeMediaId` builds media ids as `episode:<id>`, and the player
 *    hands its current media id straight to the share sheet. Sharing a playing episode therefore
 *    produced `deezer.com/track/episode:4821`, which is not a URL any server will serve.
 *  - **A user upload.** Sonora is explicit that a negative `SNG_ID` means an upload
 *    (`playbook.md` §1.5, `pipeline.md` "negative id = user upload"). An upload can be streamed
 *    through this account but has no public page, so the link leads to a Deezer 404.
 *  - **A missing id.** Already handled at both call sites, but handled *there* rather than here,
 *    which is how the two sites drifted apart in the first place.
 *
 * What this does NOT do is guess a replacement URL. There is no public page for an upload or an
 * episode, so the honest answers are "share the track's link" or "say there isn't one". The
 * caller turns null into the second.
 *
 * Deliberately a pure function in its own file: it is the part worth testing, and `shareTrack` /
 * `shareNowPlaying` are `Context`-bound and reachable only through a real intent.
 */
internal fun deezerTrackShareUrl(id: String?): String? = deezerShareId(id)?.let { TRACK_URL + it }

/** The id part of a shareable Deezer URL, or null if [id] is not one. */
internal fun deezerShareId(id: String?): String? {
    val candidate = id?.trim().orEmpty()
    if (candidate.isEmpty()) return null
    // Deezer's own track ids are positive decimal integers. Anything with a colon is one of this
    // app's own namespaced media ids (`episode:`, and whatever is added next); anything with a
    // minus sign is an upload; anything non-numeric is not an id at all. One rule, stated once.
    if (!candidate.all { it in '0'..'9' }) return null
    // A Deezer id is a few digits. The bound is checked before the parse so a pathological string
    // is rejected by length rather than by `toLongOrNull` failing on an overflow.
    if (candidate.length > 18) return null
    val numeric = candidate.toLongOrNull() ?: return null
    if (numeric <= 0L) return null
    // Canonical form: drop leading zeros so two strings for one track share one link.
    return numeric.toString()
}

private const val TRACK_URL = "https://www.deezer.com/track/"
