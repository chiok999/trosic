# Sonora reference

> **Port-status notes are an older audit, not a current gap register.** The reference documents
> describe Sonora; the Trosic mapping below has not been re-audited line-by-line against v1.10.63.
> Do not treat its "still open" bullets as verified current gaps. See
> [`../current-state.md`](../current-state.md) for current Trosic feature and verification claims.

Sonora (`github.com/sonorahq/sonora`, GPL-3.0-or-later, Rust desktop client) is the source of
several subsystems in this app. Three reference documents are kept here verbatim. This file
explains their scope and preserves an earlier port-status audit; the documents were written against
older trees and are retained for protocol detail, not as a current task list.

Trosic is a GPL-3.0 derivative and the attribution for Sonora-derived work lives in `NOTICE`.

## The three documents

| File | Size | What it is |
| --- | --- | --- |
| `playbook.md` | 56 KB | The broadest one. Sign-in handshake, cookie lifecycle, the secrets and constants, `get_url` and the format ladder, a bug-by-bug map onto Trosic's audit (B1–B26, T1–T9, P1–P18), 16 "skills" (S1–S16) with Kotlin for each, what **not** to copy, and a suggested port order. |
| `pipeline.md` | 56 KB | The protocol map. Endpoint list, `BF_CBC_STRIPE` decryption in full, gateway and public-REST call shapes with their error semantics, one section per data category (home, genres, flow, search, artist, album, playlist, library, radio, profile), wire parsing, and a module layout. Overlaps `playbook.md` but goes deeper on the wire format. |
| `stability.md` | 24 KB | The resilience playbook only. Why Sonora almost never random-skips: the 45 s CDN retry ladder, URL renewal, the queue policy (throttled / unavailable / blocked), the failure-text classifier, API-call resilience. Contains the seven ranked fixes that landed as the `core/stream` and `playback` packages. |

A fourth supplied file (`trosic-sonora-playbook.md`) was byte-identical to `playbook.md` and was
not stored twice. `pipeline.md` and `playbook.md` share a title but are genuinely different
documents — do not treat one as a revision of the other.

## Status: what is already in the tree

Verified against the code, not against the documents. This is the part that matters, because a
document that describes shipped work as pending will cause the same fix to be written twice.

| Area | Reference | Where it lives now |
| --- | --- | --- |
| CDN retry ladder, 45 s window, 500 ms→8 s doubling | stability §2.3 | `core/stream/SonoraStream.kt` (`RETRY_WINDOW_MS`, `FIRST_WAIT_MS`, `LONGEST_WAIT_MS`, `retryDelayMs`) |
| Failure classification (expired / passing / final), 403/410 renew | stability §2.1, §2.2 | `SonoraStream.classify`, `StreamFailure`, `RENEWALS = 3` |
| Media timeouts 5 s connect / 8 s stall | stability Fix 4 | `SonoraStream` (`MEDIA_CONNECT_MS`, `MEDIA_STALL_MS`) |
| Inner retry ladder so transient CDN errors never reach `onPlayerError` | stability Fix 5 | `playback/SonoraLoadPolicy.kt` |
| Queue policy: never skip on the first error; throttle / hold / stop after 3 | stability §3 | `playback/PlaybackService.kt`, `playback/PlaybackPolicy.kt` |
| Offline hold instead of a skip-storm, with a connectivity resume | stability Fix 3 | `PlaybackService` hold + network watcher |
| Public-API pacing 110 ms, busy codes 4/700, 3 retries doubling | stability Fix 6 | `core/deezer/DeezerApi.kt` (`PUBLIC_PACE_MS`, retry loop) |
| Gateway token refresh, single retry, single-flight | stability §5, playbook S3 | `DeezerApi.callGwApi` / `authorize` |
| FALLBACK-correct stream resolution (effective id) | playbook S2 / B1 | `core/deezer/AutoLibrary.kt` (effective id and tokens) |
| Sealed offline cache: tee while streaming, AES-GCM chunks, HMAC entry names, mtime LRU, atomic install | playbook S15 | `SealedStreamCache.kt`, `DeezerDataSource.TeeByteSource` |
| Atomic file writes (temp → rename) | playbook S12 / B15–B16 | `SealedStreamCache`, `PlaybackService` error log, `SettingsStore` |
| Deep links via `onNewIntent` | playbook S7 / P6 | `MainActivity.onNewIntent` |
| Shuffle mode persisted across cold start | playbook B17 | `QueueStore` + `PlaybackService` restore |
| Family profile | playbook S10 | `SettingsStore` (`familyProfile`, `saveFamilyProfile`) |
| Loudness gain (LUFS) | playbook S14 | present in the audio path |
| Retry/hold constants in one place, with tests | — | `playback/PlaybackRetry.kt`, `playback/PlaybackPolicy.kt` + their tests |

## Status: still open

Only what survived that check. Each is a candidate for a future release, not a commitment.

- **Runtime master-secret extraction** (playbook S6). The Blowfish master secret is still a
  constant. S6 describes fetching it at runtime so a Deezer rotation does not brick playback.
  Not implemented — this is the largest remaining piece of future-proofing.
- **Pinning a track for offline, and the cache UI** (playbook S15). The storage half is done —
  `DeezerDataSource.TeeByteSource` writes while the track streams, `SealedStreamCache` seals it in
  AES-GCM chunks with HMAC'd names and an mtime LRU. What Sonora's `keep()` adds on top is an
  explicit "always keep this track" intent that survives the LRU, and a surface to manage it.
  Trosic's cache is opportunistic: it fills what you play and evicts by last use.
- **The `deezer-probe` diagnostic** (playbook Part 5). Connect → profile → search → open a stream
  → read bytes → validate decrypted magic bytes, as one runnable check. It is the fastest way to
  tell "our handshake broke" from "Deezer changed something". The pieces exist but are not a
  diagnostic: `StreamInfoLog` already sniffs `fLaC`/`ID3` magic bytes on the decrypted headers,
  and the handshake is covered by unit tests, but nothing exercises the whole chain against
  Deezer on demand. It needs network, so it cannot be a CI test — it belongs behind a debug
  action.

## Reading order for a future fix

1. `stability.md` when the complaint is *"it skipped / it hung / it wouldn't resume"*.
2. `pipeline.md` §7 when the complaint is *"it plays noise / wrong track / no sound"* — this is
   the decryption and `get_url` path.
3. `playbook.md` Part 1 when the complaint is *"it signed me out"* or *"the library is empty"* —
   the handshake, cookie lifecycle and `page.get` paths.
4. `playbook.md` Part 4 before copying anything: it lists the places where Sonora's own approach
   is the weak one (no offline scrobble queue, a heartbeat that is a no-op for Deezer, no renew on
   the very first CDN GET, no explicit API timeouts, no lyrics TTL).

## House rules that outlive any single fix

These are cheap to violate and expensive to debug, and they come from `stability.md` §7:

- **Never log a signed CDN URL.** A `...token=` query string is a credential. Strip the URL
  before it reaches a log line.
- **One failed track is one warn and one event.** An exception must not escape the track
  boundary; the service has to survive any single track.
- **A range answered outside the requested bytes is fatal.** Never splice two files together.
- **A renewal must carry the effective track id**, or the decryption key is derived from the wrong
  recording and the track plays as noise.
