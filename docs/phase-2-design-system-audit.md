# Phase 2 — Shared typography and spacing audit

Status: **migration implemented; this audit is a historical source map.** It records the 419 exact-value
spacing literals mapped to shared `TrosicType` and `Spacing` tokens at the time. CI checks the current
source, but a source map is not proof of pixel-perfect rendering on all devices. The 34 odd-valued
legacy spacing literals noted here are a baseline finding, not a verified current count. For current
app status and verification limits, see [`docs/current-state.md`](current-state.md).

The supplied designlang research describes deezer.com web measurements
(12 font sizes from 14–140 px and a 2 px spacing base); those pixel measurements are reference
material, not a claim that CSS pixels equal Android dp or that Deezer's font files are available.
The app's Android type ladder and spacing steps remain named in `Theme.kt` and `Spacing.kt`.

## Shared source of truth

- `android/app/src/main/java/app/trosic/ui/Theme.kt`: `TrosicType` semantic text styles and Material
  typography mapping; page/surface colors live in `TrosicColors` and the theme palettes.
- `android/app/src/main/java/app/trosic/ui/Spacing.kt`: `Spacing` scale, `HomeSpacing` exceptions
  whose values are explicitly tied to the Home handoff, and `Radius` shape family.
- Screen files should select a semantic text role and a spacing token for *gaps/padding*. Fixed
  component dimensions (artwork, touch targets, player controls) are not spacing tokens.

## Per-page mapping

| Page / surface | Compose owner | Typography roles | Spacing / shape roles | Audit status |
|---|---|---|---|---|
| Sign-in | `DesignLoginScreen` in `DesignScreens.kt`, `DeezerSignIn.kt` | `pageTitle`, `searchBody`, `action`, `searchHint` | `Spacing.lg`/`xl`; `Radius.control` | Source-mapped; sign-in WebView typography is platform-owned; device appearance unverified |
| Home | `HomeDesignScreen`, `HomeRails.kt`, `HomeGrids.kt` | `pageTitle`, `heroTitle`, `heroDescription`, `railTitle`, `railSub`, card and artist roles | `HomeSpacing` for measured Home composition; `Spacing` for general controls; `Radius` | Source-mapped; fixture screenshots exist in CI, no live-account/device sign-off for this phase |
| Explore | `ExploreDesignScreen` and public genre/channel pages in `DesignScreens.kt` | `pageTitle`, `railTitle`, `rowTitle`, `rowSub`, `cardTitle`, `cardSub`, `emptyText` | `Spacing` for section and row rhythm; `Radius.card`/`small` | Source-mapped; compact and large text scales unverified on device |
| Search | `SearchDesignScreen` / `SearchResults.kt` | `pageTitle`, `searchHint`, `rowTitle`, `rowSub`, `emptyText` | `Spacing` for field, result and section gaps; `Radius.control`/`small` | Source-mapped; long names and accessibility font scaling unverified |
| Library | Library list/grid in `DesignScreens.kt` | `pageTitle`, `libraryCount`, `libraryTitle`, `librarySub`, `libraryNote` | `Spacing` for header, filters and card gutters; `Radius.card`/`full` for artist portraits | Artist items are now mapped without list truncation; visual layout and large-font behavior unverified |
| Artist / album / playlist detail | detail routes in `DesignScreens.kt` | `detailTitle`, `detailKicker`, `searchBody`, `solidButton`, `ghostButton`, row roles | `Spacing` for summary/action/track-list rhythm; `Radius.hero`, `card`, `control` | Source-mapped; 360 dp title wrapping and live artwork contrast unverified |
| Full player | `TrosicFullPlayer` in `DesignPlayer.kt` | `fullTitle`, `fullArtist`, `fullTime`, `playerToolLabel`, `playerTime` | `Spacing` for section gaps; named player geometry remains component sizing; `Radius.hero`/`control` | Token mapping present; device playback, landscape and large-font review unverified |
| Queue / lyrics | `DesignPlayer.kt` and player overlays | `rowTitle`, `rowSub`, `lyricLine`, `emptyText` | `Spacing` for row and sheet padding; `Radius.card` | Source-mapped; lyric alignment and sheet clipping unverified on device |
| Settings / appearance | `DesignOverlays.kt`, settings surfaces | `settingTitle`, `settingSub`, `body`, `buttonLabel` | `Spacing` for group/row rhythm; `Radius.control`/`card` | Source-mapped; all settings, including accent picker, need device review |
| Sheets / dialogs / toasts | `DesignOverlays.kt` | shared heading/body/button roles | `Spacing` for content insets and row rhythm; `Radius.card`/`hero` | Tokens identified; keyboard, gesture dismissal and accessibility font behavior unverified |
| App updates | `AppUpdatesScreen.kt` | page, row, body and button roles | shared `Spacing`; `Radius.card`/`control` | Source-mapped; install/update flow not exercised on device |

## Phase 2 file list and double audit

**Changed for this phase:** `Spacing.kt` (2 dp base and exact 2 dp step aliases),
`DesignComponents.kt`, `DesignOverlays.kt`, `DesignPlayer.kt`, `DesignScreens.kt`, `HomeRails.kt`,
`SearchResults.kt` (spacing-call migration), `ScanFixtures.kt`, `ScanFixturesTest.kt`,
`SpacingScaleTest.kt` (2 dp ratchet and its positive/negative fixtures), this audit, and
`remaining-work.md` / `remaining-work-phases.md`. `Theme.kt` already owns the semantic type ladder
and Material typography mapping in the released baseline; this phase audits and reuses those styles
rather than inventing competing local scales.

**Audit 1 — source/data coverage:** checked each listed screen owner against the table above; exact
numeric spacing arguments in `padding`, `spacedBy` and `Spacer` height/width calls were mapped to
same-value spacing tokens. The per-page rows name the corresponding semantic type roles and
spacing/radius families.

**Audit 2 — regressions and known limits:** the source-scan rule's grid accepts 0 dp as no-gap plus
every 2 dp step from 2 through 56; fixtures prove even values such as 2, 6 and 10 are accepted,
`PaddingValues` is scanned, and odd conditional values are caught. The tree has 34 remaining odd-valued legacy exceptions, all within the
pre-existing ratchet; these were deliberately not rounded in bulk. Artwork sizes, touch targets,
strokes and other component dimensions remain dimensions, not spacing. This source audit does not
prove visual fit, contrast or large-font behavior.

## Verification still required

1. Run the full unit, instrumentation, screenshot and release-build gates in CI; this sandbox has no
   Java runtime, so a local Gradle result is unavailable.
2. Inspect the 360 dp and 411 dp captures in both themes for Home, Library, Search and Player, and
   review artist circles, names and clipping with real account data.
3. Mark only those screens actually reviewed on a phone as visually verified. A source-level token
   mapping or fixture screenshot is not a substitute for a live feed or human visual approval.
4. Re-audit any remaining raw spacing literals screen-by-screen before claiming full migration;
   component dimensions and the documented `HomeSpacing` exceptions must not be mechanically rounded.
