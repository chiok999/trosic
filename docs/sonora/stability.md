# Sonora's Deezer stability playbook

> **Reference, not a work list.** Written against an older tree. The seven ranked fixes in §8
> have since shipped — the retry ladder, the classifier, the offline hold, the media timeouts, the
> load policy, the public-API backoff and the house rules all live in `core/stream/` and
> `playback/`. See [`README.md`](./README.md) for the verified status of every recommendation
> before acting on anything below.


Scraped from the sonora source (`github.com/sonorahq/sonora`, Rust desktop app), plus the
Kotlin translation for trosic. One goal: explain why you can use sonora for years and never
see a random skip, and make trosic behave the same way.

**The one-sentence answer:** in sonora, the app layer never gets to decide anything about a
stream error, because the download layer has already spent up to 45 seconds and up to 3 fresh
CDN URLs trying to keep the *same* track alive. By the time the queue even hears about a
failure, the track is truly dead — so the queue only ever skips deliberately, and a transient
hiccup is invisible. Trosic's old handler inverted this: the queue skipped on the *first*
error, which is exactly the case that should never reach the queue.

---

## 0. The architecture that makes it possible

Sonora has no URL, no localhost proxy, no ExoPlayer-style error surface between the CDN and
the decoder:

```
engine.rs            state/playback.rs        ranged.rs              decrypt.rs
 load track  ──────►  queue policy  ◄─────  CDN fetch + ladder  ─►  Blowfish inline
 (resolve, token)     Throttled / Blocked /   45s retry window        every 3rd 2 KiB
                      Unavailable events      URL renewal x3          block, CBC, fixed IV
                              │
                              ▼
                        soloist/player.rs (audio out)
```

- The player object never sees a URI. It hands a track id to the engine, the engine's ranged
  downloader fetches bytes itself, decrypts them inline (`crates/music/src/deezer/decrypt.rs`,
  the `Striped` reader), and feeds plaintext bytes straight into the decoder
  (`crates/music/src/deezer/playback.rs:250`).
- A seek past the downloaded bytes starts a second download at the target (rounded down to a
  stripe boundary, `Striped::at`), so a seek is a fetch, not an error.
- Every network failure is absorbed where it happens — inside the ranged loop — instead of
  bubbling up as a playback error.

Trosic cannot copy this architecture wholesale (it plays through media3 via a localhost
proxy), but every *policy* below transfers. The layers are independent: you can adopt the
ladder without the pipeline.

---

## 1. Every constant, scraped

All paths relative to the sonora repo root. These numbers are the whole playbook in miniature.

| Constant | Value | Where | What it buys |
| --- | --- | --- | --- |
| `RETRY_WINDOW` | 45 s | `crates/music/src/ranged.rs:40` | How long one file keeps being re-asked for since the first failure |
| `FIRST_WAIT` | 500 ms | `ranged.rs:41` | Wait before the first retry; doubles after each |
| `LONGEST_WAIT` | 8 s | `ranged.rs:42` | Cap on any single retry wait |
| `RENEWALS` | 3 | `ranged.rs:52` | Fresh signed URLs requested when the CDN refuses (403/410) |
| `MEDIA_CONNECT` | 5 s | `ranged.rs:47` | Connect timeout for media requests (API client is more patient) |
| `MEDIA_STALL` | 8 s | `ranged.rs:48` | Max silence between two reads of a media response |
| `LEADS` | 15 s, 60 s | `ranged.rs:57` | How far before a seek target a second download enters the file |
| `NEARBY` | 2 MiB | `ranged.rs:62` | A seek may wait on the running download instead of spawning one |
| `RESYNC_WINDOW` | 16 KiB | `ranged.rs:66` | How far a splice looks for the next frame boundary |
| `SEEK_RETRY` | 500 ms | `crates/music/src/soloist/player.rs:71` | Re-issue an unconfirmed seek after this long |
| `FAILURE_LIMIT` | 3 | `crates/state/src/playback.rs:94` | Different tracks failing in a row before the queue stops by itself |
| `THROTTLE_WAIT` | 2 s | `playback.rs:97` | First wait when the provider turns a track down (doubles each refusal) |
| `THROTTLE_CAP` | 30 s | `playback.rs:98` | Cap on throttle waits |
| `THROTTLE_LIMIT` | 6 | `playback.rs:100` | Refusals in a row before a track is held paused instead of retried |
| `KEY_COOLDOWN` | 1 s | `playback.rs:87` | Deadlock guard after a load failure before the next auto-attempt |
| `PACE` | 110 ms | `crates/music/src/deezer/client.rs:141` | Slot spacing for the public API (50 calls / 5 s quota) |
| `RETRIES` | 3 | `client.rs:145` | Public API refusals retried before giving up |
| `BACKOFF` | 1 s | `client.rs:146` | Public API first retry wait (doubles: 1, 2, 4 s ≈ 7 s total) |
| `QUOTA_ERROR` / `SERVICE_BUSY` | 4 / 700 | `client.rs:152-153` | Deezer public-API codes that mean "ask again later" |
| decrypt | every 3rd 2048 B block | `crates/music/src/deezer/decrypt.rs` (`Striped`) | Blowfish-CBC, IV `0001020304050607`, key = `md5hex(trackId)` halves XOR master secret |

The comment above the ladder (`ranged.rs:36-39`) is the philosophy in sonora's own words:
*"A track can be a hundred or so requests, so one that fails now and then is ordinary, and a
connection that drops for half a minute comes back to the same track."*

---

## 2. Layer 1 — the CDN download ladder (`ranged.rs`)

This is where your random skips die. Every failure of a media byte request is handled inside
this loop, in this order:

### 2.1 Failure classification (`Failure::check`, `ranged.rs:735-748`)

| Signal | Class | Meaning | Action |
| --- | --- | --- | --- |
| HTTP 403 Forbidden, 410 Gone | `Expired` | The signed URL died | Renew the URL (see 2.2) |
| HTTP 408, 429, any 5xx | `Passing` | Server busy / shedding load | Retry same URL after backoff |
| Network error (connection reset, timeout, DNS…) | `Passing` | The wire broke | Retry after backoff |
| Any other 4xx | `Final` | The track itself is refused | Give up at once |
| Request *build* error | `Final` | Bug, will repeat | Give up at once |

Two details worth copying verbatim:

- Errors are stripped of their URL before logging (`error.without_url()`, `ranged.rs:756`) —
  signed URLs are credentials; they never end up in logs.
- A range request answered outside the requested byte is `Final`
  (`ranged.rs:349-354`) — two files must never be spliced together.

### 2.2 URL renewal (`ranged.rs:294-306`, `crates/music/src/deezer/playback.rs:85-147`)

When the CDN answers 403/410, the download does **not** fail and does **not** re-resolve on
every request. It holds one `Renewal` — the (track id, effective id, format) triple — and asks
it for a fresh URL via `media_url` (the `POST /v1/get_url` call), at most `RENEWALS = 3`
times. Each renewal decrements the budget; a refusal that outlasts the budget "is not an
expired url" and falls through to the ladder.

The renewal is *lazy*: the signed URL from the original open is reused until the CDN refuses
it, then and only then is a fresh one fetched. No gateway round trip happens while the song
plays fine.

### 2.3 The backoff itself (`Backoff::wait`, `ranged.rs:706-730`)

```rust
pub async fn wait(&mut self, error: anyhow::Error) -> Result<()> {
    if self.since.elapsed() >= RETRY_WINDOW {   // 45 s since the FIRST failure
        return Err(error);                       // only now does the track die
    }
    tokio::time::sleep(self.wait).await;         // 500ms, 1s, 2s, 4s, 8s, 8s, ...
    self.wait = (self.wait * 2).min(LONGEST_WAIT);
    Ok(())
}
```

The window is measured from the **first** failure, not per retry — a slow-failing track gets
the same ceiling as a fast one.

### 2.4 Resume, not restart (`ranged.rs:274-311, 359-396`)

A retry asks for the **first missing byte**, never for the file again. The download carries
`received` (bytes handed on so far); every new request is `Range: bytes=<from+received>-`.
The loop resets the backoff only at a deliberate capped-range boundary. A file that ends
early is an error, not silence.

### 2.5 Fast failure into a patient ladder (`ranged.rs:44-48`)

The media HTTP client uses 5 s connect / 8 s stall timeouts — deliberately *shorter* than a
listener's patience, so a dead connection surfaces as a `Passing` failure quickly and the
ladder picks it up, instead of hanging for a minute.

---

## 3. Layer 2 — the queue policy (`crates/state/src/playback.rs`)

Only when the ladder returns an error does the app layer see an event. The taxonomy
(`crates/music/src/lib.rs:729-742`, produced in `engine.rs:723-743`):

- `Throttled` — provider said "slow down" (busy/rate-limit class)
- `Unavailable { timed_out }` — this track failed to load
- `Blocked` — the provider refuses this network entirely
- `Gated` / `Refused` — region / rights

Each gets a different policy (`state/src/playback.rs:3494-3562`):

**Throttled → retry the same track, same position** (`throttled()`, `:3626-3660`):
wait `throttle_wait()` = 2 s doubling per consecutive refusal, capped 30 s
(`:3836-3841`); reload at the remembered position (`Start::Retry`); only the **first**
refusal toasts; past `THROTTLE_LIMIT = 6` the track is *held paused* (not skipped) with one
"still throttled" toast.

**Unavailable → one cooldown beat, then decide** (`:3499-3552`):
block the key for `KEY_COOLDOWN = 1 s` (so a broken entry cannot spin), `failures++`, and:

- `failures >= FAILURE_LIMIT (3)` → **stop** the queue, toast says why (timeout vs
  unplayable vs DRM-suspect — `module_suspect()` checks whether the failure pattern points at
  Widevine before blaming the network)
- otherwise → **advance to the next track**, one toast naming the dead track.

Note what this means: sonora *does* skip — but only after a complete load failure that the
45-second ladder could not save, and only one skip per dead track, and only three in a row
before the queue stops and confesses.

**Blocked → hold, never spin** (`network_blocked()`, `:3662+`):
if the provider refuses the network (or the network is gone), every other track would fail
the same way, so the queue stays put at the held position and waits for play. Skipping is a
fiction here, and sonora says so in the comment.

**Stale session → one reconnect** (`ask_for_reconnect`, `:3495-3498`): a provider that went
stale mid-queue waits for a reconnect before touching the queue.

---

## 4. Layer 3 — the failure text classifier (`crates/music/src/trouble.rs`)

All providers flatten errors into one line, then this module routes them by **substring
match on the flattened text** (never by walking the chain):

- `LOST` (offline): "connection refused/reset/closed/aborted", "network is unreachable/down",
  "no route to host", "dns error", "name resolution", "timed out", "os error 101/110/113",
  "offline", …
- `SLOW` (timed out): "timed out", "timeout", "deadline has elapsed", "os error 10060"
- `BUSY` (throttle): "too many requests", "rate limit", "service unavailable", "gateway is busy"
- `BLOCKED`: "refuses requests from this network"

Usage: `offline()` → network-blocked hold; `timed_out()` → different toast wording (it is the
one kind of failure a listener can fix by checking their Wi-Fi); `busy()` → throttle policy;
otherwise the ordinary ladder.

---

## 5. Layer 4 — API-call resilience (`crates/music/src/deezer/client.rs`)

- **Gateway calls** (`gw()`, `client.rs:544-554`): one retry with a freshly refreshed
  `checkForm` token when the first answer complains — that is the entire handling of an
  expired token, and it is invisible to the caller. The round trip itself
  (`gw_raw`, `:560-599`) treats HTTP 200-with-`error` as the real failure (the gateway
  answers 200 to almost everything) and adopts any `arl`/`sid` cookies the answer sets
  (`adopt_cookies`, `:604-661`), so a session rotates itself like a browser's.
- **Public REST calls** (`public()`, `:666-690`): only Deezer's "busy" codes (4 = quota, 700
  = service busy) are retried — 1 s doubling, `RETRIES = 3`, ≈ 7 s total — and every call is
  *paced* through a 110 ms slot (`PACE`, `:141`) so the app never trips the 50-calls/5 s
  limit in the first place.

---

## 6. Layer 5 — track-level resilience (Deezer specifics)

- **One bad track never kills the session.** A failed load is a `log::warn` in the engine
  (`engine.rs:726`) plus one event upstream; the engine keeps running and other tracks keep
  playing.
- **Seek = fetch, not error.** A seek past the download starts a second ranged download at
  the stripe-aligned target (`deezer/playback.rs`, `Striped::at`; leads 15 s / 60 s so the
  decoder lands exactly), or waits on the running one if the target is within 2 MiB of what
  has arrived. An unconfirmed seek is re-issued after `SEEK_RETRY = 500 ms`
  (`soloist/player.rs:779`).
- **Renewal carries (id, effective id, format)** — after a `FALLBACK` substitution the key is
  derived from the *effective* id, so a renewal can never derive the key from the wrong
  recording and play noise.

---

## 7. Trosic: already aligned (this cycle)

These are in `android/app/src/main/java/app/trosic/playback/` and match sonora:

| Sonora | Trosic |
| --- | --- |
| 45 s ladder, 500 ms → 8 s doubling (`ranged.rs`) | `PlaybackRetry.kt`: `RETRY_WINDOW_MS`, `playbackRetryDelayMs()`, `playbackRetryExhausted()`; `PlaybackService.scheduleRetry()` re-prepares the same track at the same position |
| Skip only after a track is truly dead, one skip per track | `PlaybackService.giveUp()`: skip (or stop) only after 4 attempts / 45 s, one notification at give-up |
| `FAILURE_LIMIT = 3` then stop | `queueFailures >= QUEUE_FAILURE_LIMIT (3)` → `player.stop()` + honest notification |
| Notification discipline (first refusal only / final only) | No notification on transient errors; `Log.w` per retry |
| Stale-session one reconnect at same position | Kept: 30 s-idle + `looksStale` → one `authorize()` → retry in place |
| Cancel-safe retries | `retryJob` cancelled on track change, sound returning, `onDestroy`; identity + `mediaId` guards at fire time |
| gw token refresh on `VALID_TOKEN_REQUIRED`, once, single-flight | `DeezerApi.callGwApi` (`core/deezer/DeezerApi.kt:185-204`) — already sonora-shaped |

---

## 8. Trosic: remaining fixes, ranked

### Fix 1 — Stop re-resolving the CDN URL on every range request; renew like sonora

Today `StreamServer.java:120` calls `quality.fallback(deezer)` **per range request** — every
ExoPlayer range = a fresh gateway round trip. That is slow, hammers the gateway (429 risk),
and makes URL expiry an *error* instead of a renewal. Sonora reuses the signed URL until the
CDN refuses it, then renews at most 3 times.

Add a tiny cache + renewal to the proxy:

```kotlin
object SignedUrlCache {
    private class Entry(val url: String, val quality: Deezer.QualityInfo)
    private val cache = mutableMapOf<String, Entry>()   // key: trackId
    private var renewalsLeft = 3                        // RENEWALS

    @Synchronized
    fun get(trackId: String, resolve: () -> Deezer.QualityInfo?): Deezer.QualityInfo? =
        cache[trackId]?.quality ?: resolve()?.also {
            cache[trackId] = Entry(it.url, it); renewalsLeft = 3
        }

    @Synchronized
    fun renew(trackId: String, resolve: () -> Deezer.QualityInfo?): Deezer.QualityInfo? {
        if (renewalsLeft <= 0) return null
        renewalsLeft--
        return resolve()?.also { cache[trackId] = Entry(it.url, it) }
    }

    @Synchronized fun evict(trackId: String) { cache.remove(trackId) }
}
```

In `stream()`: take the URL from `SignedUrlCache.get(...)`; when the CDN answers **403 or
410** (`connection.responseCode`), call `SignedUrlCache.renew(...)` and retry the same range
once — inside the same request, before anything fails. Evict on track change. A mid-range
read failure should also retry from `deezerStart + delivered` within the request (sonora's
"resume, not restart").

### Fix 2 — Port the failure classifier and route by it

`trouble.rs` is 80 lines and translates one-to-one. Put it in `app/trosic/playback/`:

```kotlin
// Port of crates/music/src/trouble.rs — it takes the flattened reason string that
// PlaybackService.failureText() already produces, exactly like sonora's flattened error.
object StreamFailure {
    private val LOST = listOf(
        "connection refused", "connection reset", "connection closed", "connection aborted",
        "connection timed out", "connect timeout", "network is unreachable", "network is down",
        "host is unreachable", "no route to host", "dns error", "failed to lookup address",
        "name resolution", "no such host", "unable to resolve host", "enetunreach",
        "econnrefused", "econnreset", "econnaborted", "offline",
    )
    private val SLOW = listOf("timed out", "timeout", "deadline has elapsed")
    private val BUSY = listOf(
        "too many requests", "rate limit", "rate-limit", "ratelimit",
        "service unavailable", "gateway is busy",
    )

    // Every fragment is matched against the lowercased flattened reason, never the raw chain.
    fun offline(reason: String) = LOST.any { reason.lowercase().contains(it) }
    fun timedOut(reason: String) = SLOW.any { reason.lowercase().contains(it) }
    fun busy(reason: String) = BUSY.any { reason.lowercase().contains(it) }
}
```

Then in `PlaybackService`:

- `busy(reason)` → treat as a *throttle*: retry same track with the sonora throttle waits
  (2 s doubling, cap 30 s, hold after 6) instead of burning regular attempts.
- `offline(reason)` → **hold, don't spin** (Fix 3).
- keep the existing stale/auth branch as-is — it is already the `ask_for_reconnect` analog.

### Fix 3 — Network-blocked: hold the queue instead of a skip-storm

Sonora never marches through a queue while the network is down — every skip would fail the
same way. In `giveUp()`, check the classifier first:

```kotlin
private fun giveUp(player: Player, reason: String) {
    if (StreamFailure.offline(reason) || StreamFailure.timedOut(reason)) {
        retriesByTrack.clear(); failureStartByTrack.clear()
        player.pause()   // hold the position, like sonora's network_blocked()
        postFailure("No connection", "Playback will resume when the network is back.")
        return
    }
    // ... existing ladder-exhausted skip / stop logic
}
```

(The pause-vs-stop choice is trosic's call; the principle is: one notification, queue stays
put, nothing else is tried until the user or connectivity returns.)

### Fix 4 — CDN timeouts down to sonora's numbers

`StreamServer.java:132-133` uses 10 s connect / 15 s read. Sonora's media client uses **5 s
connect / 8 s stall** so a dead connection fails *into* the ladder quickly instead of hanging
between retries. Same change applies to the media fetch timeout inside
`DeezerDataSource.kt` if it ever returns to service. API calls (`Http.kt`, 15 s/30 s) should
stay patient — sonora also keeps its API client more patient than its media client.

### Fix 5 — Give media3 an inner ladder (optional but very sonora-like)

Sonora absorbs errors *inside* the stream reader. Media3's analog is a custom
`LoadErrorHandlingPolicy`, which retries a failed load before `onPlayerError` ever fires:

```kotlin
class SonoraPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorInfo): Long {
        val msg = info.exception.message.orEmpty().lowercase()
        val status = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return when {
            status == 403 || status == 410 -> 0L            // expired: renew at proxy level, retry NOW
            status == 408 || status == 429 || status in 500..599 -> backoff(info.loadErrorCount)
            StreamFailure.offline(msg) || StreamFailure.busy(msg) -> backoff(info.loadErrorCount)
            else -> C.TIME_UNSET                             // Final: let onPlayerError fire
        }
    }
    private fun backoff(retry: Int) =
        minOf(500L shl retry.coerceIn(0, 30), 8_000L)        // FIRST_WAIT..LONGEST_WAIT

    override fun getMinimumLoadableRetryCount(type: Int) = 10 // plenty of rope inside 45 s
}
// ExoPlayer.Builder(...).setLoadErrorHandlingPolicy(SonoraPolicy())
```

With this, most transient CDN errors never even reach `handlePlayerError` — the same
absorption depth sonora gets structurally.

### Fix 6 — Public-API busy backoff for `callPublicApi`

`DeezerApi.callPublicApi` (`core/deezer/DeezerApi.kt:299`) fails on first refusal. Sonora
retries only Deezer's busy codes, 1 s doubling, 3 tries, and paces calls 110 ms apart:

```kotlin
suspend fun callPublicApi(path: String): JsonObject {
    var attempt = 0
    while (true) {
        val response = http.execute(HttpRequest("GET", "$PUBLIC_API/$path"))
        val busy = response.status == 429 || response.status == 503
        val json = runCatching { response.json() as? JsonObject }.getOrNull()
        val busyCode = json?.get("error")?.jsonPrimitive?.intOrNull in setOf(4, 700)
        if (!busy && !busyCode) {
            return json ?: throw DeezerApiException("api.deezer.com/$path returned ${response.status}")
        }
        if (attempt >= 3) throw DeezerApiException("api.deezer.com/$path stayed busy through 3 retries")
        delay(1_000L shl attempt)   // 1s, 2s, 4s
        attempt++
    }
}
```

### Fix 7 — House rules from sonora worth keeping forever

- **Never log signed URLs** — sonora strips them from every error (`error.without_url()`).
  Trosic logs should never contain a `cdn...token=` query string.
- **One failed track = one warn + one event.** Never `throw` past the track boundary; the
  service must survive any single track (the old DataSource crash was the counterexample).
- **A range answered outside the requested byte is fatal** — do not splice two files.
- **Renewal must carry the effective track id** (the `FALLBACK` substitute), or the key is
  derived from the wrong recording and the song plays as noise.

---

## 9. Constants, ready to paste

```kotlin
// app/trosic/playback/SonoraConstants.kt — values scraped from sonora, do not eyeball
object Sonora {
    const val RETRY_WINDOW_MS = 45_000L      // ranged.rs:40
    const val FIRST_WAIT_MS = 500L           // ranged.rs:41
    const val LONGEST_WAIT_MS = 8_000L       // ranged.rs:42
    const val RENEWALS = 3                   // ranged.rs:52
    const val MEDIA_CONNECT_MS = 5_000       // ranged.rs:47
    const val MEDIA_STALL_MS = 8_000         // ranged.rs:48
    const val FAILURE_LIMIT = 3              // state/playback.rs:94
    const val THROTTLE_WAIT_MS = 2_000L      // state/playback.rs:97
    const val THROTTLE_CAP_MS = 30_000L      // state/playback.rs:98
    const val THROTTLE_LIMIT = 6             // state/playback.rs:100
    const val KEY_COOLDOWN_MS = 1_000L       // state/playback.rs:87
    const val PUBLIC_API_RETRIES = 3         // deezer/client.rs:145
    const val PUBLIC_API_BACKOFF_MS = 1_000L // deezer/client.rs:146
    const val PUBLIC_API_PACE_MS = 110L      // deezer/client.rs:141
}
```

## 10. Source index

- `crates/music/src/ranged.rs` — ladder, backoff, renewal, resume, media timeouts
- `crates/music/src/trouble.rs` — LOST/SLOW/BUSY/BLOCKED text classifier
- `crates/state/src/playback.rs` — queue policy: throttled / unavailable / blocked / limits
- `crates/music/src/engine.rs:723-743` — load-failure → event taxonomy, warn-not-die
- `crates/music/src/lib.rs:729-742, 1080-1091` — PlaybackEvent / Throttled definitions
- `crates/music/src/deezer/client.rs` — gw token refresh, cookie adoption, public-API backoff, PACE
- `crates/music/src/deezer/playback.rs` — Renewal, Striped::at seek, decoder direct read
- `crates/music/src/deezer/decrypt.rs` — striped Blowfish inline decrypt
- `crates/music/src/soloist/player.rs:71, 779` — SEEK_RETRY watchdog

Trosic side: `android/app/src/main/java/app/trosic/playback/PlaybackService.kt` and
`PlaybackRetry.kt` (this cycle), `app/trosic/StreamServer.java` (Fix 1/4),
`core/deezer/DeezerApi.kt` (Fix 6).
