# The path from 1.10.34 to done — phases

Companion to `docs/remaining-work.md`. That file says **what** is left; this one says **what order**,
**one release at a time**, and **how each one is proven**.

Baseline: `main` @ `e0c5919` (v1.10.34 / code 85). Working branch is at `1.10.35` (86) and only adds
this pair of documents.

---

## The rule that decides the order

> A phase is not finished because it compiles. Every phase ends on a device or it says out loud
> that it did not.

That rule is why **Phase A is not a feature**. Right now the strongest CI artifact this project
produces has never photographed the Home screen. Every visual claim made so far — including the
last two releases — is "proven by arithmetic". Arithmetic is good; it is not a screenshot.

So the order is: **make the visual claim checkable first, then make the visuals.**

---

## Phase A — A way to see Home — **DONE (run 49116992297)**

**No visible change to the app.** This phase exists so that every phase after it can be judged
instead of asserted. It closes `docs/remaining-work.md` §1.5 and the Phase 0 leftover.

The blocker is resolved with **A1**, and the mechanism was chosen after reading the code rather
than assumed:

- A debug `buildConfigField` (`FIXTURE_GATEWAY`) generated from `-Ptrosic.fixture=true`, defaulting
  to **false**.
- A canned gateway in `app/src/debug/.../FixtureGateway.kt`, served through the `Http` seam the
  client already has (`DeezerApi.installTransport`). Everything above that seam — the session
  handshake, `HomePageSection.fromPrivateJson`, the presenter, `homeArtistGrid`, `homeMoodGrid`, the
  Flow feature, the rails — runs unmodified, which is what makes the resulting screenshot a picture
  of the app and not of a preview.
- `app/src/release/...` holds the same two function names with empty bodies, so `MainActivity` calls
  them unconditionally and a release APK contains neither the fixture nor a branch that could bind
  it.
- `tools/check_fixture_isolation.py` fails the build if the fixture moves into `src/main`, if the
  flag stops defaulting to false, or if the release half of the seam starts doing something. The
  workflow then greps the two APKs' dex for a fixture-only string, so the artefact itself is
  checked in both directions.
- `tools/home_screenshots.sh` captures both widths and both appearances through `wm size`/`wm
  density` on one emulator, and runs the §22 probe on each capture.

**Two findings the work produced, both real:**

1. **The header's profile target had no accessibility label at all.** It is a drawn initial, not an
   icon with a `contentDescription`, so a screen reader saw an unlabelled 44 dp target — and the §22
   probe, which finds nodes by label, silently skipped it. Fixed in `DesignComponents.kt`, and the
   probe now checks the wordmark against all three tools rather than only search.
2. **The fixture has to write the credential where the *presenter* reads it.** `BrowsePresenter.start`
   decides Home vs login from `settings.arl`, a file, not from `api.arl`. Setting only the client
   would have produced a screenshot of the login screen that looked like a working pipeline. The
   fixture now arms through `settings.saveArl` and clears itself in `onDestroy`.

| Work | State |
|---|---|
| Screenshot Home after a signed-in frame, 360 and 411 dp | `tools/home_screenshots.sh`, CI job `screenshots` |
| Both themes | dark captured on arrival, then the real theme control is tapped for light |
| Upload as artifacts | `home-screens`, retention 14 days |
| §22 overflow probe | in the same script; fails on document-level overflow and nav outside the viewport, reports clipped-inside-scroller children separately — tested offline against five synthetic trees including a truncated dump and a real overflow |

**What it does not prove, stated so no later claim can upgrade it:** that a live account's feed
produces these sections. The fixture is one shape Deezer could return, evidenced field-by-field by
`docs/trosic-port/samples/`, not a recording of anyone's feed. A screenshot cannot separate "the
layout handles this" from "this particular feed looks nice".

On honesty: the fixture uses **different section headings from the reference on purpose**
("Artists you play", not "Your favourite artists"), so that a screenshot of it demonstrates the
heading arriving from the feed rather than proving that the app and the fixture agree with each
other. `FixtureGatewayTest` pins that difference, along with the routing, the handshake fields
`rawAuthorize` requires, the §12/§13 eligibility rules, and that no figure appears that the fixture
cannot back.

**Exit criteria:** at least six images of Home per run (2 widths × 3 frames), a passing probe on
each, and the two dex assertions green.

**Status: met, on run `49116992297`.** Six images — `home-360-{dark,light,dark-scrolled}` and
`home-411-{dark,light,dark-scrolled}` — all 1080×1920 px, with the viewports confirmed from the
device as `360x640dp` at 480 dpi and `411x731dp` at 420 dpi. The probe passed on all four
probe-bearing captures. Worth recording what it took: **five consecutive red runs**, each failing
for a different reason, and four of the five were faults in the *measuring instrument* rather than
in the app —

1. the gate script resolved its paths from the working directory, and CI runs from the repo root;
2. `buildConfigField` was declared on the `android {}` extension, which AGP 9 rejects;
3. the probe read the window bounds from `<hierarchy>`, where uiautomator writes only `rotation` —
   and the caller then discarded its exit status, so it failed on all four captures and the job
   still went green;
4. `adb shell wm size` prints two lines once overridden, and the two-line string reached `$(( ))`,
   which is fatal — the script died silently mid-capture.

Each is now covered by a test that runs before Gradle: `tools/test_home_probe.py` (eight UI-tree
fixtures) and `tools/test_device_display.py` (eleven display-output fixtures), both of which extract
the code under test from the shell script so they cannot drift from it. The lesson is not "add a
check" but "a check that has never been seen failing is not yet a check" — three of these four would
have been caught by deliberately breaking the thing and watching the test go red.

**A2 stays available** and remains the stronger check: a capture from a real signed-in phone is the
only thing that proves a live feed produces these rows. It is not either/or — the fixture makes the
layout regression-testable, A2 makes it true.

---

## Phase B — Close the backlog properly (2–3 releases, ~2 days)

The cheap, unglamorous, high-value work. Nothing here changes Home's composition.

- **B1 — G22, the sign-in user agent.** `DeezerSignIn.kt` sets no UA at all, while the API client
  deliberately sends Firefox 142. The parity plan's P9a says the WebView should send Safari, *because*
  Deezer's anti-bot rejects Firefox. This is the highest-value backend fix left and the one most
  likely to be costing real sign-ins **today**. Ships behind a device test, not a CI assertion — do
  not claim it "fixes sign-in" without one.
- **B2 — G23, share links.** `DesignScreens.kt:1481,1492` still format
  `https://www.deezer.com/track/$id` inline. A negative id (an upload) or a `flow:` id produces a
  dead link. One guarded builder, two call sites, a test.
- **B3 — the dead-key tables.** `DesignScreens.kt:753-760` still maps `"artists"`, `"made"`,
  `"mixes"`, `"fresh"` to invented sheet titles. Nothing calls them today; that is not the same as
  safe. Delete the branch, or route those keys through real content.
- **B4 — audit item 7: make a source-scan test prove it can fail.** Every scan test (spacing, type
  floor, negative padding, fake catalogue) currently only asserts "zero offenders". Add one fixture
  string per scan that *must* be caught, so a regex that stops matching fails the build. This is the
  same blindness `BRUTAL_AUDIT.md` §2 found, one layer up.

**Exit:** each item its own release, CI green, test count up.

---

## Phase C — The mood filter row (§11) (1–2 releases)

**The one item that needs a decision from you before code.** §11 wants four fixed labels at four
equal widths; your no-invented-data rule says a chip exists only when a real Flow config or account
list is behind it. Both are standing instructions and they cannot both be satisfied.

- **C1 — equal-width tracks, honestly sized.** `(content − (n−1)·8) / n` per chip, row scrolls when
  `n` exceeds what fits, 34/44 geometry already shipped in 1.10.34. Gives the reference's *selector*
  look with zero invented labels. **This I can build without asking.**
- **C2 — the four labels.** Only if you decide the reference's names are editorial furniture rather
  than data claims, and only if each one maps to a real Flow config when tapped. **Needs your call.**
- **C3 — horizontal scroll at ≤359 / large text.** §11 already permits it; verify it actually
  engages rather than clipping.

**Exit:** at 390 the row reads as one selector with four equal tracks; at 320 it scrolls; no chip
can play a mix it is not named after.

---

## Phase D — Rail vocabulary (Phase 3.3, the largest visible win) (3–4 releases)

Every rail on Home that is not the artists grid or the mood tiles is still **one identical
`TrosicCard`**. That repetition is the last place the app reads as "a card component used nine
times" rather than as a designed page.

- **D1 — `railPresentation`**, the pure function the phase-3 plan already specifies: derive the
  shape from `HomePageSection.layout` + the dominant `HomePageItemType`. **Never** from the section
  title — a rename server-side would silently collapse every rail.
- **D2 — compact 2-row grid** for `GRID` / `HORIZONTAL_GRID`.
- **D3 — 112 dp artist circles** for artist-dominant rows that did not qualify as §12's grid.
- **D4 — numbered chart rows** and **280×120 release cards**.
- **D5 — 140 dp podcast tiles.**

Each is one release, each keeps `isOpenable` gating and the existing `onOpenItem` dispatcher, each
has a table test per item type **plus** an unknown-type fallback so a new Deezer type cannot blank
a rail.

**Exit:** two adjacent rails no longer look identical; an unknown type still draws something.

---

## Phase E — The greeting (Phase 3.1) (1 release)

Small, and the only home phase with a real correctness trap: the time bucket must come from
`LocalTime.now()` and be JVM-tested at each boundary; the name may be blank or a placeholder and
must degrade to `"Good evening"` with **no comma**; the subtitle is either a figure the app can
compute or absent. No "3 new releases from artists you love".

**Exit:** boundary tests at each hour, blank name, and the subtitle absent when there is nothing to
say.

---

## Phase F — The player (Phase 4) (4–6 releases, the riskiest block)

Do not start this before Phase A exists. It is the largest surface in the app, it adds six new
interaction behaviours, and every one of them can fight the existing gesture handling.

Split so each piece ships alone:

- **F1 — cover-coloured background** + cover sized `width − 44`, capped 340, floor 160.
- **F2 — the transport**: 72 dp play, 48 dp neighbours, dot under active shuffle/repeat.
- **F3 — the seek bar**: 4→8 dp on drag, thumb only while touching, haptic every 10 %.
- **F4 — gestures**: swipe cover to skip, swipe down to minimise. **If this fights the existing
  `BackHandler` / sheet gestures, revert rather than patch forward.**
- **F5 — karaoke lyrics**: 28 sp current, 22 sp at 40 %, upper third, tap to jump.
- **F6 — the shared-element morph** from cover to mini player.

**Exit:** each F-item is a release; F4 specifically must be installed and swiped on a phone before
the next one starts.

---

## Phase G — Library, detail pages, states (Phases 5–6) (4–5 releases)

- **G1** — 2×2 mosaics for playlists with no art; remembered grid/list toggle.
- **G2** — shrinking headers on album/playlist/artist with the cover gradient; artist page
  full-width photo, 40 sp name, outlined follow pill.
- **G3** — animated equaliser on the playing row.
- **G4** — skeletons shaped like the real layout, 1.2 s shimmer.
- **G5** — §11 empty/error copy. Current strings are still developer wording:
  `"No categories came back."` (`DesignOverlays.kt:798`), `"Nothing to show yet."` (`:816`).
- **G6** — offline amber banner.

Everything through `designMotionDuration`, so reduce-motion keeps working.

---

## Phase H — Brand and platform (Phase 7) (3–4 releases)

Logo mark, wordmark, themed icon, splash with one ring animation, warm-light refinement fail, then
**edge-to-edge audit, predictive back, Glance widgets, QS tile, large notification art**. This is the
only phase that is genuinely optional for the friend-comparison; it is what makes the app
store-ready.

---

## Phase I — Parity close-out (deezer-parity plan) (2–3 releases)

- **I1** — G24: route `ImageDetails.customUrl()` through the tiles so artwork is sized to physical
  pixels instead of downloading 1000 px for a 140 px card.
- **I2** — the playlist reorder **drag gesture**. The rule and the write are tested; the touch
  handling was never built.
- **I3** — P10: fix `docs/sonora/README.md` (describes a pre-`a99c381` tree) and stale
  `docs/trosic-port/RECON.md` paths; delete the legacy surface.
- **I4** — G8 AI marks, G11 playlist covers, G20 on-device probe. Genuinely optional; G20 needs a
  live account so it gates nothing.

---

## Summary

| Phase | What | Releases | Risk | Needs you? |
|---|---|---|---|---|
| A | Screenshot / probe Home | 1 | low | **yes — A1 or A2** |
| B | G22 UA, G23 share, dead keys, scan self-tests | 3–4 | low | no |
| C | §11 equal-width filters | 1–2 | low | **yes — C2** |
| D | Rail vocabulary | 3–4 | medium | no |
| E | Greeting | 1 | low | no |
| F | The player | 4–6 | **highest** | after A only |
| G | Library, detail, states | 4–5 | medium | no |
| H | Brand, platform | 3–4 | medium | optional |
| I | Parity close-out | 2–3 | low | no |

**Two decisions block work:** A (how Home gets photographed) and C2 (whether the reference's four
filter *names* are furniture or data). Everything else can start immediately.

**One thing I will not do:** claim a phase is visually correct because it compiled. If a phase has
not been on a device, its release note says so, in those words.
