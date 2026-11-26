# Trosic — YouTube route: state, decisions, and open items

**One document. If anything elsewhere disagrees with this file, this file is right and the other
thing is stale.**

Last updated: 2026-11-26 · branch `arena/f2069967-trosic`

---

## 1. Where this actually stands, without decoration

| | |
|---|---|
| **Search** | ✅ Works anonymously. Proven by P4's live probe *and* by the kit's `verified_search.json` (20 results from WEB_REMIX, `logged_in: 0`). Two independent confirmations. |
| **Token minting** | ✅ Works. Three consecutive green instrumented runs on the emulator against live youtube.com. |
| **Attestation HTTP chain** | ✅ Works. Watch page 200, challenge parsed, interpreter from a trusted host, 64,222 chars. |
| **Provider is consulted** | ✅ **PROVEN.** The library logs `tokenized request selected { client=TVHTML5_SIMPLY }` then `token fetch completed { tokenPresent=true }`. The first unknown is closed. |
| **Resolve → playable URL** | ❌ Still never produced one. Now for a *known* reason: the token is present, the request is sent, and YouTube answers `UNPLAYABLE` / `LOGIN_REQUIRED`. |
| **Audio actually playing** | ❌ **Never happened. Not once, not on any machine, in any run.** |
| **Player wiring** | ❌ `YtMediaSourceFactory.resolveFor` has no caller. No UI reaches the route. |

**The single most important sentence in this project:** everything is built, tested and green,
and no audio has ever played. 124 app tests passing says the pieces compose in a test; it does
not say a song comes out of a speaker.

---

## 2. Decisions made, with reasons — do not relitigate these

Each of these was decided against a real alternative. Reopening one costs a CI round and
re-derives a conclusion that already has evidence behind it.

| Decision | Reason | Alternative rejected |
|---|---|---|
| **Use innertubex, don't hand-write an InnerTube client** | It implements SABR, cipher dispatch, client health and 12 client profiles. | Hand-rolling. Rejected: half-implementing SABR is worse than not implementing it. |
| **Port the minter, don't depend on it** | Metrolist ships it in its *app* module; it is not a published artifact. The library does publish the JS parsers as public API, and those **are** used, not copied. | None available. |
| **Separate `:potoken` process** | Chromium cannot be unloaded; destroying a WebView does not reclaim its ~130 MB renderer. The service is bound-only and kills its own process when unbound. | Running the WebView in-process. Rejected: a music player must not carry a browser between songs. |
| **No quality selector** | Metrolist's default is `AudioQuality.AUTO` and its UI has no quality control in the flows described. `AUTO` lets the extractor pick what the client actually offers. | A quality UI. Rejected: not asked for, and hand-picking tiers is the same class of mistake as hand-picking clients. |
| **No iTunes 30-second previews** | A 30s clip is a different product from full-song playback. | Adopted by the `com.agon.app` prototype. **Rejected here** — it works, and it is the wrong feature. |
| **Resolution is NOT inside a `DataSource`** | A YouTube stream needs a *mint*: a bound service, a WebView, tens of seconds cold. `DataSource.open` runs on a loading thread behind a read timeout, so blocking there surfaces as a generic source error instead of "the minter is starting". Resolve first with a real error path, then hand the player a source whose only job is bytes. | `ResolvingDataSource` (recommended in the engineering guide). Rejected for the above reason — see §5. |
| **Queue item carries identity, not the URL** | Signed URLs die in ~6 hours. The `yt-media://<videoId>` marker means a restored queue still works tomorrow and an unresolvable item fails loudly instead of requesting YouTube bare. | Persisting the signed URL. Rejected: it expires in the queue. |
| **`create()` returns null, never throws** | A phone that cannot host a WebView should lose the YouTube route and keep Deezer. The route that already works does not get broken by a new one failing to construct. | Failing construction. Rejected. |
| **Unit tests may not construct media3 objects** | `MediaItem.Builder.setUri` calls `android.net.Uri.parse`, an unimplemented JVM stub. Ten tests failed on exactly this. The *decision* (`YtQueueEntry`) is pure and tested; only the builder call needs a device. | Robolectric. Rejected: a whole test runtime for a builder call. |

---

## 3. Bugs found and fixed (the "don't lose track" list)

Every one of these was found by building the layer where it could be caught, and every one
would have presented as something else on a real device.

### In the minter
| Bug | Symptom it would have caused | Fix |
|---|---|---|
| Connection and mint shared one 35 s timeout | **First mint always failed, second passed** — same commit green then red. Startup (process, WebView, BotGuard) is most of 35 s on an emulator. | `CONNECT_TIMEOUT_MS = 60 s` separate from `REQUEST_TIMEOUT_MS = 90 s` |

### In the seam
| Bug | Symptom | Fix |
|---|---|---|
| `YtStreamSpec` dropped 4 of the 9 fields the extractor computed | `requireBoundedRange` ignored → CDN refuses or truncates a stream that demands bounded ranges | `YtMediaRequest` carries all five; `YtRange` honours them |
| No `Accept-Encoding: identity` | CDN returns gzip; a demuxer seeking inside it reads noise | Forced, with case-insensitive de-duplication so two `Accept-Encoding` values never go out |
| Player inherits **Deezer's user agent** for all requests | A `googlevideo.com` request carrying a Deezer UA → 403 on a perfectly valid URL, which reads as a token failure | `YtMediaDataSource` uses only the extractor's headers |

### In the harness (each one made CI lie)
| Bug | How it lied | Fix |
|---|---|---|
| `reactivecircus/android-emulator-runner` | Failed inside its own startup, before its script ran. No log, no output, one exit code. Three runs. | Driven directly with `sdkmanager` + `emulator` |
| AVD created in one step, sought in another | `Unknown AVD name [test]` | `ANDROID_AVD_HOME` at job level |
| Boot loop never asserted | Printed `emulator pid`, exited 0, device was never up | Explicit `boot_completed` check that fails |
| Gate read `System.getenv` | **A device process can never see the CI runner's env.** Both tests silently skipped, and an assumption skip exits 0. The job was "green" twice while testing nothing. | Instrumentation argument + the workflow **fails if any test was skipped** |
| Test names with spaces | DEX below 040 rejects spaces in a SimpleName — a cascade of "Expecting a top level declaration" 20 lines from the cause | camelCase in `androidTest`, and the rule is written down |

### In the build
| Bug | Symptom | Fix |
|---|---|---|
| KDoc containing a wildcard media type | `*/*` contains `*/`, so the comment **closed itself** and the compiler emitted a cascade from the wrong place. Brace counting cannot see it — the braces genuinely balance. | Prose instead, plus `tools/check_kotlin_comments.py` as a CI step. Verified against a synthetic broken file. |
| `DataSpec.withLength` | Does not exist in media3 1.11.1 | `buildUpon().setLength()` |
| `com.sun.net.httpserver` imported in a unit test | `Unresolved reference 'sun'` — not on the Android test classpath | Plain `ServerSocket`, which is stricter: it sees bytes on the wire |
| `kotlinx-coroutines-test:1.11.0` declared for androidTest | **Does not exist on Maven Central**, and nothing used it. Failed only once androidTest had to resolve. | Removed |
| `junit` not declared for androidTest | `androidx.test.ext:junit` declares it `compileOnly`, so D8 dexed `AndroidJUnit4` without the JUnit types it extends | Explicit `androidTestImplementation 'junit:junit:4.13.2'` |

---

## 4. What the evidence does and does not prove

Three bodies of evidence, and they are consistent once read precisely:

| Evidence | What it shows |
|---|---|
| P4 live probe | Search works; resolve refused 8× with `GVS PO-token provider unavailable`, 5× `LOGIN_REQUIRED`. **Measured without a token provider.** |
| The kit's `playback_audit.png` / `standard_player_audit.png` | YouTube's *"Sign in to confirm you're not a bot"* from a **datacenter IP**, for both an embedded player and the standard watch page. Search from that IP works. |
| The user running Metrolist for 24 h | **Full-song anonymous playback works on a phone on a mobile network.** |

The reconciliation is not a guess: the variable is **where the request comes from**, not the
code and not the token.

**Therefore: CI cannot prove playback.** The emulator has the same *kind* of address that
produced those screenshots. A green instrumented run there proves the token mints and the URL
contract holds — it cannot prove audio plays.

**What is still genuinely unknown**, and must not be papered over:

1. ~~Whether the extractor actually *consults* the Trosic provider.~~ **ANSWERED — it does.**
   See §9. The token path runs, the token is present, the request goes out.
2. Whether a resolved URL, fetched with the extractor's own headers, returns bytes on a
   residential IP. **Still unmeasured**, because no URL has been resolved yet.
3. Whether the WebView BotGuard challenge behaves the same on a real device's WebView build as on
   the emulator's system image. The mint *succeeds* on the emulator, so this is now a smaller
   risk than it was, not a larger one.

---

## 5. Where the engineering guide and this code disagree

`kotlin-no-login-playback-engineering.md` is a good document and most of it is already done here.
Three items are **not** implemented, deliberately or not-yet:

| Guide says | This code | Verdict |
|---|---|---|
| §6 "Validate before handing a URL to the player. A 403 inside ExoPlayer is much harder to recover from." | No pre-validation | **Agreed — to build.** A `Range: bytes=0-1` probe before the player sees the URL turns a mid-song failure into a clean resolve failure. |
| §10 `ResolvingDataSource` resolving lazily inside the data source | Resolution happens *before* the player, in `YtMediaSourceFactory` | **Disagreement, deliberate.** See §2. Their design is fine for fast resolvers; a mint is not fast. The *placeholder URI* half of their advice is adopted. |
| §11 `Mutex` per videoId so one song is not resolved twice | Single-flight exists only inside the token provider | **Agreed — to build.** A queue that skips quickly can resolve the same video twice. |
| §10 `CacheDataSource` + `SimpleCache` keyed by **videoId**, not URL | Not built | **Agreed — to build.** The key point (key by id, never by URL) is the important half. |
| §10 On `PlaybackException` 403: clear cache, re-resolve with the next client, `prepare()` at the same position, max 2 retries | Not built for this route | **Agreed — to build.** `SonoraLoadPolicy` already implements exactly this shape for Deezer; the YouTube route needs its own error path. |

---

## 9. The diagnostic that answered the first unknown

For a long time a failed resolve produced only this, and nothing else:

```
VISIONOS -> playability:UNPLAYABLE | WEB_REMIX -> playability:LOGIN_REQUIRED | ...
```

Eighteen status codes, no cause. Every logger in `YouTubeMusic.kt` was
`InnerTubeLogger.NONE` - the library was narrating every decision it made and the app was
throwing all of it away. `YtDiagnostics` now records it, and the difference is immediate:

```
DEBUG PlayerClientDirector: tokenized request selected   { client=TVHTML5_SIMPLY }
DEBUG PlayerClientDirector: token fetch completed        { client=TVHTML5_SIMPLY tokenPresent=true elapsedMs=0 }
DEBUG PlayerClientDirector: tokenized response unavailable { client=TVHTML5_SIMPLY }
WARN  PlayerClientDirector: client response unavailable  { profilePresent=true tokenUnavailable=false
                                                           requestFailure=false failurePresent=true }
WARN  InnerTubeExtractor:  no playable clients
```

**What that settles**

| Question | Answer |
|---|---|
| Is the Trosic provider actually called? | **Yes.** `tokenized request selected` is the director choosing the token path. |
| Does a token get minted for that request? | **Yes.** `tokenPresent=true`. |
| Is a request even sent? | **Yes.** `requestFailure=false` - the HTTP call succeeded. |
| So why no audio? | `failurePresent=true` on a response the library then calls `tokenized response unavailable`. The token is supplied and the response is still a refusal. |

**What it means.** The gate is no longer "we have no token". It is: *we send a valid token and
YouTube still answers `UNPLAYABLE` / `LOGIN_REQUIRED`* - from this IP. That is precisely the
pattern the `must read/` kit captured from a datacenter address, and precisely not what the user
sees on a phone.

It also rules out two things I was previously guessing at:

- **Not the fast path.** `diagnostics.unavailable` only latches when *every* attempt returned
  `status == "ERROR"`; the trail contains no `ERROR` at all, so the extractor continued past its
  config-free shortcut into the full path and the full path failed too.
- **Not a missing token.** That was the leading hypothesis for several rounds and it is now dead.

**Two process lessons, both cheap and both costly to have missed.** A library that narrates its
own decisions is a diagnosis waiting to be read - silencing it is nearly always a mistake, and
`InnerTubeLogger.NONE` was silencing four of them. And a GitHub annotation is capped at 2000
characters, so appending the cause after a 2 kB status trail means nobody ever reads the cause.

## 6. Client identity reference (verified current 2026-11-26)

`metrolist-guide-comparison.md` compared the guide against the code at `fc27b78` / innertubex
`0b8a0a3` and found **every key, user agent, client id and version identical**. So the table in
`metrolist-no-login-playback.md` §4 is current and does not need re-deriving.

Unchanged and load-bearing:

| Value | Used for |
|---|---|
| `AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw` | BotGuard `GenerateIT` |
| `O43z0dpjhgX20SCx4KAo` | BotGuard request key |
| `SOCS=CAI` | consent cookie on watch pages |
| `USER_AGENT_WEB` = Firefox 140 UA | all web-class clients |

Signed-out priority order (from `PlaybackClientCatalog.kt`): **VISIONOS_0_1** (tried first, fastest
for normal audio), then `TVHTML5` (75), `WEB_REMIX` (70), `ANDROID_KIDS` (60), `WEB_CREATOR`/`WEB_KIDS`
(55), the SABR variants, `TVHTML5_SIMPLY` (42).

**Do not reorder these or tune `excludedClients` by hand.** The director already implements the
ordering and a health tracker; hand-tuning it is how a working route gets broken by a guess.

---

## 7. The next actions, in order

1. **The device run.** `docs/device-verification.md` — five questions, one command each. **Q1 is
   the whole project**: does `YtPlaybackProbeTest` report `206` with bytes on a phone?
2. **Pre-flight URL validation** (guide §6) — a `Range: bytes=0-1` probe inside `resolveFor`.
3. **Per-video single-flight** — a `Mutex` keyed by videoId in `YouTubeMusicRoute`.
4. **403 recovery with re-resolve at the same position**, mirroring `SonoraLoadPolicy`'s shape.
5. **Then, and only then, player wiring** — `resolveFor` into `PlaybackService`, the queue, and
   the UI route switch.

Steps 2–4 are worth doing before step 5 because each one converts a failure the user would
experience mid-song into one that happens before playback starts. None of them is worth doing
before step 1, because if step 1 fails the cause may make all of them irrelevant.

---

## 8. Standing rules for any agent touching this

- **Never** add a dependency to make something compile. An unresolvable dependency is a finding.
- **Never** switch client profiles or add retries to turn a red test green. The per-client trail
  is more valuable than a lucky pass.
- **Never** report a green build as a working feature. §1 is the format: say what was measured.
- **Never** construct a media3 object in a unit test.
- **Never** use a backticked test name in `androidTest`.
- **Always** run `python3 tools/check_kotlin_comments.py $(find android/app/src -name '*.kt')`
  before pushing.
- **Always** state an outcome as bytes or HTTP codes when the question is about playback.
