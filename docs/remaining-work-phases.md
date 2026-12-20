# The path from 1.10.34 to done — historical phase record

> **Historical plan.** The milestones below were drafted from the v1.10.34 baseline and later
> received outcome notes; the original ordering and remaining-work language is not a live backlog.
> The app is now at v1.10.63. See [`docs/current-state.md`](current-state.md) for today's feature
> inventory and verification limits.

This document records the phase plan and evidence as they were added. Its original baseline was
`main` @ `e0c5919` (v1.10.34 / code 85); later sections record subsequent outcomes.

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

## Phase B — Close the backlog properly — **DONE (1.10.37)**

Four items, and the most valuable thing about this phase turned out to be the one that needed no
code at all.

### B1 — G22, the sign-in user agent: **closed as not a defect** (no code change)

The plan said to set a Safari agent on the sign-in WebView, "because Deezer's anti-bot rejects
Firefox". Checking it against Sonora, which is the authority, reverses it:

- Sonora's Safari string exists because its sign-in window is **Linux WebKit**, whose *default*
  agent is the Firefox string the anti-bot rejects (`playbook.md` S8.5).
- **Android's `WebView` default agent is already Chrome-on-Android**, which is the other thing S8.5
  names as correct. So `DeezerSignIn.kt` setting no UA is right, and setting Safari would have been
  the bug.
- The "the API client's Firefox string is wrong" reading is also wrong: `pipeline.md` lists Firefox
  142 as the **API** agent with the note "anti-bot: browser-like UA required", and S8.5's "never the
  desktop Firefox string" is scoped to the *WebView*. Trosic matches Sonora on both sides.
- The second half of G22 — the `proof` check — was already implemented: `arlFromInput` accepts an
  `arl` only as a non-empty, hex-shaped value, so the cookie's *name* alone cannot pass.

This item had been ranked "the highest-value backend fix left, and the one most likely to be
costing real sign-ins today" for three revisions of two documents. Acting on it would have broken
sign-in on every Android device. The row is marked closed **with the error visible** rather than
deleted: the failure mode was carrying a desktop-Rust finding across platforms without re-deriving
it, and that is worth being able to read.

### B2 — G23, share links: fixed

`deezerTrackShareUrl` (`ShareLinks.kt`) guards the id; both call sites use it, and a refused id
produces a sentence instead of a dead link. The documented case was a `flow:` id — **there is no
`flow:` media id in this app**. The real one is `episode:<id>`, which `episodeMediaId` builds and the
player hands straight to the share sheet: sharing a playing podcast episode produced
`deezer.com/track/episode:4821`. Negative ids (user uploads, per Sonora) were the second case.
8 tests.

### B3 — the dead-key tables: deleted

Four invented sheet titles ("Your favourite artists", "Made for you", "Mixes inspired by…", "Fresh
picks of the week") sat in a `when` for keys nothing produced. They are **deleted, not remapped**:
`TrosicSectionSheetContent` has no branch for those keys either, so a sheet reached by one of them
would have drawn `NothingYet` under a headline promising a curated shelf. The five keys that remain
are the reachable ones, each named after the rail whose See-all opens it.

### B4 — the scans prove they can fail: done, and it found a hole

All four source scans now live in `ScanRules` as pure `String -> List<…>` functions, and
`ScanFixturesTest` runs each over a fixture that **must be caught** and one that must be left alone,
shaped like the code that actually occurs here.

Two things came out of writing the fixtures:

- **The 11 sp floor could not see the type scale.** It scanned `fontSize =` only, and almost the
  whole scale is built from `specText(Font, Weight, 10.5.sp)`. A sub-floor size passed positionally
  to that helper was invisible. Now read as an argument list.
- **Paren-balance has to fail closed.** Porting the spacing scan, the first draft looped to the end
  of the file when the parens did not balance — it hung. The shipped version returned null and
  `continue`d. That guard is the difference between a scan that under-reports and one that hangs a
  build, and it is now stated in the code rather than implied.

The real scans still report **213 off-grid spacing, 0 sub-floor type, 0 negative padding** over the
tree, so the refactor did not move any number — it only made each rule provable.

---

## Phase C — The mood filter row (§11) — **built (1.10.38); C2 resolved by reference check**

**C2 resolved by checking the references, not by guessing.** §11 names four fixed labels —
**Flow · Happy · Workout · Party** — and the no-invented-data rule says a chip exists only when a real
Flow config is behind it. The question was whether those four are data claims or editorial furniture.
The answer comes from Deezer's own support pages: Flow's moods are **Love, Workout, Chill, Sad, Focus,
Party** (or the older You & Me / Motivation set) [1](https://support.deezer.com/hc/en-gb/articles/115004367189-Improve-Your-Deezer-Flow-And-Play-Flow-s-Moods-and-Genres),
[2](https://support.deezer.com/hc/en-gb/articles/201331091-Deezer-Home). **"Happy" is not a real
Deezer Flow mood** — it appears in none of them. So §11's four are three real (Flow, Workout, Party)
and one invented (Happy), and the no-invented-data rule wins. I will not hardcode these four labels.

- **C1 — equal-width tracks, honestly sized.** `(content − (n−1)·8) / n` over the gutter-inset
  column, so at a 390 dp window the column is 354 dp and four tracks are §11's own 82.5 dp. The
  chip's 5 dp target slack is vertical only, so the row pads by the plain gutter — the first cut
  subtracted the slack horizontally too, which both started the row 5 dp left of every section and
  gave 85 dp instead of 82.5. `TrosicChip` fills its bounded track (`fillMaxWidth` is a no-op under
  a `LazyRow`'s unbounded item width) and ellipsises its label rather than cutting it. The width
  is a pure function (`chipWidthFor`) asserted on the JVM: 82.5 dp at 390 dp / 4 chips, 354 dp at
  390 dp / 1 chip, 66 dp at 320 dp / 4 chips, clamped at 0. **Built (1.10.38).**
- **C1a — equal tracks only when the labels fit.** The tracks are equal-width only when every real
  label fits its share, measured with the chip's own `TextStyle` plus its 32 dp of pill padding
  (`chipLabelFits`, unit-tested). "Favourites" and "Recently played" cannot fit 82.5 dp, so with
  them on the row it falls back to content-width chips instead of truncating the chip the user
  needs to read. **Built (1.10.38); a deliberate deviation from four fixed equal tracks.**
- **C3 — horizontal scroll.** The first cut added a bare `Modifier.horizontalScroll()` to the chip
  `LazyRow`; it did not compile (the modifier takes a `ScrollState`) and a `LazyRow` already owns
  its own scroll state, so it was deleted rather than given a second state. The row scrolls
  inherently whenever its content is wider than the viewport — content-width chips at a large font,
  or many Flow configs. **Built (1.10.38).**

**Exit:** with short labels and four chips the row reads as one selector with four equal tracks
(82.5 dp at 390); with the real account chips it is content-width and scrolls inherently when they
overflow; no chip can play a mix it is not named after (the `onMode` handler resolves to the Flow
config of its own card, already tested in `LiveBrowseTest`). **Not verified on a device** — the
geometry is asserted on the JVM and the fixture screenshot job photographs the row, but nobody has
looked at it at 1.3× font or in landscape.

**What it does not do:** it does not give you `Happy` and `Party` unless Deezer starts sending those
configs. Flow, Workout and Party are real moods and will appear on the row when the server sends them;
Happy will not, because it is not a real Deezer mood.

---

## Phase D — Rail vocabulary (Phase 3.3, the largest visible win) (D1–D6 built; D1–D6 shipped, D7 conditional)

Every rail on Home that is not the artists grid or the mood tiles was **one identical `TrosicCard`**.
That repetition is the last place the app reads as "a card component used nine times" rather than
as a designed page.

**Plan: `docs/phase-d-plan.md`.** The 5-item list this section used to carry and the 6 shapes in
`docs/home-phase3-plan.md` §3.3 contradicted each other — "large square mix" was assigned to no
item. Resolved there as **D1 (classifier) + one release per shape**, with the large square mix
deferred (D7, conditional) until a dimension exists: the repo's references name it and give no
number.

- **D1 — `railPresentation`** — **built (1.10.39).** The pure classifier in
  `ui/HomeRails.kt`: `railPresentation(section)` = layout + dominant `HomePageItemType` (+ item
  facts), **never** the title. `GRID`/`HORIZONTAL_GRID` with ≥ 2 titled items → `COMPACT_GRID`;
  otherwise dominant type (strict majority-of-leaders and ≥ half of the titled items): artist →
  circles, album → release cards, track → numbered rows, show → podcast tiles; anything else, a
  tie, no dominant type or `OTHER` → `CARD`. No titled items → `null` (no header, no row).
  `RailCardRow` is the old inline rail verbatim; every shape still draws it until its own release.
  Table tests over all 12 item types, the grid rule, the tie/unknown fallback, title independence,
  `railOpens` == `isOpenable`, and source checks (`HomeRailsTest`, 14 tests).
- **D2 — compact 2-row grid** for `GRID` / `HORIZONTAL_GRID` — **built (1.10.40).** `RailCompactGrid`
  in `ui/HomeRails.kt`: the feed's column-major pairs are deinterleaved into two visual rows, each
  composed as its own keyed horizontal `LazyRow` (a top-row swipe no longer moves the bottom row).
  Column width remains derived from the live window `(min(w, 440) − 2·20 − 2·12) / 3` (108.67 at
  390, 85.33 at 320; no reference gives a size, plan D2/O1), with bounded `width(columnWidth)` cards
  from the shared `RailCardTile`. The fixture's "New releases" row is the grid; the fixture needed
  no edit. Tests: width arithmetic at 320–900 dp, row deinterleaving/no-loss, separate keyed
  `LazyRow` source check.
- **D3 — 112 dp artist circles** for artist-dominant rows that did not qualify as §12's grid — **built
  (1.10.41).** `RailArtistCircles`: 112 dp circular portrait (`ArtistCircleSize`, `CircleShape`),
  the artist's monogram (`artistInitials`) behind the photo as the only fallback, name under it,
  the item's own `"N fans"` subtitle only when the feed sent one. Fixture gains a "More artists"
  ROW of three real artists (Noah Kahan, Ariana Grande, Linkin Park — `chart-artists.json`) placed
  after §12's row; title/hash pins moved. Tests: size + monogram table + shape source checks +
  fixture classification pin.
- **D4 — 280×120 release cards** for album-dominant rows — **built (1.10.42).** `RailReleaseCards`:
  280×120 card, 120 dp square artwork at the leading edge, title + artist line (item subtitle) +
  the year only when `releaseYear` (`ArtistDiscography.yearOf`) returns one; no explicit badge (the
  feed's album item has no flag). Fixture gains an "Albums for later" ROW of two real albums
  (Souvlaki, Echo — `chart-albums.json`); hash pin moved (16). Tests: size constants, the year
  table (present / null / blank / garbage / 0000-00-00 / non-album), card source checks.
- **D5 — numbered track rows** for track-dominant rows — **built (1.10.43).** `RailNumberedRows`: a
  `Column` of `TrosicTrackRow(numbered = chartRowNumber(index))` over the titled items in feed
  order; feed order only (no chart rank — the private feed's `RANK` is popularity), no artist
  target, no row cap (O2). Fixture gains a "Top tracks" ROW of three real tracks (Dracula explicit,
  Boston, Choosin' Texas — `chart-tracks.json`); hash pin moved (19). Tests: numbering table incl.
  untitled gaps, rail source checks, fixture classification pin.
- **D6 — 140 dp podcast tiles** for show-dominant rows — **built (1.10.44).** `RailPodcastTiles`:
  140 dp square tile (`PodcastTileSize`), name below in `cardTitle` (2 lines), monogram fallback.
  No subtitle: `Show` has no count field and `SHOW_DESCRIPTION` is prose. Fixture gains a
  "Podcasts to try" ROW of three real shows (`chart-podcasts.json`); hash pin moved (22). Tests:
  140 dp + no-figure/no-subtitle source checks, fixture classification pin.
- **D7 — large square mix (conditional)** — only when a dimension exists. Not built.

Each is one release, each keeps `isOpenable` gating and the existing `onOpenItem` dispatcher, each
has a table test per item type **plus** an unknown-type fallback so a new Deezer type cannot blank
a rail.

**Exit:** two adjacent rails no longer look identical; an unknown type still draws something.

---

## Phase E — Home greeting (Phase 3.1) — **removed after app verification**

The personalized greeting and saved-track count above the Flow hero were removed at the user's
request after app verification. Home now begins with the hero; no name or count line reserves space.
`HomeGreeting.kt` is removed and `HomeGreetingTest` pins that the greeting cannot return unnoticed.

---

## Phase F — The player (Phase 4) (4–6 releases, the riskiest block) (F1 1.10.46, F2 1.10.47, F3 1.10.48)

Do not start this before Phase A exists. It is the largest surface in the app, it adds six new
interaction behaviours, and every one of them can fight the existing gesture handling.

Split so each piece ships alone:

- **F1 — cover-coloured background** + cover sized `width − 44`, capped 340, floor 160 — **built
  (1.10.46).** The cover-coloured wash already existed (`rememberCoverPalette` + `backgroundColour`,
  the brief's §2 gradient); the cover was a fixed 272 dp cap with no floor and is now
  `playerCoverSize(windowWidth)` = `min(w, designContentWidth(w)) − 2·22`, coerced to 160..340.
  Tests: `PlayerCoverTest` (390→340, 360→316, 411→340, 320→276, 900→340, 204→160, 100→160, 0→160;
  the player's 22 dp gutters pinned; the old 272 cap pinned gone; the wash still keyed on the
  playing cover).
- **F2 — the transport**: 72 dp play, 48 dp neighbours, dot under active shuffle/repeat — **built
  (1.10.47).** Play disc 61→72 dp, row floor 61→72; neighbours already 48; repeat gained the 5 dp
  active dot shuffle had (`repeatActive = repeatMode != OFF`); the two dot spacers moved 3→4 dp
  (ratchet 213→212). Tests: `PlayerTransportTest`.
- **F3 — the seek bar**: 4→8 dp on drag, thumb only while touching, haptic every 10 % — **built
  (1.10.48).** `seekTrackHeightDp(dragging)` 4→8 dp, `seekHapticBucket(fraction)` (0..9, −1 for
  non-finite), thumb drawn only while `seekFraction != null` (it used to sit on screen always);
  haptic fires when the bucket changes, read via `rememberUpdatedState`, gated on the existing
  `haptics` setting. Tests: `PlayerSeekBarTest` (5).
- **F4 — gestures**: **built (1.10.70)** — a left/right axis-dominant cover swipe skips next/previous;
  a downward cover swipe minimises. The 72 dp threshold, diagonal/upward rejection, track-change
  cancellation, playback/lyrics-face gating, and callback routing are covered by JVM and Compose UI
  tests. Gestures are scoped to the artwork face and do not change `BackHandler` or sheet routing.
  CI interaction tests pass; physical-device swipe review remains unclaimed.
- **F5 — karaoke lyrics**: 28 sp current, 22 sp at 40 %, upper third, tap to jump.
- **F6 — the shared-element morph** from cover to mini player.

**Exit:** each F-item is a release; F4 specifically must be installed and swiped on a phone before
the next one starts.

---

## Phase DZ — the Deezer-feeling pass (DZ1–DZ6) (6 releases; plan: `docs/deezer-feel-plan.md`)

The visual layer only — Sonora's data, API and behaviour untouched. References: the designlang
measurement of deezer.com (4 Nov 2026) and the 390×844 artist-page capture. The audit found the
colour identity is already Deezer's (`brand #A238FF`, `bg #0E0D12`); what is not is the system
around it: an inverted primary button, a 19-step type scale whose median token is under 14 sp, 62
hand-written radii over 19 values (the most-used is an accidental pill), and one equaliser that
lives on a single track row.

- **DZ1 — the accent does something (buttons)** — **built (1.10.49).** `TrosicButton` is the
  measured button: `brandFill` fill + white bold ink, radius 12 (was 23), 20 dp horizontal padding;
  hollow transparent + 1 dp `controlBorder` (#6F6D71 dark — the measured #555257 is 2.52:1 on the
  dark page — #555257 light). Fill reads `brandFill`, not `brand`, because the detail Play/Save row
  sits inside `OnColourSurface` which remaps `brand` to ink; the test pins `brandFill` unremapped.
  Ratchet 212 → 210. Tests: `AccentButtonTest` (6). Not verified on a device.
- **DZ2 — corner family** — **built (1.10.50).** The measured family 3 / 9 / 12 / 16 / 20 / pill
  replaces 62 hand-written `RoundedCornerShape(..dp)` literals over 19 values (0 numeric literals
  remain in `ui/`). `Radius` is `micro/small/control/card/hero/full`; `tile/hero/bar` deleted;
  legacy names alias the family. The accidental pills (19/17/22/15/13/11, the 1/2 dp bars) are
  `Radius.full`; cards 14→16; Flow feature stays 20; player cards 24→20. **The mini player is a
  12 dp card, not a capsule** — a Nov 2025 Deezer screenshot's pixels show ~11 dp at 390 dp, so
  the plan's capsule assumption was corrected. Tests: `CornerFamilyTest` (6). Not verified on a
  device.
- **DZ3 — the type ladder** — **built (1.10.51).** All 82 `TrosicType` tokens now sit on ten steps
  (11 · 12 · 14 · 16 · 18 · 20 · 24 · 36 · 40 · 46), down from 19 sizes, 11 of them fractional;
  line heights moved with the size. The five inline `fontSize =` literals are gone — the player
  reads `fullTitle` / `fullArtist` / `fullTime` / `playerToolLabel` / `playerTime` (two new tokens)
  and `TrosicArtTile` takes `initialStyle: TextStyle`. `TypeLadderTest` (7) fails if a token leaves
  the ladder or an inline size returns. Guarded by TypeFloorTest (11 sp floor) and the Home
  captures + overflow probe at 360 / 411 dp. Not verified on a device.
- **DZ4 — the beating heart** — **built (1.10.52).** `Motion.kt` is the motion vocabulary as pure
  values (`equalizerBarHeightDp`, `breathScale`, `skeletonAlpha`) with still states under
  reduce-motion. `MiniEqualizer` → shared `TrosicEqualizer`, drawn in the mini player (beats only
  while playing), beside NOW PLAYING (ink), on the Flow card's DAILY MIX glyph (replaces the
  static music icon) and on the active track row. Player cover breathes 1.0↔1.02 playing / 0.92
  paused (1.0 when reduced); `ShimmerBlock` pulses 0.45↔0.8 per skeleton group. All through
  `designMotionDuration`. Ratchet 210→209. Tests: `MotionLanguageTest` (11). Not verified on a
  device.
- **DZ5 — user accent palette** — **built (1.10.53).** Seven swatches per appearance in Settings ▸
  Appearance; dark/light selections persist independently in `PreviewSettings`. `accentPalette(id,
  dark)` derives brand/fill/ink/wash/selected-filter roles, applied via `LocalTrosicColors`. Every
  accent meets ≥3:1 against its page and ≥4.5:1 with chosen button ink (white, or dark ink for
  bright dark-mode coral/gold). Tests: `AccentPaletteTest` (9). Not verified on a device.
- **DZ6 — the player as the identity surface** (phone-verified): 72 dp disc becomes `brandFill`,
  equaliser beside NOW PLAYING, breathing cover, blurred artwork at 25 % with a solid fallback.

**Exit:** each DZ item is a release; DZ6 is installed and looked at on a phone, like F4/F5.

---

## Phase 5 — Library artists (1 release)

**Goal.** Every Artist returned by `getArtists()` appears in the Library without a downstream count
cap, as a circular portrait with its name. Do not mistake the two-letter initials fallback's
`.take(2)` for an artist-list limit. Artist entries without an id remain visible; their tap searches
the name rather than inventing a detail id.

**Trace audit 1 — data to UI.** `DeezerApi.getArtists()` reads every object in the gateway's
`TAB.artists.data` response and maps it to `Artist`; `BrowsePresenter.loadLibraryAll()` stores the
full result in `BrowseState.Library.artists`; `libraryItems()` calls `libraryArtistItems()` over the
entire list; the Library page filters by query/category and chunks the resulting list for a
scrollable two-column grid. No `.take(n)` or `shown` page is applied to this path. The request asks
for `LIBRARY_PAGE = 2000`, matching Sonora's `profile_tab` implementation; this is an API page-size
request, not a UI cap, and no claim is made that Deezer returns more than its response contains.

**Trace audit 2 — rendering and navigation.** `DesignLibraryItem.Kind.ARTIST` selects the circular
portrait branch. `DesignCoverImage` uses the response portrait, initials are only a loading/error
fallback, and the artist's name is printed beneath it. A real id opens the artist route; an id-less
artist stays in the list and uses the existing search fallback. `ArtistLibraryPresentationTest`
asserts order, count preservation, id-less inclusion and item kind. Source review confirms that the
only artist `.take(2)` calls are initials generation, not data selection.

**Files for this phase:** `android/app/src/main/java/app/trosic/ui/DesignCatalog.kt`,
`android/app/src/main/java/app/trosic/ui/DesignScreens.kt`,
`android/app/src/test/java/app/trosic/ui/ArtistLibraryPresentationTest.kt`,
`android/app/build.gradle`, `docs/remaining-work.md`, and this phase log.

**Exit/gates.** Run the unit test and the complete release CI gates, inspect the phone screenshots
in both themes, then confirm the real account's full artist list can scroll to its end. Device/live
account verification is not complete until the user performs that check; no visual-success claim is
made by source tests alone.

---

## Phase 2 — Shared typography and spacing (1 release)

**Goal.** Use the supplied deezer.com research as a reference for one shared mobile design system,
not as proof that web CSS pixels equal Android dp. Typography remains semantic in `Theme.kt`;
`Spacing.kt` now represents a 2 dp base with exact-value increments and semantic aliases. Migrate
layout gaps and insets to the tokens without changing their values or mechanically rounding visual
geometry.

**Audit 1 — page mapping.** `docs/phase-2-design-system-audit.md` maps Sign-in, Home, Explore,
Search, Library, details, Player, Queue/Lyrics, Settings, Sheets/Dialogs and App Updates to their
`TrosicType`, `Spacing` and `Radius` roles. It marks which rendering claims still need live device
review.

**Audit 2 — source scan and exception review.** 419 exact dp literals in layout spacing calls were
replaced by same-value tokens across screen, overlay, player, rail and search composables. The
spacing scan now recognizes zero as a no-gap value and every even step from 2–56 dp. Its fixtures prove even values (including
2, 6 and 10) are accepted and odd conditional values are still detected. 34 odd-valued legacy
exceptions remain; they were not rounded without visual evidence. Fixed component sizes are not
spacing and were not changed.

**Files:** `Spacing.kt`; `DesignComponents.kt`, `DesignOverlays.kt`, `DesignPlayer.kt`,
`DesignScreens.kt`, `HomeRails.kt`, `SearchResults.kt`; `ScanFixtures.kt`, `ScanFixturesTest.kt`,
`SpacingScaleTest.kt`; `android/app/build.gradle`; `docs/phase-2-design-system-audit.md`,
`docs/remaining-work.md`, and this file. `Theme.kt` already centralizes the semantic type ladder in
the released baseline and remains the source of truth; no duplicate type scale was introduced.

**Exit/gates.** Unit tests, lint, debug/release build, Home screenshots at 360 and 411 dp in both
themes, and device review of the mapped pages. CI/device visual review is still pending; the source
migration itself is not proof of visual correctness.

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
| C | §11 equal-width filters | 1–2 | low | **yes — C2** — shipped 1.10.38 |
| D | Rail vocabulary | 6 (plan: D1–D6, D7 conditional) | medium | no | D1 1.10.39 … D6 1.10.44 |
| E | Home greeting | 1 | low | no | Removed after app verification |
| F | The player | 4–6 | **highest** | after A only | F1 1.10.46, F2 1.10.47, F3 1.10.48 |
| DZ | Deezer-feeling pass | 6 | low–medium | no | DZ4 1.10.52 |
| G | Library, detail, states | 4–5 | medium | no |
| H | Brand, platform | 3–4 | medium | optional |
| I | Parity close-out | 2–3 | low | no |

**Two decisions block work:** A (how Home gets photographed) and C2 (whether the reference's four
filter *names* are furniture or data). Everything else can start immediately.

**One thing I will not do:** claim a phase is visually correct because it compiled. If a phase has
not been on a device, its release note says so, in those words.
