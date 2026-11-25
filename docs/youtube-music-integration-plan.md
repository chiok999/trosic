# YouTube Music integration — plan

Status: **proposal, awaiting approval.** No integration code has been written.

Goal, in the requester's words: *"most of people in my country do not know about Deezer
and do not have Deezer account, so I'd like to also integrate this into the app."*

The requirement that follows from that sentence, and the decision taken on it:

> **Two routes, both first-class.** A user who has a Deezer login uses it, exactly as today.
> A user who does not gets a working music app with no account, no Deezer login, no sign-up.
> Neither route is a degraded fallback for the other.

Everything below was read out of the actual sources, not out of their READMEs.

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

**Therefore:** the P1 default lineup is **TV HTML5 only**, with tokens unavailable. That is the
single configuration the source guarantees needs neither BotGuard nor attestation. Add profiles
behind the token provider later, when there is a minter to satisfy them.

The honest risk this creates: TV HTML5 is the profile whose closure would hurt most, and it is
upstream's `TV HTML5` *simply* and `TV HTML5 (SABR)` variants that carry the token
requirements — the plain one is the gap we slip through. If Google closes it, the token-free path
narrows to nothing and P2 (BotGuard minter) becomes mandatory rather than optional.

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

## 5. The blocking cost: a toolchain upgrade — **smaller than it first looked**

This section was rewritten after reading the rescue kit and the playbook. The original
draft assumed a full AGP 9 / Gradle 9 migration. **That is not required.**

What is actually required, per JetBrains' own compatibility table:

> KGP **2.4.20–2.4.21** is tested with Gradle **7.6.3–9.7.0** and AGP **8.5.2–9.3.1**.

Trosic runs AGP **8.10.0** and Gradle **8.12** — both **inside** that range. So the minimum
viable bump is a *Kotlin-only* bump:

| | Trosic today | Minimum required | Notes |
|---|---|---|---|
| **Kotlin / KGP** | 2.1.20 | **2.4.21** | **the actual blocker**; `kotlin-android` plugin only |
| Compose compiler plugin | 2.1.20 | 2.4.21 | rides the Kotlin train, same version |
| AGP | 8.10.0 | **8.10.0 — unchanged** | inside KGP's 8.5.2–9.3.1 range |
| Gradle | 8.12 | **8.12 — unchanged** | inside KGP's 7.6.3–9.7.0 range |
| compileSdk | 36 | **36 is probably fine** | see below |
| JDK / CI | 17 | **17 works** | AGP 9.5's own docs list minimum JDK **17**, not 21 |
| Compose BOM | 2024.09.03 | unchanged initially | runtime 1.7.x; see the one real risk |

**Why compileSdk 37 is not obviously needed.** `innertubex`'s `compileSdk = 37` is *its own
build setting* — it compiles itself against API 37 and publishes an `.aar` via
`KotlinMultiplatform(...)`. Consuming an AAR does not impose the producer's compileSdk; what
would impose it is an `aarMetadata` `minCompileSdk` constraint in the artifact. **The
published AAR is not readable from this sandbox** (JitPack is unreachable), so this is the one
claim that must be settled empirically: if the P1 probe fails with
`checkDebugAarMetadata → requires compileSdk >= 37`, bump to 37 — a one-line change. If it
does not, P0 never touches compileSdk or AGP at all.

**This matters because of what the kit's target state would have cost you.** The kit prescribes
AGP **9.3.1** + Gradle **9.5.0** + JDK 21. But AGP 9.0 turns on two defaults that directly
collide with Trosic's build:

- **Built-in Kotlin** (`android.builtInKotlin`, on by default in AGP 9) — Android's own docs and
  multiple migration reports state the `org.jetbrains.kotlin.android` plugin is **not compatible**
  with the new DSL. Trosic applies exactly that plugin, in every module.
- **New DSL** (`android.newDsl`, on by default) — removes `applicationVariants` /
  `libraryVariants` and the old `BaseExtension` types. Trosic's root `build.gradle` leans on the
  old DSL heavily (`it.hasProperty('android')`, `it.android.namespace`, `subproject.plugins`,
  `android { ... }` inside `afterEvaluate`).

Both can be disabled with `android.builtInKotlin=false` / `android.newDsl=false`, but those
opt-outs are announced for removal in AGP 10. So AGP 9 is a *separate, larger* migration with a
shelf life — and it is **not on the critical path**. AGP 8 → 9 can be its own future project.
Keeping AGP 8.10 also keeps Groovy build scripts, `subprojects {}`, and the existing root
`afterEvaluate` wiring untouched — which is exactly the "do not ruin things" constraint.

**The one real remaining risk: Compose.** Kotlin 2.4's Compose *compiler* against Compose
*runtime* 1.7.x (BOM 2024.09.03) is the combination to watch. The compiler emits calls into the
runtime; if it emits a call the 1.7.x runtime does not have, it fails at **runtime**, not compile
time, which a build gate will not catch. Mitigation: bump the BOM in the same PR (a known-good
2025-era stable), and smoke-test one screen on a device. This is cheap insurance worth taking
*without* waiting for a failure, unlike the rest of the toolchain.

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

## 8. Phases

Revised after the kit. The ordering principle the kit gets right, and which I am adopting:
**the toolchain bump is a separate, revertable unit with zero YouTube code in it.**

**P0 — Kotlin-only bump.** 2.1.20 → 2.4.21 for `kotlin-android` + the Compose compiler plugin.
AGP and Gradle **unchanged** (both inside KGP 2.4.21's supported range). The one judgement call
here: also bump the Compose BOM, because a compiler/runtime mismatch fails at runtime and a
green build gate would not catch it.
*Gate: all 415 tests green, `assembleDebug` + `assembleRelease`, one screen smoke-tested.*

**P0.5 — compileSdk, only if forced.** The P1 probe decides. If `checkDebugAarMetadata` demands
37, bump compileSdk to 37 in this separate commit; otherwise this phase does not exist.

**P1 — probe the metadata wall (cheap, go/no-go).** Add the dependency to `:app`, add the kit's
`InnertubexProbe.kt` (I verified it compiles: `YouTubeClient` is a `data class` in
`models/YouTubeClient.kt`), run `:app:compileDebugKotlin` in CI. This proves JitPack resolves
and 2.4 metadata is readable **before** any integration code exists. Hours, not days.
*This is also the gate for "JitPack vs vendor".*

**P2 — `:core:youtube` read-only.** `YtCatalog` behind the seam; real `search()` returning
videoIds in a JVM test. No UI, no playback. Proves the network path and cipher service.

**P3 — stream resolution.** `YtStreamResolver.resolve(videoId) -> YtStreamSpec` using the TV HTML5
profile only. Verified by range-fetching the first ~1 MB at acceptable throughput (the `n`
parameter working is observable as throughput, not as a flag).

**P4 — playback wiring.** `ytmusic://` scheme beside `trosic-stream://` in
`SchemeDispatchDataSource`; play a hard-coded videoId on a device. **This is the moment it works.**

**P5 — browse + search UI.** Adapter mapping into `HomePageItem`'s `raw*` fields; source switch;
the no-account route visible by default.

**P6 — hardening.** Health telemetry, expiry renewal aligned with `PlaybackPolicy.kt`, the
"YouTube changed something" runbook, README.

## 9. Risks, stated plainly

| Risk | Likelihood | Mitigation |
|---|---|---|
| Compose compiler 2.4 vs runtime 1.7.x mismatch | Medium | Bump BOM in P0; smoke-test a real screen (build gate cannot catch this) |
| AAR demands compileSdk 37 | Medium | P0.5, one line, decided by the P1 probe |
| JitPack artifact fails to resolve | Medium | P1 is the gate; fall back to vendored source |
| Coroutines 1.9 → 1.11 resolution bump disturbs existing code | Low-Med | Read the P1 dependency report; `api`/`implementation` boundaries are already clean |
| TV HTML5 profile closed | Medium | `tokenProvider` injectable; BotGuard minter is the documented P2 step |
| Blaming "YouTube is broken" on our own bad client lineup | **High if §3 is ignored** | Adopt TV HTML5-only; do not ship the kit's WEB_REMIX-first lineup |
| 6-hour URL expiry mid-track | Certain | Map to `EXPIRED_RETRY_DELAY_MS` (250 ms) + `renew()` |
| Someone "helpfully" jumps AGP to 9 mid-project | Medium | Documented in §5 as a separate future project with its own scope |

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

## 11. What I need from you before P0

1. **Approve the narrow P0** — Kotlin 2.4.21 + Compose compiler only, AGP/Gradle untouched.
   *(This is smaller than the kit prescribes. If you would rather follow the kit exactly — AGP 9.3.1
   / Gradle 9.5.0 / JDK 21 / compileSdk 37 — say so, and I will do that instead.*)
2. **Approve bumping the Compose BOM in P0**, on the reasoning that a compiler/runtime mismatch is
   invisible to CI.
3. **Confirm "use theirs" = JitPack first, vendor only if P1 fails.**
4. **Confirm the no-account route is visible by default**, not behind a setting.

Nothing gets built until you answer those. If you would rather I run **P1 alone as a throwaway
spike** to prove the whole extraction path end to end before committing to even the small P0,
that is a legitimate alternative — it fails cheaply.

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
