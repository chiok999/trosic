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

## Phase A — A way to see Home (0.5–1 day)

**No visible change to the app.** This phase exists so that every phase after it can be judged
instead of asserted. It closes `docs/remaining-work.md` §1.5 and the Phase 0 leftover.

| Work | Detail |
|---|---|
| Screenshot Home, not just sign-in | The smoke script photographs `01-signed-out`, `02-after-submit`, `03-final` — all login. Add captures taken **after** a signed-in frame, at 360×640 **and** 412×915 dp. |
| Both themes | The theme control is on screen and real; capture dark and light. |
| Upload as artifacts | Same `smoke-screens` artifact, retention 14 days. A human (you) can then diff against `trosic_dark_theme_switch_v3.png` without a build. |
| §22 overflow probe | A `uiautomator dump` walk asserting: no node's bounds exceed the display width; the header's three tool targets do not overlap the wordmark; the four nav destinations are all inside the viewport; the player's three controls are inside the player. This is the Android equivalent of §22's JS loop, and it is a *diagnostic* — it reports, and only fails on document-level horizontal overflow. |

**Blocked, and honestly:** the smoke account is not signed in (no real ARL in CI), so the signed-in
Home screen may not be reachable from the smoke job at all. Two options — pick one:

- **A1 (recommended):** drive the app past the login screen with a **fake gateway** already used by
  the JVM tests, so Home renders with fixture data. Largest change, best result.
- **A2 (cheap):** capture Home from your own phone with a real ARL and send it to me. No CI work,
  and it is the check §21 actually asks for.

Until one of those happens, **no further visual release can be called verified.**

**Exit:** a run that produces four images of Home (2 widths × 2 themes) and a passing overflow
probe; or an explicit note that A2 was used instead.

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
