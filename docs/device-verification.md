# Device Verification — the five things only a real phone can answer

**Status:** every piece is built, green in CI (124 app tests), and **nothing has played audio**.
CI can no longer answer the remaining question, and this document exists so it is asked once,
from a machine that can.

---

## Why CI cannot answer it

Two captures in the `must read/` kit show YouTube refusing playback to an embedded player and
to the standard watch page, both from a **datacenter IP**:

> **Sign in to confirm you're not a bot**

Search from that same IP works. Playback does not. The emulator used in CI has an IP of the
same *kind*. So a green instrumented run there proves the token mints and the URL contract
holds — **it says nothing about whether audio plays.**

The user, meanwhile, runs Metrolist on a phone on a mobile network, anonymously, and plays
full songs for hours. The variable is not the code and not the token:

> **It is where the request comes from.**

A home connection running Android Studio is the first environment in this project that shares
the user's conditions. Five questions, in order. Each has a specific command and a specific
thing to report back.

---

## Setup

```bash
git fetch origin arena/f2069967-trosic
git checkout arena/f2069967-trosic
git pull
```

Open `android/` in Android Studio (Gradle 9.3.1, JDK 21, compileSdk 37 — already configured).
Let it sync fully before running anything.

**Do not change any code to run these.** If a test fails, the failure is the finding. If a test
needs a code change to pass, that is itself the answer and should be reported rather than
worked around.

---

## Q1 — Does audio actually play? (the headline question)

```bash
cd android
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.trosic.youtube.YtPlaybackProbeTest \
  -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1
```

While it runs, watch the findings:

```bash
adb logcat -s System.out | grep YtPlayback
```

**Report back, verbatim if possible:**

- the line starting `[YtPlayback] resolved:` — client profile, mime, host, expiry
- the line starting `[YtPlayback] headers:` — which headers, encoding, chunked, size
- the line starting `[YtPlayback] pre-flight probe:` — **this is the newest thing to measure**
- the line starting `[YtPlayback] ranged:` — **HTTP code and byte count**
- whether `[YtPlayback] === conclusion: PLAYBACK WORKS` appeared

**What each outcome means:**

| Result | Meaning |
|---|---|
| `206` + `bytes > 0` + conclusion line | **The whole chain works.** P5's exit criterion is met. Next step is player wiring. |
| `403` or `410` on a URL that resolved | Header mismatch, not a token problem. The test prints which headers were sent — send that list. |
| `200` but bytes arrive | Range ignored. Playable but unseekable; worth knowing. |
| `resolve failed` with a per-client trail | Send the trail. "Token gate" refusals and "expired config" refusals mean completely different work. |
| Anything about `:potoken` or WebView | The minter failed on a real device — this is new information, send the logcat. |

**About the pre-flight probe specifically.** The line beginning `[YtPlayback] pre-flight probe:`
comes from `YtStreamValidator` — the same function playback itself calls before handing a URL to
the player, not a copy written for the test. It has **never run against a real YouTube URL on any
machine**, only against a loopback HTTP server in the JVM tests, because CI is refused before a
resolved URL ever exists. So if it disagrees with the `ranged:` line that follows it, that
disagreement is the finding, and it is worth more than either line alone:

| Pre-flight probe says | `ranged:` says | What it means |
|---|---|---|
| `Playable(206, 1)` | `206`, bytes > 0 | Both layers agree. The pre-flight is sound and playback's condition is met. |
| `Refused(403)` | `206`, bytes > 0 | **A bug in the probe**, not in playback — it is sending something worse than the test does. Send both lines; do not let it ship, because it would refuse a working track. |
| `Playable(206, 1)` | `403` | The probe sent a header the follow-up fetch did not, or vice versa. A difference between the two requests is the whole explanation. |
| `Unreachable(...)` | anything | The host was not reachable at probe time. Not a refusal — check connectivity before reading anything into it. |

---

## Q2 — Does the minter work on real hardware?

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.trosic.youtube.potoken.PoTokenInstrumentedProbeTest \
  -Pandroid.testInstrumentationRunnerArguments.trosicYtLive=1
```

This one already passes on the CI emulator (three consecutive runs), so the interesting result
is a **failure**. Android Studio on a phone runs a different WebView build than the emulator's
system image, and the BotGuard challenge is the one part of this route that depends on the
WebView implementation.

**Report:** pass or fail, and `adb logcat -d | grep -i "potoken\|BotGuard\|chromium"` if it fails.

---

## Q3 — Install the app and see whether the route is reachable

**A signed build already exists. You do not need to build anything.**

**[Download `app-release.apk`](https://github.com/chiok999/trosic/releases/download/v1.9.0-test.1/app-release.apk)**
— tag `v1.9.0-test.1`, versionCode 39, versionName `1.9.0-test.1`.

It is signed with the project key (`CN=Trosic, O=Trosic, C=US`, cert SHA-256
`8b13d9f56694d2996b6946dccd85090b5b531f89d314ca513f8e720348638d5a`), so it installs over any
existing Trosic that came from a release, and it is a **prerelease**, which means it is excluded
from `/releases/latest` and is therefore *not* being offered to anyone who already has the app.
Whoever installs it is choosing to.

Two things were verified on this exact artifact before it was published, because both would
otherwise have failed only on a phone:

- **The PO token bridge survives R8.** Seven methods on `PoTokenBridge` are called from JavaScript
  by name, which R8 cannot see. `tools/check_r8_bridge.py` reads the DEX of the shrunk APK and
  confirms all eight names are present — in the release job, on the published APK.
- **The signature is the project's**, not the CI debug fallback key, which is what a missing secret
  would silently produce.

Install it the normal way: open the file on the phone and allow install-from-this-source when
asked. If a Trosic signed with a *different* key is already installed, uninstall it first — a
newer `versionCode` updates over an older one, but a key change cannot.

### If you would rather build it yourself

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK installs side by side (it has `.debug` appended to its package id) and is *not*
shrunk, so it does not exercise the R8 path the release build does. For testing the route it is
equivalent; for testing what actually ships, use the release APK above.

The app should start and work exactly as before.

**The YouTube route is now wired in**, so this is no longer just a regression check — it is the
only end-to-end test of the second route that exists anywhere:

1. Open **Settings → Music source**. The switch must be there, offering Deezer and YouTube. If it
   is **missing**, this build or this phone could not construct the route, and everything below
   is moot — send that finding first, because it is the difference between "YouTube is broken" and
   "YouTube is not available here".
2. Select **YouTube**. The screen should show a search box and a home feed.
3. Search for something specific, e.g. `kate bush running up that hill`.
4. **Tap a result.**

Step 4 is the whole integration in one gesture: it builds a `yt-media://` queue entry, resolves
it, probes the URL, and hands it to the player. It has never run on a phone.

**Report, in this order:**

- whether the switch was present at all;
- whether search returned rows;
- after tapping a track: **did audio play**, and if not, the exact text shown;
- `adb logcat -d | grep -E "TrosicPlayback|yt"` — the resolve path logs its reason there;
- whether Deezer still plays after switching back. The additions were built to be additive and a
  regression there is worse than a missing feature.

**If the tap fails with a resolve reason**, that is more useful than a pass: it is the first
evidence this project has ever had about what YouTube actually says to a real phone, rather than
to a datacenter IP.

---

## Q4 — Is the network the variable, or the code?

If Q1 fails with a 403 or a bot interstitial, this distinguishes the two hypotheses. Run the
same probe once on mobile data and once on Wi-Fi:

```bash
adb shell svc wifi disable   # mobile data only
# re-run Q1
adb shell svc wifi enable
```

**Report:** the HTTP code from each.

If it fails on Wi-Fi and passes on mobile data (or the reverse), the block is IP reputation and
no amount of code work fixes it — that is a product decision, not a bug.

---

## Q5 — What a real track looks like end to end

After Q1 passes, the most useful artefact is a **manual** run in the app once wiring lands. Not
possible yet. Recorded here so it is not forgotten.

---

## What to send back

Everything below, in one message:

1. The four `[YtPlayback]` log lines from Q1
2. The HTTP code and byte count — **the single most important number in this project**
3. Pass/fail for Q2, plus logcat if it failed
4. Whether the app still plays Deezer (Q3)
5. Phone model, Android version, and whether you were on Wi-Fi or mobile data

That is enough to decide the next commit. Guessing costs a CI round each time; this costs one
afternoon.

---

## What NOT to do

- **Do not add dependencies** to make something compile. If it does not resolve, that is the
  finding.
- **Do not switch client profiles or add retries** to get a pass. The failure trail per profile
  is more valuable than a lucky success — a speculative fix that works on one track hides a
  gate that refuses most.
- **Do not adopt the iTunes 30-second preview path.** It was considered and rejected: locally
  available, works on the CI IP, and is a different product from the full-song playback that
  was asked for.
- **Do not report a green build as a working feature.** 124 tests pass and no audio has ever
  played. That distinction is the whole point of this document.
