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
| **Player wiring** | ✅ **Wired.** `PlaybackService` installs `YtPlaybackSources`, which routes `yt-media://` items through `resolveFor` and delegates every other item to the Deezer factory untouched. |
| **Browse/search UI (P7)** | ✅ **Built.** `YtBrowseScreen` + `YtBrowsePresenter`: search, anonymous home feed, related tracks. Reachable from the app (see P8). **Never rendered on a device.** |
| **Source switch (P8)** | ✅ **Built.** `MusicSource` persisted in `settings.json` as an enum name; the switch appears in Settings **only when the build can actually offer YouTube**, and the stored choice is honoured only if it can be. |
| **Pre-flight validation** | ✅ Built and tested. `YtStreamValidator` asks the CDN for one byte before any player sees the URL, so a refused stream fails on the resolve path with a status code instead of mid-track as a silent skip. **Now reachable from the device probe** — see below. |
| **Single-flight resolve** | ✅ Built and tested. `YtResolveGate`: one video resolves once, no matter how many callers arrive at the same time. |
| **403 recovery** | ✅ Built and tested. `YtRecovery`: a 403/410 drops the cached URL and resolves again, two attempts per track, restored when a track plays. **The retry rewrites the queue entry's URI** — see §3, because the obvious implementation is a silent no-op. |

**The single most important sentence in this project:** everything is built, tested and green,
and no audio has ever played. **206 app tests passing** says the pieces compose in a test; it does
not say a song comes out of a speaker.

**There is now something to install.** `v1.9.0-test.1` (versionCode 39) is published as a
**prerelease** with an APK signed by the project key, so the device run no longer needs a build
machine or Android Studio — see `docs/device-verification.md` Q3. Two properties were verified on
the published artifact rather than assumed: `tools/check_r8_bridge.py` confirms the PO token
JavaScript bridge survived R8 (it would otherwise fail only on a phone, and would have read as
"YouTube is broken" rather than "our bridge was shrunk"), and the signature matches
`EXPECTED_CERT_SHA256`. Because GitHub excludes prereleases from `/releases/latest` — the endpoint
`AppUpdateNotifier` reads — the build is downloadable by choice and offered to nobody who already
has the app.

**On promotion.** Tagging v1.9.0-test.1 made versionCode 39 a shipped version, and the release gate
correctly refuses to let this branch keep claiming it. The branch therefore sits at 40 / `1.9.0`;
tagging `v1.9.0` publishes that same code as a stable release to whoever's device run passed. That
is one tag push, and it is deliberately not done here: the promotion is the step that says the
route works, and only a phone can say that.

**What P7 and P8 changed, precisely.** Every layer now exists end to end: a switch in Settings
selects the route, `YtBrowseScreen` searches and lists tracks, tapping one builds a `yt-media://`
queue through `YtMediaItem.playableOf`, and `YtPlaybackSources` turns each entry into a stream.
**Nothing in that chain has ever run on a device.** Compiling and passing 206 JVM tests says the
pieces agree with each other; it says nothing about whether a song comes out.

**The remaining unknown is now narrow and testable**: on a phone, does `route.resolve(videoId)`
return a `googlevideo.com` URL that the CDN will serve? Everything else is built.

**The second most important sentence:** on the CI runner the CDN is never even asked, because
resolution is refused before a URL exists (see §9). So:

- `YtStreamValidator` is proven against **a real HTTP server on loopback** (7 behaviours: 206 with
  a byte, headers on the wire, 403, an empty 206, a closed port) and against **nothing on the
  public internet**.
- `YtResolveGate` is proven against **JVM concurrency tests** and a model of its own algorithm,
  and has never deduplicated a real resolve.

`YtPlaybackProbeTest` now calls `YtStreamValidator.probe()` directly — the same function playback
calls — so the device run is the first thing that will exercise it against a googlevideo host.
Configured, correct by construction, and unexercised in practice are three different states, and
this document's job is to keep them apart.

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

### In the resolve path (the pre-flight and single-flight layer)
| Bug | Symptom | Fix |
|---|---|---|
| `computeIfAbsent` used to install a job whose completion handler **modifies the map** | `IllegalStateException: Recursive update`, thrown from inside the resolve for **every track that fails fast** — i.e. every unavailable video, which is the common case. Only the test that let a body throw immediately found it; every other test held the job open with a latch. | Both map operations now happen while the job is `CoroutineStart.LAZY` and has never started. An unstarted coroutine cannot already be complete, so the handler cannot fire inline inside `putIfAbsent`. |
| `join(key, start: () -> suspend () -> T)` — one wrapper more than needed | Every call site read `join(key) { { work() } }`, and a bare `async { }` around it could not infer `T`. Eleven compile errors, none of them in code that was wrong. | `start: suspend () -> T`. A suspend lambda is already lazy; the extra wrapper bought nothing. |
| Retry table duplicated in the validator and the exception | Two places to change, one of them certain to be forgotten | One table, on `YtResolveFailure.retryable(status)`; the validator only classifies |
| Retry re-prepared the **same** `MediaSource` | Dropping the cache and calling `player.prepare()` again changes nothing: `prepare()` re-prepares the source the player holds, and `createMediaSource` is not called again. `replaceMediaItem` is not a fix either — read from `ExoPlayerImpl`/`ProgressiveMediaSource`, ExoPlayer reuses the source whenever `canUpdateMediaItem` is true, i.e. whenever the URI is unchanged, and `yt-media://<id>` never changes. The entire recovery would have been a no-op that logged a retry. | The retry rewrites the entry to `yt-media://<id>?r=<attempt>`: same scheme and same `mediaId`, but a URI the old source cannot claim. |
| The re-resolve reused `retryJob` | `handlePlayerError` returns early while `retryJob` is active, so the re-resolve would have blocked the very error handling it needs to fall back into — a failure arriving mid-resolve dropped silently, track stalled, no decision made. | Its own `reResolveJob`, cancelled alongside the others and on every track change, with a guard so a second error cannot start a competing resolve. |
| A comment claimed the failed-resolve branch handed off to the arbiter; it only logged | A re-resolve that cannot resolve has spent the allowance, so nothing decided anything and the track sat in an error state forever. | It calls `perform(arbiter.onFailure(...))` now. |
| A local function in a composable called two functions declared **below** it | `Unresolved reference 'toast'`, then the same for `runHaptic`. Kotlin local functions do not forward-reference. | The block moved below `toast`; the haptic call is inlined. The whole addition was then checked mechanically for forward references rather than re-read. |
| `route.catalog` reached for a property that did not exist | `Unresolved reference 'catalog' on receiver of type 'YouTubeMusicRoute'` — the catalogue is on `YouTubeMusic`, which is private to the route. | Exposed on the route, which is the route's surface. Reaching through would make the UI depend on the object that owns the minter's lifecycle. |
| `AtomicBoolean` used to guard route creation | It flipped **before** creation finished, so a second thread mid-create read a null route and concluded the build has no YouTube - while the first thread went on to create one. The player would then refuse a route that exists. | Three states under a lock: unknown, created, unavailable. "Attempted and failed" is a real state; a release resets to unknown. |
| `YtResolveCache` computed the "unknown expiry" deadline from `now()` inside the predicate | A spec with no known expiry would have been kept **forever**, because `now < now + ttl` is true at every instant. The test written alongside it asserted the correct behaviour and **failed against the buggy code in the model** rather than in CI — the arithmetic is testable without Kotlin. | Deadline computed once, at insertion, and a second test pins that reads do not extend it. |
| `YtResolveFailure(what, retryElsewhere)` positionally | The Boolean landed in the `cause` slot. Failed to compile **only because the parameter order happened to put `cause` second** | Named arguments at every multi-argument call site |

### In the build
| Bug | Symptom | Fix |
|---|---|---|
| KDoc containing a wildcard media type | `*/*` contains `*/`, so the comment **closed itself** and the compiler emitted a cascade from the wrong place. Brace counting cannot see it — the braces genuinely balance. | Prose instead, plus `tools/check_kotlin_comments.py` as a CI step. Verified against a synthetic broken file. |
| `DataSpec.withLength` | Does not exist in media3 1.11.1 | `buildUpon().setLength()` |
| `com.sun.net.httpserver` imported in a unit test | `Unresolved reference 'sun'` — not on the Android test classpath | Plain `ServerSocket`, which is stricter: it sees bytes on the wire |
| `kotlinx-coroutines-test:1.11.0` declared for androidTest | **Does not exist on Maven Central**, and nothing used it. Failed only once androidTest had to resolve. | Removed |
| `junit` not declared for androidTest | `androidx.test.ext:junit` declares it `compileOnly`, so D8 dexed `AndroidJUnit4` without the JUnit types it extends | Explicit `androidTestImplementation 'junit:junit:4.13.2'` |
| `import androidx.media3.exoplayer.source.LoadErrorHandlingPolicy` | Unresolved; the class is in `...exoplayer.upstream`. One wrong import produced **five** errors, four of them looking like a design problem ("does not implement abstract members", "overload ambiguity"). | Imported from `upstream`. The repo already had the correct import in `SonoraLoadPolicy.kt` — it should have been looked up rather than recalled. |
| `MediaSource.Factory` implemented by hand from memory | `Class 'YtPlaybackSources' is not abstract and does not implement abstract member:` **and then nothing** — GitHub truncates the annotation exactly where the member's name would be. Guessing again would have been a third round. | `MediaSource.Factory by delegate`. Kotlin's interface delegation forwards every member not overridden, so a media3 release that adds one cannot break it. |
| `tools/check_kotlin_comments.py` did not lex **backtick identifiers** | A test name containing an apostrophe (`` `the 429 is not the client's fault` ``) opened a phantom char literal and the scanner reported an *unterminated block comment* on a file with nothing wrong with it. | Backtick handling added, then the tool was checked **both ways**: a clean file with an apostrophe and a wildcard inside a string passes, a wildcard inside a KDoc is still caught. A checker that cries wolf gets ignored. |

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

1. **The device run — still the whole project.** `docs/device-verification.md`, five questions,
   one command each. **Q1 is the question**: does `YtPlaybackProbeTest` report `206` with bytes
   on a phone? Everything below is worth nothing if the answer is no, and nothing above proves
   it is yes. CI cannot answer it: the runner's address is refused before a URL exists (§9).

2. ~~Pre-flight URL validation~~ — **done**, `YtStreamValidator`: 16 tests, of which 5 run
   against a real HTTP server on loopback, and the device probe now calls the same `probe()`.
3. ~~Per-video single-flight~~ — **done**, `YtResolveGate`, 10 tests. (Implemented as a gate
   rather than a mutex around the route; see §3 for why the two-lock version was replaced.)
4. ~~403 recovery with re-resolve at the same position~~ — **done**, `YtRecovery`, 16 tests. It
   does **not** mirror `SonoraLoadPolicy`: that policy reads 403 as EXPIRED, which is right for
   Deezer's self-renewing data source and wrong here. The YouTube branch hooks in ahead of the
   arbiter and rewrites the queue entry's URI so ExoPlayer builds a new media source.
5. ~~Player wiring, browse UI, source switch~~ — **all done.** `YtPlaybackSources` (P6c),
   `YtBrowseScreen` + `YtBrowsePresenter` (P7), `MusicSource` + the Settings switch (P8).

**What is actually left.** Not much, and the order is short:

- **The device run.** Unchanged, still first, still the only thing that answers the question.
  Everything else on this page is built and unexercised on a device.
- ~~**403 recovery at the same position**~~ — **done**, `YtRecovery`, 16 tests. Note that
  `SonoraStream.trouble` already reads 403 as `EXPIRED`; that stays correct for Deezer and the
  YouTube branch is what needed adding.
- **Library sync** — still undefined rather than unbuilt. The Deezer route has no sync either, so
  this needs a definition before it is a task.

**And one thing that is now the only engineering-guide item left undone:** the guide's cache
(§10) suggests a `SimpleCache` keyed by videoId. Nothing in this app uses one, so `.evict` calls
into a URL cache rather than a byte cache. Fine for now — a byte cache is a memory/disk policy
decision, not a correctness one — but it is listed here so it is not rediscovered as a surprise.

Steps 2–4 convert a failure the user would experience mid-song into one that happens before
playback starts. 2 and 3 are in; 4 is the remaining one of that group.

**A caution about steps 2 and 3.** The validator has been run against a loopback HTTP server, so
its request is real; it has never been run against a googlevideo host. The gate has never
deduplicated a real resolve. Treat both as unvalidated until the device run exercises them — that
is why step 1 is above them and not merely first. See the table in `docs/device-verification.md`
for what a disagreement between the probe and the follow-up fetch means.

---

## 8. Standing rules for any agent touching this

- **Never** add a dependency to make something compile. An unresolvable dependency is a finding.
- **Never** switch client profiles or add retries to turn a red test green. The per-client trail
  is more valuable than a lucky pass.
- **Never** report a green build as a working feature. §1 is the format: say what was measured.
- **Never** construct a media3 object in a unit test.
- **Never** use a backticked test name in `androidTest`.
- **Always** run `python3 tools/check_kotlin_comments.py $(find android/app/src -name '*.kt')`
  before pushing, and **read its output** — piping it into a `&&` chain or a `;` will push a file
  it just complained about. It happened in this session.
- **Always** state an outcome as bytes or HTTP codes when the question is about playback.
- **When a test fails on a concurrency bug, fix the algorithm and then model it.** A model is not
  a compiler, but it catches invariant errors for free: the `computeIfAbsent` bug and the
  `join` signature were both reproduced in a twenty-line model before another CI round was spent.
  Model the dispatcher too — coroutine bodies do not run before the call returns, and a model
  that runs them synchronously reports failures in code that is correct.
- **A local function cannot call one declared below it, and the compiler will not warn.** In a
  large composable, declare helpers before their callers, and check a new block for forward
  references mechanically after writing it.
- **A test suite built on latches will not find a bug that needs an instant failure.** Every gate
  test held the work open; the one that let a body throw immediately found a bug that would fire
  on every unavailable video in production. Keep at least one test per concurrent class where the
  work finishes *before* anything can observe it.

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
