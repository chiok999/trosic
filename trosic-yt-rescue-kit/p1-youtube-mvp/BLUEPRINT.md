# P1 Blueprint — Lean, No-Login YouTube Music MVP for Trosic

Goal: search + stream resolution via **tokenless** client profiles, wired into
Trosic's existing Media3/ExoPlayer stack. No SABR, no PO tokens, no login — those
are P2 hardening. Expectation to set with product: this plays the big majority of
ordinary songs; explicit tracks, kids content and age-restricted items are
signed-out YouTube limitations, not bugs.

## 0. Dependencies (JitPack)

`settings.gradle.kts` (see `gradle-patches/settings.gradle.kts`):

```kotlin
maven("https://jitpack.io") {
    content {
        includeGroup("com.github.MetrolistGroup.innertubex")
        includeGroup("com.github.MetrolistGroup.quackjs")
    }
}
```

`app/build.gradle.kts`:

```kotlin
implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.13.1")
implementation("com.github.MetrolistGroup.quackjs:quackjs:0.1.4")
```

Pin exact tags. JitPack tags are immutable; never float a `+` or `main-SNAPSHOT` —
this ecosystem moves weekly (v0.13.1 was published 2026-11-23).

Faraday is **not** a compile dependency: it is a JSON registry fetched at runtime
from `https://raw.githubusercontent.com/MetrolistGroup/faraday/master/registry/player_configs.json`.
Write a thin loader (cache + ETag + fail-closed) around it.

## 1. Architecture seam

Keep innertubex quarantined behind two Trosic-owned interfaces so P2 can swap
implementations and unit tests can fake the network:

```kotlin
// search / browse side
interface YtCatalog {
    suspend fun searchSongs(query: String, gl: String, hl: String): List<YtTrack>
    suspend fun related(videoId: String): List<YtTrack>
}

// stream side — the only object the player layer ever sees
interface YtStreamResolver {
    suspend fun resolve(videoId: String): YtStreamSpec
}

data class YtStreamSpec(
    val url: String,             // direct googlevideo URL (P1) — HLS manifest in P2 fallback
    val headers: Map<String, String>, // exactly the MEDIA_REQUEST_HEADERS allowlist
    val expiresAt: Instant,      // ~6 h from extraction
    val itag: Int,               // 249/250/251 Opus (AUTO) or 140 AAC (MP4)
    val clientProfile: String,   // for telemetry + failure demotion
)
```

DTOs in `YtStreamSpec` are deliberately dumb: no innertubex types leak into the UI
or player modules. One adapter class (`InnertubexCatalog`, `InnertubexStreamResolver`)
does all the library calls.

## 2. Playback pipeline (what happens on "tap")

```
tap → YtStreamResolver.resolve(videoId)
  ├─ 1. visitorData: GET https://www.youtube.com/sw.js_data  (anonymous, cache per install;
  │     the library does this — just keep one session alive instead of minting per track)
  ├─ 2. player request, tokenless profile from the lineup below
  │     (STS from QuackJS/Faraday; contentCheckOk/racyCheckOk=true; videoCheckOk omitted
  │      on music-endpoint clients)
  ├─ 3. if response has adaptiveFormats → pick audio format (AUTO = max-bitrate audio/webm
  │     Opus; MP4 = itag 140), decipher sig= / transform n= via QuackJS
  ├─ 4. if response has only serverAbrStreamingUrl → P1 fallback: retry with next client
  │     profile; log the outcome (this is the SABR cliff — see §6)
  └─ 5. hand YtStreamSpec to Media3
tap → ExoPlayer plays url with spec.headers attached, Range-gated
```

## 3. Tokenless client lineup for P1

Order matters — this mirrors Metrolist's "tokenless direct-URL first" strategy
(PlaybackClientCatalog / ContentAwareFallbackStrategy), minus everything that needs
tokens or login:

| Order | Client | Why | Caveat |
|---|---|---|---|
| 1 | `WEB_REMIX` (clientId 67, music.youtube.com) | STABLE profile, direct + HLS, age-restricted OK | needs STS + sig/n deciphering (QuackJS+Faraday) |
| 2 | `TVHTML5` (clientId 7, www) | direct + HLS, all content when healthy | STS required; slower |
| 3 | `VISIONOS` (clientId 101, music) | fast tokenless audio | PROBE_ONLY upstream — treat as opportunistic, demote on failure |
| — | `ANDROID_VR` (clientId 28) | famous yt-dlp profile | **excluded**: range requests 403 since 2026-11 per upstream catalog |
| — | `TVHTML5_SIMPLY`, `WEB_SABR`, `*_SABR` | — | excluded: require PO tokens (P2) |
| — | `WEB_CREATOR`, kids clients | — | excluded: require login (P3 at best) |

After any token/web rejection, retry down the list; keep a per-profile success
streak (Metrolist's ClientHealthTracker pattern — a 30-line counter is enough for
P1) and demote failing profiles behind healthy ones.

## 4. Media request rules (get these right or playback 403s)

1. **Range requests mandatory** on adaptive formats — whole-file GETs can 403.
2. Media headers are an allowlist of exactly: `Accept`, `Accept-Language`,
   `Range`, `User-Agent` — same UA family as the extracting client. Nothing else
   (no cookies, no visitor header) goes on the CDN request.
3. `n=` untransformed → ~50 KB/s trickle. QuackJS `transformN` is not optional.
4. Re-resolve before expiry: URLs live ≈6 h; a background renewal 15 min before
   expiry avoids mid-song failures on long queues.

## 5. Media3 wiring sketch

```kotlin
val dataSourceFactory = DefaultHttpDataSource.Factory()
    .setDefaultRequestProperties(spec.headers)      // allowlist headers ride every byte
    .setAllowCrossProtocolRedirects(true)

val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
    .createMediaSource(MediaItem.fromUri(spec.url))
// Opus/webm plays natively on Android 10+; on older devices prefer MP4/AAC (itag 140)
```

## 6. The SABR cliff (documented, not solved in P1)

YouTube increasingly answers web-class clients with `serverAbrStreamingUrl` only.
P1 policy: treat that as a per-client failure, demote the profile, try the next.
When the cliff becomes dominant (watch the telemetry), P2 adds, in order of value:
1. WebView BotGuard PO-token minter (port `BotGuardPoTokenMinter.kt` + `po_token.html`
   from Metrolist — GPL-3.0 obligations already accepted);
2. WEB_REMIX_SABR profile (passed upstream's full benchmark with **no** PO token
   as of late 2026 — cheapest SABR entry);
3. full SABR/UMP consumption via innertubex's `sabr/` package.

## 7. Test plan (minimum)

- Unit: format selection (Opus/AUTO vs MP4), spec header allowlist purity, health-tracker demotion logic.
- Instrumented smoke: search → resolve → 10 s of audio on WEB_REMIX and TVHTML5.
- Manual matrix: normal song, explicit song (expected to often fail signed-out —
  verify graceful error, not crash), live stream (HLS path), long queue expiry/renewal.
