package app.trosic.core.deezer

/**
 * How deep a Flow is drawn, and how the rounds are merged.
 *
 * Sonora asks `radio.getUserRadio` [ROUNDS] times at once when a Flow opens and keeps the tracks
 * dealt more than once only once (`flow`, `crates/deezer/src/client.rs:1032`). The reason is in
 * the reference's own comment: Deezer deals a Flow out a dozen tracks at a time and never the
 * same way twice, so one call is a short queue that runs out; four calls are a queue with some
 * depth to it, and the dedupe makes the overlap cost nothing.
 *
 * The merge is here rather than in the call so that "which round won" is provable: the first
 * round to deal a track decides its place, and a later round repeats it rather than moving it.
 */
object FlowDepth {

    /** How many times a Flow is asked for tracks when its page opens; `FLOW_ROUNDS`. */
    const val ROUNDS = 4

    /**
     * Merges the rounds, keeping the first deal of each track.
     *
     * Order is round by round, and within a round Deezer's own order - so a Flow starts with the
     * tracks the first round dealt, which is what the single call used to produce. That is what
     * makes four rounds a superset of today rather than a reshuffle of it.
     *
     * A track with no id is kept, because dropping it would silently shorten the Flow for no
     * gain: there is nothing to compare it against.
     */
    fun merge(rounds: List<List<Track>>): List<Track> {
        val seen = HashSet<String>()
        val merged = mutableListOf<Track>()
        for (round in rounds) {
            for (track in round) {
                val id = track.id
                if (id.isNullOrBlank()) {
                    merged += track
                    continue
                }
                if (seen.add(id)) merged += track
            }
        }
        return merged
    }

    /**
     * Whether the rounds together produced anything, given how many of them failed.
     *
     * The reference's rule: more rounds may fail than succeed, and the Flow still opens with
     * what came back - but if every round failed there is nothing to show and the error stands.
     * Keeping this a pure predicate is what lets the refusal degrade to today's single call
     * instead of to an empty screen.
     */
    fun usable(tracks: List<Track>, failures: Int): Boolean =
        tracks.isNotEmpty() || failures < ROUNDS
}
