package app.trosic.core.deezer

/**
 * Why a track cannot be streamed, when it cannot be.
 *
 * Sonora's `playable()` (`crates/deezer/src/client.rs:2085`) makes the same split, and it
 * matters because the causes are not interchangeable:
 *
 *  * a track with no `TRACK_TOKEN` is not licensed to this account — signing in again will
 *    not help, and telling the listener to try that is a lie;
 *  * `readable: 0` is Deezer refusing the region, which no setting can change;
 *  * a missing licence token is a session fault, and signing in again *does* help;
 *  * an upload with no resolvable stream is the listener's own file problem.
 *
 * Before this existed every one of them surfaced as "no playable quality", which sends people
 * to the quality setting for a problem that has nothing to do with quality.
 */
enum class NotPlayableReason(val message: String) {
    /**
     * The account holds no licence token, so the broker was never asked. Re-authorizing is
     * the fix, and it is the only reason here where that is true.
     */
    NOT_LICENSED_ACCOUNT("Sign in again: this session has no stream licence."),

    /** The track record carries no token, so Deezer will not serve it to this account. */
    NOT_LICENSED_TRACK("Deezer does not licence this track to your account."),

    /** `readable` is 0: the track is withheld where the listener is. */
    REGION_BLOCKED("Deezer withholds this track in your region."),

    /** The listener's own upload, with no stream the broker will sign. */
    UPLOAD_UNAVAILABLE("This upload cannot be streamed."),

    /** Every licensed format was refused, and the track has no fallback record. */
    NO_FORMAT_AVAILABLE("Deezer refused every quality for this track."),
}

/**
 * Decides why a track would not play, from the gateway record, before any network call.
 *
 * Returns null when there is nothing to rule out, which is the normal case: the caller then
 * asks the broker, and only reports [NotPlayableReason.NO_FORMAT_AVAILABLE] if every format
 * comes back refused.
 *
 * `hasLicense` is the account's state, `trackToken` and `readable` come from the record.
 * `readable` is null when the response omitted it — an absent flag is not a refusal, which is
 * the same rule the plan ceiling uses.
 */
fun notPlayableReason(
    trackId: String?,
    trackToken: String?,
    readable: Boolean?,
    hasLicense: Boolean,
): NotPlayableReason? = when {
    !hasLicense -> NotPlayableReason.NOT_LICENSED_ACCOUNT
    readable == false -> NotPlayableReason.REGION_BLOCKED
    trackToken.isNullOrEmpty() ->
        if (isUploadTrackId(trackId)) NotPlayableReason.UPLOAD_UNAVAILABLE
        else NotPlayableReason.NOT_LICENSED_TRACK
    else -> null
}

/**
 * The formats to offer a track: one for an upload, the plan-capped ladder otherwise.
 *
 * Deezer signs an upload's id negative and will only sell it in `MP3_MISC`; asking for
 * `FLAC_24` on it is a guaranteed refusal, so the ladder is not walked at all.
 */
fun offerFormats(
    trackId: String?,
    planIndex: Int,
    requestedQuality: Int,
): List<DeezerFormat> =
    if (isUploadTrackId(trackId)) UPLOAD_FORMATS
    else formatsFor(planIndex, requestedQuality)
