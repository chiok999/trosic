# Phase 3 — Home: historical build plan

> **Plan snapshot, not current implementation status.** This document was written before the Home
> work it describes. Some proposals were built, some were withdrawn, and the app has changed since.
> Use [`docs/current-state.md`](current-state.md) for the current release and
> [`docs/remaining-work-phases.md`](remaining-work-phases.md) for the recorded outcomes of earlier
> Home phases.

The original plan was written after reading the files it touched and its references. The notes below
preserve that design reasoning; they should not be read as a fresh source audit.

References read:

- `docs/ui-2026-phased-plan.md` §Phase 3 (`:107-120`) — scope, "risk: high", and the note that this
  is the largest file at 3,725 lines.
- `trosic-2026-design-direction.md` §4 (`:89-123`) — the Home spec, §4A greeting, §4B hero, §4C rail
  table, §4D cards.
- `Theme.kt` — the token set and `TrosicType` scale.
- `CoverPalette.kt` / `CoverColour.kt` — the Phase 2 colour machinery this builds on.
- `Spacing.kt` — `Spacing` and `Radius` objects.

Code read: `DesignScreens.kt` (`HomeDesignScreen` `:1634`, `HomeHero` `:1766`,
`HomeCategoryGrid` `:1812`, `SectionTile` `:3599`), `DesignComponents.kt` (`TrosicCard` `:674`,
`RailHeader` `:640`, `TrosicChip` `:623`, `pressScale` `:149`), `LiveBrowse.kt` (`:109-260`),
`Home.kt` in `:core:deezer` (`:12`, `:103`, `:329`), `TrosicPreviewStore.kt` (`:34`),
and the constraint tests `SpacingScaleTest`, `TypeFloorTest`, `MinHeightContainerTest`,
`NoNegativePaddingTest`, `LiveBrowseTest` (20 tests).

---

## 1. What exists today

| Piece | State | Evidence |
|---|---|---|
| Hero | Flat `T.c.brand` box, two decorative circles, generic copy | `DesignScreens.kt:1770-1780` |
| Hero play | 56 dp white disc | `:1803` |
| Greeting | **Does not exist.** No heading above the hero | `:1690` first item is the hero |
| Cards | One size for every rail: `homeCardWidth` = `(w − 40 − 12) / 2.15`, clamped 140–200 dp | `:1682` |
| Card title over photo | **Already fixed** — printed only when `coverUrl == null` | `DesignComponents.kt:716` |
| Card radius | 14 dp, already matches §4D | `:702`, `Radius.card` |
| Chip row | Real Flow configs + two account lists, keyed by label | `LiveBrowse.kt:109` |
| Rails | Every section is the same `LazyRow` of `TrosicCard` | `:1712-1747` |

So §4D is **already done** except the artist-circle radius, and the "duplicate title" complaint was
fixed earlier. The greeting proposal below has since been withdrawn after app verification; the remaining work is
the hero and the rail vocabulary.

## 2. The finding that shapes the plan

§4C asks for rails named *Jump back in, Made for you, Favourite artists, Charts, New releases,
Podcasts* with a fixed shape each. Trosic's home is **not** an editorial page — it is a
server-authored Deezer feed:

```
HomePageSectionLayout = ROW | GRID | HORIZONTAL_GRID | LARGE_CARD | HIGHLIGHT
HomePageItemType     = FLOW | SMARTTRACKLIST | PLAYLIST | ARTIST | CHANNEL | ALBUM | SHOW | ...
```

The server does not send "this is the Charts rail". Matching on section **title text** would be
guessing — and the moment Deezer renames a row, every rail silently reverts to a plain card.

**Decision: derive the presentation from what the section actually contains**, not from what it is
called. One pure function:

```kotlin
railPresentation(section) : RailPresentation
```

which picks by the dominant item type and by which facts the items actually carry
(e.g. majority `ARTIST` → circles; majority `SHOW` → podcast tiles; a section whose items all have a
release date → wide release card; `GRID`/`HORIZONTAL_GRID` → the 2-row compact grid). Testable on the
JVM with no Compose, and it degrades to the current card for anything unrecognised, so a new Deezer
type can never blank a rail.

## 3. Standing honesty rules (from the earlier phases, restated)

1. **No invented figures.** The hero's stats line is `null` until a real batch is loaded
   (`trackStats`, `LiveBrowse.kt:143`). This stays.
2. **No invented copy describing data.** "3 new releases from artists you love" is a *claim*. I will
   only print it if the app can count new releases. Otherwise the subtitle falls back to something
   the app can state.
3. **No dead taps.** A card is only tappable if `isOpenable` (`Home.kt:141`).
4. **≥ 11 sp text; on-grid spacing** — enforced by `TypeFloorTest` and `SpacingScaleTest`
   (193 off-grid allowed today; new code must add zero).
5. **Ink on colour goes through `OnColourSurface`** (1.10.29). The hero is coloured, so its subtree
   uses it — this is the first real test of whether that mechanism generalises.

## 4. Sub-releases

One visible change each, each through the double audit and a green CI + device smoke before merge.
Order is chosen so that each one is shippable on its own and the app is never broken.

### 3.1 — Greeting header — withdrawn after app verification

The previous proposal to add a personalized greeting and saved-track count above the hero was
implemented, then removed at the user's request after checking the app. Home now begins directly
with the Flow hero. `HomeGreeting.kt` was removed; `HomeGreetingTest` guards the no-greeting
contract. The older §4A proposal is not a current requirement.

### 3.2 — The living hero

The biggest visual payoff, and the first thing anyone sees.

- Background coloured from the **first cover** via `rememberCoverPalette(url)` — the Phase 2
  function, already cached and theme-aware (`CoverPalette.kt:49`). Falls back to `T.c.brand`, so a
  cover that will not load looks exactly like today's hero rather than like a failure.
- Three fanned covers, rotated −6° / 0° / +6°, from the active mode's own items.
- 20 s looping gradient drift, `LinearEasing`, `rememberInfiniteTransition`, **gated on
  `LocalReduceMotion`** — the existing `MiniEqualizer` pattern (`DesignComponents.kt:867`).
- Play button 56 → 64 dp (brief §4B), white, spring on press.
- Wrapped in `OnColourSurface` so any text on the wash is correct by construction.
- **Risk:** high — this is the app's front door. **Tests:** fan geometry (rotation and offsets as a
  pure function), the drift is disabled under reduce-motion, palette fallback when there are no
  covers.

### 3.3 — Rail vocabulary (`railPresentation`)

- The pure function from §2, plus the new rail composables: compact 2-row grid, large square mix,
  112 dp artist circle, numbered chart row, 280×120 release card, 140 dp podcast tile.
- Each rail keeps `isOpenable` gating and the existing `onOpenItem` dispatcher.
- **Risk:** medium — one bad rail type can look broken. **Tests:** a table test per item type, the
  fallback for an unknown type, and the "no items → no rail" case.

### 3.4 — Mood swipe

- `HorizontalPager` is **not** currently used anywhere in the app and `foundation` is not an explicit
  dependency (`app/build.gradle:248` only lists material3). This needs a dependency decision before
  it is written — flagged below.
- Alternative that needs no new dependency: reuse the existing `LazyRow` scroll and snap, or drop the
  swipe and keep chips. **I will not add a dependency without saying so.**

## 5. Decisions I want confirmed

1. **Mood swipe (3.4)** — add `androidx.compose.foundation`'s pager (it is very likely already
   transitive via material3, but "likely" is not a plan), or keep chips only? I recommend: try it,
   and if the dependency is not already on the compile classpath, drop the swipe rather than grow
   the dependency graph for one gesture.
2. **Greeting subtitle** — the brief's example is a claim the app cannot currently make. I propose
   the subtitle is either a real count or absent. OK?
3. **Hero covers source** — three covers from the active mode's items. For a Flow chip the items may
   be empty until played, so the hero would fall back to the brand wash and no fan. Acceptable?

## 6. What I will not build

- No invented "3 new releases". No invented mood names. No rail that shows items the feed did not
  send.
- No new dependency without flagging it.
- No change to `TrosicCard`'s call sites in Explore/Library/overlays — they pass the same arguments
  and keep the same look; only Home gains the new rail types.
