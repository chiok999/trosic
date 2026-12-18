# UI remediation — phased plan

Status: **historical remediation plan with outcome notes.** It is not an accurate description of
all current UI code or tests. The audit and plan were written against `main` @ `703cea3` on
2026-12-09; subsequent releases changed the app substantially. See
[`docs/current-state.md`](current-state.md) for the current surface and verification limits.

Original branch: `arena/d6457603-trosic` · original baseline: `main` @ `703cea3` · 2026-12-09.

---

> **Correction, added 2026-12-10.** This document describes a remediation that introduced the
> worst regression in the project's history. It is left as written because rewriting it would
> erase the record, but nothing here should be read as "the UI is fixed".
>
> The remediation added seventeen `Modifier.padding(-N.dp)` calls. Compose throws
> `IllegalArgumentException: Padding must be non-negative` at draw time, so **every signed-in
> screen crashed on its first frame** in 1.10.17 and 1.10.18 — the login screen was fine, which is
> exactly the shape of the bug users reported. The guard test added alongside it could not match
> the syntax the code used, so CI stayed green. Both are fixed in 1.10.19 (commit `d8a1db0`), and
> `NoNegativePaddingTest` now walks each call's argument list rather than using one regex.
>
> Read this document as "what I intended", not "what shipped".

## 0. The constraint that shapes this whole plan

This repo has **zero instrumented tests and no screenshot-test framework** (confirmed:
`app/src/` contains only `main`, `test`, `debug`; no Paparazzi or Roborazzi anywhere in Gradle).

That matters more than any individual bug: **almost every item below is a rendering or
hit-testing defect that CI cannot see.** A wrong modifier order compiles cleanly, passes 412
core tests, ships, and looks fine in the log. That is precisely how the squashed toggle survived
to a release. If I fix these one by one without changing that, each fix is verified only by me
stating that it is correct — which is exactly the failure mode this session has been correcting.

So the plan front-loads a way to make these failures visible, and after that every phase's exit
criterion is a green screenshot comparison, not a claim.

---

## Phase 0 — Make the UI fail in CI (recommended first)

**Goal:** turn "visually wrong" into a red build.

| Item | Work |
|---|---|
| P0.1 | Add Roborazzi (or Paparazzi) as a JVM screenshot-test dependency — no emulator, so it runs in the existing GHA job |
| P0.2 | Golden-image tests for the components that are already broken or about to be touched: `TrosicToggle` (on/off), `TrosicButton`, `TrosicTrackRow`, `TrosicCard`, `DesignCoverImage` fallback, `TrosicBottomSheet` |
| P0.3 | A CI step that records new goldens only on an explicit flag, so a diff is always visible in review rather than silently re-baselined |
| P0.4 | Bump the workflow's test floor with the new screenshot tests |

**Why first:** phases 1–6 are ~40 layout changes. Without this, none of them have an automated
failure mode, and the next regression is invisible again.

**Risk:** a new dependency and a new CI step. Roborazzi is JVM-only and well-trodden; the cost is
one build cycle to tune the pixel threshold.

**Exit:** a deliberately introduced 2 dp drift in `TrosicToggle` fails CI.

**If you'd rather not add this:** every later phase still works, but each exit criterion degrades
from "CI proves it" to "I assert it, please check on a phone." I'd push back on skipping it.

---

## Phase 1 — Silent data loss (no layout, no device needed)

All one-liners or near it. Nothing here can move a pixel, which is why it goes first: zero
interaction with rendering, fully covered by existing tests.

| ID | Find | Fix |
|---|---|---|
| **D1** | `DesignScreens.kt:2131` renders Save for albums; `BrowsePresenter.kt:1316` calls `api.addPlaylist` with an album id | Render Save only for `DetailKind.PLAYLIST` |
| **W1** | `DesignOverlays.kt:736,740,848` strips ids off See-all cards, then `onSearch(title)` | Carry `(kind, id)`, route to the real item |
| **E1** | Explore New releases omits `coverUrl` though the model has `coverXl`/`coverMedium` | Pass it |
| **E2** | Explore Podcasts omits the picture the same way | Pass it |
| **G1** | `SearchResultRow` takes `image` and never uses it | Render it |
| **H8** | `DesignOverlays.kt:295` prints the literal `$label` | One backslash |
| **M20** | `asClock` has no hours → "92:30"; `formatClock` is correct | Route 3 call sites through `formatClock`, delete `asClock` |
| **H1** | `DesignCoverImage` has no `contentAlignment`, so every fallback letter pins top-left | One argument |
| **M34** | "design preview" / "coming soon" copy shipped | Remove or make real |

**Why grouped:** D1 is the only item in the entire audit set that writes bad data to the gateway —
it should not wait behind cosmetic work. The rest are the same "the app received the data and threw
it away" class, all trivially testable.

**Verification:** JVM tests for the id-retention path (a card must carry its id) and `formatClock`
at >1 h. The artwork items need the Phase 0 goldens or a phone.

**Exit:** the See-all sheet opens the album you tapped; a 92-minute episode reads "1:32:30"; Save
is absent on an album.

---

## Phase 2 — Interactions that are broken right now

Same theme: things a user hits immediately, none needing new layout.

| ID | Find | Fix |
|---|---|---|
| **C1** | Toggle knob is a 2 dp sliver on all 7 settings rows | Reorder the modifier chain; padding outside, not inside |
| **C2** | Invisible lyrics face is topmost for hit-testing, so artwork taps seek | Gate interactivity on flip state; only compose the face when visible |
| **C3** | Keyboard covers the login submit button, no scroll range | `imePadding()`, un-center or constrain height |
| **C4** | Track-actions sheet opens entirely behind the IME from search | Hide the keyboard on sheet open **and** add `imePadding()` to the sheet |
| **M13** | Settings rows aren't tappable — only the 26 dp switch responds | `toggleable` on the row |

**Why grouped:** C1, C2 and C3 are the three that break a primary journey (settings, tapping the
biggest element on the player, signing in). C4/M13 are the same interaction layer.

**Risk:** C2 is the one item where the fix could regress the flip animation — the lyrics face must
still be composed during the flip itself. That needs care and a golden.

**Exit:** artwork taps do nothing but flip; the login button is reachable with the keyboard up;
tapping a settings row label toggles it.

---

## Phase 3 — Insets and edge-to-edge

| ID | Find |
|---|---|
| **U1a** | App Updates draws under the status bar; bottom button behind the nav bar |
| **L2** | WebView sign-in header under the clock; WebView under the gesture bar; no `BackHandler` |
| **S4** | Detail headers are the first *list item*, so they scroll away and rows slide under the status bar with no scrim |
| **S5** | No `displayCutout` insets anywhere — landscape controls can sit in the notch |

**Why after 2:** this is the first phase that adds padding and therefore shifts layout; it should
land once goldens exist and once the IME work has settled, because `imePadding` and
`navigationBarsPadding` interact.

**Note:** `enableEdgeToEdge()` is already called, and target 35 enforces it, so this is finishing
work rather than starting it. `WindowInsets.safeDrawing` replaces the hand-assembled
status+nav pairs.

**Exit:** scrolling any detail page never puts text under the clock; the sign-in cancel button is
tappable on a notched phone in landscape.

---

## Phase 4 — Accessibility (needs one decision from you)

| ID | Find |
|---|---|
| **S2/H3** | `LocalMinimumInteractiveComponentSize provides 0.dp` disables Compose's safety net; ~20 controls ship at 16–40 dp. Worst: the 16 dp artist heart, the 19 dp artist line, the 24 dp seek strip, the 24 dp See-all |
| **S3** | Font scale hard-capped at `1.15f` — users at 1.3–2.0 silently capped |
| — | `contentDescription = null` on several tappable icons |

**The decision I need:** the zeroed minimum and the font cap were almost certainly deliberate — they
preserve a compact visual design. Re-enabling either globally changes the look of every screen at
once. Two honest options:

- **(a) Trust the design:** keep the opt-outs, add `minimumInteractiveComponentSize()` only where a
  target is genuinely too small (the ~10 worst).
- **(b) Trust the platform:** raise the global minimum to 48 dp and the cap to 1.3, then fix the
  screens that break (tab bar, chips, hero).

I lean **(a)** for this pass and **(b)** as a follow-up, because (b) is really a visual redesign and
should not ride along with bug fixes. But this is a product call, not a code call.

**Exit:** smallest touch target ≥48 dp where (a) is chosen; nothing clipped at 1.3× where (b).

---

## Phase 5 — Layout robustness (landscape, tablets, constants)

| ID | Find |
|---|---|
| **C5/S6** | Player has no landscape layout; art collapses toward 0 dp on a short screen |
| **U8** | A centred 430 dp column on tablets; no window-size classes |
| **H1-const** | `154 dp` bottom padding copied across 8+ screens, `72 dp` mini-player offset, `166 dp` toast — all hand-derived from three bar heights |
| **S8** | Non-lazy grids inside a single lazy item: artist releases, section page, sheet grids |
| **M12/SE5** | No swipe-to-dismiss on any sheet; the drag handle is decorative |

**Why here:** the biggest structural phase, and the one most likely to be reverted if it lands
before the smaller stuff is stable. `ScreenScaffold` + one `BottomChrome` constant first, then
adaptive columns, then the landscape player.

**Exit:** rotating on the player keeps art and transport visible; changing the tab bar height
updates every screen at once.

---

## Phase 6 — Player correctness polish

| ID | Find |
|---|---|
| **H9** | `snapshot.error` is never shown — a failed stream looks like "paused" |
| **H10** | Position state isn't keyed on track; auto-advance flashes the previous track's position |
| **P2** | Seek strip is 24 dp with no slider semantics — TalkBack cannot seek |
| **P3** | "Devices" is a visible no-op |
| **M1** | Lyrics edge fade is a visual no-op (gradient painted under the list) |
| **M5** | No crossfade on artwork |

**Exit:** a dead stream says so; the seek bar doesn't flash on track change; TalkBack can scrub.

---

## Phase 7 — List correctness and churn

Keys built from nullable ids (crash risk), `indexOf` in composition (O(n²)), unkeyed lists,
`pressNow` firing on cancelled gestures, snapshot rebuild per media event.

**Risk note:** `pressNow` firing on scroll-cancel is the one item that can cause a *wrong action*
(playing a track while flick-scrolling), so it is the priority inside this phase.

---

## Phase 8 — Dependencies and toolchain

Compose BOM 2024.09.03 is ~15 months stale; Coil 2.7.0; media3 1.11.1; no splash screen.
**Deliberately last among the code phases:** a BOM bump changes rendering across every screen and
would invalidate every golden recorded in Phase 0. Doing it before the fixes means recording
goldens twice and debugging two variables at once.

---

## Phase 9 — Honesty cleanup

Delete genuinely dead UI (`Components.kt`, `Lyrics.kt`'s panel, `LiveBrowse.kt` — verified 0
references), remove `TrosicPreviewStore` residue, and **re-capture `assets/screenshots/`**. The
current images are not a stale version of this app; they show a different product (download arrow,
"daily" tiles, Home/Search/Library tabs).

---

## Phase 10 — Release

Bump `versionCode`/`versionName`, tag, verify the signed APK is the project key, confirm
`build warnings :: none captured`.

---

## Cross-cutting rules for every phase

1. **One PR per phase**, merged only on a green run with `build warnings :: none captured`.
2. **Test floor only ever rises.** Any phase that deletes a test must add at least as many.
3. **No phase mixes a dependency bump with a behaviour change.**
4. **Anything that cannot be verified in CI gets a written device checklist** in the PR body —
   I will not claim it works on a phone I cannot see.
5. **Double audit each phase** for the failure class this session keeps finding: a symbol that is
   written, documented and tested but read by nothing.

---

## What I needed before starting (answered — kept for the record)

| # | Question | Default if you don't answer |
|---|---|---|
| 1 | Phase 0 (screenshot tests) — yes or skip? | I'd do it; it is the difference between CI-verified and self-asserted |
| 2 | Phase 4 — option (a) targeted touch targets, or (b) platform defaults? | (a) |
| 3 | Landscape/tablet (Phase 5) — this pass or later? | Later; it is a redesign shelf |
| 4 | Anything you want dropped or reordered? | — |

Phases 1–3 are unambiguous bug fixes with no product decision in them, so those can start as soon
as you say go.

---

## Outcome — what actually shipped

Every phase below was executed and merged. Where the plan and the code disagreed, the code won;
those cases are listed because a plan that is silently wrong is worse than one that is stale.

| Phase | PR | Merge | What landed |
|---|---|---|---|
| 1 | #125 | `0c0b692` | Silent data loss |
| 2 | #126 | `36dc3d7` | Broken interactions |
| 3 | #127 | `a8377f4` | Insets / edge-to-edge |
| 4 | #128 | `4cf454e` | Accessibility — **option (a)**, targeted touch targets |
| 5 | #129 | `af51c9c` | Layout robustness (landscape, tablets, constants) |
| 6 | #130 | `39184ac` | Player correctness polish |
| 7 | #131 | `eb4417e` | List correctness and churn |
| 8 | #132 | `59fdcc9` | Dependencies and toolchain |
| 9 | #133 | `dbd1100` | Honesty cleanup |
| 10 | #134 | `27b09cc` | Release **v1.10.16 (67)** |

### Where the plan was wrong

- **Phase 3: U1a, L2, S4 and S5 were already fixed.** `AppUpdatesScreen`, the sign-in WebView and
  the detail list all apply `WindowInsets.safeDrawing` / `statusBars`, and `safeDrawing` includes
  the cutout, which is why searching for `displayCutout` finds nothing. Verified, not re-fixed.
- **Phase 9: "LiveBrowse.kt — verified 0 references" is false.** `liveGenres`, `liveCategories`,
  `homeModeLabels`, `trackStats`, `flowItemFor` and `seedFor` are all called from the screens.
  Deleting it would have broken browsing.
- **Phase 9: `Lyrics.kt` is half alive.** `rememberLyrics` and `FileLyricsCacheStore` are live
  (`MainActivity` constructs the latter); only `LyricsPanel` and the three sheets it alone called
  were dead.
- **Phase 9: `TrosicPreviewStore` is not residue.** It is the settings, favourites, history and
  recent-search persistence, read and written from six places. It is misnamed, not unused, and
  renaming its SharedPreferences file would strand existing installs' data.
- **Phase 9: re-capturing `assets/screenshots/` was not possible here.** Those images are
  upstream ReFreezer's, embedded by the verbatim upstream README. The README now says so instead
  of implying they are Trosic's.

### Deliberately still open

- **Phase 0 (screenshot/golden tests) was never built.** It is still the right call — it is the
  difference between CI-verified and self-asserted — but it is a new test infrastructure, not a
  fix, and nothing above depends on it having existed.
- ~~**Four lint warnings remain**~~ — **closed in 1.10.17.** None of the four was cosmetic once it
  was actually read:
  - **`ExportedService`** was the only real defect of the four. `PlaybackService` has to be
    exported for Auto, Wear, the media notification and the headset buttons to reach it, and
    that also lets any installed app bind — and media3's default `onGetSession` hands the session
    to every caller, so any app on the phone could read playback and change the queue. The
    manifest cannot fix it (there is no `android:permission` that every one of those system hosts
    holds), so the check is per caller in `MediaControllerPolicy`: our own uid, the platform,
    media3's trusted controllers, the system uid, and media3's two synthesized callers (the
    legacy browser bind that Android Auto uses, and a component-less media button waking a killed
    service) get in; a third-party app does not. Seven JVM tests cover it. Two things were caught
    by reading media3's source instead of assuming: the first version of the policy would have
    broken headset buttons after a process kill and Auto's browser entirely, and it matched on the
    controller's package name, which media3 only treats as authoritative *after* verifying it
    against the uid — so the uid is the only thing consulted. The legacy browser path stays open
    because media3 supplies no identity on it and Auto depends on it; that is documented in the
    policy rather than claimed closed. Suppressed at the service declaration *with* that reason, because the
    export itself is required behaviour, not an oversight.
  - **`OldTargetApi`** was not suppressible, and 36 was not enough. Play's *requirement* is 36
    (since **2026-08-31**, extension closed 2026-11-01), but lint defines "latest" as the
    **compileSdk**, so a 36 build still raised it. `targetSdk` is now **37** — Play requires 37
    from mid-2027, and re-targeting later would be the same audit done twice. What 37 opts into
    was checked line by line rather than assumed, because the Android 17 changes are not all
    free: no `ACCESS_LOCAL_NETWORK` needed (the localhost proxy was already removed — see
    `DeezerStreamUri`, so there are no LAN calls), background audio is covered by the
    `mediaPlayback` foreground service, no orientation or aspect-ratio locks to lose, no
    reflection on `MessageQueue` or static finals, no Espresso or `androidTest` at all for the
    lock-free queue change to break, and no network security config for Certificate Transparency
    to interact with. The Android 16 changes were already satisfied too: `enableEdgeToEdge()` at
    `MainActivity:189` with no `windowOptOutEdgeToEdgeEnforcement`, no `onBackPressed` or
    `KEYCODE_BACK` anywhere (both back paths are `BackHandler`).
  - **`UnusedAttribute`** was two attributes, and the first guess was wrong. It was *not*
    `hardwareAccelerated` — that one was a real dead attribute, but removing it only took the
    count from one to one, which is how the CI log caught the mistake.
    `android:enableOnBackInvokedCallback="true"` on `<application>` was the one lint meant: it
    only applies from API 33 and minSdk is 26, and `true` is already the default there. Removed,
    so predictive back is unchanged on 33+ and unaffected below it.
    (Both fixes are kept: `hardwareAccelerated` was redundant at API 14+ even though it was not
    what the warning pointed at.)
  - **`AndroidGradlePluginVersion`** is the one genuine disagreement, and it is disabled in
    `app/build.gradle` with the reason attached. AGP is 9.5.3, the newest **stable**; the only
    newer publication is 9.6.0-alpha08. Lint's own `GradleDetector` skips previews when it
    computes a recommendation, so there is no stable version to move to — shipping a release on
    alpha build tooling to clear a warning would be the actual regression.
- ~~**`targetSdk 35` is unchanged on purpose.**~~ That reasoning did not survive the Play
  requirement above: "a separate decision" became a decision the store made for us. 36 is
  mandatory for updates, so it is now 36, and the behaviour it opts into was already implemented.
  **Not verifiable here:** none of this was exercised on a device — the check was that the code
  paths Android 16 changes are absent or already handled, not that they render correctly.

### Standing rule this session learned the hard way

"Do I call it anywhere?" is the wrong question when deleting a block. `FileLyricsCacheStore` was a
*declaration* at the end of `Lyrics.kt` with no caller in that file — and `MainActivity` imported
it by fully-qualified name. The check has to be "is this symbol referenced anywhere in the source
tree", run against the whole tree, before a deletion is committed.
