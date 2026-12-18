# Deezer parity plan — Trosic vs Sonora `crates/deezer` @ `cf9f1e3`

Status: **historical parity audit and plan**, written 2026-12-08 against branch
`arena/d6457603-trosic` (base `22ec411`). The table below records that audit's findings; it is not a
living record of the current app. Releases since that baseline may have closed or changed items.
For the current Trosic feature set and limitations, see [`docs/current-state.md`](current-state.md).
**Rev 2** — re-cited against `cf9f1e3` after review caught wrong line numbers and a
miscounted table in rev 1. Every citation below was read from that commit.

Reference: Sonora's Deezer crate, read in full — 8 modules + 1 example, **4,218 lines**
(`client.rs` 2,102 is half of it). Files are at `crates/deezer/src/`:

```
lib.rs (233)      provider: sign-in, family profiles, session/features, thumbnail_at
auth.rs (68)      arl parse/validate/store, PROOF = ["arl"]
links.rs (36)     deezer.com + deezer:// + 3 short hosts → Linked
client.rs (2102)  session, gateway, public REST, pipe, media, library, radio
wire.rs (731)     tolerant JSON → models for both spellings
playback.rs (261) Fetch impl: ranged stream, seek past download
decrypt.rs (304)  BF_CBC_STRIPE + secret extraction
ddex.rs (366)     321 role codes → words (array at :6)
ai.rs (62)        AI-content marks
examples/deezer-probe.rs (56)
```

---

## Status (rev 2)

Living record of what has landed. Anything marked **dropped** was checked against the
reference and found not to apply; anything marked **open** is genuinely still to do.

| Phase | State | Landed |
|---|---|---|
| P1 | done | One format ladder, `FLAC_24` reachable, dead AES-ECB URL path deleted |
| P2 | done | Public-slot pacing, `errors` → refresh-once → next rung |
| P3 | done | Tolerant JSON helpers, five-shape artist reading, HTML entities |
| P4 | done | Whole album tracklists, unlock times, `creditsOf` over all 321 DDEX roles |
| P4 | done | `CreditSection` + `creditRows` — the reference's grouping and labelling |
| P5 | done | One `texts()` reader; three hand-rolled copies removed |
| P5 | **dropped** | "Collapse the duplicate public/private parsers" — `PublicBrowseModels` holds the unauthenticated REST shapes, which genuinely differ from the private gateway's. Not a duplicate. |
| P6a | done | Favourites paged `LIBRARY_PAGE`-at-a-time, advancing by rows listed |
| P6a | **dropped** | `getList` fallback — Sonora uses it only when `LOVEDTRACKS_ID` is empty, and that id is read by the same call that authorises this client |
| P6b | done | "Appears on" via `filter_role_id: [5]`, deduped by title + artists |
| P6b | **open** | Releases sending `filter_role_id: [0]` expressly, as the reference does for its track view |
| P6c | done | `music::order` ported whole: `placement`, `moves`, `placements`, `confirm`, `longestRising` |
| P6c | done | `Reorder` (the reference's `Reorder::of`, `state/src/detail.rs:39`) and `BrowsePresenter.moveTrack`: the page reorders at once and the write follows, a refused write reloads. Exposed as sheet rows. **Still open:** the drag gesture itself — the rule and the write are tested, the touch handling is not built. |
| P7 | done | `FLOW_ROUNDS = 4`, staggered 110 ms, deduped, a refusal degrades to one round |
| P8 | done (limit) | Vault budget from `settings.cacheSizeMb`; the 512 MB constant no setting could reach is gone |
| P8 | done (sweep) | Partials separated from entries by name; 24 h sweep at open and after each write; the entry just written is never its own victim |
| P8 | done (readout) | "Kept tracks: X of Y MB" from the vault's own `used()`/`limit()`, beside the metadata figure |
| P8 | done | G26: a kept track plays with no network. `.vault-index.json` records the served id, the format and the quality, so the entry is found without a resolve; `DeezerCrypto.trackKey` needs only the id and the fallback secret. Entries written before this keep playing through today's resolve until rewritten - nothing was invalidated. |
| P9 | open | Sign-in agent, AI marks, playlist covers, family profile probe |
| P10 | open | — |
| Credits UI | done | `DeezerApi.trackData` calls `song.getData` and applies `FALLBACK`; `credits()` reads it into `CreditRow`s; the sheet is one `TrackAction.ViewCredits` row away. |
| Dead code | done | All three functions the audit found with no production caller are now wired: `creditsOf`/`creditRows` (credits sheet), `reorderPlaylist` (moves), `notPlayableReason` (the ladder's final refusal). `offerFormats` had a Java caller all along — the earlier "dead" reading came from grepping only Kotlin. |

Counts now (the CI floors enforce these): **17** crypto, **39** stream, **412** deezer, **104**
lyrics, **131** app. Rev 2's figures were lower because the phases above have since landed, and its
`app` count was of a different task breakdown; the floor is the number that must not regress.

Two corrections to rev 1 worth keeping:

- The plan said a paged listing advances "by the limit". The reference advances by the rows
  actually listed, and `total == 0` means "not reported", not "empty".
- The plan treated `ddex.rs` role count as a file property. It is 321 entries in the array,
  counted, and `DdexRolesTest` asserts the number.

---

## 0. Corrections to rev 1

Both were real defects in the plan, and both are fixed here.

**Wrong line numbers.** Rev 1 cited a revision that is not `cf9f1e3`. Corrected:

| Symbol | Rev 1 | Actual |
|---|---|---|
| `FORMATS` | `client.rs:118` | **`client.rs:55`** |
| `open_stream` | `838` | **`1094`** (`media_url` 1145, `stream_url` 1174) |
| `FLOW_ROUNDS` | decl/use `776` | **decl `143`, use `1036`** |
| `formats_from` | — | **`2094`** |
| `plan()` | `2064` | `2064` ✓ |
| `served()` | `448` | `448` ✓ |
| role table | "365 roles" | **321 roles, `ddex.rs:6`** — 365 was the file's line count, transposed |

Lesson applied: no citation in this rev is reconstructed from memory; all were re-grepped
against a clone pinned to `cf9f1e3`.

**Structural errors.** Rev 1 treated the crate as a set of endpoints and so missed five
things that are *shapes*, not calls:

1. **Two user agents, not one.** `client.rs:290` really does set Firefox 142 for all
   network traffic — that part of rev 1 was right. But `lib.rs:41` sets a **Safari/605.1.15**
   agent specifically on the WebKit sign-in window, with the reason stated: "Deezer's
   anti-bot rejects the default Firefox agent on the WebKit window the Linux backend
   drives." So Trosic's Firefox-everywhere is correct for the API and **wrong for its
   sign-in WebView** — see G22.
2. **Sign-in is a flow, not a call.** arl validation → `connect` → profile → `profiles()`
   → if more than one, `pick()` prompts for a family profile → `filter(id != signed_in)`
   → `switch()` → **store `{arl, profile}`** (`lib.rs:58-84`). Rev 1 credited the ping but
   not the prompt-and-store.
3. **`offline_playback` builds a client from the stored arl** (`lib.rs:184`) —
   `DeezerClient::offline()`, no ping, no getUserData. That is what makes "keeps" work
   with no live session. Trosic has no equivalent: `DeezerUrlResolver` constructs
   `Deezer()` from `api.arl` but resolves through `adoptSession(api.arl, api.sid, …)`
   before any `get_url`, so a cold process with no session cannot resolve. See G26.
4. **The features are traits, and one of them is unregistered in the plan.** `session()`
   (`lib.rs:103`) registers `Radio`, `CollectionRadio`, `PlaylistCovers`, `PlaylistOrder`,
   `AiMarks`, facts `Keeps`/`Downloads`/`Qualities`, and `PublicService{deezer.com,
   ServiceIds::Page}`. Rev 1 had no row for `PublicService` — and it is not cosmetic:
   it drives **scrobbling** (`state/scrobble/mod.rs:837`) and **Discord presence**
   (`state/discord/mod.rs:880`), both of which need `share_url`, which on Deezer must
   return **`None` for uploads** (negative id) and for `smarttracklist:`/`flow:` ids
   (`client.rs:1207`). Trosic builds share links inline with no guard — G23.
5. **`thumbnail_at`** (`wire.rs:124`, `lib.rs:52`) — artwork resized to a physical pixel
   edge with a `cover::thumbnail_side` ladder. Trosic has `ImageDetails.customUrl` but
   **no caller**; Coil resizes after a 140 px or 1000 px download. G24.

Also corrected: rev 1 said "Trosic's lyrics are at or beyond upstream". That **cannot be
settled from `crates/deezer`** — lyrics come from `crates/lyric-sources`. The claim is
withdrawn; the Phase 3 lyrics sub-item is removed and replaced with the confirmed gap
(HTML entities), and the verdict was verified separately: Trosic's `core/lyrics` ports
Sonora's `lyric-sources` ranking and its 511 `@Test`s cover it, so no lyrics phase is
planned either way.

---

## 1. Principles

1. **One path per concern.** Where Trosic has two ways to do one thing (URL building,
   quality naming, artwork sizing), one is deleted.
2. **No phase depends on a later phase.** Each ships with the tree compiling, tests
   green, APK building.
3. **Everything provable off-device.** CI has no emulator and no Deezer network; each
   phase lands with JVM tests driving `FakeHttp`. Live-account behaviour is batched into
   the probe (P9), not the main line.
4. **Model changes are the expensive ones.** `Models.kt` feeds `BrowsePresenter`,
   `DesignScreens` and the queue stores. Parsers land first; call sites flip in the same
   commit, or it does not land.
5. **Gates do not weaken.** `check_fake_catalogue.py`, `check_release_version.py`,
   `check_vector_arcs.py`, `check_16kb.py` run unchanged.
6. **Port to the interface, not the endpoint.** A gap is closed when the behaviour the
   trait guarantees exists — e.g. `PublicService` means "can this track be scrobbled and
   shared, and is its page linkable", not "does an endpoint exist".

---

## 2. Already correct — do not touch

| Area | Evidence |
|---|---|
| `deezer.ping` → `sid` before `getUserData`, with the reason documented | `DeezerApi.kt:772`, `METHOD_PING:1229` |
| Plan ceiling from `USER.OPTIONS`, absent flag = covered | `AudioFacts.kt:25`, `DeezerApi.kt:744`, `DeezerDataSource.kt:106` |
| `get_url` payload: `license_token` + `media[FULL, BF_CBC_STRIPE]` + `track_tokens` | `Deezer.java:296` |
| `errors` non-empty ⇒ not licensed ⇒ next format | `Deezer.java:329` |
| `FALLBACK` record swap with token refresh | `Deezer.java:441`, `Models.kt:212` |
| Effective-id drift guard on renew | `DeezerDataSource.kt:307,379` |
| Cookie adoption: `arl` rotation → disk, `sid` expiry → drop, rest → jar | `DeezerApi.kt:242` |
| Public pacing + shared `hold` on refusal | `DeezerApi.kt:445` |
| Family profile: list, pick, switch, **store alongside the arl**, restore | `SettingsStore.kt:109`, `BrowsePresenter.kt:465` |
| Cipher: `BF_CBC_STRIPE`, MD5-pinned secret, half-length window | `core/crypto/DeezerCrypto.kt`, `StreamSecret.kt` |
| Ranged constants (45 s, 500 ms→8 s, 3 renewals, 15/60 s leads, 2 MiB nearby, 256 KiB preroll) | `ChunkedDecryptingStream.kt`, `SonoraStream.kt` |
| `page.get` + `SUPPORT` map; `smarttracklist:`/`flow:` dispatch | `DeezerApi.kt:958`, `BrowsePresenter.kt:1479` |
| `deezer://` both shapes, language prefix, 3 short hosts | `DeezerApi.kt:1173` |
| Vault: AEAD, Keystore key, hashed names, `.part` + rename | `SealedStreamCache.kt:37` |
| API user agent = Firefox 142 (matches `client.rs:290`) | `DeezerUserAgent.kt:12` |

---

## 3. Gap register

Sev: **A** user-visible bug/data loss · **B** missing expected feature · **C**
robustness · **D** developer experience.

| ID | Sev | Gap | Trosic evidence | Upstream |
|---|---|---|---|---|
| G1 | A | **Hi-res unreachable.** No `FLAC_24` token; ladder tops at `FLAC`. `AudioFacts` comment claims "Lossless (0) includes FLAC_24" — describing behaviour that does not exist. | `Deezer.java:284`, `SettingsFile.kt:76`, `AudioFacts.kt:21` | `FORMATS` `client.rs:55` |
| G2 | A | **Own uploads unplayable.** Negative ids need `MP3_MISC`; Trosic only *detects* them. | `legacy/download/Download.java:60`; `MP3_MISC` 0 hits | `formats_from` `:2094`, `open_stream` `:1094` |
| G3 | A | **Two URL builders, one dead.** `getTrackUrl` (correct) and `generateTrackUrl` (AES-ECB `e-cdns-proxy`, "seems unavailable now") both live and both reachable from `fallback()`. | `Deezer.java:230,341` | one path only |
| G4 | A | **Cache ignores the setting.** `cacheSizeMb` editable but `SealedStreamCache.get()` passes only dir+key, so `maxBytes` is always 512 MB. | `SealedStreamCache.kt:37,235`, `SettingsStore.kt:20` | `Vault::set_limit` |
| G22 | ~~A~~ **CLOSED — not a defect** | **Sign-in WebView sends Firefox.** **This was wrong, and the analysis that produced it is kept visible rather than deleted.** Sonora's Safari string exists because its sign-in window is *Linux* WebKit, whose default agent is a Firefox string the anti-bot rejects (`playbook.md` S8.5). Android's `WebView` default agent is already Chrome-on-Android, which is the second thing S8.5 offers as correct — so Trosic setting no UA is right, and setting Safari would have been the bug. Sonora states the rule for this platform explicitly: "never the desktop Firefox/96 string Trosic's API client sends" is about the *WebView*, while the API client is *supposed* to send Firefox 142 (`pipeline.md`: "Anti-bot: browser-like UA required", `client.rs:279`). Trosic matches Sonora on both sides. The `proof` half is also already implemented: `arlFromInput` requires a non-empty, hex-shaped value, not the cookie's name. | — | `playbook.md` S8.5; `pipeline.md` |
| G23 | ~~A~~ **CLOSED (1.10.37)** | **Share links built inline, unguarded.** Fixed: `deezerTrackShareUrl` guards the id and both call sites use it. The "`flow:` id" in this row was wrong — no `flow:` media id exists; the real offender is `episode:`, which `episodeMediaId` builds and the player passes straight to the share sheet, and a *negative* id, which Sonora documents as a user upload with no public page. `ShareLinksTest` pins both. | `ShareLinks.kt` | `share_url` `client.rs:1207`, `PublicService` |
| G25 | B | **Settings loss on re-login (spotted while verifying).** `SettingsStore:123` clears the family profile when the arl changes — but an arl legitimately rotates every session, so the stored profile is dropped on each rotation. | `SettingsStore.kt:123-131` | stores `{arl, profile}` together, `lib.rs:79` |
| G5 | B | **HTML entities render raw.** No unescape anywhere in the Deezer path. | `unescape` 0 hits | `wire.rs` `plain`, `README` |
| G6 | B | **Long albums truncate.** One `deezer.pageAlbum` call; Deezer caps the embedded list. | `DeezerApi.kt:830` | paged `/album/{id}/tracks` + `TRACKLIST_WAIT` |
| G7 | B | **No song credits.** `SNG_CONTRIBUTORS` dropped at parse. | 0 hits | `wire.rs:277` + `ddex.rs` (321) |
| G8 | B | **No AI marks.** | 0 hits | `ai.rs:13,33`; batch `client.rs:40,583` |
| G9 | B | **Flow is one round** → ~12 tracks then a stall. | `DeezerApi.kt:950` | `FLOW_ROUNDS` `:143`, use `:1036` |
| G10 | B | **No playlist reorder.** | `DeezerApi.kt:1079` | `PlaylistOrder` |
| G11 | B | **No playlist cover editing** (JWT + pipe already exist). | `DeezerApi.kt:536` | `PlaylistCovers` |
| G12 | B | **Favourites lose artist credits** — thin `getAllFeedbacks` objects. | `DeezerApi.kt:1045` | `LOVEDTRACKS_ID` playlist |
| G13 | B | **No "appears on".** | `DeezerApi.kt:991` | `filter_role_id: [5]` |
| G14 | B | **Unreleased albums show nothing.** | 0 hits | `unlocks_at` `wire.rs:718` |
| G24 | C | **Artwork not sized to physical pixels.** `customUrl` has no caller; Coil resizes after a 140 px or 1000 px download, every row. | `Models.kt:60`, no callers | `thumbnail_at` `wire.rs:124` |
| G26 | C | **No session-less client for cached playback.** Resolution always adopts a live session, so "keeps" depends on being able to authorize. | `DeezerDataSource.kt:74,103` | `offline()` + `offline_playback` `lib.rs:184` |
| G15 | C | **Strict JSON reads** — one spelling, one type; type drift silently yields 0/empty. | `Models.kt:195`, `Json.kt` | tolerant readers throughout |
| G16 | C | **`VERSION` appended unconditionally** → "Song (Remix) (Remix)". | `Models.kt:196` | `versioned` |
| G17 | C | **Artists fallback one shape deep** → blank on public-API tracks. | `Models.kt:198` | `artists_of`, 5 shapes |
| G18 | C | **Cache key is a display label** (`StreamInfoLog.formatFor`), so `QUALITY_ASK` has no format. | `DeezerDataSource.kt:246` | keyed by the format actually served |
| G19 | C | **No cache sweep**; eviction only on `write()`. | `SealedStreamCache.kt:105` | 24 h sweep |
| G21 | C | **Empty `TRACK_TOKEN` reaches `get_url`**, surfacing as "no playable quality" rather than "not playable". | `Deezer.java:296` | `playable()` |
| G20 | D | **No on-device triage.** | — | `examples/deezer-probe.rs` |

---

## 4. Phases

Each: **scope → files → tests → exit criteria.**

### P0 — Safety net (½ day)

Nothing user-visible; makes every later phase cheap to prove.

- `FakeHttp` fixtures for: `get_url` refusal, a plan-flag set, a public 429, a gateway
  `Set-Cookie` arl rotation, and a WebView sign-in landing page.
- Fixture builders (`gatewayTrack(…)`, `publicTrack(…)`) so a new field is one edit.
- Record the CI test-count baseline in `docs/`.

**Exit** Four fakes exist and are each used by a real test; baseline recorded.

---

### P1 — One URL path, honest quality names (1 day) · G1, G3, G18, G21

1. `enum class DeezerFormat { FLAC_24, FLAC, MP3_320, MP3_128, MP3_MISC }` with wire
   names and rank. Persisted `QUALITY_*` ints stay (changing them resets every user's
   setting); they map through the enum in one place.
2. `formatsFor(planIndex, requested)` replaces the `{9,3,1}` triplet in
   `Deezer.QualityInfo.qualityFallback` — a slice of `FORMATS` (`client.rs:55`).
3. `FLAC_24` reachable; `QUALITY_FLAC` means "best the plan allows".
4. **Delete** `Deezer.generateTrackUrl`, `DeezerCrypto.generateTrackUrl`, and the
   `new Pair<>(generateTrackUrl(...))` fallthrough at `Deezer.java:341`. Keep the key
   derivation and chunk arithmetic.
5. `QUALITY_ASK` resolves to `planIndex` at the call site; never a cache key.
6. Empty `TRACK_TOKEN` detected before `get_url` → *not playable*.

**Tests** ladder for all four plan indexes; `FLAC` on HQ starts at `MP3_320`; `ASK` on
lossless asks `FLAC_24`; cache keys distinct per format; no `e-cdns-proxy` constructed.
**Risk** Medium — streaming hot path. The payload is untouched; only the list of formats
tried changes, and it only ever extends downward.
**Exit** Hi-res plays on a lossless account (proven in P9); no legacy URL built; green.

---

### P2 — Uploads and typed not-playable reasons (1 day) · G2, G21

Negative `SNG_ID` ⇒ `MP3_MISC`, single-format ladder, `type: "FULL"`. A record with no
`TRACK_TOKEN` or `readable == 0` returns `NotLicensed`/`Upload`/`RegionBlocked` instead of
`null`, and that reason reaches the existing "cannot play" UI path.

**Exit** Own uploads play; failures name a cause.

---

### P3 — Correct text, correct identities (2 days) · G5, G15, G16, G17

- `Json.kt`: `optNumberAny` (number or numeric string), `optTextAny(keys…)`,
  `optBoolAny` (`1`/`"1"`/`true`).
- `Html.kt`: JVM-only entity decoder (`amp lt gt quot apos #39 #039 nbsp` + numeric),
  applied to titles, artist/album/playlist names, owners and lyrics text.
- `versioned()`: append only when the title does not already contain it.
- `artists_of` parity: `ARTISTS` → `contributors` → `SNG_CONTRIBUTORS.main_artist` →
  `artist` → flat `ART_NAME` (`wire.rs` `artists_of`).

**Exit** No raw `&…;` reaches a `Text`; both APIs yield the same title and artist list.

---

### P4 — Album depth, rights, credits (2–3 days) · G6, G7, G14

- Keep `deezer.pageAlbum` for header; join paged `/album/{id}/tracks?index=&limit=1000`
  under a 10 s deadline; fall back to the embedded list (today's path). Shelve each track
  with the album's title/id/cover (`wire.rs` `shelve`).
- `unlocks_at` (`wire.rs:718`): read `RIGHTS.STREAM_SUB_TIMESTAMP` /
  `STREAM_ADS_TIMESTAMP` → `Album.unlocksAt`; detail shows the date instead of an empty
  list.
- `credits` (`wire.rs:277`) + `DdexRoles.kt` — **all 321 codes** from `ddex.rs:6`,
  camel-case → words preserving acronyms (`A+RAdministrator` → `A+R administrator`), plus
  Deezer's three own keys (`author`→Lyricist, `artist`→Performer, `featuring`→Featured
  artist). Dedupe against the track's own artists (`names_track_artists`).
- Credits render on the track sheet only when non-empty; no new nav entry.

**Tests** 21- and 300-track albums; deadline → embedded fallback; `unlocksAt` past →
null; 20 sampled role codes; the full table length asserted at **321**.
**Risk** Medium — adds a hop to a hot screen; hard deadline, fallback is today's code.

---

### P5 — Model consolidation (2 days, no visible change)

After P3 the tolerant helpers exist; route every parse through them and collapse the
duplicate public/private parsers. **Gate: the existing suite passes without edits** — if a
test must change, behaviour changed and the phase is wrong.

---

### P6 — Library and catalogue (3–4 days) · G12, G13, G10

- **6a** Favourites via `LOVEDTRACKS_ID` + paged `playlist.getSongs` (full `ARTISTS`),
  falling back to `getAllFeedbacks`.
- **6b** "Appears on": `filter_role_id: [5]`, `nb_songs: 1000`, paged, deduped by
  (title, artists); "Releases" excludes role 5 so nothing appears twice.
- **6c** Reorder via `playlist.updateOrder` with confirm-and-retry (reorder → refetch →
  verify), owned playlists only.

---

### P7 — Flow and radio depth (1–2 days) · G9

`FLOW_ROUNDS = 4` parallel `radio.getUserRadio` rounds (`client.rs:143,1036`), deduped,
stopping when a round adds nothing. The current single call becomes round one, so a
refusal degrades to today.

---

### P8 — Vault: real limit, real sweep, session-less playback (3 days) · G4, G19, G26

- `SealedStreamCache.get(context, maxBytes)`; limit read from `SettingsStore.cacheSizeMb`
  at open time.
- LRU on last access + 24 h sweep; verify a survivor's header on first read after, delete
  and refetch a bad one exactly once.
- **G26:** a session-less resolve path — when the entry is complete in the vault and the
  session cannot authorize, serve from cache. This is what `offline_playback`
  (`lib.rs:184`) buys upstream, and it is the difference between "keeps" meaning *stored*
  and *plays*.
- Accurate "used / limit" readout instead of the hardcoded 512 MB.

**Risk** Medium — never evict the entry being written, never evict during a resumed open.

---

### P9 — Sign-in identity, AI marks, covers, probe (4 days) · G22, G8, G11, G20

- ~~**9a (G22):** set the **Safari/605.1.15** agent on the sign-in WebView.~~
  **Withdrawn — see the G22 row.** Setting a UA here would actively break sign-in: Sonora's
  Safari string is a workaround for Linux WebKit's Firefox default, and Android's WebView
  already presents the Chrome agent that S8.5 names as correct. The `proof` half was already
  implemented (`arlFromInput` requires a non-empty hex-shaped value, not the name). What this
  item should have said is: **leave `DeezerSignIn.kt` alone**, and the reason it said otherwise
  is that a desktop-Rust finding was carried across without checking it against the platform.
- **9b:** AI marks via `pipe`, batched **50** (`AI_MARK_BATCH`, `client.rs:40,583`),
  bounded in-memory cache; chip only when the answer is known.
- **9c:** playlist covers via JWT → `upload.deezer.com` → pipe set/reset; reset is the undo.
- **9d:** the probe — sign in, list family profiles, search, resolve, assert first 8 KiB
  are `ID3`/MP3 sync/`fLaC`, copy to clipboard. **This is the only phase that needs a live
  account, so it lands last and gates nothing.**

---

### P10 — Close-out (½ day)

Delete the legacy surface; fix `docs/sonora/README.md` (describes the pre-`a99c381` tree,
paths now `crates/deezer/src/…`) and stale `docs/trosic-port/RECON.md` paths; full CI;
confirm the test count rose and no gate relaxed.

---

## 5. Deviations from rev 1

- **`PublicService` and `share_url` promoted to A (G23)** and given to P1's same commit
  set — a wrong share link is worse than a missing one. Guard: `None` for negative ids
  and `smarttracklist:`/`flow:` (`client.rs:1207`), one helper replacing the two inline
  formatters.
- **G22 (Safari agent on the WebView) promoted to A** and moved *into* P9 rather than P10,
  because it is the one gap that can stop a user signing in at all.
- **G25 (settings loss on arl rotation) added** — found while verifying, not in rev 1.
- **G26 (session-less playback) added** and merged with the vault phase, since both are
  about playing without a live session.
- **G24 (thumbnail sizing) added** as C, not omitted.
- **"Lyrics at or beyond upstream" withdrawn** — unprovable from `crates/deezer`. No
  lyrics phase either way; `core/lyrics` already ports the ranking and is covered.
- **Scrobble/Discord noted as consumers** of `PublicService`. Trosic has neither feature,
  so nothing is planned for them — but the guard in G23 is what a future one would need.

---

## 6. Ordering

```
P0 ─► P1 ─► P2 ─► P3 ─► P4 ─► P5 ─► P6a ─► P6b ─► P6c ─► P7 ─► P8 ─► P9 ─► P10
            └────────────► P5 needs P3's helpers
                                        P8 independent · P9 last (needs a live account)
```

P1 first because it deletes a second URL path. P3 before P4/P5/P6 because credits,
"appears on" and the tolerant reader are the same problem. P6/P7/P8 are mutually
independent and may be reordered by priority. P9 last because it is the only phase that
cannot be fully proven in CI.

Total **~19–22 working days**. Checkpoints: P1 hi-res · P2 uploads · P3 text · P4 albums
+ credits · P6b/P6c catalogue · P8 storage · P9 sign-in + diagnostics.

---

## 7. Non-goals

- No new provider, no UI redesign.
- **No `Facts` sidecar / pinning (`Shelf`)** — a product decision, not a parity gap.
- **No rewrite of `Deezer.java` into Kotlin** — P1 removes only its dead URL builder.
- **No lyrics work** — outside this crate; already ported.
- **No scrobble/Discord integration** — noted as consumers of `PublicService` (G23), not
  planned.
- **No change to persisted keys** (`QUALITY_*`, `cacheSizeMb`) — no user loses a setting.
- **No fabricated content** on any new surface.

---

## 8. Definition of done

1. `git grep e-cdns-proxy` finds only tests asserting it is *not* built.
2. `DeezerFormat` is the only place a format literal appears.
3. Lossless reaches `FLAC_24`; an upload plays; a 300-track album lists 300; a reordered
   playlist survives restart; a 64 MB limit holds; a completed entry plays with the
   session revoked.
4. Every new parser has a test with both spellings and one malformed value.
5. `DdexRoles` length asserted at **321**.
6. CI green, test count up, four `tools/check_*.py` gates unchanged.
7. `docs/sonora/` no longer claims to describe the current tree.

---

## P8 remainder — plan before code (rev 3)

Everything below was read from the live trees first: Sonora `8a5a31c`
(`crates/music/src/vault.rs`, `crates/deezer/src/lib.rs:184`), Trosic
`SealedStreamCache.kt`, `DeezerDataSource.kt`, `StreamInfoLog.kt`.

### What the reference does

| Reference | Where | Rule |
|---|---|---|
| `abandoned()` | `vault.rs:1421` | An entry whose name starts with `.` is a partial. One older than `ABANDONED = 24 h` (`vault.rs:68`) is deleted; younger ones are left alone. Only whole entries are returned for eviction. |
| `evict()` | `vault.rs:1377` | Sort by last played, delete oldest until the total fits `room`. Returns the total after. |
| `find_in` | `vault.rs:552` | An entry that fails to open is logged and **deleted**, so a damaged file costs one download and no more. A cache-place hit refreshes the file's mtime, which is the LRU signal. |
| `set_limit` | `vault.rs:152` | A *lower* limit sweeps immediately. |
| `offline_playback` | `deezer/src/lib.rs:184` | Built from the stored ARL alone, with `FALLBACK` as the decryption secret, from a client that never opened a session. |

### What Trosic does today

- `evict()` (`SealedStreamCache.kt:144`) lists every file in the directory and deletes the
  oldest by mtime until the budget fits.
- It is called **only** from `write()` (`:105`).
- Partials are written into that same directory as `<entry>.<nano>.part` and `<entry>.<nano>.tmp`.

### The defect this found, before any new work

**`evict()` cannot tell a partial from a whole entry, and it runs while a partial is being
written.** `TeeByteSource` streams a track to `…part` and calls `vault.write()` at the end; any
*other* track finishing during that write calls `evict()`, which sees the live `.part`, judges it
by its mtime (fresh, so it survives) — but also counts it toward the budget, and a stale `.part`
from a crash is both counted forever and eligible for deletion. The reference separates the two
by name.

Two smaller ones: `write()` calls `evict()` even when the entry it just sealed is the one being
evicted under a tiny budget, and nothing ever removes a crash's leftovers.

### Ordered steps

1. **`isPartial` / `isWhole`** — partial iff the name ends `.part` or `.tmp`. Whole entries are
   the only eviction candidates and the only things counted toward `used`.
2. **`sweep(now)`** — delete partials older than 24 h, then evict whole entries to the budget.
   `evict()` becomes the eviction half, so existing callers keep working.
3. **Call `sweep` from `write()`** instead of `evict()`, and once at open, so a crash's
   leftovers go on the next launch rather than never.
4. **Never evict the entry just written**: pass its name to the eviction half and skip it. Under
   a budget smaller than one track this means the cache holds one entry rather than none.
5. **`used()` and `limit()`** on the cache, so the settings screen can show real numbers
   instead of the tier's label.
6. **Verified read**: `read()` already deletes a damaged entry and returns null (`:113-121`),
   which is the reference's "one download, no more" rule. What is missing is that it does not
   distinguish damage from absence for logging; add the distinction, not new behaviour.
7. **G26, separately and last**: session-less playback. The reference builds a client from the
   stored ARL that never opened a session. Trosic's `resolve()` needs `TRACK_TOKEN`, which only
   arrives with a session. So a vault hit today still costs a resolve, and a session-less
   resolve would need the token stored in `Facts` at write time. That is a schema change to
   entries that exist on disk, so it gets its own step with a migration rule, not a bolt-on.

### What I will not claim

Step 7 is the one the plan called "the difference between keeps meaning stored and plays". I can
only get there by changing the entry format. If that turns out to need more than a compatible
version bump, it ships as v2 entries beside v1 rather than invalidating everyone's cache.

### Tests each step owes

1. A `.part` is not counted and not evicted. 2. A 25 h partial is swept, a fresh one is not.
3. The entry just written survives a budget smaller than itself. 4. `used()` matches the bytes of
whole entries only. 5. Damage is deleted exactly once (exists today, keep it passing).

### G26 — session-less playback, planned (rev 4)

Read again before deciding: `DeezerCrypto.trackKey()` (`core/crypto/.../DeezerCrypto.kt:63`)
derives the decryption key from the track id and the fallback secret alone. It needs no
session, no `TRACK_TOKEN`, no network. And `Facts.effectiveId` — written by `TeeByteSource` at
`DeezerDataSource.kt:696` — already holds the id the CDN served.

So a vault hit does **not** need `song.getData` at all. What it needs is the two values
`resolve()` was supplying: `effectiveTrackId` and whether the bytes are encrypted. Both are
knowable offline. The one thing that genuinely blocks it is *finding the file*: the entry name
is `HMAC(trackId, format)` and the format comes from the resolve.

**Design, following the reference's own convention.** Sonora marks entries by name — a leading
`.` is not music (`vault.rs:1431`). Trosic gets the same rule plus one small file:

- `.vault-index.json` in the vault directory: `{"<trackId>": {"name": "<hash>",
  "effectiveId": "…", "encrypted": true}}`, rewritten after every `write()`.
- A name starting with `.` is **metadata**: never counted toward the budget, never evicted,
  never swept as an abandoned partial.
- `lookup(trackId)`: the index entry, or null.
- `DeezerDataSource.open()`: before calling `resolve()`, ask the vault. A hit builds
  `ResolvedStream("", encrypted = true, quality = …, effectiveTrackId, format = …)` from the
  index and reads the entry, with no network. A miss is exactly today's path.

**Compatibility.** Entries on disk now have no index line, so they are not found offline until
they are written again — they still play through today's resolve-and-read. Nothing is
invalidated and no format changes. That is the v1/v2 rule the plan asked for, met without a
version bump at all.

**Verification.** The data source can only be driven with a real Android `DataSpec`, which a
JVM test cannot build. So the offline decision goes in a pure function that a test can drive:
`OfflineLookup.hit(indexLine, uri)` → the `ResolvedStream` or null. Its tests are the proof;
the wiring is one `if` that the CI compile checks.
