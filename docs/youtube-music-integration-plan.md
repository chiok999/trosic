# YouTube Music integration — plan and status

> **This document is the narrative record — how the reasoning got here, and why.**
> **For current state, decisions and open items, read [`youtube-state.md`](youtube-state.md).**
> If the two disagree, `youtube-state.md` is right and this file is stale.

Goal, in the requester's words: *"most of people in my country do not know about Deezer
and do not have Deezer account, so I'd like to also integrate this into the app."*

> **Two routes, both first-class.** A user who has a Deezer login uses it, exactly as today.
> A user who does not gets a working music app with no account, no Deezer login, no sign-up.
> Neither route is a degraded fallback for the other.

---

## 0. Where this actually stands

This document began as a proposal. It is now a record of what was built, what it cost, and
what is left — because several of its own predictions turned out to be wrong, and the
corrections are more useful than the plan was.

**Landed on `main`:**

| PR | What | Result |
|---|---|---|
| #97 | Kotlin 2.4.21, AGP 9.1.1, Gradle 9.3.1, compileSdk 37 | `innertubex` resolves, compiles, links into a release APK |
| #98 | The YouTube seam: catalogue, stream resolver, parser | 428 tests green; 88 in `:app` |

**In review:**
| PR | What | Result |
|---|---|---|
| #100 | P4 live probe, plus the two product bugs it found | 432 tests green; 92 in `:app`; probe runs live |

**The dependency wall is down, proven, not assumed.** The build reaches AAR metadata validation and
R8 minification, both of which only run after dependency resolution and Kotlin compilation
succeed. `com.github.MetrolistGroup.innertubex:v0.13.1` and its transitive `quackjs:0.1.4`
are in the APK.

**What exists now, in code:**

```
android/app/src/main/java/app/trosic/youtube/
  YtModels.kt              YtTrack, YtStreamSpec, YtCatalog, YtStreamResolver
                           — no library type appears in this file
  YtResponseParser.kt      response JSON -> YtTrack, JVM-testable, no network
  InnertubexCatalog.kt     search / related / home, via WEB_REMIX
  InnertubexStreamResolver.kt   videoId -> playable URL, via the library's client
                           director (not a hardcoded profile - see §3)
  YouTubeMusic.kt          one per process; ktor client, visitor bootstrap, the
                           extraction chain (cipher service + config parser + extractor)
```

**What is NOT built yet — the honest list:**

- No UI. Nothing on a screen calls any of this.
- No playback wiring. `YtStreamSpec` is produced but never handed to ExoPlayer.
- No queue integration, no settings toggle, no source switch between Deezer and YouTube.
- ~~Nothing has run against the live service.~~ **Superseded by P4.** The probe now talks to
  YouTube on every push to the branch, and the first live run changed two things that no
  amount of captured-shape testing could have: the client was chosen by hand and the album
  was parsed as an artist.
- **Playback does not work, and the reason is now known.** `resolve` sweeps every client
  profile and is refused: eight profiles by the PO-token gate, five that got through by
  `LOGIN_REQUIRED`. Catalogue reads work; streams do not. See §8 — this needs an
  attestation minter, and it is P5.

---

## 1. What was verified, and by what method

Sources read in full: the 677-line deep-dive, `innertubex` v0.13.1 source (tag, not `main`),
`quackjs`, Metrolist's `shared/` + DI wiring, the **rescue kit** on `main`
(`trosic-yt-rescue-kit/`, 13 files) and the **Kotlin 2.4 migration playbook** (13 pages).

| Claim | Method | Result |
|---|---|---|
| Anonymous InnerTube works, no credentials | `GET https://www.youtube.com/sw.js_data` | **HTTP 200**; `visitorData` at `[0][2][0][0][13]`; build stamp `2.20261125.00.00` (today) |
| Google blocks third-party *sign-in*, not playback | source + live fetch | Confirmed. Playback is anonymous; login is blocked. |
| `quackjs` is not native | tarball inspection | 66 `.kt`, **no** `.so`/`.c`/`CMakeLists` — pure Kotlin |
| Kotlin 2.4 is unavoidable | tag `v0.9.2` **and** `v0.13.1` catalogs | Both 2.4.x. No 2.1-compatible release exists. |
| **AGP 9 / Gradle 9 is NOT required** | kotlinlang *Configure a Gradle project* | KGP 2.4.21 supports **Gradle 7.6.3–9.7.0, AGP 8.5.2–9.3.1**. Trosic's AGP 8.10 / Gradle 8.12 are inside both. |
| JDK 21 is NOT required | AGP 9.5 release notes | Minimum JDK listed is **17**. |
| `faraday` is optional | `YouTubeCipherService.kt:37` | `remotePlayerConfigStore` nullable → falls back to `canonicalPlayerUrl` + PlayerProgram discovery |
| Only TV HTML5 is truly token-free | 31-profile dump of `PlaybackClientCatalog.kt` | Confirmed; **contradicts the kit's WEB_REMIX-first lineup** |
| ANDROID_VR dead since 2026-11 | `PlaybackClientCatalog.kt:149-153` | Confirmed verbatim: "first 512 KiB range returned HTTP 206 and the next returned HTTP 403… 2026-11-06" |
| `faraday` has **no licence** | GitHub licence API | `Not Found` — **contradicts kit + playbook, which both say GPL-3.0** |
| Trosic has no Hilt/Room/KSP/kapt | grep of every build script | Zero matches. **Contradicts playbook §3.1** ("Trosic uses Room and Hilt"). |
| Trosic has no Kotlin DSL / version catalog | `find` for `*.kts`, `libs.versions.toml` | Neither exists. **The kit's patches target files Trosic does not have.** |
| Trosic has no `composeOptions` block | grep | Nothing to delete, contrary to kit step 4 |

Two sandbox limits, stated so nobody is surprised later:

- **Direct `curl` cannot reach `jitpack.io`, `youtube.com` or `dl.google.com`** (`SSL_ERROR_SYSCALL`).
  Gradle here **cannot resolve the JitPack artifact**, and the **published AAR cannot be inspected**.
  Any build adding the dependency must be verified in CI, not here.
- The `sw.js_data` success came through a different egress path than `curl`, which is why the
  protocol is confirmed while the Maven host is not.

## 2. Why the "no login" story works (and what Google actually blocked)

InnerTube authenticates the **client application**, not a person. A request identifies itself with
`X-YouTube-Client-Name` / `X-YouTube-Client-Version` and a matching User-Agent, plus an anonymous
`visitorData` blob obtained with no credentials. No OAuth, no account, no token bound to a human.

What Google blocked was third-party apps performing a **Google account sign-in** (OAuth device/embedded
flow). That is orthogonal to anonymous playback. It means **we will never offer YouTube account
login and never will** — which is also a scheduling gift: no auth, no cookies, no cross-account
state to leak (compare the Deezer ARP-boundary work in `802b299`).

Consequences that shape the design:

- Playback URLs are signed with `sig` + `expire` (**~6 h**), bound to the client profile and the
  caller's IP — **not** to a user session. Short-lived, must be re-resolved on expiry.
- The `n` query parameter must be transformed, or throughput collapses to roughly 50 KB/s.
- Adaptive formats require `Range:` requests, which the existing `DeezerDataSource` already does.

## 3. Client profile strategy — and a correction to the rescue kit

I dumped all 31 client profiles from `PlaybackClientCatalog.kt` with their PO-token
requirements. **Exactly one class of profile is fully token-free:**

| Profile | Player PO token | GVS PO token |
|---|---|---|
| **TV HTML5** | **not required** | **optional** |
| **TV HTML5 Simply** | session required | required |
| Web Remix | not required | **required** |
| Android VR | optional | required |
| iOS / iPadOS | optional | required |
| Android Music 5.34.51 | **required** | required |

Now the correction. The rescue kit's `BLUEPRINT.md` §3 presents a "**tokenless** client lineup"
whose first entry is `WEB_REMIX`. **That is wrong.** WEB_REMIX is `webGvsRequired` — in
`PlayerClientDirector`, `gvsRequired` is computed as
`!poTokens.gvs.isSatisfiedByPremium(...)`, and when the token is missing the attempt is rejected:

```kotlin
// PlayerClientDirector.kt, token binding check
if (token == null) { ... return ClientAttemptResult(null, failure, tokenUnavailable = true) }
if (token.visitorData != visitorData || missingRequiredToken || noUsableToken) {
    logger.w("token binding rejected", details = mapOf("client" to client.clientName))
    return ClientAttemptResult(null, fallbackFailure, tokenUnavailable = true)
}
```

So a WEB_REMIX-first design with no token provider does not "work without tokens" — it fails at
the token gate and falls through. Whether it then reaches TV HTML5 depends on the fallback
strategy and the request budget. **A P1 built on that lineup would appear to work (some songs
play) while silently burning attempts**, and its failures would be misattributed.

The kit's own playbook contradicts its blueprint here: playbook §7.2 says WEB_REMIX
"needs STS plus sig/n deciphering" and lists TVHTML5 second, while the blueprint claims WEB_REMIX
is the tokenless first choice. Trusting either without reading the catalog is how a "working"
integration ends up mysteriously slow.

**Therefore (as written before P4):** the P1 default lineup is **TV HTML5 only**, with tokens
unavailable. That is the single configuration the source guarantees needs neither BotGuard nor
attestation.

### P4 correction — the reasoning above was wrong, and the live probe proved it

The table is accurate. The conclusion drawn from it was not.

The probe asked TV HTML5 for a stream and got **"Sign in to confirm you're not a bot"** — a
playability refusal. Reading the token-requirement table could never have predicted that,
because the table describes *whether a profile needs a token*, not *whether that profile is
still served*. Those are different questions, and only the second one decides whether a track
plays.

The library answers the second question too, and this is the part that was missed:
`PlaybackClientCatalog` contains a **commented-out** `TVHTML5` manifest, annotated

> "passed 0/3 cases. Player responses contained no direct or HLS audio usable by this profile."

TV HTML5 was measured by upstream against the live service and retired, and the manifest is
kept in the file as a tombstone. The probe reached the same conclusion independently, months
later, from a different codebase.

**So the real error was never which profile to pick. It was picking one.** `innertubex` ships
`InnerTubeExtractor`, which owns exactly that decision: an ordered catalogue, per-client
benchmark evidence, a health-scored fallback strategy, cipher and `n`-transform handling, SABR
support, and a retry sweep. Trosic's resolver now delegates to it and maps its result onto the
`YtStreamSpec` seam. The seam types did not change; the seam's *implementation* stopped
guessing.

The general lesson, worth stating because it cost a phase: **a static capability table is not
evidence of liveness.** Benchmark data that upstream measured beats a deduction from
requirements, and both beat a choice made by hand.

## 4. What we would depend on

```groovy
// android/app/build.gradle  (Groovy — Trosic has no .kts build scripts)
implementation "com.github.MetrolistGroup.innertubex:innertubex:v0.13.1"
// transitively brings com.github.MetrolistGroup.quackjs:quackjs:0.1.4
```

Both are **GPL-3.0**; Trosic is GPL-3.0. Attribution goes in `NOTICE` / the about screen.

`innertubex` transitively uses **ktor-client-core**, **kotlinx-serialization-json** and
**kotlinx-coroutines-core**. Trosic today uses Gson + coroutines 1.9.0 and no ktor. Those arrive
with the dependency; the coroutines version will be raised by resolution, which is the main
non-Kotlin side effect to watch in the dependency report.

### The kit's wiring would not apply cleanly

The kit ships `settings.gradle.kts` and `app/build.gradle.kts` patches. Trosic has **neither**:
every build script is Groovy (`build.gradle`), there is **no version catalog**
(`gradle/libs.versions.toml` does not exist), and repositories are declared in the root
`build.gradle` `allprojects { repositories { ... } }` — which **already lists
`maven { url 'https://jitpack.io' }`**. So:

- The `settings.gradle.kts` `dependencyResolutionManagement { repositories { maven("https://jitpack.io") { content { includeGroup(...) } } } }`
  patch must be translated, or skipped. Trosic resolves repositories from the root project and
  does **not** set `FAIL_ON_PROJECT_REPOS`, so the simplest correct wiring is a scoped
  `exclusiveContent`/`content` block on the existing JitPack entry in `android/build.gradle`.
- The `libs.versions.toml` "apply this catalog" step in the kit **cannot be applied** — there is
  no catalog to apply it to. Versions must be edited in place in `android/settings.gradle`
  (plugins) and `android/app/build.gradle` (dependencies).
- `composeOptions { kotlinCompilerExtensionVersion }` is listed in the kit as something to delete.
  Trosic **does not have it** — nothing to delete.

**What we supply** (two injectable interfaces, both designed for this):

```kotlin
InnerTubeExtractor(
    configParser  = YtConfigParserImpl(innerTube.httpClient, innerTube, /* store = */ null, logger),
    cipherService = YouTubeCipherService(innerTube.httpClient, /* remotePlayerConfigStore = */ null, logger),
    innerTube     = innerTube,
    tokenProvider = /* leaves all PO-token profiles unsatisfiable — see §3 */,
)
```

**`faraday` is optional.** `remotePlayerConfigStore` is nullable
(`YouTubeCipherService.kt:37`); with `null`, `programFor()` falls back to
`canonicalPlayerUrl(playerUrl)` and does its own PlayerProgram discovery. We therefore do not
need faraday's registry at all — which also disposes of the licensing problem, since **faraday
has no LICENSE file and no detected licence**.

One exception worth stating: the kit's `BLUEPRINT.md` §0 recommends fetching faraday's
`player_configs.json` at runtime from `raw.githubusercontent.com`. That is a **runtime**
dependency on a third-party repo with **no licence**, it makes an unlicensed artifact part of
the app's operating path, and it adds a remote-config failure mode. Skip it in P1. Pre-built
hints are a speed optimisation, and `PlayerProgram` discovery works without them.

## 5. The blocking cost — what it actually was

**This section was wrong, and the correction is the most useful thing in this document.**

The original argument was that a Kotlin-only bump would suffice, because KGP 2.4.21 supports
AGP 8.5.2–9.3.1 and Trosic's AGP 8.10 / Gradle 8.12 sit inside that range. That reasoning is
sound about *Kotlin*, and it is what CI proved first: with Kotlin 2.4.21 alone, the build was
green and all 415 tests passed.

It was wrong about the *artifact*. Adding the dependency then failed at `checkDebugAarMetadata`:

```
Dependency 'com.github.MetrolistGroup.innertubex:innertubex-android:v0.13.1' requires
  libraries and applications that depend on it to compile against version 37 or later
  of the Android APIs. :app is currently compiled against android-36.
Dependency 'com.github.MetrolistGroup.quackjs:quackjs-android:0.1.4' requires [the same]
```

A consumed AAR does not inherit its producer's `compileSdk` — unless it declares a
`minCompileSdk`, and these declare 37. My prediction that "36 is probably fine" was the one
claim I explicitly flagged as unsettleable without the artifact, and it was the claim that
broke.

There is no AGP 8.x escape. Google's API-level table puts **AGP 9.1.1** as the floor for API 37
(8.13.0 covers 36.1), and AGP 8.10 says so itself: *"the maximum recommended compile SDK
version for AGP 8.10.0 is 36."*

**The final, shipped cost:**

| | Before | After | Forced by |
|---|---|---|---|
| Kotlin / KGP | 2.1.20 | **2.4.21** | 2.4 metadata; no release readable by 2.1 |
| `kotlinOptions` | 6 files | **`compilerOptions`** | Kotlin 2.4 makes `jvmTarget: String` a hard error |
| AGP | 8.10.0 | **9.1.1** | compileSdk 37 |
| Gradle | 8.12 | **9.3.1** | AGP 9.1.1's own runtime check; *not* inferable from its version number |
| compileSdk | 36 | **37** | `minCompileSdk` in the AARs |
| `android.newDsl` | default | **false** | this build drives the old DSL in its root script |
| `android.builtInKotlin` | default | **false** | every module applies the `kotlin-android` plugin |
| `r8.optimizedResourceShrinking` | default | **false** | requires non-final resource IDs; this project pins them final |

The two AGP-9 opt-outs are deliberate. They keep that change to one variable — the AGP version
— and leave the built-in-Kotlin migration as its own reviewable step, since both flags are
scheduled for removal in AGP 10.

**Lessons worth carrying:**

1. A compatibility *matrix* answers a different question than an artifact's *metadata*. The
   matrix said "supported"; the AAR said "compile against 37". Only CI could tell the two apart.
2. AGP's own error message was the best documentation available. Both `android.r8.optimizedResourceShrinking`
   and the Gradle 9.3.1 floor came from reading what the plugin printed, not from release notes.
3. Three CI round trips were spent on the *dependency wiring*, and zero on the feature code.
   That ordering — prove the wall is down before writing anything behind it — is why the
   parser was the only thing that needed debugging.

## 6. Module shape

Mirrors the existing `core/deezer` / `core/stream` convention. Plain JVM/Kotlin, no Android types,
so it unit-tests on the JVM like `:core:deezer` (180 tests) already does.

```
android/core/youtube/
  build.gradle           // JVM + kotlinx-serialization; ktor; innertubex
  src/main/java/app/trosic/core/youtube/
    YouTubeApi.kt        // search / browse / next / getQueue wrappers
    YouTubeModels.kt     // videoId, title, artists, duration, thumbnails
    YouTubeStreamResolver.kt  // videoId -> signed audio URL, expiry, renew()
    YouTubeSource.kt     // implements the shared BrowseSource contract
```

## 7. The seams in Trosic that make this cheap

This is the good news, and it is why the job is tractable.

**7.1 Playback — the resolver already exists.**

`DeezerDataSource.kt:44` already declares an interface that is source-neutral in everything but name:

```kotlin
interface StreamUrlResolver {
    fun resolve(uri: DeezerStreamUri): ResolvedStream
    fun renew(uri: DeezerStreamUri): ResolvedStream
}
```

`renew()` is exactly what a 6-hour-signed YouTube URL needs, and `SchemeDispatchDataSource`
(`DeezerDataSource.kt:549`) already exists specifically because **routing by URI scheme was
learned the hard way**. So:

- Add a `ytmusic://` (or `ytstream://`) branch next to `trosic-stream://`.
- `YouTubeStreamResolver` implements the same contract.
- `resolve()` may block: InnerTube extraction is network-bound with an internal 30 s budget
  (`extractionTimeBudgetMs = 30_000L`). It must be called **off** the playback thread — the
  existing design already resolves lazily, so this fits.
- **Do not** install a second data source as the base of `DefaultDataSource`. The comment at
  `DeezerDataSource.kt:543-548` records that this exact mistake broke every http URL once.

**7.2 Browsing — the model is already partly source-agnostic.**

`HomePageItem` (`core/deezer/Home.kt:103`) is typed against Deezer models, **but** it already
carries `rawTitle`, `rawSubtitle`, `rawImageUrl`, `target`, `rawType`. That is a working escape
hatch for a non-Deezer shelf: YouTube rows can render through the existing cards without touching
the Deezer parsers.

Two options, and this is a judgement call worth stating clearly:

- **(a) Adapter (recommended for P1).** YouTube results → `HomePageItem` with `raw*` fields set and
  `type` chosen from the existing `HomePageItemType`. Zero changes to `:core:deezer`, zero risk to
  the 180 Deezer tests. Slight impedance mismatch on artist/album detail pages.
- **(b) Shared `BrowseSource` interface.** Cleaner long-term, but it refactors `BrowsePresenter`
  (whose `BrowseState` is a Deezer-shaped sealed interface, ~20 cases) and puts the landed Deezer
  work at risk — which is precisely the "do not ruin things" constraint.

Take (a) first. Revisit (b) only if the adapter starts creaking in three or more places.

**7.3 Blast radius: five files.**

Only `DeezerDataSource.kt`, `MainActivity.kt`, `TrosicSession.kt`, `PlaybackService.kt`,
`DesignScreens.kt` reference the Deezer client directly. The UI (`ui/LiveBrowse.kt` etc.) consumes
`BrowseState`, not the API.

**7.4 Search/home mapping.**

YouTube Music browse uses the same InnerTube endpoint with music browse ids:
`browseId = "FEmusic_home"` for the home feed (confirmed in `YouTubeBrowseOperations.kt:51`),
plus `search()` / `next()` / `getQueue()` from `InnerTube.kt`.

## 8. Phases — actual state

| Phase | Status | Notes |
|---|---|---|
| **P0** — Kotlin 2.4.21 | ✅ shipped (#97) | Green on its own; the bump that was always required |
| **P1 probe** — prove the wall is down | ✅ shipped (#97) | The probe did its job by failing informatively |
| **P0.5** — AGP 9.1.1 / Gradle 9.3.1 / compileSdk 37 | ✅ shipped (#97) | Forced by `minCompileSdk`; three CI rounds |
| **P2** — catalogue seam | ✅ shipped (#98) | `YtCatalog` + parser, 13 tests |
| **P3** — stream resolver | ✅ shipped (#98) | `YtStreamResolver`; TVHTML5, which P4 then disproved |
| **P4** — first real request | ✅ **shipped (#100)** | Probe runs live; found three bugs, two in product code |
| **P5** — PO token provider | ✅ **shipped (#101)** | Minter runs on-device; both instrumented probes pass |
| **P6a** — fetch instructions survive the seam | ✅ shipped | headers, identity encoding, range; 22 tests |
| **P6b** — route, queue entry, source factory | ✅ shipped | `YouTubeMusicRoute` exists and is reachable; 124 app tests |
| **P6c** — the player calls it | ✅ shipped | `YtMediaSourceFactory.resolveFor` wired into `PlaybackService` |
| **P7** — browse/search UI | ✅ shipped | `YtBrowseScreen` + `YtBrowsePresenter`, 12 tests |
| **P8** — source switch + settings | ✅ shipped | `MusicSource` enum, persisted by name, 11 tests |
| **P6d** — 403 recovery | ✅ shipped | `YtRecovery`, 16 tests; the retry rewrites the URI |
| **P9** — the device run | ⬜ **the only thing left** | `docs/device-verification.md` |

**P4 asked three questions and got three answers.**

- **Does the anonymous `visitorData` bootstrap work from this app's stack?** Yes. The probe
  reports `bootstrap: ok`, and search returns live rows.
- **Does WEB_REMIX return catalogue data anonymously?** Yes — five results for a search, with
  correct titles, durations and thumbnails.
- **Does the player hand back un-ciphered audio?** Not from TV HTML5, which refuses outright —
  and not from any other profile either, once the library's director tried all of them. The
  answer to the question P4 was built to ask is **neither plain nor ciphered: refused, at the
  token gate**. That is a third outcome the plan did not list, and it is the one that happened.

P4 also found the two bugs that mattered, neither of which any local test could have:

| Found | Symptom | Cause |
|---|---|---|
| Album credited as an artist | `artists=[Queen, A Night At The Opera]` | Every non-separator subtitle run became an artist; album is one of them |
| Toolchain two JVMs behind | `UnsupportedClassVersionError`, 65.0 vs 61.0 | `innertubex` is Java 21 bytecode; CI ran Gradle on 17 |

The first had a test **asserting the bug**, because the fixture carried no browse ids and so
could not express the difference between an artist and an album. That is the most useful thing
this phase produced: a green test is only evidence about what it can actually distinguish.

### The P5 result

The minter runs on a device. Two instrumented tests, both asserting against live
`youtube.com`, both passing:

| Check | Result |
|---|---|
| `TrosicTokenProvider.getPoToken()` returns a pair | ✅ non-null on-device |
| player token differs from streaming token | ✅ |
| both tokens > 100 chars | ✅ |
| a second mint neither throws nor hangs | ✅ |
| different video ids → different streaming tokens | ✅ |

Getting to that result took eleven CI runs, and only the last three tested anything.
Recorded here because the sequence is the useful part:

1. `reactivecircus/android-emulator-runner` failed three times inside its own startup,
   before its `script` ran. No log, no output, one exit code.
2. Driving the emulator directly fixed that, and revealed that the AVD was being created
   in one step and looked for in another - `Unknown AVD name [test]`.
3. The androidTest source set did not compile, for a reason unrelated to any of this:
   **DEX below version 040 forbids spaces in a SimpleName**, and this repo names tests with
   backticked sentences. Legal Kotlin, fine for JVM tests, fatal for an instrumented one.
4. Then the job went green twice while testing nothing. The first time a boot loop never
   asserted; the second time the gate read `System.getenv`, which on a device can never see
   the CI runner's environment, so both tests silently skipped. An assumption skip exits 0.

The workflow now parses the results XML and fails when anything was skipped, which is the
check that would have caught three of those four.

**The one real minter bug it found:** `mint()` gave connection and minting a single
35-second budget. Starting the process, the WebView and the BotGuard script is most of that
on an emulator, so the first mint timed out and the second passed - the same commit failing
and passing on consecutive runs. Connection setup and the mint now have separate deadlines.

### The P4 result, in full

The probe's client trail is the whole answer, so it is worth reading rather than summarising.
Across 37 attempts:

| Outcome | Count | Meaning |
|---|---|---|
| `playability:LOGIN_REQUIRED` | 5 | YouTube answered, and asked for an account |
| `selection:GVS PO-token provider unavailable` | 8 | Refused **before** a request: needs an attestation token this app cannot mint |
| `selection:content type unsupported` | 5 | Kids / VR profile, cannot serve ordinary music |
| `playability:UNPLAYABLE` | 2 | VisionOS profile, content refused |
| `response_shape:` all-absent | 1 | A client was let through and returned no media at all |

The two dominant categories are not "network" and not "availability". They are **the token
gate**, hit by eight profiles before they ever sent a request, and **login required**, hit by
five that did.

**This inverts the premise of this document.** §2 says, correctly, that Google blocks
third-party *sign-in* and not playback. §3 then reasoned from a capability table that a
token-free route must therefore exist. The first is still true — nobody has to sign in to
Trosic — but the second does not follow, and P4 measured the gap: anonymous YouTube Music
playback in late 2026 wants **a PO token, which is not a login**. It is an attestation the
client mints for itself.

So the "no account" promise holds. What does not hold is "no attestation".

**What this means for P5.** The route does not need a different profile — every ordinary one
needs the token. It needs a **token provider**: a WebView that runs BotGuard and returns the
token to the extractor. Metrolist ships one, 819 lines across three files, living in its app
module rather than in `innertubex` — so it is copyable-under-GPL but not obtainable from the
dependency. `innertubex` does ship the JavaScript side (`potoken/PoTokenJavaScript.kt`), which
is what makes a thin port tractable.

Until that exists, the honest state of the YouTube route is: **catalogue works, playback does
not.** Search and browse return live data; resolve sweeps the catalogue and is refused.

**What P5 must not do** is add profiles or retries hoping one slips through. The trail shows
they do not, and a speculative change that appears to work on one track would hide a gate that
refuses most.

### What the Metrolist-on-device evidence settles, and what it moves

A user running Metrolist anonymously for 24 hours with no failures is stronger evidence than
anything in this document. It settles the questions this plan had been hedging:

| Question | Answered |
|---|---|
| Can anonymous playback work at all, from an ordinary IP? | **Yes** — 24 hours, live |
| Are the ported minter semantics sound? | **Yes** — this is their logic, unmodified, and it is in production |
| Is the token gate really the only wall? | **Yes** — same extractor version, same client profiles |
| Is SABR going to be forced? | **Not in a day of ordinary use**, though the path exists |

It also moves the risk. With the algorithm proven, the remaining failure modes are all
plumbing, and they all sit exactly where this port is thinnest:

**The media request, not the token.** Metrolist's direct path builds its own request:

```kotlin
requestHeaders.forEach { (name, value) -> header(name, value) }   // the extractor's headers
.header("Accept", "*/*")
.header("Accept-Encoding", "identity")                            // gzip breaks seeking
.header("Range", "bytes=$start-$end")                             // bounded, always
```

Trosic's `YtStreamSpec` carries only `url/headers/expiresAt/mimeType/clientProfile`. The
extractor hands over five more fields that the port drops:

| Field | Why dropping it is a risk |
|---|---|
| `contentLengthBytes` | Range needs a known total to bound a chunk |
| `requireBoundedRange` | The extractor is saying *this stream demands bounded ranges* |
| `rangeChunkSizeBytes` | Chunk sizing; YouTube throttles long reads |
| `useRangeChunks` | Explicitly requests chunked ranged reads |

And the header gap is worse than a missing field: `PlaybackService` installs a factory whose
`DefaultHttpDataSource` sets **Deezer's** `User-Agent` globally. Left as-is, a YouTube media
request would go to `googlevideo.com` carrying a Deezer UA — one of the four header classes
the deep-dive says the CDN rejects.

**This is the concrete P6 risk, and it is now the single most likely reason P6 fails while
looking like a token problem.** Mitigation is small and belongs in the resolver: carry all
five fields through `YtStreamSpec`, and give the YouTube path its own data source that sets
the extractor's headers plus `Accept-Encoding: identity`, rather than reusing Deezer's.

### P6a result — the fetch instructions now survive the seam

Built and green, with 22 new JVM tests (114 in `:app`, up from 92):

| Piece | What it does |
|---|---|
| `YtMediaRequest` | carries the extractor's headers, range flags, size and chunk size; applies `Accept-Encoding: identity` |
| `YtRange` | the ranged-read arithmetic, Android-free so it is testable |
| `YtMediaDataSource` | a media3 `DataSource` that sends those headers instead of inheriting Deezer's user agent |
| `YtStreamSpec.media` | the seam no longer drops four of the nine fields |

Three bugs were found while doing it, all in the new code and all before a device was
involved, which is the point of building this layer where it can be tested:

1. **A KDoc containing a wildcard media type closed itself.** `*/*` contains `*/`, so the
   comment ended mid-sentence and the compiler reported twenty lines of "Expecting a top
   level declaration". Brace counting cannot see this, because the braces genuinely balance.
   `tools/check_kotlin_comments.py` now lexes the files properly and runs in CI.
2. **`DataSpec.withLength` does not exist** in media3 1.11.1; `buildUpon().setLength()` does.
3. **`com.sun.net.httpserver` is not on the Android unit-test classpath.** Replaced with a
   plain `ServerSocket`, which is stricter anyway: it sees the bytes on the wire, so a header
   sent twice is visible rather than merged.

And one that predates this work: `kotlinx-coroutines-test:1.11.0` was declared for androidTest,
is not used by anything, and does not exist on Maven Central. It only failed once the
androidTest classpath actually had to resolve.

### P6b result — the route has a caller

| Piece | What it does | Where it stops |
|---|---|---|
| `YouTubeMusicRoute` | `create` / `resolve` / `prewarm` / `close` | no player, no UI |
| `YtMediaItem` | `YtTrack` → queue entry with metadata | decision is pure, construction needs a device |
| `YtMediaSourceFactory` | resolves off the player thread, returns a `MediaSource` | nothing calls it yet |

`create()` returns null rather than throwing when the client cannot be built. A phone that
cannot host a WebView should lose the YouTube route and keep Deezer; the route that already
works for existing users does not get to be broken by a new one failing at construction.

Resolution is deliberately **not** in a `DataSource`, unlike Deezer's. A YouTube stream needs a
mint, and a mint binds a service and runs JavaScript in a second process - tens of seconds
cold. A media3 `DataSource.open` runs on a loading thread behind a read timeout, so blocking
there surfaces as a generic source error instead of "the minter is starting".

Ten more JVM tests, and one lesson worth recording: **a unit test on this project may not
construct a media3 object.** `MediaItem.Builder.setUri` calls `android.net.Uri.parse`, which is
an unimplemented stub on the JVM, so all ten failed with `Method parse in android.net.Uri not
mocked`. The mapping is now a pure `YtQueueEntry` and only the builder call needs a device.

### What is still unproven

The header and range logic is tested; the **composition is not**. Nothing has yet taken a
resolved `YtStreamSpec` and played it. That is still the P6 exit criterion, and it still needs
a device or a real track.

### Deliberate non-goals, still

- No Google account login, ever. Google blocks third-party sign-in and it is not needed.
- No `faraday` registry. It has no licence, and the cipher service works without it.
- ~~No SABR.~~ **Superseded by P4.** That was the right call for a hand-written resolver:
  declining SABR is readable, half-implementing it is not. But the extractor implement SABR
  properly - bootstrap, remuxing, the lot - so declining it would now mean declining working
  code that already ships. Trosic does not speak SABR itself; it delegates to something that
  does, and the "don't half-implement a protocol" principle is honoured rather than dropped.

## 8.5 What the `must read/` kit settles — and one finding that matters

The kit contains a second, unrelated prototype (`com.agon.app`) plus captured evidence from
running its search against live YouTube. It resolves an ambiguity this plan has carried.

**`playback_audit.png` and `standard_player_audit.png` are both YouTube's interstitial:**

> Sign in to confirm you're not a bot

One from an embedded player, one from the standard watch page, both captured from a datacenter
IP. **Search works from that IP; playback does not.** The agon prototype therefore never
attempts YouTube playback at all - it searches `music.youtube.com/youtubei/v1/search`
anonymously and then plays a 30-second **Apple iTunes preview** (`previewUrl`, host-locked to
`itunes.apple.com` / `mzstatic.com`, with strict title and artist matching so a tribute band or
a live version is never substituted). Its own error text is the honest summary:

> No matching audio preview is available for this recording. Full-track playback still requires
> YouTube.

So the kit's position is: **search is fine anonymously; full playback is what the BotGuard
chain exists for, and it needs a real device behind a normal IP.**

**This is consistent with the user's own evidence and with everything in this plan.**
Metrolist plays for them on a phone on a mobile network. The kit's screenshots are from a
server. Neither observation contradicts the other, and together they locate the variable
precisely:

> It is not the code and it is not the token. **It is where the request comes from.**

Consequences, all of which change what "done" means:

| Question | Answer |
|---|---|
| Can the sandbox or CI prove playback? | **No.** The CI emulator has the same datacenter IP that produced those screenshots. |
| Can a local Android Studio on a home connection prove playback? | **Yes, and it is the only place that can.** |
| Should the app detect this state? | **Yes.** "YouTube is asking this network to sign in" is a truthful message; a silent 403 is not. |
| Is the Apple-preview path a fallback worth having? | **It is a different product.** 30-second clips are not music playback, and the user asked for playback. Not adopted, but recorded. |

### The five things only a device on a real network can answer

Written down so they are asked once, from a machine that can answer them:

1. Does `YouTubeMusicRoute.create(context)` return non-null, and does `hasAttestation` say true?
2. Does `resolve(videoId)` return a **non-null URL**, or throw with `LOGIN_REQUIRED`? This is
   the P4 gate, asked a fourth time, from a network where the answer may be different.
3. **What is in `spec.headers` and `spec.media`?** The port claims to carry the extractor's
   user agent, `Accept-Encoding: identity`, and the range flags. Those are the values this
   port has never seen on a successful resolve.
4. Does a `Range: bytes=0-1048575` request for `spec.url` return **206** with **non-zero
   bytes**, using exactly `spec.headers`? That is P5's exit criterion.
5. Does media3 play it - does `YtMediaSourceFactory.resolveFor(item)` produce a source that
   reaches `STATE_READY`, and does the notification show the right artwork and artist?

## 9. Risks — revisited after the build

The original table had eight rows. Four of them are now settled, one was wrong, and three are
live. Rewriting it rather than leaving stale predictions in place:

**Settled by doing it:**

| Risk | Outcome |
|---|---|
| "P0 toolchain bump cascades into Compose/AGP breakage" | **Did not happen.** Kotlin 2.4.21 on AGP 8.10 / BOM 2024.09.03 built green first try, all 415 tests. |
| "JitPack artifact fails to resolve" | **Did not happen.** Resolved on the first CI run. |
| "JitPack build breaks" | Not hit; `v0.13.1` is immutable, so this is about future versions. |
| "AAR demands compileSdk 37" | **Happened** — see §5. Predictable, and predicted. |

**Wrong, and worth naming:** I called the Compose runtime mismatch "the one real risk" and
planned a BOM bump for it. It never appeared. The build compiled and the 428 tests passed on
the existing BOM. That was caution about a failure mode that did not materialise, and it cost
nothing to leave alone — but it is worth recording that the risk I rated highest was the one
that did not bite, while the one I rated "probably fine" is the one that did.

**Live:**

| Risk | Likelihood | Mitigation |
|---|---|---|
| First live request behaves differently from captured shapes | **High — untested** | That is exactly what P4 is for |
| TV HTML5 starts returning ciphered URLs only | Medium | Resolver refuses rather than plays a broken URL; adding `ExtractionCipherService` is the next step and is already parameterised |
| TV HTML5 profile closed entirely | Medium | Then no token-free profile remains; P2 becomes BotGuard, not optional |
| A future `innertubex` tag needs newer AGP again | Medium | Versions are pinned exactly; upstream moves on its own schedule |
| Someone "helpfully" migrates AGP built-in Kotlin mid-project | Medium | The two opt-out flags are documented in `gradle.properties` with the reason |
| `android.newDsl` / `builtInKotlin` removed in AGP 10 | Certain, eventually | Scheduled work, not forgotten — recorded in the properties file |

## 10. Legal position, honestly

- **Copyright/licence:** clean. Trosic is GPL-3.0; `innertubex` and `quackjs` are GPL-3.0.
  Attribution in `NOTICE` + the about screen, and modified-file notices if we patch anything.
- **`faraday`:** **no LICENSE file, no detected licence** (verified via the API: licence
  `Not Found`). The rescue kit and playbook both assert it is GPL-3.0 — **that is incorrect**.
  Nothing in this plan vendors it or fetches its registry, so we never distribute or depend on it.
  If a future phase wants its hints, that is a licensing conversation first.
- **YouTube Terms of Service:** anonymous extraction almost certainly violates them. Same
  position Metrolist is in. A decision for the project owner, not something a plan can make safe.
  It matters for any Play Store ambition; it does not change the code's GPL status.
- **No third-party server in the path.** `visitorData` goes to Google; nothing goes to Metrolist.

## 11. Open questions — for the next step, not this one

Nothing here blocks the work already merged. These are the decisions that shape P5/P6:

1. **Where does the YouTube route appear in the UI?** The brief says a user with no Deezer
   account must get music without knowing what Deezer is. That argues for a first-run choice
   ("sign in to Deezer" / "just listen"), not a toggle buried in settings.
2. **How are favourites handled without an account?** There is no Google account to sync to,
   so a favourite on this route is device-local or it is nowhere. That is a product decision,
   not a technical one.
3. **What happens when YouTube breaks?** It will. The honest options are a clear error, or a
   silent fall back to "this route is unavailable" — and the first is better than the second.

## Appendix — reference map

| Need | Source |
|---|---|
| `visitorData` bootstrap | `https://www.youtube.com/sw.js_data` → `[0][2][0][0][13]` (fetched live, HTTP 200) |
| Home feed browse id | `YouTubeBrowseOperations.kt:51` — `FEmusic_home` |
| Token-free profile | `PlaybackClientCatalog.kt` — `TV HTML5` (`webPlayerNotRequired` + `webGvsOptional`) |
| Token rejection logic | `PlayerClientDirector.kt` — `missingRequiredToken` / `tokenUnavailable` |
| Cipher opt-out | `YouTubeCipherService.kt:37` — nullable `remotePlayerConfigStore` |
| Dependency coordinates | `Metrolist gradle.properties:42`, `shared/build.gradle.kts:329` |
| ANDROID_VR 403 note | `PlaybackClientCatalog.kt:149-153` — dated 2026-11-06, `PROBE_ONLY` |
| Playback seam | `DeezerDataSource.kt:44`, `:549` |
| Browse model | `Home.kt:103` — `raw*` fields |
| Existing policy constants | `PlaybackPolicy.kt`, `PlaybackRetry.kt` |
| KGP ↔ Gradle ↔ AGP ranges | kotlinlang.org *Configure a Gradle project* (2.4.20–2.4.21 → Gradle 7.6.3–9.7.0, AGP 8.5.2–9.3.1) |
| AGP 9 built-in Kotlin / new DSL | AGP 9.x release notes + migration reports |
| AGP minimum per API level | `developer.android.com/build/releases/about-agp` — API 37.0 → AGP 9.1.1; 36.1 → 8.13.0 |
| The seam in code | `android/app/src/main/java/app/trosic/youtube/` (5 files) |
| Parser tests | `android/app/src/test/java/app/trosic/youtube/YtResponseParserTest.kt` (13) |
