# How Metrolist plays YouTube Music without login

Source: `MetrolistGroup/Metrolist` (app) + `MetrolistGroup/innertubex` (YouTube library it uses). Both cloned on 2026-11-26. All values below come from that public code and change often.

## 1. The core idea
Metrolist never uses an official API key or a Google account for anonymous playback. It **pretends to be official YouTube apps** (web, TV, Oculus Quest, visionOS, iOS...) by calling YouTube's private **InnerTube** API (`/youtubei/v1/*`) with each app's identity. For each song it tries several "clients" in order until one returns a playable audio URL.

```text
get visitorData  ->  POST /youtubei/v1/player as client X  ->  playable?
     (anonymous id)        (with fake app identity)              | no -> next client
                                                                 | yes
         decipher signature / "n" param (web clients)  ->  add PoToken  ->  stream audio
```

## 2. Step 1 – anonymous session (visitorData)
- Fetches `https://www.youtube.com/sw.js_data` (fallback: watch page) and extracts `VISITOR_DATA` with regex `"(?:VISITOR_DATA|visitorData)"\s*:\s*"([^"]+)"`.
- Sent as `context.client.visitorData` and header `X-Goog-Visitor-Id`. Many clients return `UNPLAYABLE` without it.
- Consent cookie `SOCS=CAI` is sent when loading watch pages.

## 3. Step 2 – the player request
Endpoints:
- `https://music.youtube.com/youtubei/v1/player?prettyPrint=false` (music clients)
- `https://www.youtube.com/youtubei/v1/player`, `https://m.youtube.com/youtubei/v1/...`

Headers:
```
Content-Type: application/json
X-Goog-Api-Format-Version: 1
X-YouTube-Client-Name: <clientId>
X-YouTube-Client-Version: <clientVersion>
Origin / X-Origin: https://music.youtube.com   (or www)
Referer: https://music.youtube.com/
User-Agent: <client UA>
X-Goog-Visitor-Id: <visitorData>
```
Body:
```json
{
  "context": { "client": {
      "clientName": "ANDROID_VR", "clientVersion": "1.61.48",
      "osName": "Android", "osVersion": "12", "deviceMake": "Oculus",
      "deviceModel": "Quest 3", "androidSdkVersion": "32",
      "userAgent": "...", "hl": "en", "gl": "US", "visitorData": "..." } },
  "videoId": "XXXXXXXXXXX",
  "playbackContext": { "contentPlaybackContext": { "signatureTimestamp": 20000 } },
  "serviceIntegrityDimensions": { "poToken": "..." },
  "contentCheckOk": true, "racyCheckOk": true
}
```
Embedded clients add `thirdParty.embedUrl` (`https://www.reddit.com/` or `https://www.youtube.com/embed/<id>`).

## 4. All client identities ("secrets" #1)
| Const | clientName | version | id | login | sigTs | sabr | User-Agent |
|---|---|---|---|---|---|---|---|
| WEB_REMIX | WEB_REMIX | 1.20260707.12.00 | 67 | true | true |  | `USER_AGENT_WEB` |
| WEB_CREATOR | WEB_CREATOR | 1.20260708.06.00 | 62 | true/req | true |  | `USER_AGENT_WEB` |
| TVHTML5 | TVHTML5 | 7.20260707.07.00 | 7 | true | true |  | `Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)` |
| VISIONOS | VISIONOS | 1.02 | 101 | false | false |  | `Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15` |
| VISIONOS_0_1 | VISIONOS | 0.1 | 101 | false | false |  | `Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15` |
| ANDROID_VR_1_65_10 | ANDROID_VR | 1.65.10 | 28 | false | false |  | `com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip` |
| ANDROID_VR_NO_AUTH | ANDROID_VR | 1.61.48 | 28 | false | false |  | `com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Oculus Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)` |
| ANDROID_VR_1_61_48 | ANDROID_VR | 1.61.48 | 28 | false | false |  | `com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12; en_US; Quest 3; Build/SQ3A.220605.009.A1; Cronet/132.0.6808.3)` |
| ANDROID_VR_1_43_32 | ANDROID_VR | 1.43.32 | 28 | false | false |  | `com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12; en_US; Quest 3; Build/SQ3A.220605.009.A1; Cronet/107.0.5284.2)` |
| TVHTML5_SIMPLY | TVHTML5_SIMPLY | 1.0 | 75 |  | true |  | `TVHTML5.userAgent` |
| TVHTML5_SIMPLY_EMBEDDED_PLAYER | TVHTML5_SIMPLY_EMBEDDED_PLAYER | 2.0 | 85 |  | true |  | `TVHTML5.userAgent` |
| WEB | WEB | 2.20260708.00.00 | 1 | true | true |  | `USER_AGENT_WEB` |
| MWEB | MWEB | 2.20260708.05.00 | 2 | true | true |  | `Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1,gzip(gfe)` |
| WEB_EMBEDDED_PLAYER | WEB_EMBEDDED_PLAYER | 2.20260708.00.00 | 56 | true | true |  | `USER_AGENT_WEB` |
| IOS | IOS | 21.26.4 | 5 |  |  |  | `com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)` |
| WEB_KIDS | WEB_KIDS | 2.20260205.00.00 | 76 |  | true |  | `USER_AGENT_WEB` |
| ANDROID_MUSIC | ANDROID_MUSIC | 5.34.51 | 21 |  |  |  | `com.google.android.apps.youtube.music/5.34.51 (Linux; U; Android 11) gzip` |
| ANDROID_CREATOR | ANDROID_CREATOR | 25.03.101 | 14 | true/req | true |  | `com.google.android.apps.youtube.creator/25.03.101 (Linux; U; Android 15; en_US; Pixel 9 Pro Fold; Build/AP3A.241005.015.A2; Cronet/132.0.6779.0)` |
| ANDROID | ANDROID | 21.26.364 | 3 | false | false |  | `com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip` |
| TVHTML5_DOWNGRADED | TVHTML5 | 5.20260707 | 7 | true | true |  | `Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version` |
| IOS_MUSIC | IOS_MUSIC | 7.27.0 | 26 |  |  |  | `com.google.ios.youtubemusic/7.27.0 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)` |
| ANDROID_KIDS | ANDROID_KIDS | 7.36.1 | 18 |  |  |  | `com.google.android.apps.youtube.kids/7.36.1 (Linux; U; Android 11) gzip` |
| ANDROID_PRODUCER | ANDROID_PRODUCER | 0.111.1 | 91 |  |  |  | `com.google.android.apps.youtube.producer/0.111.1 (Linux; U; Android 11) gzip` |
| IOS_PRODUCER | IOS_PRODUCER | 0.10 | 92 |  |  |  | `com.google.ios.youtubeproducer/0.10 (iPhone16,2; U; CPU iOS 18_6_2 like Mac OS X;)` |
| MEDIA_CONNECT_FRONTEND | MEDIA_CONNECT_FRONTEND | 0.1 | 95 |  |  |  | `Mozilla/5.0` |

`USER_AGENT_WEB` = `Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0`

Extra device fields used, e.g. visionOS 1.02: `osName=visionOS, osVersion=26.5.23O471, deviceMake=Apple, deviceModel=RealityDevice17,1`.

### Which ones are used automatically (signed out)
Ordered by priority from `PlaybackClientCatalog.kt` (automatic only):
| Priority | Client | Status |
|---|---|---|
| 78 | VISIONOS_SABR | unreleased |
| 75 | TVHTML5 | stable |
| 70 | WEB_REMIX | stable |
| 60 | ANDROID_KIDS | experimental |
| 55 | WEB_CREATOR (login only), WEB_KIDS | |
| 52 | WEB_REMIX_SABR | experimental |
| 44 | WEB_SABR | experimental |
| 42 | TVHTML5_SIMPLY | experimental |
| 36 | TVHTML5_SIMPLY_SABR | experimental |

Plus a special path: **VISIONOS_0_1 with visitorData** is tried first for normal audio (code notes say it's the fastest for normal + non-age-gated explicit tracks). Android VR/iOS/Android variants are "probe-only" fallbacks. Code comments: signed-out clients often fail on explicit and made-for-kids songs.

A `ClientHealthTracker` remembers which clients succeed/fail per network and account and reorders them.

## 5. Step 3 – signature & "n" deciphering (web/TV clients)
- Web/TV responses give `signatureCipher` and throttled `n` parameters that need YouTube's `base.js`.
- `signatureTimestamp` (sts) is read from `https://www.youtube.com/s/player/<hash>/player_ias.vflset/en_GB/base.js`.
- Instead of running the JS, Metrolist downloads pre-extracted transform configs from its own repo:
  `https://github.com/MetrolistGroup/faraday/releases/download/{playerTag}/{playerHash}.json`
  and refreshes them when the CDN rejects a URL (HTTP 403).
- Android VR / visionOS clients usually return direct URLs → no deciphering.

## 6. Step 4 – PoToken (proof-of-origin, BotGuard)
Needed by web clients (and SABR). Flow in `PageBoundPoTokenMinter.kt` / `BotGuardPoTokenMinter.kt`:
1. GET `https://www.youtube.com/watch?v=<id>&app=desktop` → parse attestation challenge + interpreter URL.
2. Download the BotGuard interpreter JS, run it in a WebView / JS runtime (`runBotGuard`).
3. POST `https://www.youtube.com/api/jnn/v1/GenerateIT`
   - `Content-Type: application/json+protobuf`
   - `x-goog-api-key: AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw`
   - `x-user-agent: grpc-web-javascript/0.1`
   - body: `["O43z0dpjhgX20SCx4KAo", <botguardResponse>]`
4. Use the integrity token to mint a PoToken bound to **videoId** (for streaming / GVS, `&pot=`) or **visitorData** (for the player request). Tokens are cached and expire with a 600 s margin.

## 7. Step 5 – streaming
- **Direct**: pick best audio format (opus/webm or m4a), apply deciphered `sig` + `n` + `pot`, play with Range requests, same User-Agent as the client.
- **SABR** (newer YouTube protocol): `innertubex/sabr/*` implements UMP/protobuf streaming using `serverAbrStreamingUrl` + `videoPlaybackUstreamerConfig`.
- **HLS** fallback for some iOS/visionOS responses.
- Expired URLs are renewed without a token (`TokenlessStreamRenewal.kt`).
- Playback stats pings go to `s.youtube.com/api/stats/playback` and `/watchtime`.

## 8. All hard-coded keys found ("secrets" #2)
These are **public keys embedded in YouTube's own web/app code**, not private credentials:
| Value | Used for |
|---|---|
| `AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw` | BotGuard `GenerateIT` (PoToken) |
| `O43z0dpjhgX20SCx4KAo` | BotGuard request key |
| `AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30` | `get_transcript` (lyrics/captions) |
| `SOCS=CAI` | consent cookie |

Real private secrets (Last.fm `LASTFM_API_KEY` / `LASTFM_SECRET`) are **not in the repo**; they're injected at build time from Gradle properties (`lastFmKey`, `lastFmSecret`). No InnerTube API key is needed for `/player` anymore.

## 9. Key files
- `innertubex/src/commonMain/.../models/YouTubeClient.kt` – client identities
- `innertubex/.../InnerTube.kt` – requests, headers, visitorData
- `innertubex/.../extraction/strategy/PlaybackClientCatalog.kt` – order and capabilities
- `innertubex/.../cipher/*` – signature/n + remote configs
- `innertubex/.../sabr/*` – SABR streaming
- `Metrolist/shared/.../playback/DefaultStreamResolver.kt` – overall resolver
- `Metrolist/shared/.../playback/PageBoundPoTokenMinter.kt` – PoToken

> Note: this goes against YouTube's Terms of Service, and client versions break often. Check the repos for current values.
