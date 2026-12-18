# The Deezer-feeling pass (DZ) — historical plan and outcomes

> **Historical plan.** DZ1–DZ6 were written as upcoming releases from the v1.10.48 baseline. Later
> releases and the current app have moved beyond that plan. See [`docs/current-state.md`](current-state.md)
> for today's feature and verification status; the sections below preserve the original design
> choices and recorded outcomes.

The original direction was to keep Sonora-derived functionality and refine the visual presentation.

Baseline: `main` @ `6720d78` (v1.10.48 / code 99). Next release is `1.10.49 (100)`.

References read:

- **deezer.com design system measurement** (designlang, 4 Nov 2026): primary `#A238FF`; neutrals
  `#000000`, `#A9A6AA`, `#555257`, `#191922`, `#6F6D71`, `#D1D1D7`, `#29282D`; fonts Inter / Arial /
  Deezer Brand / Deezer Product; **type scale 140 / 120 / 56 / 46 / 36 / 35 / 24 / 20 / 19 / 18 /
  16 / 14 px**; corners **3 / 9 / 12 / 16 / 20 / 256 px**; **2 px spacing base**; 2 distinct shadows;
  **1 text/background pair below WCAG AA**.
- **The mobile capture** (deezer.com/en/artist/14456487 at 390×844, dark): bg rgb(15,13,19), text
  rgb(253,252,254), secondary rgb(169,166,170), accent rgb(162,56,255); h1 40/44 w700; body 16;
  primary button = white bold text, purple fill, radius 12, padding 9×20; hollow = transparent fill,
  `#555257` border, radius 12.
- Code read: `Theme.kt` (all tokens + the 80 `TrosicType` entries), `Spacing.kt` (`Spacing`,
  `Radius`), `DesignComponents.kt` (`TrosicButton`, `TrosicMiniPlayer`, `MiniEqualizer`,
  `TrosicSegmentedControl`, `TrosicTrackRow`, `pressScale`, `designMotionDuration`), `DesignPlayer.kt`
  (`LowerPalette`, the 72 dp disc, seek bar), `DesignScreens.kt` (Home, detail, artist, favourites),
  `CoverPalette.kt` (`OnColourSurface`), `HomeRails.kt`, `TrosicPreviewStore.kt`, `ScanFixtures.kt`
  (`ScanRules`), tests `HomeThemeTest`, `HomeHeroTest`, `SpacingScaleTest`, `TypeFloorTest`,
  `HomeRailsTest`, `PlayerTransportTest`.

## 1. What the audit found

**The colour identity is already Deezer's.** `brand #A238FF` is the exact measured primary;
`bg #0E0D12` is within 1/255 of the captured rgb(15,13,19); `t2 #A6A4B4` is within 3/255 of rgb(169,
166,170); `s1 #17161D` and `s3 #2A2934` are within ~3/255 of `#191922` and `#29282D`.

What is *not* Deezer's is the system around the colour:

| System | deezer.com (measured) | Trosic today | gap |
|---|---|---|---|
| Buttons | purple fill + white bold, radius 12; hollow with border | white fill + dark ink, radius 23 | inverted; the accent is on nothing a user touches |
| Type | 12 sizes, **minimum 14**, top 36 / 46 | 19 sizes, 80 tokens, **53 under 14 sp**, five half-point sizes | too small, too many steps, no real top |
| Corners | 3 / 9 / 12 / 16 / 20 / pill | **62 hand-written radii, 19 distinct values**, most-used is 19 dp (an accidental pill) | no shape family; `Radius.tile/hero/bar` have **zero** call sites |
| Accent as presence | primary colour carries buttons and states | 32 `brand` reads vs 100 `t1` / 104 `t3`; only 5 fills | the purple is a label colour, not a presence |
| Motion | pulsating states, kinetic type | 26 animations; 1 equaliser (track rows only); static skeleton | no "beating heart" motif outside one row |
| Shadows | 2 distinct | 2 `.shadow()` uses, both 10 dp | aligned, unchanged |

**Two measured values cannot be copied literally:**

1. **The hollow border `#555257` measures 2.52:1 on the dark page** — under the 3:1 this project
   already requires for an essential control boundary (the same reason `progressTrack` was
   lightened to `#63666F`). The next measured neutral up, `#6F6D71`, is 3.78:1. Dark uses `#6F6D71`;
   light keeps `#555257` (7.07:1 on `#F5F5F8`).
2. **deezer.com has 1 text/background pair below WCAG AA.** This app does not import that failure.

The solid button *is* copyable: white on `#A238FF` = 4.62:1.

## 2. Decisions taken (defaults per the standing rule; recorded so they can be reversed)

| # | Decision | Taken | Why |
|---|---|---|---|
| 1 | Card radius, §4D's 14 vs the measured 16 | **16**, recorded as the one deliberate §4D departure | the measured family has no 14; a single token's value changes, the test pins the token |
| 2 | Type ladder | **11 · 12 · 14 · 16 · 18 · 20 · 24 · 36 · 40 · 46**, nearest step, ties up | measured steps for the body and top; 11/12 kept for the app's mandatory label band; 40 kept because the mobile h1 is 40/44 |
| 3 | Fonts | **keep Manrope / Outfit** | measured Inter is Deezer's web fallback; no new font files or licences |
| 4 | Order | **all six DZ items before F4–F6** | DZ6 touches the same player surface F4 will; F4's gestures ride on the final look |
| 5 | Spacing grid | **4 dp kept** (the 2 px base is compatible) | the ratchet only goes down: 212 → 210 in DZ1 |

## 3. Standing rules for every DZ release

- One PR, one merge, one annotated tag, one release. Visual layer only: no API, data or behaviour
  changes; Sonora's functional pieces untouched.
- **Not reopened:** §4/§10 flat charcoal hero, no page gradients, no cover-dependent text contrast
  (`HomeHeroTest` stays); §14 no mini-player cover tint; no invented data or labels; no catalogue
  claims.
- 11 sp floor; off-grid spacing ratchet only down; zero build warnings; both themes checked.
- Motion goes through `designMotionDuration` / `LocalReduceMotion`.
- A claim that a thing "looks right" is only made after the Home captures and the overflow probe
  pass at 360 / 411 dp — or it says out loud that it was not on a device.

## 4. Releases

### DZ1 — the accent does something (buttons and active states)

- `TrosicButton` becomes the measured form: **`brandFill` fill + `onBrand` (white) bold text,
  radius 12, 20 dp horizontal padding** (`Spacing.xl`), 46 dp target floor kept. Hollow: transparent
  fill, 1 dp `controlBorder`, radius 12.
- New tokens: `brandFill` (never remapped by `OnColourSurface`) and `controlBorder` (remapped to ink
  by `OnColourSurface`, since on a wash it is an essential boundary).
- **The trap, handled:** the detail page's Play/Save row sits inside `OnColourSurface`, which
  remaps `brand → t1`. The fill reads `brandFill` so the button stays purple on the wash; a test
  pins that `OnColourSurface` does not remap `brandFill`.
- Ratchet 212 → 210 (the old 22 / 18 dp paddings became one 20 dp step).
- Tests: `AccentButtonTest` (6) — fill/ink tokens, radius, hollow, `brandFill` unremapped,
  measured values, contrast justifications, call-site count.

### DZ2 — corner family and deliberate pills (built, 1.10.50)

Adopt the measured family as the corner vocabulary: **3** micro badge, **9** small art tile,
**12** controls, **16** cards, **20** hero surfaces, **pill** for what is currently 17 / 19 / 22 /
23 dp. Target: 19 distinct literals → 6. **`Radius.tile/hero/bar` are deleted; the legacy names
become aliases of the family.**

**The capsule assumption was wrong, and the pixels say so.** The plan said the mini player becomes
a true capsule. A screenshot of the Nov 2025 Deezer home (140 px frame, pixels scanned row by row)
shows the mini player as a **rounded card** whose corner turns over ~4 px of a 140 px width —
roughly 11 dp at 390 dp — not an oval. So the mini player takes the 12 dp control step
(`Radius.player = control`), and the test asserts it is not `Radius.full`.

**Built (1.10.50):** every numeric `RoundedCornerShape(..dp)` in `ui/` is gone (0 remain); 62
literals over 19 values became the six steps. The accidental pills (19 / 17 / 22 / 15 / 13 / 11
and the 2 dp handle, 1 dp equaliser bar, 50 %) are `Radius.full`. Cards 14 → 16 (`Radius.card`,
decision 1); the Flow feature stays 20; player cards 24 → 20. Tests: `CornerFamilyTest` (6).

### DZ3 — the type ladder (built, 1.10.51)

**Built (1.10.51):** all 82 tokens (the 80 that existed plus `playerTime` and `playerToolLabel` the
player's old inline overrides became) sit on the ten steps below; every step has at least one
token. Line heights moved with the size (rounded to 0.5 sp), tracking is untouched. **Zero inline
`fontSize =` literals remain in `ui/`:** `LowerTitle` → `fullTitle` (24), `LowerArtist` →
`fullArtist` (14), `LowerPill` → `fullTime` (11, tnum), `LowerToolLabel` → `playerToolLabel` (11),
`timeStyle` → `playerTime` (12, tnum), and `TrosicArtTile` takes `initialStyle: TextStyle`
(`rowArtInitial` / `chartArtInitial`) instead of `fontSize: Int` with its `== 15` switch.
`pageTitleHero` (no call site) snapped 30 → 36; its comment was corrected. Tests:
`TypeLadderTest` (7), `PlayerLowerSectionTest` updated; `TypeFloorTest` (11 sp floor) unchanged.

The 80 `TrosicType` tokens snap to the ladder in decision 2 (size and lineHeight together; the
five inline `fontSize =` literals move onto tokens):

| now | n | → | now | n | → |
|---|---|---|---|---|---|
| 11 | 15 | 11 | 16 | 3 | 16 |
| 11.5 | 9 | 12 | 17 | 6 | 18 |
| 12 | 6 | 12 | 18 | 1 | 18 |
| 12.5 | 6 | 12 | 20 | 1 | 20 |
| 13 | 11 | 14 | 21 | 1 | 20 |
| 13.5 | 6 | 14 | 22 | 1 | 24 |
| 14 | 4 | 14 | 23 | 1 | 24 |
| 15 | 5 | 16 | 30 | 1 | 36 |
| | | | 40 | 1 | 40 |
| | | | 44 | 1 | 46 |

Guarded by the Home captures + overflow probe at 360 / 411 dp (both appearances). If a capture
fails at 360 dp that is the decision point on the body floor.

### DZ4 — the beating heart (motion) (built, 1.10.52)

**Built (1.10.52):** `Motion.kt` holds the motion vocabulary as pure values and functions — the
equaliser bars (`equalizerBarHeightDp`: 4→12 dp sweep playing, still 5/9/6 paused), the cover's
breath (`breathScale`: 1.0↔1.02 playing, 0.92 paused, 1.0 under reduce-motion), the skeleton's
pulse (`skeletonAlpha`: 0.45↔0.8 over 900 ms, holding the old 0.8 when reduced). The private
`MiniEqualizer` is promoted to the shared `TrosicEqualizer` and now draws in the mini player (always
in the row so play/pause cannot shift the title; beats only while playing), beside the player's NOW
PLAYING line (in ink — a purple stroke on the purple wash is 1.27:1), on the Flow card's DAILY MIX
glyph (replacing the static `music` icon; beats while `snapshot.playing && snapshot.hasItem` — a
"music is playing" signal, not a claim that this card is playing), and on the active track row. The
player cover breathes through `breathScale`; `ShimmerBlock` pulses through one
`rememberSkeletonAlpha` per skeleton group (still no shader). Everything goes through
`designMotionDuration`, and every site has a still state under reduce-motion. Spacing ratchet
210 → 209 (the equaliser's `spacedBy(2.dp)` became a constant). Tests: `MotionLanguageTest` (11).
Not verified on a device.

### DZ5 — user accent palette (built, 1.10.53)

**Built (1.10.53):** Settings ▸ Appearance has seven accessible accent swatches for the active
appearance. Dark and light selections are stored independently in `PreviewSettings` (not
`settings.json`), so switching appearance restores that appearance's chosen accent. `AccentPalette.kt`
provides a pure `accentPalette(id, dark)` derivation for `brand`/`brandFill`, `onBrand`, `brandWash`,
`selectedFilter`, and `onSelectedFilter`; `TrosicColors` receives these roles through the app's
composition local, so buttons, selected filters, equaliser marks, and other existing brand-token
consumers update immediately. Every accent meets ≥3:1 against its page. White is used on fills
when it meets 4.5:1; bright dark-mode coral and gold use dark ink instead (still ≥4.5:1). Violet
remains the default and preserves the original dark/light brand values. Tests: `AccentPaletteTest`
(9), covering all 14 hexes, distinct choices, page/ink contrast, fallback and settings wiring. Not
verified on a device.

### DZ6 — the player as the identity surface (phone-verified)

The 72 dp disc becomes real `brandFill` with white glyph (4.62:1) instead of `#6B3FC4`; equaliser
beside NOW PLAYING; breathing cover; blurred artwork at 25 % behind the wash with a solid-colour
fallback for minSdk 26. The fixture cannot open the player, so this is installed and looked at on a
phone, like F4/F5.

## 5. Exit

Each DZ item is a release; after DZ6 the player and the buttons wear the accent, the type has a
real top, the corners are a family, and the equaliser motif is the app's one motion signature.
