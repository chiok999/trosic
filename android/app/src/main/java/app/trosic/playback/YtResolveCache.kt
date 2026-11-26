package app.trosic.playback

import app.trosic.youtube.YtStreamSpec
import java.time.Duration
import java.time.Instant

/**
 * Resolved streams, kept until they are close to expiring.
 *
 * ## Why a cache and not just the gate
 *
 * [YtResolveGate] answers "is this video being resolved right now" and forgets the answer the
 * moment it arrives. That is right for the gate's job - it exists so two callers do not both pay
 * for a mint - and wrong for the player's, which needs to build a media source *now* and cannot
 * afford to start a resolve while it does.
 *
 * The two lifetimes are genuinely different:
 *
 * | | Gate | This cache |
 * |---|---|---|
 * | Holds | a job in progress | a finished URL |
 * | For | until it completes | until the URL is nearly stale |
 * | Answers | "wait for this" | "here it is, use it now" |
 *
 * ## Why the margin, and why it is 15 minutes
 *
 * A signed `googlevideo.com` URL lives about six hours. Caching it until the instant it expires
 * would mean handing the player a URL that dies mid-track - the failure surfaces as a 403 partway
 * through a song, which is the least debuggable failure this route has. Re-resolving a quarter of
 * an hour early costs one extra resolve per track per six hours and removes that class entirely.
 *
 * A spec with **no** expiry is treated as short-lived rather than eternal. `expiresAt` is null
 * when the extractor did not get an expiry, which says nothing about the URL's real lifetime; the
 * safe reading of "unknown" is not "forever".
 *
 * ## Keyed by video id, never by URL
 *
 * The URL changes every time it is resolved. Keying by it would produce a cache that never hits.
 * This is the guide's point, and it is the same reason the queue carries identity rather than a
 * URL.
 */
class YtResolveCache(
    /** How long to keep a spec whose expiry is unknown. Deliberately short. */
    private val unknownExpiryTtl: Duration = Duration.ofMinutes(30),
    /** How far ahead of a known expiry to stop trusting a spec. */
    private val margin: Duration = Duration.ofMinutes(15),
    /** Injected so the expiry rules can be tested without waiting or sleeping. */
    private val now: () -> Instant = Instant::now,
) {

    private val entries = HashMap<String, Entry>()

    /**
     * A spec and the instant it stops being worth handing to a player.
     *
     * The deadline is computed **once, at insertion**, and that is the whole point. An earlier
     * version compared `now() < now() + ttl` for a spec with no known expiry, which is true for
     * every value of `now` and would have kept such a spec forever. The TTL has to be anchored
     * to when the entry was created; a deadline derived on every read measures nothing.
     */
    private data class Entry(val spec: YtStreamSpec, val trustedUntil: Instant)

    /**
     * The spec for [videoId] if one is cached and still worth using, otherwise null.
     *
     * Expired entries are dropped on the way out rather than swept: nothing here iterates, so a
     * stale entry costs one map slot until its video is asked for again, and dropping it on
     * lookup means a memory bound is not something this class has to manage.
     */
    @Synchronized
    fun get(videoId: String): YtStreamSpec? {
        val entry = entries[videoId] ?: return null
        if (now().isBefore(entry.trustedUntil)) return entry.spec
        entries.remove(videoId)
        return null
    }

    /** Stores a freshly resolved spec. A spec that is already unusable is not stored. */
    @Synchronized
    fun put(videoId: String, spec: YtStreamSpec) {
        val trustedUntil = trustedUntil(spec)
        if (now().isBefore(trustedUntil)) {
            entries[videoId] = Entry(spec, trustedUntil)
        } else {
            entries.remove(videoId)
        }
    }

    /** Drops one entry. Used when a cached URL is refused, so the next attempt resolves again. */
    @Synchronized
    fun evict(videoId: String) {
        entries.remove(videoId)
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clear() = entries.clear()

    /**
     * How long a spec is worth handing to a player, expressed as an instant.
     *
     * Two cases, and the difference matters: a known expiry is trusted until [margin] before it;
     * an unknown expiry is trusted for [unknownExpiryTtl] *from now, when it is stored*. Reading
     * "unknown" as "eternal" is the mistake this type exists to prevent - `expiresAt` is null
     * when the extractor did not learn the expiry, which says nothing about the URL's lifetime.
     */
    fun trustedUntil(spec: YtStreamSpec): Instant =
        spec.expiresAt?.minus(margin) ?: now().plus(unknownExpiryTtl)
}
