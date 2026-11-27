# Sonora → Trosic: The Complete Deezer Client Playbook

> **Reference, not a work list.** Written against an older tree. Most of the bug map in Part 2
> (B1–B26, T1–T9, P1–P18) and most of the S1–S16 skills describe work that has since landed. See
> [`README.md`](./README.md) for the verified current status before following the port order in
> Part 5. Part 4 — what **not** to copy — is still worth reading as written.


**Purpose:** everything in [sonorahq/sonora](https://github.com/sonorahq/sonora) that can fix Trosic's audited problems — every secret, handshake, endpoint constant and behavioral rule — with ready-to-port **native Kotlin** implementations.

**Sources:**
- Sonora @ commit `acb5952` (GPL-3.0-or-later), a Rust desktop client. Its Deezer integration lives in `crates/music/src/deezer/` (7 files, ~3,300 lines) plus the playback engine in `crates/music/src/{stream,engine,ranged,vault}.rs`, the sign-in window in `crates/webview/`, and session orchestration in `crates/state/`.
- Trosic audit of `5f07965` (see `trosic-audit.md` — bugs B1–B26, toggles T1–T9, pages P1–P18).

**Legal note.** Both projects state the same position: they are clients for *your own* account, not piracy tools. Sonora's README: *"We will not implement any functions that can be used to export decrypted streams, DRM licenses, content keys, or to convert protected streams into media files"* — everything below is playback interop for a signed-in, paying account, same as Trosic already does. All constants quoted here are publicly visible in GPL repositories (Trosic itself already ships the same master secret in `DeezerCrypto.kt:35`). Deezer's ToS still apply to your account; automated clients are not endorsed by Deezer.

---

## Part 1 — The secrets and handshake data (complete reference)

### 1.1 Endpoint table

| What | Value | Sonora ref |
|---|---|---|
| Web gateway | `https://www.deezer.com/ajax/gw-light.php` | client.rs:27 |
| Public REST API | `https://api.deezer.com` | client.rs:28 |
| Media URL broker | `https://media.deezer.com/v1/get_url` | client.rs:29 |
| ARL → JWT exchange | `https://auth.deezer.com/login/arl?jo=p&rto=c&i=c` | client.rs:33 |
| GraphQL (pipe) | `https://pipe.deezer.com/api` | client.rs:37 |
| Playlist picture upload | `https://upload.deezer.com/v2/playlist/picture` | client.rs:35 |
| Cover art CDN | `https://cdn-images.dzcdn.net/images/{kind}/{md5hash}/{size}x{size}-000000-80-0-0.jpg` (kinds: `cover`, `artist`, `user`) | wire.rs:109–117 |
| Web player page (secret source) | `https://www.deezer.com/en/channels/explore/` | decrypt.rs:21 |
| Sign-in page (WebView) | `https://www.deezer.com/login` | deezer/mod.rs:31 |
| Cookie domain / landing | `deezer.com` / `www.deezer.com` | deezer/mod.rs:33–35 |

> **Trosic drift #1:** Trosic's dead download path fetches covers from `http://e-cdn-images.deezer.com/...` (`DownloadService.java:510,613`) — wrong host and cleartext. The correct host is `cdn-images.dzcdn.net`, HTTPS, URL *constructed from the md5 hash* (§1.8), which needs no network call at all.

### 1.2 The sign-in handshake, step by step

This is the exact sequence Sonora runs in `DeezerClient::connect` (client.rs:250–267). Trosic's `DeezerApi.authorize()` does a variant of this but with the concurrency bugs (B8/B9). The sequence:

```
1. Start with: Cookie: arl=<the user's ARL cookie>
2. GET  gw-light.php?method=deezer.ping&input=3&api_version=1.0&api_token=
        (with the arl cookie)
   ← answers { "results": { "SESSION": "<sid>" } }  (+ Set-Cookie headers)
   → store sid. From now on EVERY gateway call carries: Cookie: arl=…; sid=…; <jar>
   Why: the checkForm api_token is BOUND to the sid. Without a matching pair the
   gateway refuses authenticated calls with a CSRF error. (client.rs:308–334)
3. POST gw-light.php?method=deezer.getUserData&input=3&api_version=1.0&api_token=
        (empty JSON body, text/plain;charset=UTF-8, carries arl+sid cookies)
   ← results.USER                  → profile (USER_ID; a REFUSED ARL answers USER_ID = 0!)
       results.USER.OPTIONS.license_token → the token get_url needs
       results.checkForm             → the api_token for every later gateway call
       results.USER.OPTIONS.web_lossless / mobile_lossless → plan ceiling (§1.4)
       results.USER.MULTI_ACCOUNT.ENABLED  → family plan?
   → an empty USER_ID here is how you DETECT a dead ARL (client.rs:257–259)
4. Optionally: deezer.getChildAccounts → user.loginMulti → deezer.userAutolog
   → refresh (family profile switch, §1.6)
5. Once per process: fetch + validate the master stream secret (§1.3)
```

**Query-string shape of every gateway call** (client.rs:560–598):

```
POST https://www.deezer.com/ajax/gw-light.php
       ?method=<METHOD>&input=3&api_version=1.0&api_token=<checkForm>&cid=<nanos>
Cookie: arl=<arl>; sid=<sid>; <every other Set-Cookie the gateway ever sent, replayed>
Content-Type: text/plain;charset=UTF-8
<JSON body>

- cid: a per-request nonce (Sonora uses sub-second nanos of the clock).
- The gateway answers HTTP 200 to almost EVERYTHING — including failures.
  Success/failure is decided by the JSON "error" field, not the status code.
- ALWAYS parse Set-Cookie from the answer and adopt it (§1.5).
```

**The `gw()` retry rule** (client.rs:542–554) — the cure for expired tokens:
> One attempt with the current token; on ANY error, `refresh()` (a fresh getUserData) and retry **once** with the new token. Return the *first* error if the retry also fails. This is "how an expired checkForm shows up" and it is the single most portable idea in the whole file.

**Detecting a dead ARL (Trosic bug B3):** after `getUserData`, `USER_ID == "0"` (empty profile) ⇒ the ARL is refused — show "sign in to deezer.com again" (client.rs:257–259, wire.rs:84–85). Sonora distinguishes *offline* (network-classified errors, `trouble.rs:63–66` matches "connection refused/reset", "dns error", "timed out", "os error 101/110/113", 429/503 phrasing…) from *bad credentials*; offline keeps the stored session and retries with backoff 3/5/10/30 s, bad ARL drops to the sign-in screen with a toast (state/session.rs:543–583, 590–649).

### 1.3 The stream secrets

**(a) The master secret.** Deezer's per-track Blowfish key = `md5hex(trackId)[i] XOR md5hex(trackId)[i+16] XOR secret[i]` for i in 0..16. The 16-byte `secret` is embedded in the official web player's JS bundle. Sonora **extracts it at runtime instead of hardcoding**, and validates it, so a secret rotation never kills playback (decrypt.rs:135–248):

```rust
// 1. GET https://www.deezer.com/en/channels/explore/
// 2. find the app-web script bundle url: scan for "app-web", walk back to the
//    nearest "https://", take up to the closing '"', must end in ".js"
// 3. GET the bundle and find TWO url-encoded hex arrays:
//      first half:  starts "0x61%2C" and ends "0x67"   (a…g)
//      second half: starts "0x31%2C" and ends "0x34"   (1…4)
//    each parsed as 8 bytes, REVERSED
// 4. interleave: secret[i*2]=first[i]; secret[i*2+1]=second[i]
// 5. validate: md5(secret) must equal
const SECRET_MD5: &str = "7ebf40da848f4a0fb3cc56ddbe6c2d09";
// 6. on ANY failure, fall back to the last known-good value:
pub(crate) const FALLBACK: [u8; 16] = *b"g4el58wc0zvf9na1";
```

**Trosic already ships the same value hardcoded** (`DeezerCrypto.kt:35: SECRET = "g4el58wc0zvf9na1"`). What it lacks: runtime extraction + MD5 pin + graceful fallback (Skill S6). Both values agree, which cross-validates the extraction.

**(b) Per-track key derivation** (decrypt.rs:35–46 — identical math to Trosic's `trackKey`, but see §2 for *which id goes in*):

```kotlin
fun trackKey(trackId: String, secret: ByteArray): ByteArray {
    val hex = MessageDigest.getInstance("MD5").digest(trackId.toByteArray())
        .joinToString("") { "%02x".format(it) }          // 32 lowercase hex chars
    return ByteArray(16) { i ->
        (hex[i].code xor hex[i + 16].code xor secret[i].code).toByte()
    }
}
```

**(c) The `BF_CBC_STRIPE` cipher** (decrypt.rs:1–73) — how the CDN bytes are protected:
- File is cut into **2048-byte blocks**; **every 3rd block (index 0, 3, 6, …) is Blowfish-CBC encrypted**, the rest plaintext.
- The CBC chain **restarts from a fixed IV at every encrypted block**: `IV = 00 01 02 03 04 05 06 07`.
- A partial final block is never encrypted.
- Key the Blowfish cipher **once per track** and reuse the key schedule per block (Sonora's `Cipher`; Trosic's `DeezerCrypto` already does the equivalent).
- For range downloads, the decryptor must know its **block offset**: `Striped::at(key, start)` sets `blocks = start / 2048`, requires `start % 2048 == 0` (decrypt.rs:97–107). Trosic's `ChunkedDecryptingStream` already implements the same arithmetic (verified in the audit: no off-by-one) — keep it, but make sure every range request is 2048-aligned.

### 1.4 Media resolution: `get_url`, the format ladder, plans, uploads

The **modern, working** path (Sonora uses *only* this; Trosic falls back to a dead legacy URL scheme when `license_token` is missing — audit finding 9/Deezer.java:403):

```
POST https://media.deezer.com/v1/get_url
{
  "license_token": "<from getUserData USER.OPTIONS.license_token>",
  "media": [ { "type": "FULL",
               "formats": [ { "cipher": "BF_CBC_STRIPE", "format": "<F>" } ] } ],
  "track_tokens": [ "<TRACK_TOKEN from song.getData>" ]
}
← { "data": [ { "media": [ { "sources": [ { "url": "https://……", … } ] } ] } ] }
- an "errors" array on data[0] ⇒ THIS format is not licensed ⇒ try the next one down
```

| Rule | Detail | Sonora ref |
|---|---|---|
| Format ladder | `["FLAC_24", "FLAC", "MP3_320", "MP3_128"]`, best first; request the chosen level **and everything below it**; first `get_url` answer without `errors` wins | client.rs:52, 966–995, 1776–1784 |
| Plan ceiling | from `USER.OPTIONS`: `web_lossless`/`mobile_lossless` → index 0; else `web_hq`/`mobile_hq` → index 2; else index 3. **A flag that is absent counts as covered** (don't punish quiet accounts). Deezer has no hi-res flag — lossless plans get `FLAC_24` too | client.rs:1746–1763 |
| Final format = `FORMATS[max(requested, plan)]` | never ask above the plan | client.rs:431–435 |
| User uploads | track ids that are **zero or negative** ⇒ request only `format: "MP3_MISC"` | client.rs:85, 962–964, wire.rs:26–27 |
| **Region-locked tracks (FALLBACK)** | `song.getData` may answer with a `FALLBACK` record = *another release of the same recording*. **The FALLBACK record replaces the answer entirely**: its `SNG_ID` (the "effective id") is what the key is derived from, its `TRACK_TOKEN` is what get_url gets. This is exactly Trosic's bug B1 | client.rs:934–946, `playable()` 1766–1773 |
| URL expiry mid-download | signed CDN urls expire: classify HTTP **403/410 = expired → re-run get_url (≤3 times)**, **408/429/5xx = transient → backoff 500 ms→8 s inside a 45 s window**, other 4xx = final. Renewal re-checks Deezer still serves the **same effective id** (`media_url`, client.rs:1001–1016) — bytes and key of a different recording must never be spliced | ranged.rs:40–52, 735–747; playback.rs:140–147 |
| Media HTTP client | `connectTimeout 5 s`, **`readTimeout 8 s`** — "gives up on a stalled request sooner than an api client would, so a download asks again while its reader still waits". Kills Trosic's infinite-buffering bug B4 | ranged.rs:44–48, 764–776 |
| Loudness | the track record's **`GAIN` field is the track's integrated loudness in LUFS** (within ~1 dB of Apple's measurement), not a gain factor. Sanity-filter to (−70, 0). Normalize to **−14 LUFS**, never boost above peak headroom (§ Skill S14) | client.rs:953–959; engine.rs:1448–1460 |
| Track duration | `DURATION` seconds — "the one field every listing answers" | wire.rs:224–257 |

### 1.5 Cookie lifecycle rules (the part Trosic gets subtly wrong)

`adopt_cookies` (client.rs:604–661) — after **every** gateway answer:

1. Parse **all** `Set-Cookie` headers (not just the first 64 — Trosic's `Http.kt:175` caps the scan at 64 headers and can drop a late `Set-Cookie`, exactly where ARL rotation lands).
2. A cookie is *expired* if value is empty or `"deleted"`, or any attribute is `Max-Age=0` or negative ⇒ **remove** it from the jar.
3. `arl` → validate like a fresh ARL (hex, ≥32 chars) before adopting; a deleted-arl cookie must be ignored.
4. `sid` → replace the session's sid (unless expired).
5. anything else → into the jar; replay the whole jar (`arl; sid; jar…`) as one `Cookie` header on every later call — "the way a browser would".
6. **ARL rotation**: if the gateway hands out a *new* arl and it differs from the session's, persist it to disk (if the stored one matches the one just replaced) — Trosic has this (`onArlRotated`, MainActivity.kt:162–164) but its 64-header cap may never see the header.

### 1.6 Family profiles (Sonora supports them; Trosic doesn't)

Full handshake (client.rs:366–451, wire.rs:96–104):

```
deezer.getUserData → MULTI_ACCOUNT.ENABLED == true?
  → deezer.getChildAccounts            → list of profiles
       filter: EXTRA_FAMILY.IS_LOGGABLE_AS == true; name = BLOG_NAME
  → user.loginMulti { "account_id": <id> }     (the profile switch itself)
  → deezer.userAutolog {}                      (best-effort; failure just logged)
  → refresh()                                  (getUserData again, as the new profile)
  → VERIFY: USER_ID now equals the picked id, else fail loudly (client.rs:420–424)
  → remember_member(id): set cookie familyUserId=<id> in the jar — the gateway reads
    it when logging in from the arl, which would otherwise answer as the owner
```

Store the picked profile id **beside the ARL** on disk (`Credentials { arl, profile }`, auth.rs:14–22) so every future connect re-switches. Sign-in asks which profile when the list has >1 (deezer/mod.rs:57–73).

### 1.7 ARL → JWT (for auth.deezer.com hosts)

`POST https://auth.deezer.com/login/arl?jo=p&rto=c&i=c` with `Cookie: arl=…`, empty body, `Accept: application/json` → `{ "jwt": "…" }`. The JWT "lives a few minutes, so each use asks for a fresh one" (client.rs:453–476). Needed only for pipe/upload (playlist picture editing) — Trosic's dead `Login.kt` doesn't need to come back for this; the JWT path replaces the old client-id/password oauth entirely. **You still need no client id anywhere.**

### 1.8 Cover art without the network

From a track/album/artist record's picture hash (md5):

```
https://cdn-images.dzcdn.net/images/cover/{hash}/{W}x{H}-000000-80-0-0.jpg
```

- Validate the field is actually an md5 (32 hex, or `-`-joined parts for collages); if not, fall back to the record's `picture_big`/`cover_big` URL fields (wire.rs:122–138). "A link cannot stand in for a hash."
- Playlist trick: a playlist with no picture answers a **collage of four album hashes** and `PICTURE_TYPE` tells you the URL must be built under `/images/cover/…` not `/images/playlist/…` (wire.rs:364–367).
- Fallback cover for any playlist/smart tracklist/Flow: the first distinct track cover (`distinct_covers`, music/src/lib.rs:95–107).

This is the one-line fix for Trosic page P5 ("no artwork, ever") — the URL is *already* in the data Trosic fetches (`coverUrl`, `Detail.image`); it just never renders it.

### 1.9 Complete API inventory (everything Sonora calls)

**Gateway methods** (all `gw-light.php`, JSON body, §1.2 shape):

| Method | Body | Used for | client.rs |
|---|---|---|---|
| `deezer.ping` | – | mint `sid` | 311 |
| `deezer.getUserData` | `{}` | profile, checkForm, license_token, plan, family | 337 |
| `deezer.getChildAccounts` | `{}` | family profile list | 375 |
| `user.loginMulti` | `{ "account_id": id }` | switch family profile | 413 |
| `deezer.userAutolog` | `{}` | post-switch re-login (tolerate failure) | 417 |
| `deezer.pageProfile` | `{ user_id, tab: "albums"\|"artists"\|"playlists", nb: 2000 }` | **library incl. private items the public API hides** | 743 |
| `favorite_song.getList` | `{ user_id, start: 0, nb: 2000 }` | loved tracks | 1281 |
| `favorite_song.add` / `.remove` | `{ SNG_ID: id }` | heart / unheart | 1290 |
| `album.addFavorite` / `.deleteFavorite` | `{ ALB_ID: id }` | | 1418 |
| `artist.addFavorite` / `.deleteFavorite` | `{ ART_ID: id }` | | 1436 |
| `song.getData` | `{ SNG_ID: id }` | full record + TRACK_TOKEN; **FALLBACK swap** | 934 |
| `song.getListByAlbum` | `{ ALB_ID, NB: 1000 }` | disc/track numbers (public album omits them); 5 s timeout | 1447 |
| `album.getDiscography` | `{ art_id, discography_mode: "all", filter_role_id: [0], nb: 100, nb_songs: 1000, start }` | artist's whole catalogue, ranked by `RANK_SNG` | 1144, 1216 |
| `playlist.create` | `{ title, status: 0, description: "", songs: [] }` | → `PLAYLIST_ID` | 1318 |
| `playlist.update` | `{ playlist_id, title }` | rename | 1331 |
| `playlist.delete` | `{ playlist_id }` | | 1341 |
| `playlist.addSongs` / `playlist.deleteSongs` | `{ playlist_id, songs: [[track_id, 0]] }` | | 1388, 1398 |
| `deezer.pagePlaylist` | `{ playlist_id, start: 0, nb: 2000, lang, tab: 0, tags: true, header: true }` | playlists **incl. private** (gateway, not public API) | 1567 |
| `deezer.pageSmartTracklist` | `{ SMARTTRACKLIST_ID, start: 0, nb: 2000 }` | daily mixes etc. (`SONGS` + `DATA`) | 862 |
| `page.get` | `{ PAGE: "home"\|"channels/explore"\|…, VERSION: "2.5", SUPPORT, LANG }` | home feed, channels (§1.9b) | 823 |
| `radio.getUserRadio` | `{ user_id, config_id }` | **Flow** — call it **4× concurrently**, dedupe by id, fail only if *every* round fails | 890 |
| `song.getSearchTrackMix` | `{ SNG_ID, start: 0, nb: 25 }` | track radio (failure ⇒ empty list, not error) | 1616 |

**Public REST paths** (paced — see Skill S4): `/artist/{id}`, `/artist/{id}/top?limit=20|100`, `/artist/{id}/albums?limit=1000`, `/artist/{id}/related?limit=10`, `/artist/{id}/radio?limit=50`, `/album/{id}`, `/album/{id}/tracks?index&limit=1000`, `/search?q=&limit=50`, `/search/{album,artist,playlist}?q=&limit=30`.

**(b) `page.get` SUPPORT negotiation** (client.rs:110–132, 823–838) — the fix for Trosic's mock home page (P1):
```json
{ "PAGE": "home", "VERSION": "2.5", "LANG": "en",
  "SUPPORT": {
    "grid": ["album","artist","channel","flow","playlist","smarttracklist","track"],
    "grid-preview-one": [ …same 7… ], "grid-preview-two": […], "horizontal-grid": […],
    "item-highlight": […], "large-card": […], "long-card-horizontal-grid": […],
    "slideshow": […], "small-horizontal-grid": […],
    "horizontal-list": ["track"], "list": ["track"],
    "filterable-grid": ["flow"] } }
```
You tell Deezer which card kinds you can draw, per layout; it answers only with those. Sections arrive as `data[].sections[]` with typed items (`album`/`artist`/`channel`/`flow`/`playlist`/`smarttracklist`/`track`); a section without a title takes the page title; a *channel* card's id is its `target` path (`channels/metal`) which is itself a `page.get` page. This is how Sonora renders the real home shelf-for-shelf with zero mock data.

**Track record field map** (wire.rs:225–271): `SNG_ID` (string-or-number; keep the sign — negative ⇒ upload), `SNG_TITLE` + `VERSION` (append unless already contained), `SNG_CONTRIBUTORS.mainartist` for artists (fall back `ART_NAME`+`ART_ID`), `ALB_TITLE`/`ALB_ID`/album cover hash, `DURATION`, `ADDED_AT` (unix or `YYYY-MM-DD[ HH:MM:SS]`), `RANK`/`RANK_SNG` → popularity = `(rank/10_000).min(100)`, `EXPLICIT_LYRICS`, `DISK_NUMBER` (default 1), `TRACK_NUMBER`, `readable` (absent ⇒ true), `TRACK_TOKEN`.

### 1.10 Deep links (`deezer/links.rs`, 36 lines — port verbatim)

Accepted, all resolving to a kind + numeric id:

| Input | Interpretation |
|---|---|
| `https://www.deezer.com/track/123`, `/album/`, `/artist/`, `/playlist/` | canonical (a language segment before the kind is skipped) |
| `deezer://www.deezer.com/track/123` | the shape deezer.com hands the official app |
| `deezer://track/123` | kind in the host position |
| `link.deezer.com/…`, `deezer.page.link/…`, `dzr.page.link/…` (any scheme) | **short links → resolve first** (HEAD/GET follows redirects to the canonical URL, then parse that) |

Parse rule: find the segment that is exactly `track|album|artist|playlist`; the next segment must be all digits; done. Sonora declares `reach() = "www.deezer.com"` — the domain used to distinguish "network down" from "Deezer down". Trosic's manifest already has the intent filters for all of these (P6) — it only lacks the 30 lines of code behind them.

### 1.11 Data that pairs with the stream (vault facts)

When caching a track, store beside the bytes: `{"effective_id": "…", "duration_s": n, "lufs": f}` (playback.rs:78–82). The key is *derived again* from `effective_id` on recall — **never store the key itself**. Cache entries are keyed by **(track id, served format)** so "a copy a smaller plan was served is not replayed once the plan covers more" (playback.rs:95–99).

---

## Part 2 — Sonora technique → Trosic bug fix map

| Trosic bug | Root cause (from trosic-audit.md) | Sonora's answer | Skill |
|---|---|---|---|
| **B1** white-noise fallback playback | `streamTrackId = track.id` while tokens come from `playbackDetailsFallback` | `song.getData` swaps in the FALLBACK record wholesale; key derived from **effective_id**; renewal re-checks effective_id consistency | S2 |
| **B2** Auto/Wear cold start can't resolve | `DeezerStreaming.attach(api)` only in MainActivity | ONE client instance cloned into both api and playback factory — the service *always* has the session | S1 |
| **B3** ARL expiry halts queue, no recovery | no player error listener, no re-auth | `gw()` token-refresh retry; `USER_ID==0` dead-ARL detection; offline-vs-credentials error classification; failure ladder: 1 s cooldown → skip → stop after 3 with toast; reconnect-then-rebind-resume | S3, S11 |
| **B4** no read timeout, infinite buffering | `Deezer.POST` has no `setReadTimeout` | media client 5 s/8 s timeouts; 20 s bounded reads in the spool | S4 |
| **B5** controller connect failure = spinner forever | swallowed `future.get()` | surface typed failures; offline probe of `reach()` host with backoff 3/5/10/30 s | S11 |
| **B8** auth single-flight leaks cancellation; CSRF retry bypasses it | `authorize()` deferred owned by first caller; `callGwApi` calls `rawAuthorize()` raw | single `Mutex`-guarded session; `gw()` retries through `refresh()`; no second handshake anywhere — even downloads adopt the shared session (no `deezer.authorize()` in the download process) | S1, S3 |
| **B9** unsynchronized session state | `arl/token/sid/jar` plain `var`s iterated while written | one `RwLock<Session>`; cookies read and written under the lock; `OnceLock` for the immutable secret | S1 |
| **B10/B11/B12** stale responses, swallowed cancellation, `back()` → SignedOut | no generation guards, `catch(Exception)` | (Trosic-side fix; Sonora's analogue: engine epochs — `epoch += 1` invalidates stale loads; stale completions dropped) | S11 note |
| **B15/B16** non-atomic settings/queue writes | bare `writeText` | temp file → `fsync` → rename; 0600 perms; "a crash leaves either the old sign-in or the new one, never half of either" | S12 |
| **B17** shuffle not persisted | no `onShuffleModeChanged` | (Trosic-side fix; trivial) | — |
| **B19–B24** download-service races/latent crashes | `:TrosicDownloadService` never started; broken locking | Sonora has no download service — it *streams into a sealed cache* (vault). Either fix the service or replace the concept with S15 | S15 |
| **B26** legacy tag/URL path bugs | dead chains in `Deezer.java` | Sonora has no legacy path at all: get_url only; no tag writing | delete the dead code |
| **P1/P2** mock Home/Library | static catalog | `page.get` SUPPORT negotiation renders the real feed; `deezer.pageProfile` renders the real library (incl. private playlists) | S16 |
| **P3** fake download toast | nothing starts `DownloadService` | the vault's `keep()` tee: cache while streaming, sealed at rest | S15 |
| **P5** no artwork rendered | `designArt()` colored tiles | cover URLs constructed from md5 hashes (§1.8) — no fetch needed | S9 |
| **P6** deep links dropped | no `onNewIntent` | 36-line link parser + intent wiring | S8 |
| **P8** "Top charts · Malawi" hardcoded | fake locale | `page.get` channels/explore is the real explore page; `LANG` param exists | S16 |
| **P13** queue stale / no reorder | non-observable reads | (Trosic-side; media3 APIs) | — |
| **T1–T3** fake toggles, wrong quality display | prototype SharedPreferences | Sonora's quality = enum → format ladder + plan ceiling; persist **one** setting, display the real one; per-network split is a Trosic decision to make honestly | S13 |
| **T9** dark flash on cold start | theme default DARK until load | (Trosic-side; read settings synchronously or default-system) | — |
| **A** every open/seek re-negotiates | no URL cache | cache `Opened{url,key,effective_id,format}` per track; renew on 403/410 | S5 |
| **quotas** | public API bursts | global 110 ms pacing slot + refusal holds everyone + 3 retries doubling 1 s; busy codes 4 & 700 | S4 |
| **lyrics** | 4 providers, sequential-ish | 11 providers asked in parallel, trust priors, hard wrong-song rejection, truncation demotion, fingerprint dedupe, answered-cache, word-level karaoke | S14 |
| **gapless/loudness** | none | engine joins on the sample; gain = `10^((−14−LUFS)/20)` clamped by peak headroom; GAIN field is LUFS | S14 |
| **offline** | none | sealed vault: ChaCha20-Poly1305, HMAC filenames, keychain master key, LRU by play time | S15 |

---

## Part 3 — Skills: the Kotlin playbook

Each skill = what Sonora does → the exact Kotlin shape to port into Trosic. Code is written against Trosic's existing classes (`DeezerApi`, `DeezerStreaming`, `DeezerDataSource`, `Track`, `SettingsStore`) so it can be adapted with minimal renaming.

### Skill S1 — One session to rule them all (fixes B2, B8, B9)

Sonora's rule: **one `DeezerClient` (Arc'd) is cloned into `api` AND `playback`; all mutable session state sits in one `RwLock<Session>`; every response's Set-Cookie is adopted back into that same session.** Two independent handshakes are the forbidden pattern — Sonora never even lets its (dead-free) design allow one.

```kotlin
// DeezerSession.kt — the single source of truth
@ThreadSafe
class DeezerSession(http: OkHttpClient) {
    data class State(
        var arl: String, var sid: String = "",
        val jar: MutableMap<String, String> = TreeMap(),
        var apiToken: String = "",          // checkForm
        var licenseToken: String = "",
        var planIndex: Int = 0,             // 0=all formats … 3=MP3_128 only
        var family: Boolean = false,
        var userId: String = "",
    )
    private val state = State(arl = "")
    private val lock = Any()                // guards `state`
    val secret: Array<Byte> by lazy { StreamSecret.fetch(http) }  // OnceLock-equivalent

    fun snapshot(): String = synchronized(lock) { cookiesHeader() }   // read path
    fun adopt(headers: Headers) = synchronized(lock) { /* §1.5 rules */ }
    fun refresh(): Boolean = synchronized(lock) { /* getUserData, §1.2 */ }
    // …
}

// One process-wide instance, installed everywhere ONCE:
object DeezerKernel {
    lateinit var session: DeezerSession
    lateinit var api: DeezerApi            // uses session
    fun install(filesDir: File, http: OkHttpClient) {
        session = DeezerSession(http)
        api = DeezerApi(session)
        DeezerStreaming.attach(DeezerUrlResolver(session))  // PlaybackService path
    }
}
// MainActivity.onCreate → DeezerKernel.install(...)
// PlaybackService.onCreate → if (!DeezerKernel.isInstalled) DeezerKernel.install(...)
//   ← this one line fixes B2: the service can now resolve streams it was
//     handed by Auto/Wear/notification before any activity existed.
```

Rules to keep: (1) the master secret is immutable after connect (`val`/`lazy`), (2) `cookiesHeader()` reads the jar **inside** the lock — never iterate outside, (3) the download side (if kept at all) borrows the session, never calls `authorize()` itself (kills the latent session-poisoning of audit B21).

### Skill S2 — Fallback-correct stream resolution (fixes B1 — the white-noise bug)

Sonora's `track_data()` (client.rs:934–946) **replaces the whole record with FALLBACK** when Deezer substitutes a release; `playable()` then takes effective id + token from the *same* record, and `track_key` is derived from the **effective id** (client.rs:980, playback.rs:106). Port:

```kotlin
// In Track (core/deezer/Models.kt) — the correct helper ALREADY EXISTS and is dead:
//   Track.deezerStreamUri(quality)  (Models.kt:244-258)
// Fix = delete the inline re-implementation and use it:

// ui/PlayerState.kt
fun mediaItemFor(track: Track, quality: Int = StreamQuality.value): MediaItem? {
    val uri = track.deezerStreamUri(quality) ?: return null   // ← correct effective-id math
    return MediaItem.Builder()
        .setMediaId(track.id ?: return null)
        .setUri(uri.toUriString())
        .setMediaMetadata(/* title/artist/album/artworkUri as today */)
        .build()
}
// playback/PlaybackService.kt: same replacement at lines ~363-373.
// Add a regression test (both repos agree on the rule):
//   record with FALLBACK ⇒ uri.streamTrackId == fallback.SNG_ID, token == fallback.TRACK_TOKEN
//   no FALLBACK ⇒ uri.streamTrackId == SNG_ID
```

And when a mid-download renewal happens, mirror Sonora's consistency check (client.rs:1008–1011): re-fetch `song.getData`, and **if the effective id changed, abort the download** — the new bytes need a different key; splicing them is silent corruption.

### Skill S3 — Gateway call wrapper: one retry through a token refresh (fixes B3, B8)

```kotlin
suspend fun gw(method: String, body: JSONObject): JSONObject {
    val first = runCatching { gwRaw(method, session.currentToken(), body) }
    if (first.isSuccess) return first.getOrThrow()
    // One refresh + one retry — "how an expired checkForm shows up"
    val refreshed = runCatching { session.refresh() }      // getUserData
    if (refreshed.getOrDefault(false)) {
        runCatching { return gwRaw(method, session.currentToken(), body) }
    }
    throw first.exceptionOrNull() ?: IllegalStateException("gw failed")
}

private suspend fun gwRaw(method: String, token: String, body: JSONObject): JSONObject {
    val cid = System.nanoTime()                             // per-request nonce
    val url = "$GATEWAY?method=${enc(method)}&input=3&api_version=1.0&api_token=${enc(token)}&cid=$cid"
    val req = Request.Builder().url(url)
        .header("Cookie", session.snapshot())               // arl; sid; jar — under lock
        .header("Content-Type", "text/plain;charset=UTF-8")
        .post(body.toString().toRequestBody(TEXT_PLAIN)).build()
    http.newCall(req).execute().use { resp ->
        session.adopt(resp.headers)                          // §1.5 — ALWAYS
        val text = resp.body.string()                        // timeouts set on the client (S4)
        val json = JSONObject(text)
        json.optJSONObject("error")?.let { e ->
            if (e.length() > 0) throw GatewayException(method, e.toString())
        }
        return json.opt("results") as? JSONObject ?: JSONObject()
    }
}
```

Dead-ARL detection, exactly as Sonora (client.rs:257–259): after `getUserData`, `results.USER.USER_ID` empty/`"0"` ⇒ **bad ARL** (not "network"). Classify exceptions: offline fragments (`timed out|connection refused|unable to resolve|network`) ⇒ keep session, retry later with 3/5/10/30 s backoff; anything else after refresh-retry ⇒ sign-out screen with a toast. Trosic's `describePlaybackError` already maps message shapes — extend it with the offline classifier from `trouble.rs` (offline fragments list quoted in §1.2).

### Skill S4 — HTTP hygiene: timeouts, pacing, backoff (fixes B4 + quota abuse)

Sonora's numbers, all battle-tested:

| Client | connect | read | retry | notes |
|---|---|---|---|---|
| Gateway/API (OkHttp, one instance) | 15 s | 30 s | gw: 1 refresh-retry (S3); public API: 3 retries, 1 s doubling, quota codes 4 & 700, plus global pacing | Trosic `Http.kt` already has 15/30 — keep |
| **Media/CDN (separate OkHttp)** | **5 s** | **8 s** | on dropped stream: reconnect with 500 ms→8 s backoff inside a **45 s** window; **403/410 ⇒ renew URL ≤3×** | "gives up on a stalled request sooner than an api client would, so a download asks again while its reader still waits" (ranged.rs:764–776) |

```kotlin
val mediaHttp = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    // .cache(null) — never let OkHttp cache signed URLs' bodies
    .build()

// Public-API pacing — a global slot so parallel callers queue instead of bursting:
private val slot = AtomicLong(SystemClock.elapsedRealtime())
suspend fun pacedGet(url: String): JSONObject {
    val at = synchronized(slot) {
        val now = SystemClock.elapsedRealtime()
        val mine = maxOf(slot.get(), now).also { slot.set(it + 110) }  // PACE = 110ms
        mine
    }
    delay(at - SystemClock.elapsedRealtime())
    // … GET; on quota error (code 4) or busy (700) or 429/503:
    //     synchronized(slot) { slot.set(max(slot.get(), now + wait)) }  // hold EVERYONE
    //     retry ≤3, wait = 1s shl attempt
}
```

Also steal: **never block a reader forever** — Sonora's spool read waits at most **20 s** (`PATIENCE`) then errors "the track stopped arriving" (stream.rs:36, 692–702). In media3, wrap your `DataSource.read()` so a stall past ~20 s throws an `IOException` (ExoPlayer's loader retry then owns recovery) instead of spinning.

### Skill S5 — CDN DataSource with renew-on-403/410 (fixes A, B4's tail)

Trosic re-negotiates `get_url` on *every* open/seek and HEAD-probes the ladder. Sonora resolves **once per track**, keeps `Opened { url, key, effective_id, format }`, issues plain ranged GETs, and only re-negotiates when the CDN refuses:

```kotlin
class RenewingHttpDataSource(private val kernel: DeezerKernel) : BaseDataSource() {
    private data class Opened(val url: String, val key: ByteArray,
                              val effectiveId: String, val format: String)
    private val cache = object : LinkedHashMap<String, Opened>(16, 0.75f, true) {}
    private var renewals = 0

    override fun open(dataSpec: DataSpec): Long {
        val trackId = DeezerStreamUri.parse(dataSpec.uri).trackId
        val opened = synchronized(cache) { cache[trackId] } ?: resolve(trackId).also {
            synchronized(cache) { cache[trackId] = it } }
        return openRange(opened, dataSpec)          // plain GET, "Range: bytes=N-"
    }
    private fun openRange(o: Opened, spec: DataSpec): Long {
        val resp = mediaHttp.newCall(rangeRequest(o.url, spec)).execute()
        when (resp.code) {
            403, 410 -> if (++renewals <= 3) {
                val fresh = resolve(trackId)        // re-checks effective_id (S2)
                if (fresh.effectiveId == o.effectiveId) return openRange(fresh, spec)
                throw IOException("Deezer now serves a different recording") // abort, don't splice
            } else throw SourceException("url expired")
            408, 429 -> throw IOException("transient")   // ExoPlayer backoff owns this
            in 500..599 -> throw IOException("server busy")
        }
        // stream body; decrypt with stripe offset = spec.position / 2048 (must be 2048-aligned;
        // floor the request position to a block boundary and skip-forward the remainder)
    }
}
```

Kills: per-seek re-negotiation (audit limitation 8), the HEAD-probe ladder, infinite buffering (B4), and half of the "stalled loader" class. Add `LoadErrorHandlingPolicy` with 500 ms→8 s exponential backoff inside 45 s to match Sonora's `Backoff`.

### Skill S6 — Runtime master-secret extraction (future-proofing)

Port decrypt.rs:135–248 verbatim (algorithm in §1.3). Kotlin sketch:

```kotlin
object StreamSecret {
    private const val PAGE = "https://www.deezer.com/en/channels/explore/"
    private const val PIN_MD5 = "7ebf40da848f4a0fb3cc56ddbe6c2d09"
    val FALLBACK = "g4el58wc0zvf9na1".toByteArray()   // last known good; matches DeezerCrypto.SECRET

    fun fetch(http: OkHttpClient): ByteArray = runCatching {
        val html = http.get(PAGE).body.string()
        val bundleUrl = findBundle(html)                    // scan "app-web" → back to "https://" → to '"', ends ".js"
        val src = http.get(bundleUrl).body.string()
        val first = findHalf(src, 0x61, 0x67)               // "0x61%2C" … "0x67", 8 bytes, REVERSED
        val second = findHalf(src, 0x31, 0x34)              // "0x31%2C" … "0x34"
        val secret = ByteArray(16) { i -> if (i % 2 == 0) first[i / 2] else second[i / 2] }
        if (md5Hex(secret) != PIN_MD5) error("extracted secret fails validation")
        secret
    }.getOrDefault(FALLBACK)                                // "degrades to a warning, not dead playback"
}
```

Note the interleaving differs slightly from the Rust comment order — `secret[i*2]=first[i]; secret[i*2+1]=second[i]` (decrypt.rs:178–182). Keep the MD5 pin: it is the safety net that makes extraction safe to run on every cold start.

### Skill S7 — Deep links in 40 lines (fixes P6)

```kotlin
// LinkParser.kt — port of deezer/links.rs
private val KINDS = setOf("track", "album", "artist", "playlist")
private val SHORT_HOSTS = setOf("link.deezer.com", "deezer.page.link", "dzr.page.link",
    "www.deezer.page.link", "www.dzr.page.link")

sealed class DeezerLink { class Track(val id: String); class Album(val id: String);
    class Artist(val id: String); class Playlist(val id: String); object Short }

fun parse(text: String): DeezerLink? = runCatching {
    val uri = Uri.parse(text.trim())
    val host = uri.host?.lowercase() ?: return null
    var segments = uri.pathSegments.filter { it.isNotBlank() }.map { it.lowercase() }
    when {
        host.endsWith("deezer.com") && !SHORT_HOSTS.contains(host) -> {}
        SHORT_HOSTS.any { host == it || host.endsWith(".$it") } -> return DeezerLink.Short
        uri.scheme == "deezer" -> segments = listOf(host) + segments   // deezer://track/123
        else -> return null
    }
    val at = segments.indexOfFirst { it in KINDS }
    if (at < 0) return null
    val id = segments.getOrNull(at + 1)?.takeIf { it.all(Char::isDigit) } ?: return null
    when (segments[at]) { "track" -> DeezerLink.Track(id); "album" -> DeezerLink.Album(id);
        "artist" -> DeezerLink.Artist(id); else -> DeezerLink.Playlist(id) }
}.getOrNull()

// MainActivity: intent-filter for short hosts must RESOLVE first:
if (intent?.data != null) {
    lifecycleScope.launch {
        val link = parse(intent.data!!.toString())
        val target = when (link) {
            is DeezerLink.Short -> parse(resolveShortLink(intent.data!!)) ?: return@launch
            else -> link
        } ?: return@launch
        when (target) {   // presenter calls already exist
            is DeezerLink.Track   -> presenter.openTrack(target.id)
            is DeezerLink.Album   -> presenter.openAlbum(target.id)
            is DeezerLink.Artist  -> presenter.openArtist(target.id)
            is DeezerLink.Playlist-> presenter.openPlaylist(target.id)
        }
    }
}
// + onNewIntent: setIntent(intent); same block. (singleTop already set in the manifest)
```

### Skill S8 — WebView ARL capture, hardened (Trosic has `DeezerSignIn.kt`; close the gaps)

Sonora's webview rules (webview/lib.rs + deezer/mod.rs), mapped to Android:

1. **Throwaway session**: Android equivalent — `CookieManager.getInstance().removeAllCookies(null)` before and after capture (Trosic already does this — keep it), and never reuse the WebView instance.
2. **Proof cookie semantics**: done = the `deezer.com` cookie jar contains an **`arl` with a non-empty value** — "the name alone is not enough" (lib.rs:219–226). Check `CookieManager.getInstance().getCookie("https://www.deezer.com")?.contains("arl=")` and parse the value; the domain-match rule is `stored == domain || stored.endsWith(".$domain")` (no leading dot on `deezer.com`).
3. **Poll every 300 ms** (`WINDOW_POLL`, session.rs:21); on success **close the window yourself** and hand the whole `Cookie` header to the *same* parser used for pasted input (Sonora's `auth::arl()` accepts a full header, an `arl=…` pair, or the bare token — Trosic's `Arl.kt` accepts bare/pair/header too; route the WebView capture through it instead of ad-hoc parsing).
4. **The one-shot reload** (lib.rs:182–199): if the WebView is on a `deezer.com` page **without** the proof cookie, reload the sign-in URL **once** — recovers a bounced interstitial; after that leave the user alone.
5. **User-agent must match the engine** (mod.rs:210–212: "Deezer's anti-bot rejects the default Firefox agent… the Safari string matches the engine it actually runs"): on Android, either don't set a UA (system WebView's own Chrome UA is correct) or use a Chrome-on-Android string — never the desktop Firefox/96 string Trosic's API client sends.
6. Extract the value from the *page's* JS session too if needed — but cookie-only is sufficient for Deezer (no PO-token machinery; that part of Sonora is YouTube-only).

### Skill S9 — Cover URLs from hashes (fixes P5 with ~5 lines)

```kotlin
fun coverUrl(hash: String?, size: Int = 300, kind: String = "cover",
             fallbackUrl: String? = null): String? {
    if (hash != null && hash.matches(Regex("([0-9a-f]{32}(-[0-9a-f]{32})*)"))) {
        return "https://cdn-images.dzcdn.net/images/$kind/$hash/${size}x${size}-000000-80-0-0.jpg"
    }
    return fallbackUrl   // "a link cannot stand in for a hash" — only when no hash exists
}
// Render: AsyncImage(coverUrl(track.albumArtHash, 300)) with designArt() as the error placeholder.
// The data is already in Trosic's models (albumArt md5) — this is purely a wiring fix.
```

### Skill S10 — Family profiles (new capability, full handshake in §1.6)

Store `{"arl": "…", "profile": "<userId>|null"}` in settings.json's native block; on connect, if `profile != null`: set `familyUserId=<id>` into the cookie jar **before** `getUserData`, then `user.loginMulti {account_id}`, best-effort `userAutolog`, `refresh()`, and **verify `USER_ID == profile` else fail loudly** (client.rs:420–424 — the verification is what keeps silent wrong-account playback impossible). Expose the picker only when `MULTI_ACCOUNT.ENABLED`.

### Skill S11 — The playback failure ladder (fixes B3's user experience)

Sonora's queue-recovery behavior (state/playback.rs:3495–3553) — port the *policy* into Trosic's `PlaybackService` error listener:

```
on track load/playback error:
  1. if >30 s since last activity on the session and error looks stale → ask session to
     reconnect (S3's refresh); on success, rebind: rebuild resolver state and resume at
     the current position — "whether a track's failure is the session having gone stale,
     in which case the session reconnects and playback continues from rebind"
  2. else: 1 s cooldown per track id (KEY_COOLDOWN) → show "track unavailable (reason)" toast
     → advance to next item
  3. after 3 consecutive failures → stop, post a lasting notification, DON'T hide the cause
Error classes: Gated (license/format refused) | Blocked (network-classified) |
               Unavailable(timedOut) — the engine never auto-skips; the app decides.
```

Plus the dead-ARL early warning: on any `get_url` failure **for all formats** + `USER_ID==0` on refresh ⇒ it's the credential, not the track — go to sign-in instead of skipping 3 tracks.

### Skill S12 — Atomic credential/settings writes (fixes B15, B16)

Sonora's `credentials::write` (credentials.rs:43–78): temp file named `.{name}.{pid}.{n}.tmp` → write → **`sync_all`** → `rename` over target → sync the folder; perms 0600/0700; refuse to write outside the private dir; delete treats missing as success; **validate on load** (re-check the ARL looks like an ARL — Trosic's `Arl.kt` does this at sign-in; also do it at load, Sonora's `auth::load` re-validates, auth.rs:55–59).

```kotlin
fun atomicWrite(file: File, text: String) {
    val tmp = File(file.parentFile, ".${file.name}.${Process.myPid()}.${counter++}.tmp")
    try {
        tmp.writeText(text); tmp.setReadable(false, false); tmp.setReadable(true, true)
        FileOutputStream(tmp).fd.sync()          // flush before rename
        if (!tmp.renameTo(file)) error("rename failed")
    } finally { tmp.delete() }                   // "missing is success"
}
// Apply to SettingsStore.updateDocument, QueueStore.write, lyrics cache store.
```

### Skill S13 — Honest quality settings (fixes T2/T3)

Port Sonora's model, adapted to Trosic's two-network split:

```kotlin
enum class Format(val label: String) { FLAC24("HiRes"), FLAC("Lossless"),
                                       MP3_320("High"), MP3_128("Normal") }
val LADDER = Format.entries.toList()                 // best first, this exact order
fun ladderFrom(chosen: Format, plan: Int): List<Format> =
    LADDER.drop(maxOf(LADDER.indexOf(chosen), plan))  // plan ceiling wins (§1.4)
fun planIndex(options: JsonObject): Int = when {
    covers(options, "web_lossless", "mobile_lossless") -> 0
    covers(options, "web_hq", "mobile_hq") -> 2
    else -> 3
}
fun covers(options: JsonObject, vararg keys: String): Boolean {
    val flags = keys.mapNotNull { k -> options.opt(k)?.let { it as? Boolean ?: (it as? Int) == 1 } }
    return flags.isEmpty() || flags.any { it }         // "absent counts as covered"
}
// User uploads: track id ≤ 0 ⇒ request ONLY {"cipher":"BF_CBC_STRIPE","format":"MP3_MISC"}
```

Settings UI: display the **persisted** value (`SettingsStore.readPreferences()`), not the prototype's; keep Wi-Fi/mobile as two rows (restore the dead `SettingsScreen.kt`'s model — it was the honest one); "Auto" may remain `QUALITY_ASK` but must then show "Auto (Wi-Fi: X · Mobile: Y)".

### Skill S14 — Lyrics pipeline upgrades + loudness

**Loudness (do this first — it's 20 lines):** `GAIN` is LUFS. `gain = 10^((−14 − lufs)/20)`, clamp boost with peak headroom `min(gain, (1/peak).coerceIn(1f, 4f))` — "normalising never clips a track that did not clip already" (engine.rs:1448–1460). In media3: a per-`MediaItem` `AudioProcessor` (or `volume` = linear gain) set from `song.getData`'s GAIN, filtered to (−70, 0).

**Lyrics, from Sonora's 11-provider pipeline** (logic/lyrics.rs + music/src/{musixmatch,lrclib,binimum,kugou,netease}):

1. **Ask all providers in parallel; rank as they arrive; paint the first synced sheet immediately** but keep re-ranking — a pending source may only replace the displayed hit if it is *higher priority* (`awaits_better`, logic/lyrics.rs:36–48). Abort stragglers when the screen moves on.
2. **Ranking constants** (music/src/lyrics/mod.rs:17–29) — port as-is: `TITLE=40, ARTIST=30, ALBUM=15, SYNCED=200, WORDED=400, DRIFTED=50, TRUNCATED=500, TRUSTED=25`; duration drift: ±3 s = +100−10·drift, >10 s = −50 and *hard-reject* (`matched()` requires title+artist alike AND duration within 10 s); a sheet covering **<60 % of the duration** is demoted to the lowest grade −500; dedupe by fingerprint (lowercased letters/digits, prefixed by kind).
3. **Noise rejection**: discard sheets where ≥3 lines and ≥⅙ of lines are stretched ALL-CAPS shouts ("IN WAVESSSSS!") (`low_quality`).
4. **Cache "answered" semantics** (state/lyrics/sheets.rs:15–25) — better than TTLs: store *which providers replied, including empty replies*; re-lookup queries only providers **not** in `answered` (or when the enabled set changed); failures are never cached so they retry naturally. Debounced writes (800 ms).
5. **Musixmatch mechanics** (musixmatch/mod.rs) — the concrete constants: `https://apic-desktop.musixmatch.com/ws/1.1/`, `app_id=web-desktop-app-v1.0`, Chrome UA, `token.get` → persist token to disk, reject tokens containing `"UpgradeOnly"`, **1500 ms between any two calls**, on 401/402/403/429 block the provider **600 s**; one `macro.subtitles.get` with `namespace=lyrics_richsynched&subtitle_format=mxm&optional_calls=track.richsync`; `404` = clean no-lyrics; richsync JSON → word-level karaoke (merge whitespace tokens into the previous word); writers from `lyrics_copyright`.
6. **Binimum ("Apple Music")** — Trosic already has this provider; Sonora pins: `https://lyrics-api.binimum.org/?track&artist[&album][&duration]`, retry *without* album on empty, **https-only TTML guard**, highest trust of any provider (`TRUST=180`).
7. Trosic's existing ranking is already close (audit: "the strongest suite") — adopt 1–4 (parallelism + answered-cache + the constants) rather than replacing it.

### Skill S15 — Offline cache, the Sonora way (replaces the dead download stack)

Sonora's vault, in one paragraph (vault.rs:1–36): cache **what the CDN sent, pre-decryption** — a Deezer track stays Blowfish-striped at rest ("its decrypted audio still never reaches the disk"), sealed per-entry with ChaCha20-Poly1305 (64 KiB chunks + 16 B tags; nonce = BE64 chunk index + block tag so truncation/reorder fails AEAD, not silently), filenames = keyed-hash so the folder reveals nothing, master key in the OS keychain (Android: `KeyStore`/`AndroidKeyStore` + HKDF info `"sonora vault 1"`), entries keyed **(track id, served format)** with facts JSON `{effective_id, duration_s, lufs}` beside, LRU eviction by last-played mtime, damaged entry = delete and re-download ("costs one download and no more").

Kotlin/media3 mapping: **`SimpleCache` + `CacheDataSource` on the raw (encrypted) DataSource**, decryption above the cache (exactly Sonora's Body-inside-spool ordering), `LeastRecentlyUsedCacheEvictor` for the limit, cache metadata (`ContentMetadata`) for the facts JSON, two cache instances (played-cache vs. user-downloads) mirroring `Place::Cache/Pinned`. Never cache decrypted bytes to disk. This *also* gives you instant replay of recently played tracks (Sonora's `recall()`), which is the user-visible win.

### Skill S16 — The real Home/Library via `page.get` + `pageProfile` (fixes P1, P2, P8)

Delete `DESIGN_FAVOURITE_ARTISTS`/`DESIGN_LIBRARY_ITEMS` mock rendering and:

- **Home**: `page.get { PAGE: "home", VERSION: "2.5", SUPPORT: §1.9b, LANG }` → sections → cards. Sonora renders this shelf-for-shelf with zero mock data; card dispatch on `item.type`; Flow cards remembered so their pages can show name/cover.
- **Library**: `deezer.pageProfile { user_id, tab: "albums"|"artists"|"playlists", nb: 2000 }` — the gateway sees **private** playlists the public API hides (client.rs:743–758). Loved tracks: `favorite_song.getList` (nb 2000).
- **Explore/charts**: `page.get { PAGE: "channels/explore" }` — real channels; no "Malawi" strings.
- This reuses Trosic's already-fetched-but-discarded `BrowseState.Home/Library` — the presenter work is done (audit P1); only the render layer lies.

---

## Part 4 — What NOT to copy from Sonora

1. **No offline scrobble queue** — `row.sent` is set *before* the request (state/scrobble.rs:477), failures are lost. If you port scrobbling, queue-and-retry properly.
2. **Heartbeat re-auth is a no-op for Deezer** — `MusicApi::alive()` defaults true and `DeezerClient` never overrides it; the reconnect ladder relies on the failure path. If you port the heartbeat, give Trosic's client a real liveness probe.
3. **The initial CDN GET has no renew** (client.rs:971–979 vs ranged.rs:742) — a 403 on first contact fails the load. In S5, wrap the *first* GET in the same renew logic (Sonora's own known gap).
4. **No Android code exists in this repo** — the "Android app" is a separate, unpublished codebase that links `logic`+`music` through a native library (CLAUDE.md:43–45). There are no JNI bindings, no gradle files, no cargo-ndk config to copy. Port the *rules*, not the build.
5. **No lyrics TTL** — count-based cache only; fine for desktop, consider keeping Trosic's TTL hybrid.
6. **API client itself has no explicit timeouts** (client.rs:278–281) — Sonora leans on reqwest defaults; in Kotlin, set them explicitly (S4).

---

## Part 5 — Suggested port order (mapped to Trosic's P0–P3 plan)

| Order | Skill | Fixes | Effort |
|---|---|---|---|
| 1 | S2 (effective-id resolution) | B1 white-noise — the worst bug | ~30 lines + test |
| 2 | S1 (one shared session) | B2, B8, B9 | refactor `DeezerApi` around a session object |
| 3 | S3 (gw wrapper + refresh-retry + dead-ARL detect) | B3, B8 | ~80 lines |
| 4 | S4 (timeouts + pacing) | B4 + future quota bans | constants + 40 lines |
| 5 | S12 (atomic writes) | B15, B16 | ~30 lines |
| 6 | S5 (renewing DataSource + URL cache) | A/B4 tail, seek latency | ~150 lines |
| 7 | S7 (deep links) | P6 | ~60 lines |
| 8 | S9 (cover URLs) | P5 | ~10 lines |
| 9 | S16 (real Home/Library) | P1, P2, P8 | render layer |
| 10 | S13 (honest quality) | T2, T3 | settings sheet |
| 11 | S11 (failure ladder) | B3 UX | service listener |
| 12 | S6 (secret extraction) | future-proofing | ~80 lines |
| 13 | S10 (family profiles) | new capability | ~120 lines |
| 14 | S14 (loudness + lyrics upgrades) | polish | incremental |
| 15 | S15 (sealed cache) | replaces download stack | larger project |

**Diagnostic tool worth cloning:** Sonora ships `examples/deezer-probe.rs` — a read-only end-to-end check (connect → profile → search → open_stream → read 8192 bytes through the *real* pipeline → validate decrypted magic bytes `ID3`/`fLaC`/MP3 sync). Port it as a JVM test or a debug activity in Trosic: it is the fastest way to tell "my handshake broke" from "Deezer changed something" — and with S6's MD5 pin, you'll know which secret the run used.

---

## Appendix A — Quick constant sheet

```
GATEWAY   = https://www.deezer.com/ajax/gw-light.php      input=3 api_version=1.0
PUBLIC    = https://api.deezer.com                        pace 110ms, quota codes 4 / 700
MEDIA     = https://media.deezer.com/v1/get_url           cipher "BF_CBC_STRIPE"
ARL_LOGIN = https://auth.deezer.com/login/arl?jo=p&rto=c&i=c     (→ jwt, minutes TTL)
PIPE      = https://pipe.deezer.com/api                   GraphQL, bearer = jwt
COVERS    = https://cdn-images.dzcdn.net/images/{cover|artist|user}/{md5}/{W}x{H}-000000-80-0-0.jpg
PLAYER    = https://www.deezer.com/en/channels/explore/   (app-web bundle → stream secret)
SIGNIN    = https://www.deezer.com/login                  proof cookie: arl (non-empty), domain deezer.com

FORMATS   = [FLAC_24, FLAC, MP3_320, MP3_128]   UPLOAD_FORMAT = MP3_MISC (id ≤ 0)
PLAN      = lossless?0 : hq?2 : 3   from USER.OPTIONS web/mobile_lossless, web/mobile_hq
SECRET    = runtime-extracted, md5-pinned "7ebf40da848f4a0fb3cc56ddbe6c2d09",
            fallback "g4el58wc0zvf9na1"   (= Trosic DeezerCrypto.SECRET)
KEY       = md5hex(effective_id)[i] ^ md5hex(effective_id)[i+16] ^ secret[i]
CIPHER    = 2048B blocks, every 3rd encrypted, Blowfish-CBC, IV 00 01 02 03 04 05 06 07,
            chain restarts per block, partial tail plaintext
RENEW     = 403/410 → new get_url ≤3×; 408/429/5xx → backoff 500ms→8s in 45s window
MEDIA_TCP = connect 5s / read 8s          READER_PATIENCE = 20s
LUFS      = record.GAIN, valid (−70,0), target −14, boost cap 4× peak headroom
DEAD_ARL  = getUserData → USER.USER_ID empty/"0"
FAMILY    = MULTI_ACCOUNT.ENABLED → getChildAccounts (IS_LOGGABLE_AS) → loginMulti
            → userAutolog → refresh → verify USER_ID == picked; cookie familyUserId=<id>
SHORTLINK = link.deezer.com | deezer.page.link | dzr.page.link → resolve → parse
GATEWAY_ERR = HTTP 200 always; decide on JSON "error"; adopt ALL Set-Cookie after EVERY call
```

*Sonora line numbers refer to commit `acb5952`; Trosic references to commit `5f07965` as audited in `trosic-audit.md`. Every constant in this document was read directly from the Sonora sources and cross-checked where Trosic has its own copy.*
