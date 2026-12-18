# Phase D — Rail vocabulary: historical build plan

> **Plan snapshot, not a live backlog.** This plan predates the rail work and its baseline. Later
> release notes record that D1–D6 shipped and D7 was conditional; see
> [`docs/remaining-work-phases.md`](remaining-work-phases.md). For current app status, use
> [`docs/current-state.md`](current-state.md).

The notes below preserve the original source audit and design decisions. They are not a fresh audit
of today's code.

Baseline: `main` @ `bee78ae4` (v1.10.38 / code 89). Next release is `1.10.39 (90)`.

References read:

- `docs/remaining-work-phases.md` Phase D (`:217-235`) — D1–D5, per-item-type table test plus an
  unknown-type fallback, exit criterion "two adjacent rails no longer look identical; an unknown
  type still draws something".
- `docs/home-phase3-plan.md` §2 (`:56-66`) — `railPresentation(section)` is a pure function on
  `HomePageSection.layout` + dominant `HomePageItemType` + the facts items carry; degrades to the
  current card for anything unrecognised. §3.3 (`:115-121`) — six shapes, `isOpenable` gating, the
  existing `onOpenItem` dispatcher, "no items → no rail". §3 standing honesty rules (`:68-79`).
- `docs/ui-2026-phased-plan.md` Phase 3 (`:107-113`) — "Rail types from §4C: compact 2-row grid,
  large square mixes, 112 dp artist circles, numbered chart rows, 280×120 wide new releases, 140 dp
  podcast tiles. §4D radius per type."
- `docs/remaining-work.md` §3.3 (`:139`) — same six shapes, marked **not built**.
- Code read: `DesignScreens.kt` (`HomeDesignScreen` `:1699`, `homeCardWidth` `:1751`,
  `railSections` `:1780`, the rail render site `:1885-1932`, `HomeHero` `:1967`, `HomeCategoryGrid`
  `:2108`, `openHomeItem` `:569`, `searchFor` `:599`, `openSection` `:734`, `ExploreDesignScreen`
  `:2145`, `ChannelDesignScreen` `:3952`), `DesignComponents.kt` (`DesignCoverImage` `:87`,
  `pressScale` `:149`, `RailHeader` `:699`, `TrosicCard` `:733`, `TrosicArtTile` `:820`,
  `TrosicTrackRow` `:845`), `HomeGrids.kt` (all), `Home.kt` in `:core:deezer` (`:14`, `:27`,
  `:103-152`, `:329-362`), `Models.kt` (`Track` `:159`, `Album` `:268`/`releaseDate` `:278`,
  `Artist` `:344`, `Playlist` `:388`, `Show` `:433`), `PublicBrowseModels.kt` (`:39`, `:65`),
  `ArtistDiscography.kt:129`, `DeezerApi.kt:1140-1156` (`page.get` SUPPORT), `BrowsePresenter.kt`
  (`loadHome` `:1749`, cached layout mapping `:1770`), `MetadataCache.kt:53-55`,
  `FixtureGateway.kt` (`HOME` `:115-147`), `FixtureGatewayTest.kt`, `LiveBrowse.kt`
  (`homeModeLabels` `:109`, `flowItemFor` `:172`, `liveCategories` `:72`), the constraint tests and
  `tools/home_screenshots.sh`.
- Fixture evidence: `docs/trosic-port/samples/` — `chart-artists.json`, `chart-albums.json`,
  `chart-tracks.json`, `chart-podcasts.json`, `album-1125768002.json` (the one capture carrying a
  `release_date`), `editorial-releases-empty.json` (`data: []`, no release-feed evidence).
- `docs/sonora/pipeline.md:726-752` — `page.get` card contract; `:903` — `RANK` is
  **popularity** (rank / 10000 capped 100), not a chart position.

---

## 1. What exists today

| Piece | State | Evidence |
|---|---|---|
| Rail sections | Every feed row not claimed by §12/§13, in feed order; grids are dropped by index | `DesignScreens.kt:1778-1780`; `HomeGrids.kt:150` |
| Rail header | `RailHeader(section.title, section.subtitle, onSeeAll = { onOpenSection(section) })`, only when the title is non-blank | `DesignScreens.kt:1894-1902` |
| Rail body | One `LazyRow(contentPadding = horizontal 20.dp, vertical 2.dp, spacedBy 12.dp)` of `TrosicCard(title, subtitle, seed = designSeed(imageUrl), width = homeCardWidth, large = true, explicit, coverUrl = imageUrl)` | `DesignScreens.kt:1904-1927` |
| Card width | `((min(window, 440) − 40 − 12) / 2.15).coerceIn(140, 200)` | `DesignScreens.kt:1751`; `Spacing.kt:177` |
| Click | `if (item.isOpenable) onOpenItem(item) else onSearch(title)`; `openHomeItem` plays `TRACK`, else `presenter.open(item)` | `DesignScreens.kt:1919-1927`, `:569-573` |
| Empty row | A section with no titled items still draws a header and an empty `LazyRow` (the item's `filter` runs inside the row) | `DesignScreens.kt:1885-1932` |
| Classification | **None.** No code reads `section.layout` in the UI (`HomePageSectionLayout.` occurs 0 times in `ui/`) | grep |
| Other rail-like sites | `ChannelDesignScreen` `:3993-4016` has its own `when (ARTIST) ArtistItem/TrosicCard 146`; Explore rails use `TrosicCard` at 146/132; Library at `:2514`; overlay at `DesignOverlays.kt:896` | out of scope for Phase D |
| Fixture rails | After §12 (Artists you play) and §13 (Mix by the mood) consume their rows, **two** rails remain: "Made for you" (filterable-grid, 1 FLOW) and "New releases" (grid, 3 ALBUM + 1 ARTIST) | `FixtureGateway.kt:117-146`; `HomeGrids.kt:97-149` |
| Screenshot wait | `tools/home_screenshots.sh` waits for the heading "Artists you play" before capturing; rails are below the fold and appear in the scrolled shot | `tools/home_screenshots.sh:473`, `:483` |

### What the six shapes can be built from

| Shape | Size evidence in repo | Item facts available |
|---|---|---|
| compact 2-row grid | **No dp anywhere** — only the name | `imageUrl`, `title`, `subtitle`, `isOpenable` |
| large square mix | **No dp anywhere** — only the name | same |
| 112 dp artist circle | `112` (docs only) | `artist.id`, `item.imageUrl`, `title`, `subtitle` (`"N fans"`, `Home.kt:126-132`) |
| numbered chart row | existing row geometry: `TrosicTrackRow(numbered = …)` 46 dp art, 18 dp number, 20 dp gutter, 14/12 dp gaps (`DesignComponents.kt:845-878`) | `track.id`, `track.durationString`, `track.explicit`, `artistString`, `imageUrl` |
| 280×120 release card | `280×120` (docs only) | `album.id`, `album.artistString`, `album.releaseDate` → `ArtistDiscography.yearOf` (`ArtistDiscography.kt:129`) |
| 140 dp podcast tile | `140` (docs only) | `show.id`, `show.name`, `item.imageUrl`; `Show` has **no** fans/count field (`Models.kt:433-438`) — do not print one |

`RANK` in the private gateway record is popularity, not chart position (`pipeline.md:903`); the only
chart `position` fields in the codebase are on the public Explore models
(`PublicBrowseModels.kt:39,65`). A home feed row therefore carries **no chart rank**.

---

## 2. The contradiction in the references, resolved here

1. `remaining-work-phases.md` Phase D is headed "(3–4 releases)" but lists five items **D1–D5**,
   and D4 bundles two shapes (numbered chart rows + release cards).
2. `home-phase3-plan.md` §3.3 and `remaining-work.md` §3.3 list **six** shapes; the sixth,
   **large square mix**, is assigned to no D-item.
3. `home-phase3-plan.md` §2 says presentation is picked by dominant type *and* facts items carry
   ("a section whose items all have a release date → wide release card"), while
   `remaining-work-phases.md` D2 says `GRID`/`HORIZONTAL_GRID` → compact 2-row grid. Neither says
   which wins when a grid row is all albums with dates.
4. `trosic-2026-design-direction.md` §4C (the rail table) and §4D (radius per type) are cited by the
   docs but are **not in this repo** (uploads only; the handoff v3 upload is no longer present
   either). No dimensions exist here beyond the three named in the doc copies.

**Resolution (this plan):**

- **One shape per release.** Phase D becomes **D1 + five shape releases (D2–D6)** = six PRs /
  six versions, each revertable alone. The count grows from 3–4 to 6 because a release that adds
  one composable branch is trivially safe to revert; a release that adds two shapes is two changes.
- **`large square mix` is deferred** as an optional **D7**, and only once a dimension exists
  (either from the user's copy of §4C, or an explicitly approved derivation — see §6). Until then a
  mix-dominant row keeps the existing card, which is already a square mix card at `homeCardWidth`.
  No number is invented for it.
- **Layout wins over type for grids**: `GRID`/`HORIZONTAL_GRID` with at least two titled items →
  compact 2-row grid, whatever the item type. This is what `remaining-work-phases.md` D2 says in
  words, and it gives the shape coverage in the fixture without touching the fixture (§5, D2).
- **Release-card rule is type-driven, not date-gated**: dominant `ALBUM` → 280×120 card. The year
  is printed only when `releaseDate` is present (`ArtistDiscography.yearOf`); the card never
  fabricates a date. Rationale: the fixture's album row carries no release dates
  (`FixtureGateway.kt:137-146`) because the only captured date is one album
  (`samples/album-1125768002.json`), so a fact-gated rule would be unreachable in the screenshot
  job and untestable against real evidence. "All items have a release date" from §2 is a special
  case of "dominant ALBUM" — the card is the release shape whether or not the row carries dates.
- **Numbered rows number by feed order** (1…n over the row's titled items), not by any claimed
  chart rank, because the private feed carries none (`pipeline.md:903`; only public chart models
  have `position`). The number is presentational order, not a data claim.
- **Unknown types keep drawing.** `OTHER` (where `HomePageItem.fromPrivateJson` puts any new Deezer
  card type, `Home.kt:289-297`) and any unrecognised combination fall back to today's `TrosicCard`
  rail at `homeCardWidth`. The fallback is the tested default, so a new server type can never
  blank a rail.
- **Never the title.** `railPresentation` takes the section's `layout`, `items`, and item facts
  only; the title is not an input. A test renames sections to the reference's rail names and
  asserts the presentation does not move.

---

## 3. `railPresentation` — the decision table (D1)

New pure file `android/app/src/main/java/app/trosic/ui/HomeRails.kt` (JVM-testable, no Compose in
the classifier):

```kotlin
internal enum class RailPresentation {
    CARD,            // today's TrosicCard rail at homeCardWidth — the fallback
    COMPACT_GRID,    // D2
    ARTIST_CIRCLES,  // D3
    RELEASE_CARDS,   // D4
    NUMBERED_ROWS,   // D5
    PODCAST_TILES,   // D6
}
// D7 would add LARGE_SQUARE_MIX only when built — no dead enum values.

internal fun railTitledItems(section: HomePageSection): List<HomePageItem> =
    section.items.filter { it.title?.isNotBlank() == true }

/** null = do not draw this rail at all ("no items → no rail"). */
internal fun railPresentation(section: HomePageSection): RailPresentation?
```

Rules, in order:

1. `railTitledItems(section).isEmpty()` → **null** (no header, no row).
2. `layout == GRID || layout == HORIZONTAL_GRID` and titled items ≥ 2 → **COMPACT_GRID**.
   (A one-tile "grid" is not a grid; it falls through to the type rules below.)
3. Otherwise the **dominant type**: the type with the strictly greatest count among titled items,
   which must be at least half of them (`count * 2 >= titled.size`, the same threshold as
   `homeGrid`'s `eligible * 2 >= titled` at `HomeGrids.kt:112`). Two types tied for the greatest
   count → no dominant → **CARD**.
4. Dominant type → presentation:

   | Dominant `HomePageItemType` | Presentation |
   |---|---|
   | `ARTIST` | `ARTIST_CIRCLES` |
   | `ALBUM` | `RELEASE_CARDS` |
   | `TRACK` | `NUMBERED_ROWS` |
   | `SHOW` | `PODCAST_TILES` |
   | `FLOW`, `SMARTTRACKLIST`, `PLAYLIST`, `CHANNEL`, `RADIO`, `USER`, `VIDEO_LINK`, `OTHER` | `CARD` |

5. Anything else — no dominant, ties, `OTHER`, a card type a future Deezer release adds — →
   **CARD**, i.e. the current rail. It still draws.

The dispatcher at the Home rail site (`DesignScreens.kt:1885-1932`) becomes one `when
(railPresentation(section))`; each branch is a small composable. Every branch that is not yet built
renders the same `TrosicCard` rail helper, so D1 ships with **no visual change** except removing
headers/rows for feed rows that have no titled items (required by §3.3's "no items → no rail").

Column header facts that stay out of the classifier: `layout` is read, `filterable` is not used —
the filterable Flow card is a `FLOW`-dominant row and falls to `CARD`; the feature and the chip row
already represent it (`LiveBrowse.kt:109`), and nothing in the references asks for a seventh shape.

---

## 4. Standing rules for every D release

1. **No invented figures or copy.** No rank claimed from the feed; no podcast fan count (`Show` has
   none); a release year only from `album.releaseDate` present; no counts on any tile.
2. **No dead taps.** Every tile's click is `if (item.isOpenable) onOpenItem(item) else onSearch(title)`,
   exactly as today (`DesignScreens.kt:1925-1927`). The click decision is a tiny pure helper
   (`railOpens(item) = item.isOpenable`) tested across every `HomePageItemType`.
3. **Never the title.** Presentation from layout + type + facts only.
4. **Type and spacing floors.** ≥ 11 sp (`TypeFloorTest.kt:27`); no new off-grid `.dp` inside
   `padding(` / `spacedBy(` / `Spacer(Modifier.height|width(` — the ratchet stays at **213**
   (`SpacingScaleTest.kt:39`, `ScanFixtures.kt:144-172`). Named sizes (112, 140, 280, 120) go in
   constants in `HomeRails.kt`, not inside spacing calls.
5. **Layout traps already paid for once** (do not repeat):
   - `widthIn(max = …)` must come **before** `fillMaxWidth()` (`HomeGridsTest.kt:274-292`).
   - A `fillMaxWidth()` on a direct `LazyRow` item is a no-op (unbounded width); bound it with
     `Modifier.width(x)` or `.size(x)` (`TrosicChip`'s doc, `DesignComponents.kt:660-666`).
   - No `Modifier.horizontalScroll()` on a `LazyRow` (deleted in 1.10.38).
   - Dp-first arithmetic (`Dp * Int`, never `Int * Dp`) — the 1.10.37/38 compile break.
   - No `fillMaxSize`/`fillMaxHeight` under `heightIn(min = …)` (`MinHeightContainerTest.kt:30-63`).
   - `DesignCoverImage`'s `fallback` is its last parameter; pass it as a trailing lambda.
6. **Do not rename** `TrosicChip`, `TrosicCard`, `TrosicTrackRow`, `RailHeader`, `TrosicMiniPlayer`,
   `TrosicFloatingMiniPlayer`, `TrosicTabBar`, `TabButton` (source scans address them by name), and
   keep `HomeHero`…`HomeCategoryGrid` boundaries intact for `HomeHeroTest.kt:59-92`.
7. **No gradient** in new code (`HomeGridsTest.kt:251-263` counts gradients in `HomeGrids.kt` only;
   the standing rule from §4/handoff is no page gradients). No `OnColourSurface {` in
   `DesignComponents.kt`; `DesignScreens.kt` must keep using it (`CoverColourTest.kt:496-530`).
8. **No `DESIGN_*` catalogue identifiers** or forbidden setting words (`check_fake_catalogue.py`).
9. **Fixture stays in `src/debug`** (`check_fixture_isolation.py`) and every fixture item stays
   openable and hash-backed (`FixtureGatewayTest.kt:180-185`, `:221-235`).
10. **The release note says out loud that no device saw it** unless it did. CI's screenshot job
    photographs the fixture at 360 and 411 dp in dark and light and probes the top of Home
    (`tools/home_screenshots.sh:326`); the images cannot be viewed from this sandbox, so the claim
    is "CI jobs green + arithmetic", not "looks right on a phone".

Version sequence (bump both lines in `android/app/build.gradle` + the changelog comment block above
them; the gate `tools/check_release_version.py` refuses a reused `versionName`/`versionCode`):

| Release | Version | Code |
|---|---|---|
| D1 | 1.10.39 | 90 |
| D2 | 1.10.40 | 91 |
| D3 | 1.10.41 | 92 |
| D4 | 1.10.42 | 93 |
| D5 | 1.10.43 | 94 |
| D6 | 1.10.44 | 95 |
| D7 (conditional) | 1.10.45 | 96 |

If any release needs a second attempt, the next number is used — never a reused tag.

---

## 5. Releases

### D1 — `railPresentation`, the pure classifier (no visual change beyond removing empty rails)

**Goal.** One pure function on `HomePageSection` that maps every layout/type combination to a rail
shape, wired into the render site, with every shape currently drawing today's card. The classifier
is proven before any shape exists, so later releases only add drawing code.

**Visible change.** None except a feed row with zero titled items no longer draws a header and an
empty row (required: "no items → no rail").

**Files**

- **new** `android/app/src/main/java/app/trosic/ui/HomeRails.kt` — `RailPresentation` enum,
  `railTitledItems`, `dominantItemType`, `railPresentation`, `railOpens`; doc block recording the
  decisions in §2 and the honesty rules. No Compose imports needed yet.
- **edit** `android/app/src/main/java/app/trosic/ui/DesignScreens.kt`
  - `:1751` area — leave `homeCardWidth` as is (still the CARD branch width).
  - `:1780` — `railSections` filtered with `railTitledItems(it).isNotEmpty()` (or filter inside the
    new helper; keep `homeRailSections` in `HomeGrids.kt` unchanged so its test stays valid).
  - `:1885-1932` — replace the inline `LazyRow` with `when (railPresentation(section))`; every
    value (including `null` → skip) is handled; `CARD` and all not-yet-built shapes call one local
    `CardRail(items, homeCardWidth, designSeed…, onOpenItem, onSearch)` helper carrying the exact
    current `TrosicCard` call, click gating, keying and 20 dp/12 dp padding.
- **edit** `android/app/build.gradle` — `versionCode 90`, `versionName "1.10.39"` (`:190-191`) and a
  `1.10.39` history entry in the block above (`:44-190`).
- **new** `android/app/src/test/java/app/trosic/ui/HomeRailsTest.kt` — the table tests below.
- **edit** `docs/remaining-work-phases.md` — Phase D heading/items resolved to D1–D6 (+D7
  conditional) and D1 marked built; `docs/remaining-work.md` §3.3 row updated; this plan committed.
- No fixture change, no `FixtureGatewayTest` change.

**Tests (`HomeRailsTest`, JVM)**

- For each of the 12 `HomePageItemType` values, a ROW section of three titled items of that type →
  the expected presentation (table in §3, rule 4).
- `GRID` and `HORIZONTAL_GRID` with ≥ 2 titled items → `COMPACT_GRID` for each dominant type;
  a one-item grid falls through to the type rule (e.g. one `ARTIST` → `ARTIST_CIRCLES`).
- No titled items (empty list; only blank titles) → `null`.
- Dominant threshold: 2 albums + 1 artist → `RELEASE_CARDS`; 1 album + 2 artists →
  `ARTIST_CIRCLES`; 1 album + 1 artist (tie) → `CARD`; 1 album + 1 artist + 1 playlist → `CARD`.
- Unknown-type fallback: a section of `OTHER` items (the shape `Home.kt:289-297` gives a future
  card type) → `CARD`; `railPresentation` never throws and never returns a blank shape.
- Title independence: the same rows titled "Charts", "New releases", "Podcasts", "Your favourite
  artists", "Made for you", "Fresh picks of the week" → identical presentations.
- Release dates are not an input: album rows with and without `releaseDate` → `RELEASE_CARDS`.
- Grid consumption: a feed whose only rows are the artist grid, the mood grid and one grid row
  leaves exactly that row for rails (`homeRailSections` + the new empty filter).
- `railOpens(item) == item.isOpenable` for each type, populated and unpopulated (id/ target blank).

**Exit.** All gates + CI jobs green; screenshots unchanged except any empty row disappearing.

---

### D2 — compact 2-row grid for `GRID` / `HORIZONTAL_GRID`

**Goal.** A `GRID`/`HORIZONTAL_GRID` row is drawn as a horizontal rail of columns, two compact cards
per column, so a grid row no longer looks like a row of full cards.

**Visual change.** The fixture's only surviving grid row, "New releases" (`FixtureGateway.kt:137`,
3 albums + 1 artist), becomes a 2-row compact grid — **no fixture edit needed**; the exit criterion
"two adjacent rails no longer look identical" is met here against "Made for you" (still `CARD`).

**Geometry.** The references give no dp for this shape. Proposed, derived from the same live-width
method as `chipWidthFor` (`DesignScreens.kt:1668-1678`) and `homeCardWidth` (`:1751`), so it is
arithmetic rather than a fixed 390-wide guess:

```kotlin
// Three columns visible, matching the rail's own 20 dp content padding and 12 dp gap.
internal fun compactRailColumnWidth(windowWidth: Dp): Dp =
    ((minOf(windowWidth, HOME_CONTENT_MAX_WIDTH) - 40.dp - 24.dp) / 3).coerceAtLeast(0.dp)
// 390 → 108.67, 360 → 101.33, 320 → 93.33, 440 → 125.33
```

Reuses `TrosicCard(width = columnWidth)` inside each column (same params, seed, explicit, coverUrl,
click gating), two per column stacked with `HomeSpacing.gridGap`, columns in a `LazyRow` with the
existing 20 dp content padding and 12 dp gap, columns bounded by `Modifier.width(columnWidth)` (a
`fillMaxWidth()` on a `LazyRow` item is a no-op). Open decision O1 (§6) if the user has §4C's number.

**Files**

- `HomeRails.kt` — `compactRailColumnWidth`, `CompactGridRail(items, windowWidth, onOpenItem, onSearch)`.
- `DesignScreens.kt` — `HOME`'s `when` branch for `COMPACT_GRID` (needs `homeWindowWidth`, already
  in scope at `:1745-1748`); pass it down to the dispatcher.
- `android/app/build.gradle` — 1.10.40 / 91 + changelog entry.
- `HomeRailsTest.kt` — width arithmetic at 320/360/390/411/440; one-item grid never becomes a
  grid; two-per-column chunking is pure (`chunked(2)` behaviour asserted through a small
  `columnChunks(items)` helper).
- `docs/remaining-work*.md` — D2 built.
- Fixture: none. No `Spacing.kt` change needed unless an off-grid gap appears (it must not; 8/12/20
  are on-grid).

**Exit.** CI green; "New releases" is a 2-row grid on the fixture screenshot (scrolled shot) and
the overflow probe passes at both widths and both themes.

---

### D3 — 112 dp artist circles for artist-dominant rows §12 did not claim

**Goal.** A `ROW` section whose dominant type is `ARTIST` (not the one §12's grid took) draws
112 dp circular portraits with the artist's name underneath, instead of square cards.

**Visual change.** New shape on any account whose feed has a second artist row. The fixture gets
one new `ROW` artist section so the shape is photographed.

**Shape.** `Column(Modifier.width(112.dp))`: `Box(Modifier.size(112.dp).clip(CircleShape).background(art.color))`
with `DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) { Text(initial, style = TrosicType.artistInitials, …) }`
(the `ArtistItem` pattern, `DesignOverlays.kt:833-875`, at 112 dp instead of its 78 dp), name
below in `TrosicType.artistName`, `maxLines = 2`, and the item's own `subtitle` (for an artist that
is `"N fans"` from `Home.kt:126-132`) in `TrosicType.artistFans` only when non-blank. Radius
`Radius.full` (`Spacing.kt:200`). Press via `pressScale(.94f)`. Click gating unchanged.

**Fixture (from `docs/trosic-port/samples/chart-artists.json`, real public values):**

- new section, e.g. `{"title":"More artists","layout":"row","target":"","hasMoreItems":true,"items":[…]}`
  placed **after** "Artists you play" so §12 still claims the first eligible artist row
  (`homeArtistGrid` scans in order):
  - Noah Kahan — `ART_ID 11819131`, `ART_PICTURE e43ae0c4354a6afe58ae0b0cfad05f19`
  - Ariana Grande — `ART_ID 1562681`, `ART_PICTURE 721d8fab84b315502de422b8d0901509`
  - Linkin Park — `ART_ID 92`, `ART_PICTURE 4886905210739af3438990897bad3a98`
- `FixtureGatewayTest.kt` pins that must move together: the section-title list (`:101-105`), the
  hash count `11` (`:230` → 14), and the "only Drake repeats" set (`:162-165` — stays `{"Drake"}`;
  the new names are distinct). Titles must not equal the reference's headings (`:191-196`).

**Files**: `HomeRails.kt` (constants `ArtistCircleSize = 112.dp`, `ArtistCircleRail`),
`DesignScreens.kt` (`ARTIST_CIRCLES` branch), `FixtureGateway.kt`,
`FixtureGatewayTest.kt`, `android/app/build.gradle` (1.10.41 / 92 + entry), `HomeRailsTest.kt`
(112 dp constant; title-initials fallback is pure: `artistInitial("Noah Kahan") == "NK"`),
`docs/remaining-work*.md`.

**Exit.** CI green; the new fixture row photographed; all fixture tests moved deliberately.

---

### D4 — 280×120 release cards for album-dominant rows

**Goal.** A `ROW` (or `LARGE_CARD`) section whose dominant type is `ALBUM` draws 280×120 wide
release cards instead of square cards.

**Visual change.** Album rows that are not grids. The fixture's "New releases" is a grid and now
belongs to D2, so the fixture gets one new `ROW` album section.

**Shape.** `Row(Modifier.width(280.dp).height(120.dp).clip(RoundedCornerShape(Radius.card)).background(T.c.s1).border(1.dp, T.c.line, …).pressScale(.97f, click))`:
120 dp square artwork at the leading edge (`DesignCoverImage(item.imageUrl, Modifier.size(120.dp), fallback = { designArt colour + initial })`, cropped), then a 12/16 dp padded column: title `TrosicType.cardTitle` (2 lines, ellipsis), artist line `item.subtitle` (`album.artistString`) in `TrosicType.cardSub`, and the release year from `ArtistDiscography.yearOf(item.album?.releaseDate)` in `TrosicType.libraryNote` **only when it returns a year** (`ArtistDiscography.kt:129`), plus `ExplicitBadge` when `item.track?.explicit == true` (albums carry no explicit flag on the item, so none is shown — do not guess from the `Album.type`). Radius 14 = `Radius.card`, the value `home-phase3-plan.md:34` records as §4D's card radius. No gradient. Named constants `ReleaseCardWidth = 280.dp`, `ReleaseCardHeight = 120.dp`.

**Fixture (from `docs/trosic-port/samples/chart-albums.json`):**

- new section, e.g. `{"title":"Albums for later","layout":"row","target":"","hasMoreItems":true,"items":[…]}`
  with two albums not already in the fixture:
  - Souvlaki — `ALB_ID 224401`, `ALB_TITLE Souvlaki`, `ART_NAME Slowdive`,
    `ALB_PICTURE 4e045f8b3ff1cfc02bbd6211b87497d8` (this hash is already in the fixture on
    "Rooted"; it adds an occurrence, not a new hash)
  - Echo — `ALB_ID 1139040131`, `ALB_TITLE Echo`, `ART_NAME Ecco2k`,
    `ALB_PICTURE 4669f5f0dda4fdf49392d2c78ed1f59c`
- Optional real date evidence: the one captured date belongs to another album
  (`album-1125768002.json`, Rooted, `2026-11-05`); **do not** attach it to Souvlaki/Echo. The
  fixture proves the no-date path; the year path is proven by the JVM test with an explicit
  `ALBUM` carrying `releaseDate`.
- `FixtureGatewayTest` pins to move: title list, hash count (+2), repeated names unchanged.

**Files**: `HomeRails.kt` (constants, `ReleaseCardRail`, `releaseYearLabel(item)` pure wrapper
around `yearOf` returning `null` when absent), `DesignScreens.kt` (`RELEASE_CARDS` branch),
`FixtureGateway.kt`, `FixtureGatewayTest.kt`, `android/app/build.gradle` (1.10.42 / 93 + entry),
`HomeRailsTest.kt` (280/120 constants; year label null for null/blank/garbage dates; album with a
date shows its year; no invented date when absent), `docs/remaining-work*.md`.

**Exit.** CI green; new album row photographed; year logic tested for absent/present.

---

### D5 — numbered chart rows for track-dominant rows

**Goal.** A section whose dominant type is `TRACK` is drawn as a vertical run of numbered rows
reusing the existing `TrosicTrackRow(numbered = …)` (`DesignComponents.kt:845`), the same component
Explore's "Top charts" already uses via `PublicChartRow` (`DesignScreens.kt:2309`), so the two
chart surfaces agree visually.

**Visual change.** Track rows on Home become ranked rows. Fixture gets a `ROW` track section.

**Shape.** The section is one `Column` inside its `LazyColumn` item (not a `LazyRow`):
`railTitledItems(section).forEachIndexed { index, item -> … }` with
`TrosicTrackRow(title = item.title.orEmpty(), artist = item.track?.artistString.orEmpty(), duration = item.track?.durationString.orEmpty(), explicit = item.track?.explicit == true, numbered = index + 1, coverUrl = item.imageUrl, onClick = { if (item.isOpenable) onOpenItem(item) else onSearch(item.title.orEmpty()) })`.
`TrosicTrackRow` already pads 20 dp horizontally and 7 dp vertically for numbered rows
(`DesignComponents.kt:866`), matching the rail gutter. Number = **feed order** (decision in §2);
no claim of chart rank, no "Charts" label is hardcoded. No `onArtist` target is wired (the home
item's artist may lack an id; a target that cannot open is a dead tap). No cap on item count unless
one is agreed (open decision O2).

**Fixture (from `docs/trosic-port/samples/chart-tracks.json`, private gateway shape):**

- new section, e.g. `{"title":"Top tracks","layout":"row","target":"","hasMoreItems":true,"items":[…]}`
  (or another non-reference title) with:
  - Dracula (with JENNIE) — `SNG_ID 3818963601`, `ART_NAME Tame Impala`,
    `ALB_PICTURE b868399da682f34dcd7d98af1c0de80b`, `DURATION 209`, `EXPLICIT_LYRICS true`
  - Boston — `SNG_ID 3895241341`, `ART_NAME STELLA LEFTY`,
    `ALB_PICTURE 66d6baca9df5092af22a710ce10d39cf`, `DURATION 170`
  - Choosin' Texas — `SNG_ID 3602074142`, `ART_NAME Ella Langley`,
    `ALB_PICTURE 749ad2ad7609ec768e342bec41078095`, `DURATION 232`
- The hashes are already in the fixture (flow cover, FILMS, The Plateau Phase), adding occurrences
  only; titles are distinct so the "only Drake repeats" set holds. `FixtureGatewayTest` pins to
  move: title list, hash count (+3). `isOpenable` needs `SNG_ID` non-blank (`Home.kt:153`).

**Files**: `HomeRails.kt` (`NumberedTrackRows`, pure `chartRowNumber(index) = index + 1`),
`DesignScreens.kt` (`NUMBERED_ROWS` branch), `FixtureGateway.kt`, `FixtureGatewayTest.kt`,
`android/app/build.gradle` (1.10.43 / 94 + entry), `HomeRailsTest.kt` (numbering is 1-based over
titled items in feed order; untitled items do not consume a number; click gating),
`docs/remaining-work*.md`.

**Exit.** CI green; new track section photographed; numbers are feed order only.

---

### D6 — 140 dp podcast tiles for show-dominant rows

**Goal.** A section whose dominant type is `SHOW` draws 140 dp tiles.

**Visual change.** Show rows on Home. Fixture gets a `ROW` show section.

**Shape.** `Column(Modifier.width(140.dp))`: a 140 dp square `Box` (`Modifier.size(140.dp).clip(RoundedCornerShape(Radius.card)).background(art.color)`) with `DesignCoverImage(item.imageUrl, Modifier.fillMaxSize()) { initial fallback }`, then the show name below in `TrosicType.cardTitle`, `maxLines = 2`, ellipsis. **No subtitle line**: `Show` has no fans/count field (`Models.kt:433-438`) and `SHOW_DESCRIPTION` is free prose — printing a number here would be invented. Click gating unchanged; `isOpenable` needs `show.id` non-blank (`Home.kt:152`). Constants `PodcastTileSize = 140.dp`.

**Fixture (from `docs/trosic-port/samples/chart-podcasts.json`, mapped to the private keys
`Show.fromPrivateJson` reads: `SHOW_ID`, `SHOW_NAME`, `SHOW_ART_MD5`, `Models.kt:440-445`):**

- new section, e.g. `{"title":"Podcasts to try","layout":"row","target":"","hasMoreItems":true,"items":[…]}`
  with:
  - The Magnus Archives — `SHOW_ID 690182`, `SHOW_ART_MD5 553f30d4b781ca55446505b18c8d4b80`
  - Crime Junkie — `SHOW_ID 679102`, `SHOW_ART_MD5 6204798169a5a315097b3712cd2b0203`
  - Up First from NPR — `SHOW_ID 434482`, `SHOW_ART_MD5 69f76211aa408bfe248e36621a97f917`
- `Show.fromPrivateJson` builds art with `type = "talk"` (`Models.kt:442`), so the URL is
  `/images/talk/<hash>/…`; verify the CDN path in the screenshot job and that the fallback letter
  still draws if it 404s (the layout is proven either way).
- `FixtureGatewayTest` pins to move: title list, hash count (+3); names distinct so the repeated
  set stays `{"Drake"}`.

**Files**: `HomeRails.kt` (`PodcastTiles`, `PodcastTileSize = 140.dp`), `DesignScreens.kt`
(`PODCAST_TILES` branch), `FixtureGateway.kt`, `FixtureGatewayTest.kt`,
`android/app/build.gradle` (1.10.44 / 95 + entry), `HomeRailsTest.kt` (140 dp constant; no number
is derived or rendered for a show), `docs/remaining-work*.md`.

**Exit.** CI green; new show section photographed.

---

### D7 (conditional) — large square mix

Only if a dimension exists. The references in this repo name the shape and give no number (§6,
O1). Two acceptable inputs: the user supplies §4C's figure, or approves the derivation "square side
= the §12/§13 grid column at the live width,
`(min(w, 440) − 2·gutter − gridGap) / 2` ≈ 172.5 dp at 390 (`HomeGrids.kt:224-249`, `Spacing.kt:67,94`)",
which already belongs to the mood grid so it is a documented number rather than a new one. Until
then the shape is not built and a `PLAYLIST`/`SMARTTRACKLIST`-dominant row stays `CARD` (which is
already a square mix card at `homeCardWidth`, `:1751`).

If approved: new `LARGE_SQUARE_MIX` enum value, `DOMINANT PLAYLIST/SMARTTRACKLIST → LARGE_SQUARE_MIX`
rule (after the grid rule), composable, tests, `1.10.45` / 96, and the changed rule rows in
`HomeRailsTest`.

---

## 6. Open decisions (needed before the named release)

| # | Decision | Needed by | Default if you do not answer |
|---|---|---|---|
| O1 | Dimensions for **compact 2-row grid** (columns visible / tile width) and **large square mix** — not in any reference in this repo (§4C is an upload, not a file here) | D2 / D7 | Compact: the derived 3-visible-column formula in D2. Large square: **not built** (stays `CARD`). |
| O2 | Should a numbered track rail cap its rows (Explore's Top charts shows `take(6)`)? | D5 | No cap — draw every titled item the section sent. |
| O3 | Is "dominant `ALBUM` → release card" acceptable, or should release cards require a `releaseDate` on every item as `home-phase3-plan.md` §2's example phrase says? | D4 | Type-driven, year shown only when present (the fixture has no row with dates, so a date-gated rule could never be photographed). |
| O4 | Should the shapes also apply to `ChannelDesignScreen`'s shelves (`:3993-4016`) and the other `TrosicCard` rails, or Home rows only? | after D6 | Home only, as `remaining-work-phases.md` Phase D scopes it; other sites stay as they are. |

---

## 7. Aggregate list — files and areas touched across Phase D

**Create**

- `android/app/src/main/java/app/trosic/ui/HomeRails.kt` — classifier (D1) + one composable and
  its constants per shape (D2–D6), pure geometry helpers beside them (the `HomeGrids.kt` pattern:
  selection and geometry as `internal` pure functions, composables below).
- `android/app/src/test/java/app/trosic/ui/HomeRailsTest.kt` — table tests, fallback, empty row,
  title independence, geometry, per-shape values.
- `docs/phase-d-plan.md` — this document.

**Edit**

- `android/app/src/main/java/app/trosic/ui/DesignScreens.kt` — `:1780` empty-rail filter;
  `:1885-1932` dispatcher; `:1751` `homeCardWidth` kept for the CARD branch; `:1745-1748` window
  width passed to the dispatcher.
- `android/app/src/debug/java/app/trosic/debug/FixtureGateway.kt` — one fixture row per new shape
  (D3, D4, D5, D6), values from `docs/trosic-port/samples/`.
- `android/app/src/test/java/app/trosic/debug/FixtureGatewayTest.kt` — move the pinned title list,
  hash count and repeated-name assertions exactly as each fixture row lands.
- `android/app/build.gradle` — version bump + changelog entry for each release (D1–D6, optional D7).
- `docs/remaining-work-phases.md`, `docs/remaining-work.md`, `docs/home-phase3-plan.md` — status of
  D1…D6 and the resolution of the 5-vs-6 contradiction and the large-square deferral.

**Read-only / must stay green (verify, do not rename or move)**

- `android/core/deezer/src/main/java/app/trosic/core/deezer/Home.kt` — `HomePageSection.layout`
  (`:331`), `items`, `HomePageItem.type/title/subtitle/imageUrl/isOpenable` (`:103-152`); no model
  change is needed for Phase D.
- `android/core/deezer/src/main/java/app/trosic/core/deezer/Models.kt` — `Album.releaseDate`
  (`:278`), `Track.durationString` (`:183`), `Artist.fansString` (`:359`), `Show` (`:433`).
- `android/core/deezer/src/main/java/app/trosic/core/deezer/ArtistDiscography.kt:129` — `yearOf`.
- `android/app/src/main/java/app/trosic/ui/HomeGrids.kt` — `homeGrid`, `homeArtistGrid`,
  `homeMoodGrid`, `homeRailSections` (`:150`), geometry (`:163-166`) — unchanged; D1 filters the
  result, it does not edit the grids.
- `android/app/src/main/java/app/trosic/ui/DesignComponents.kt` — reuse `TrosicCard` (`:733`),
  `TrosicTrackRow` (`:845`), `DesignCoverImage` (`:87`), `pressScale` (`:149`), `RailHeader`
  (`:699`), `ExplicitBadge` (`:810`); avoid edits here because of `CoverColourTest`'s
  `DesignComponents.kt` assertions (`:496-530`).
- `android/app/src/main/java/app/trosic/ui/Spacing.kt` — `HomeSpacing` (`:65`),
  `HOME_CONTENT_MAX_WIDTH` (`:177`), `Radius` (`:179`), `Spacing` (`:24`); only touch if a token is
  actually missing, and never add an off-grid literal inside a spacing call.
- `android/app/src/main/java/app/trosic/ui/Theme.kt` — `TrosicType` (`:204`): `railTitle`,
  `railSub`, `cardTitle`, `cardSub`, `rowTitle`, `rowSub`, `chartTitle`, `chartNumber`,
  `artistName`, `artistFans`, `artistInitials`, `libraryNote`, `playlistTitle` — reuse only; no new
  sub-11 sp token.
- `android/app/src/main/java/app/trosic/ui/LiveBrowse.kt` — chips/categories unaffected.
- `tools/home_screenshots.sh` — the wait string `"Artists you play"` (`:473,483`) and viewports
  (`:326`) stay valid because D3's fixture row is placed after the existing artist row; rails are
  photographed in the scrolled shot.
- Gates: `tools/check_fake_catalogue.py`, `tools/check_fixture_isolation.py`,
  `tools/test_home_probe.py`, `tools/test_device_display.py`,
  `tools/check_release_version.py android/app/build.gradle .` (only after each version bump).
- Tests that constrain any new UI code: `SpacingScaleTest.kt` (`allowedOffGrid = 213`),
  `TypeFloorTest.kt` (`floor = 11.0`), `NoFakeCatalogueTest.kt`, `HomeGridsTest.kt:251-292`,
  `HomeHeroTest.kt:59-92`, `CoverColourTest.kt:496-530`, `MinHeightContainerTest.kt`,
  `NoNegativePaddingTest.kt`, `ScanFixtures.kt` (`ScanRules`).

**Areas (what the change means, beyond files)**

1. **Classification** — pure, JVM-tested, layout + dominant type + item shape; never the title.
2. **Rendering dispatch** — one `when` at the Home rail site; `CARD` is the default and the only
   branch that exists before D2; each later release replaces exactly one branch.
3. **Click parity** — every shape calls `if (item.isOpenable) onOpenItem(item) else onSearch(title)`;
   no new navigation paths, no new dead taps.
4. **Geometry** — live-width arithmetic (`min(window, 440)` − padding − gaps), not fixed 390 dp
   constants; named shape sizes (112/140/280×120) as constants; no off-grid spacing literals.
5. **Fixture + screenshot coverage** — one fixture row per new shape, its tests moved with it;
   screenshot job photographs the fixture, cannot be visually inspected from this sandbox.
6. **Gates** — spacing ratchet stays 213; type floor 11 sp; fake-catalogue and fixture-isolation
   scripts pass; version gate passes on every PR after the bump.
7. **Docs** — this plan, plus status lines in the three remaining-work docs as each release ships.

---

## 8. Per-release checklist (repeat verbatim for each of D1–D6)

1. Start from `main`'s merge commit: `git fetch origin && git merge --ff-only origin/main`
   (the working branch is an ancestor of the merge commit after `gh pr merge`).
2. Bump `versionCode`/`versionName` and add the changelog block entry in `android/app/build.gradle`.
3. Write the code/tests for this release only; run the pure checks that need no JDK:
   `python3 tools/check_fake_catalogue.py android/app/src/main/java`,
   `python3 tools/check_fixture_isolation.py`,
   `python3 tools/check_release_version.py android/app/build.gradle .`; re-count off-grid spacing
   literals in new/edited UI code (must add zero; `allowedOffGrid` stays 213).
4. Commit, push to `arena/40daf876-trosic`, open a PR with a body stating the release, what is
   proven by which test, and (if applicable) that no device saw it.
5. Watch the PR run to green: gates, `:app` and `:core:deezer` JVM tests, lint, `assembleDebug`,
   fixture APK, **Home screenshots** (360/411 dp, dark/light, overflow probe), device smoke.
   Logs are fetched with `check-run` annotations / job endpoints when the log URL answers EOF.
6. Fix forward on the branch if anything is red; never merge a red run.
7. `gh pr merge <N> --merge`.
8. Annotated tag on the merge commit (`git tag -a vX.Y.Z <merge-sha> -m "<release notes>"`),
   `git push origin vX.Y.Z`, watch the tag run (version/tag match, signing, 16 KB check, release
   publish), then `gh release view vX.Y.Z` to confirm the APK asset size and the `signed:` cert
   annotation matching the README's certificate.
9. Update the status lines in the three docs on the branch (next release's PR carries them, as
   Phase C and B did).

---

## 9. Exit criterion for the phase

From `docs/remaining-work-phases.md`: **two adjacent rails no longer look identical; an unknown
type still draws something.** Concretely, after D6: on the fixture feed "Made for you" (FLOW) is
the plain card rail while "New releases" (GRID) is the 2-row compact grid, and with the added rows
the same screen carries an artist-circle rail, a release-card rail, a numbered track-row section
and a podcast-tile rail; a section whose items are all `OTHER` still draws `TrosicCard`s; a
section with no titled items draws nothing. None of this is called visually correct until a person
has looked at the captured images or the app on a phone.
