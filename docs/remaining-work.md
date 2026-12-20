# Remaining work — historical audit snapshot

> **Not the current backlog.** This audit records the source and open questions at `main` commit
> `e0c5919` (v1.10.34 / code 85), 2026-12-08. The app has advanced since then; later changes and
> releases may have closed, changed, or superseded its findings. Read
> [`docs/current-state.md`](current-state.md) for the current app and its verification limits.

At the time of this audit, findings were checked against that source snapshot; device checks had
not been run for this audit. Historical statements below should not be read as claims about today's
source.

Documents read for this audit:

| Doc | Where | What it is |
|---|---|---|
| `trosic_design_handoff_v3.md` | uploads | **The current authority.** 746 lines, §1–§25. |
| `trosic_dark_theme_switch_v3.png` | uploads | The approved image (390 × 823). |
| `docs/home-phase3-plan.md` | repo | Home sub-release plan + the `railPresentation` decision. |
| `docs/ui-2026-phased-plan.md` | repo | Phases 0–7 of the 2026 direction. |
| `docs/deezer-parity-plan.md` | repo | P0–P10 + gap register G1–G26. |
| `docs/ui-remediation-plan.md` | repo | Phases 0–10 + "deliberately still open". |
| `trosic-2026-design-direction.md` | uploads | The **earlier** direction (7 weeks, §17 checklist). |
| `BRUTAL_AUDIT.md` | uploads | P0/P1/P2 bug list + §12 remediation order. |
| `trosic-ui-mobile-hunt.md` | uploads | P0/P1/P2 UI hunt against 739e51a. |
| `trosic-no-mercy-bug-report.md` | uploads | 4 bugs from v1.10.20. |
| `docs/lyrics.md`, `docs/playback-surface.md`, `docs/ui-audit-verification.md`, `docs/native-compose-refresh-audit.md` | repo | Feature/port records. |

---

## 1. Handoff v3 — the authority. What is left.

### 1.1 §10 Flow feature — one real deviation

| Spec | Now | Gap |
|---|---|---|
| `MADE FOR YOU`, **8** gap, title, **8** gap, copy | eyebrow → 8 → title → 8 → copy | ok |
| Eyebrow **10/14** | 11/14 | deliberate: 11 sp floor (§3 of the direction doc) |
| Waveform + `DAILY MIX`, 6 gap, **bottom inset ~14** | 6 gap, 14 bottom | ok |
| Stack vertically centred in 180 | top 31, bottom 149 | ok |
| Play disc 42 in ≥44, 12 from right/bottom | ok | ok |
| Text column **138** | 138 | ok |
| Cover sizes 82×118 / 80×116 / 73×108, ±5° | exact | ok |

- **Remaining: the layout is short by 4 dp of the document's own arithmetic.** `18 top + 14
  eyebrow + 8 + 46 title + 8 + 44 copy + 6 + 18 wave + 14 bottom = 176`, and the card is 180 — so
  the title sits ~2 dp higher than the reference. Cosmetic, not a defect, but it is the one number
  that does not reconcile.
- **Remaining: 360 dp is unverified on a device.** The zone is fluid (`174 dp`, scale 0.926) and
  tested as arithmetic; whether the covers and the copy look right at that scale is a screenshot
  question.

### 1.2 §11 Mood filters — **the biggest real gap left on Home**

§11 requires, in order: **Flow · Happy · Workout · Party**, four **equal-width** tracks,
`(354 − 3×8)/4 = 82.5` wide, 34 visible / 44 target, horizontally scrollable only at ≤359 or large
text.

**C2 resolved (checked the references, not guessed):** the four labels are partially furniture.
Deezer's own support page lists Flow's moods as **Love, Workout, Chill, Sad, Focus, Party** (or the
older You & Me / Motivation set) [1](https://support.deezer.com/hc/en-gb/articles/115004367189-Improve-Your-Deezer-Flow-And-Play-Flow-s-Moods-and-Genres),
[2](https://support.deezer.com/hc/en-gb/articles/201331091-Deezer-Home). **"Happy" is not a real
Deezer Flow mood** — it appears in none of them. So §11's "Flow · Happy · Workout · Party" is three
real (Flow, Workout, Party) and one invented (Happy). The no-invented-data rule wins: I will not
hardcode these four labels.

What ships today: `homeModeLabels(sections)` returns whatever Flow configs the server sent **plus**
`Favourites` and `Recently played`. That is 2–4 chips in a `LazyRow`.

**C1 built (1.10.38):** the equal-width formula is the document's own — `(content − (n−1)·8) / n`
over the gutter-inset column, so at a 390 dp window four tracks are `(354 − 24) / 4 = 82.5` dp.
The first version of this row subtracted the chip's 5 dp target slack from the *horizontal* gutter
too; that slack is vertical only (`TrosicChip` pads top and bottom), so the row started 5 dp left of
every other section and gave 85 dp instead of 82.5. The row now pads by the plain gutter, and
`TrosicChip` fills its bounded track (`fillMaxWidth` is a no-op under a `LazyRow`'s unbounded item
width), so the track is the visible pill. The width is a pure function (`chipWidthFor`) asserted on
the JVM: 82.5 dp at 390 dp / 4 chips, 354 dp at 390 dp / 1 chip, 66 dp at 320 dp / 4, and it
clamps at 0 rather than going negative.

**Equal tracks are conditional, measured.** Tracks are drawn equal-width only when every real label
fits its share: the label is measured with the chip's own `TextStyle` at the current density and
font scale plus the pill's 32 dp of horizontal padding (`chipLabelFits`, unit-tested). The row's
real chips include "Favourites" and "Recently played" (~100 dp of Manrope), which cannot fit an
82.5 dp track — forcing them in would truncate the chip the user needs to read. When they fit
(short Flow titles, or two chips) the row reads as the reference's selector; otherwise it falls back
to content-width chips. This is a deliberate deviation from §11's four equal tracks, because §11's
four labels are not the labels this app has.

**C3 (1.10.38):** the first cut put a bare `Modifier.horizontalScroll()` on the chip `LazyRow` —
it did not compile (the modifier takes a `ScrollState`), and a `LazyRow` already owns its own
scroll state, so the call was deleted rather than given a second state. The row scrolls inherently
whenever its content (content-width chips at a large font, or many Flow configs) is wider than the
viewport; with equal tracks that fit it does not need to.

It does not give you `Happy` and `Party` unless Deezer starts sending those configs. Flow, Workout
and Party are real moods and will appear on the row when the server sends them; Happy will not,
because it is not a real Deezer mood.

### 1.3 §15 Bottom navigation

- Label is **11 sp**, §15 says **10/14**. This is the same 11 sp floor that forced the eyebrow up,
  and I stand by it — but it is a documented deviation, not a match.
- **Landscape is unimplemented.** §17 wants vertical scrolling with usable dock; the nav is a fixed
  bottom band with no landscape treatment. Nothing in the code reads orientation.
  *(Unverified: it may survive landscape fine — nobody has looked.)*
- Active Home is a tint, not the filled variant §15 allows ("may use a solid selected variant").

### 1.4 §16/§17/§24 Android overflow

- Content column is now capped at **440** on tablets (§17) — shipped in 1.10.34.
- **320 dp is arithmetic only.** All four widths (320/360/390/412) are proven as
  `columns + gap + gutters = width`, but no device or emulator has drawn them.
- §24's checklist is otherwise satisfied *in code*: one safe inset owner, no fake system bars, no
  gesture pill, no document-level horizontal scroll.

### 1.5 §21–§22 Visual QA — **the input now exists; the comparison does not**

Was: the largest honest gap in the project. Now half closed — the part that needed engineering.

- **Screenshots of Home now exist.** `tools/home_screenshots.sh` installs a debug APK whose
  gateway is answered from a fixture (`-Ptrosic.fixture=true`), so the app draws its own Home screen
  with no account, and photographs it at **360 dp and 411 dp, dark and light, plus one scrolled
  frame each** — six images per run, uploaded as the `home-screens` artifact and listed by name and
  pixel size in a workflow notice. Verified on run `49116992297`: six images, viewports confirmed
  as `360x640dp` and `411x731dp` from what the device actually applied.
- **The overflow inspection (§22) runs on every capture** and passed: no node outside the viewport,
  no header overlap between the wordmark and any of the three tools, all four navigation
  destinations inside the viewport. Nodes clipped inside a scrollable ancestor are reported and
  allowed, which is what §22 says about intentional local clipping.
- What is **still open** is §21's actual request: a *side-by-side comparison against the reference*
  at 390 × 823 in dark, judged by the eight named checkpoints with a ~2 px / ~4 px tolerance. That
  needs a human eye on the artifact. The images are now there to compare; nobody has compared them.
- The fixture cannot speak for a live feed. It is one feed shape Deezer could return, evidenced
  field-by-field by `docs/trosic-port/samples/`. A capture from a real signed-in phone (call it
  A2 in `docs/remaining-work-phases.md`) remains the stronger check and is still worth doing.

---

## 2. `docs/home-phase3-plan.md` — still open

| Item | State |
|---|---|
| 3.1 Greeting header | **Removed after app verification.** Home now starts directly with the Flow hero; no account greeting or saved-track count. `HomeGreeting.kt` and its behavior code were removed; `HomeGreetingTest` pins absence. |
| 3.2 Living hero | **closed by handoff v3.** The cover-wash hero this plan describes was *deleted* in 1.10.33 — v3 §10 supersedes it (§4 forbids gradients and cover-dependent ink). Do not reopen. |
| 3.3 Rail vocabulary (`railPresentation`) | **built (D1 1.10.39 – D6 1.10.44; D7 large square mix conditional).** `railPresentation` in `ui/HomeRails.kt` classifies every feed row (layout + dominant type, never title; unknown/tie → `CARD`; no titled items → no rail). **D2 built:** `GRID`/`HORIZONTAL_GRID` → compact 2-row grid (`RailCompactGrid`). **D3 built:** artist rows → 112 dp circles (`RailArtistCircles`). **D4 built:** album rows → 280×120 release cards (`RailReleaseCards`). **D5 built:** track rows → numbered rows (`RailNumberedRows`, feed-order numbers only). **D6 built:** show rows → 140 dp podcast tiles (`RailPodcastTiles`). Every rail shape in `docs/phase-d-plan.md` is built except large square mix (D7), which is deferred until a size exists — no reference in the repo gives one. |
| 3.4 Mood swipe | **not built**, and still blocked on the dependency question the plan flagged (`HorizontalPager` is not on the compile classpath explicitly). |

Also in that plan and still true: `railPresentation` must be a pure function on
`HomePageSection.layout` + dominant `HomePageItemType`, **never** on the section title.

---

## 3. `docs/ui-2026-phased-plan.md` — phases 3–7

Phase 0 (device smoke) ✅ shipped · Phase 1 (type/spacing) ✅ 1.10.23–24 · Phase 2 (colour from
covers) — partially built, then **partly retired** by v3 (the mini player's cover tint was removed
on purpose: §4 forbids text contrast depending on artwork).

Still open:

- **Phase 3 Home** — direct-to-hero Home (greeting removed after app verification), rail vocabulary, mood swipe (as above).
- **Deezer-feeling pass (DZ1–DZ6)** — plan in `docs/deezer-feel-plan.md`, driven by the designlang
  measurement of deezer.com (4 Nov 2026) and the 390×844 capture. The colour identity is already
  Deezer's (`brand #A238FF`, `bg #0E0D12`); the system around it was not: an inverted primary
  button, 19 type sizes with 53 of 80 tokens under 14 sp, 62 hand-written radii over 19 values, and
  one equaliser on a single row. **DZ1 built (1.10.49):** `TrosicButton` = `brandFill` + white bold
  ink, radius 12, 20 dp padding; hollow transparent + 1 dp `controlBorder` (#6F6D71 dark — measured
  #555257 is 2.52:1 — #555257 light); `brandFill` unremapped by `OnColourSurface`; ratchet 212→210.
  **DZ2 built (1.10.50):** the corner family 3/9/12/16/20/pill replaces 62 literals over 19 values; 0 numeric `RoundedCornerShape(..dp)` left in `ui/`; the mini player is a 12 dp card (pixels contradicted the capsule assumption). Next: DZ3 type ladder.
  **DZ3 built (1.10.51):** all 82 `TrosicType` tokens sit on the ten-step ladder 11·12·14·16·18·20·24·36·40·46 (from 19 sizes, 11 fractional), line heights moved with the size; the 5 inline `fontSize =` literals are gone (player reads `fullTitle`/`fullArtist`/`fullTime`/`playerToolLabel`/`playerTime`, `TrosicArtTile` takes `initialStyle: TextStyle`); `TypeLadderTest` (7) pins it; `PlayerLowerSectionTest` updated. Next: DZ6 player surface.
  **DZ4 built (1.10.52):** `Motion.kt` pure motion language; `MiniEqualizer` → shared `TrosicEqualizer` (mini player while playing, NOW PLAYING, Flow DAILY MIX glyph, active row); cover breathes 1.0↔1.02 / 0.92 paused; skeleton pulses 0.45↔0.8 per group; reduce-motion still states; ratchet 210→209; `MotionLanguageTest` (11). Next: DZ6 player surface.
  **DZ5 built (1.10.53):** seven contrast-checked accents per appearance in Settings ▸ Appearance; independently saved dark/light choices in `PreviewSettings`; `accentPalette(id, dark)` feeds brand/fill/ink/wash/selected-filter roles into `LocalTrosicColors`; bright dark coral/gold use dark button ink; default violet preserves existing brand. `AccentPaletteTest` (9). Not verified on a device. Next: DZ6 player surface.
- **Phase 4 The player** — F1 1.10.46 (cover wash existed; cover `width − 44`, 160-340), F2 1.10.47 (72 dp play, 48 dp neighbours, active dots), F3 1.10.48 (seek bar 4→8 dp on drag, thumb only while touching, haptic every 10%), and **F4 1.10.70** (axis-dominant cover swipes: left/right skip, down minimises; Compose UI and pure direction tests). Remaining: karaoke lyrics (28 sp current, 22 sp at 40 %, upper third, tap to jump) and shared-element morph. F4 has CI interaction coverage but still needs physical-device swipe review before the next F-item. **Risk highest.**
- **Phase 5 Library and detail** — artist-library coverage is built for 1.10.55: every artist
  returned from `getArtists()` is mapped to a circular portrait and name with no UI count cap;
  real ids open detail and id-less entries remain visible with a search fallback. Unit coverage is
  added; phone/live-account verification is still pending. Remaining Phase G work: 2×2 mosaics for
  playlists with no art, remembered grid/list toggle, pinned Liked-songs card, shrinking headers
  with cover gradient, artist detail full-width photo with 40 sp name and outlined follow pill,
  animated equaliser on the playing row.
- **Phase 2 typography and spacing** — shared semantic type roles remain centralized in `Theme.kt`;
  `Spacing.kt` now exposes the measured 2 dp base and exact-value step tokens. 419 same-value spacing
  call literals were migrated across screens, sheets, dialogs and player/search surfaces; 34 odd
  legacy values remain explicitly ratcheted rather than rounded. The per-page mapping, double audit
  and unverified list are in `docs/phase-2-design-system-audit.md`. Built for 1.10.56; pending CI,
  release and phone review. Source mapping is not device verification.
- **Phase 6 Motion and states** — shared elements, spring press, like burst, cross-fade on track
  change, skeletons shaped like the real layout with a 1.2 s shimmer, §11 empty/error copy (current
  strings are still developer wording — e.g. `"No categories came back."` at
  `DesignOverlays.kt:798`, `"Nothing to show yet."` at `:816`), offline amber banner.
- **Phase 7 Brand and platform** — logo mark, wordmark, themed icon, splash with one ring
  animation, warm-light refinement, edge-to-edge audit, predictive back, Glance widgets, QS tile,
  large notification art.
- **Phase 0 leftover:** the plan wanted screenshots at **360×640 and 412×915, dark and light**, on
  Home/Library/Player/Search. Only three sign-in screenshots exist.

---

## 4. `docs/deezer-parity-plan.md` — genuinely open gaps

Status table says P1–P8 landed. Verified in code as **still open**:

| ID | Gap | Evidence today |
|---|---|---|
| **G22** | ~~Sign-in WebView UA + `proof` check~~ **CLOSED — not a defect** | The WebView setting no UA is **correct on Android**: Sonora's Safari string exists because its *Linux* WebKit defaults to a Firefox agent the anti-bot rejects, and Android's WebView already presents Chrome-on-Android — the other thing Sonora names as right (`playbook.md` S8.5). The `proof` half was already implemented: `arlFromInput` requires a non-empty hex-shaped value, not the cookie's name. This row used to call it "the highest-value remaining backend fix"; acting on it would have been a regression. The correction, and why the error happened, are in `deezer-parity-plan.md` G22. |
| **G23** | ~~Share links built inline, unguarded~~ **CLOSED (1.10.37)** | `deezerTrackShareUrl` (`ShareLinks.kt`) guards the id; both call sites use it. The dead-link case was not `flow:` — no such media id exists — but `episode:<id>`, which the player passes straight to the share sheet, and negative upload ids. 8 tests in `ShareLinksTest`. |
| **G24** | Artwork not sized to physical pixels | `ImageDetails.customUrl()` exists and has **no production caller**; every tile downloads a fixed size and Coil resizes after the fact. |
| **G8** | No AI marks | `ai` → 0 hits. |
| **G11** | No playlist cover editing | not built. |
| **G20** | No on-device probe | not built. |
| **P6b residual** | Releases with `filter_role_id: [0]` explicitly, as the reference does for its track view | open. |
| **P6c residual** | **The drag gesture for playlist reorder.** The rule and the write are tested; the touch handling is not built. The sheet rows work, dragging does not. |
| **P10** | Close-out — delete the legacy surface, fix `docs/sonora/README.md` (describes a pre-`a99c381` tree) and stale `docs/trosic-port/RECON.md` paths | open. |

`SettingsStore` and `QueueStore` are now **single instances** via `TrosicSession` (BRUTAL_AUDIT §12.3
closed), `savedAt = System.currentTimeMillis()` is present (`BrowsePresenter.kt:1808`, §12.2
closed), and `playHomeMode` uses `Dispatchers.IO` (§12.4 closed).

---

## 5. `BRUTAL_AUDIT.md` §12 — remediation order, item by item

| # | Item | State |
|---|---|---|
| 1 | Merge the P0 fix, tag, publish | ✅ 1.10.19 |
| 2 | `savedAt` on the snapshot + a staleness test | ✅ `BrowsePresenter.kt:1808` |
| 3 | Merge the two `SettingsStore`s and two `QueueStore`s | ✅ single instances in `TrosicSession.kt:54-55` |
| 4 | `withContext(IO)` around `api.track`/`flow` in `playHomeMode` | ✅ `DesignScreens.kt:506` + the same shape for `RECENT_MODE` |
| 5 | Guard ARL rotation against out-of-order writes; clear `onArlRotated` in sign-out | ⚠️ **partly.** `onArlRotated = null` is set at `MainActivity:516` and `BrowsePresenter:576`. Out-of-order write guarding is unverified. |
| 6 | Real device smoke test in CI | ✅ shipped — but it only proves the app *launches and signs in*. |
| 7 | **Make the UI source-scan tests prove they can fail** | ❌ **still open.** No scan test has a known-offender fixture asserting the regex matches. This is the same class of blindness the audit found, one layer up. |
| 8 | Correct README / version-history claims | ⚠️ unverified — I have not re-read `README.md` against the tags. |

---

## 6. `trosic-ui-mobile-hunt.md` — the P1/P2 list

Closed: tab-bar blow-up (1.10.20), mini-player blow-up, empty bottom band (`LocalBottomInset`),
toast floating mid-screen (`TrosicToast` reads `LocalBottomInset`), player ripple (`indication =
null` at `DesignPlayer.kt:330`), duplicated card titles, library artwork.

Still open:

- **#8 Hero/greeting copy** — the hunt's "Home has no greeting" is the same as 3.1.
- **#9–#14 (player page density, queue affordances, etc.)** — not re-verified in this pass; they
  overlap Phase 4 and are better closed as part of it than one at a time.
- **`glass2` is 94 % opaque** (`Theme.kt:98`, `0xF0`), so the hunt's bug #4 — "any overflow looks
  like a blackout" — is latent rather than fixed. The tab bar no longer uses glass, so nothing
  currently shows it.

---

## 7. `trosic-2026-design-direction.md` §17 — definition of done

Per screen: correct at 360×640 and 412×915, font 1.0 and 1.3, light and dark; **a loading skeleton,
an empty state and an error state**; ≥48 dp tap areas; tokens only; reduce-motion honoured.

Honest score: tokens ✅, reduce-motion ✅ (`designMotionDuration`), tap areas mostly ✅ (44 dp in the
v3 surfaces, 48 dp is the direction doc's stricter number and not universally met), **skeletons ❌**
(Phase 6), per-screen empty/error copy ⚠️ (developer wording remains in the section sheets).

---

## 8. What I would do next, in order

1. ~~**Screenshot Home in CI**~~ — **DONE (1.10.36).** `tools/home_screenshots.sh` photographs Home
   at 360 and 411 dp in both appearances, plus a scrolled frame each, through a debug fixture
   transport; the §22 overflow probe runs on every capture. What remains of §21 is the side-by-side
   comparison, which needs a human eye.
2. ~~**§11 equal-width filter tracks**~~ — **DONE (1.10.38).** Equal-width `(content − (n−1)·8) / n`
   tracks over the gutter-inset column (§11's 82.5 dp at 390), drawn only when every real label
   fits its share; otherwise content-width chips in the `LazyRow`. The bare
   `horizontalScroll()` that broke the build is gone. See §1.2.
3. **Phase 3.3 rail vocabulary** — the remaining rails still all look identical, which is the one
   place the app still reads as "one card repeated".
4. **Phase 3.1 greeting.**
5. ~~**G22 sign-in UA + proof**~~ — closed as *not a defect*; see the G22 row. It was the
   highest-ranked item on this list for three revisions and acting on it would have broken sign-in.
6. ~~**Audit item 7**~~ — **CLOSED (1.10.37).** All four source scans now live in `ScanRules` as
   pure functions, and `ScanFixturesTest` runs each over a fixture it must catch and one it must
   leave alone. The type-floor scan also gained `specText(...)`, which it could not see before —
   the whole type scale is built from that helper.
7. Then Phase 4 (the player), which is the largest and riskiest block and should not be started
   before §21 can actually be checked.

---

## 9. Explicitly not remaining (closed, do not reopen)

- The cover-wash hero, fanned covers, gradient drift, grain, ambient glow, 0.64 em eyebrow tracking —
  **deleted on purpose** by handoff v3 §4/§10.
- Mini-player cover tint and cover-coloured progress — removed by v3 §14.
- 512 MB cache constant, AES-ECB URL path, `getAllFeedbacks` favourites fallback, static catalogue of
  invented artists/genres/moods, `TabButton.fillMaxSize`, unconditional `ContentInset`,
  negative paddings.
- `SettingsStore`/`QueueStore` duplication, `savedAt`, `playHomeMode` main-thread network.
