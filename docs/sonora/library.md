# Sonora's library machine — study and Trosic adoption plan

_Researched 2026-12-27 against `sonorahq/sonora` (app, v0.55.2 checkout) and
`sonorahq/sonora-core` (the shared crates it pins). GPL-3.0-or-later upstream:
we port the **ideas**, reimplemented in Kotlin — no code copied._

## 0. Where Sonora's library actually lives

Sonora split into two repos. The app repo (`crates/state`, `crates/views`) holds a
GPUI entity; the core repo holds the provider clients and the pure library logic:

| Concern | File |
|---|---|
| Deezer gateway client | `sonora-core/crates/deezer/src/client.rs` (2,374 lines), `wire.rs` (parsing) |
| Provider trait | `sonora-core/crates/music/src/lib.rs` — `trait MusicApi` |
| Pure library state machine | `sonora-core/crates/logic/src/library.rs` |
| Snapshot persistence | `sonora-core/crates/archive/src/snapshot.rs` — `Snapshots` |
| Library entity (async orchestration) | `sonora/crates/state/src/library.rs` (5,406 lines) |
| Library UI | `sonora/crates/views/src/screens/library/` (`mod.rs` 1,688 + per-section tables) |

Deezer registers as **`Shape::Saved`** (`deezer/src/lib.rs:112`): its "saved
collection" *is* the favourites. The other shape, `Catalog`, is for
Subsonic/Jellyfin-like providers where the catalogue is everything and a separate
starred set overlays it. Trosic is single-provider Deezer, so only the `Saved`
path matters — but Sonora's handling of that path is the model.

## 1. How the Deezer fetch works there

- **`LIBRARY_PAGE = 2000`.** Albums/artists/playlists come from one
  `deezer.pageProfile` tab read (`nb=2000`); per their comment, "Deezer heeds
  `rows` for songs and answers every other list whole."
- **Favourite songs are paged by rows actually listed**, via
  `saved_tracks_paged()` streaming pages over an mpsc channel. `favorite_songs`
  prefers the account's **loved-tracks playlist** (`playlist.getSongs` — richer
  rows, every artist with an id) and falls back to `favorite_song.getList`.
  The next `start` advances by rows *listed*, even unreadable ones.
- **`gw()` retries once after a token refresh — unless the error is "busy".**
  A busy gateway answers a renewal the same way, so refreshing is wasted latency.
- **Honest unsupported operations:** `add/remove_playlist_to_library` bail with
  "deezer cannot follow a playlist"; `create_playlist` errors if Deezer returns
  no id. No fake success, ever.

Trosic parity check: `profileTab` walk (`nb=2000`, repeat-guard, `MAX_PROFILE_ITEMS`
cap) is equal-or-safer; `fullPlaylist` pages by rows listed and the favourites
section already reads the loved playlist. The busy-skip on token refresh is a
micro-gap worth closing.

## 2. The library state machine (the part worth copying)

`logic::library` is deliberately pure (no I/O, unit-tested) and models one shelf
as **four independent parts** — Tracks, Playlists, Albums, Artists:

```rust
enum LibraryState { Empty, Loading, Ready(Ready), Failed(String) }
struct Ready { tracks, playlists, albums, artists, problems: Vec<Problem> }
struct Problem { part: LibraryPart, reason: String }
```

Five verbs operate on it, and they are the whole design:

- **`extend`** — a part arrives (possibly page by page); rows append. Unplayable
  tracks are filtered here, once.
- **`place`** — extend + settle for a whole part.
- **`shed`** — the first *real* rows of a part drop the snapshot rows primed for it.
- **`settle`** — when every part has answered, the shelf is `Failed` **only if all
  fatal parts failed** (Tracks+Playlists+Albums for streaming). One failed part
  is a `Problem` beside good rows — never a dead page.
- **`lay_over`** — favourite edits the user made *while a load was in flight* are
  replayed onto the rows that load just landed, so the list shows the user's
  change, not the provider's stale answer.

### Snapshots: prime, shed, keep

- On launch/account-sign-in, `prime()` restores the last run's snapshot
  **synchronously into the UI** (state `Ready`), marked stale per part, while the
  network load runs. The page reads as loading but already shows your library.
- `keep()` rewrites a part's snapshot **only when that part loaded successfully**;
  a failed part keeps its old snapshot forever. Snapshots are filed per
  provider+part (`deezer/songs`, …) **with totals**, so header counts are correct
  before any network answer. Nothing expires by age; a snapshot is replaced by
  success or dropped by sign-out (`Snapshots::forget`, plus an `AccountRemoved`
  subscription that wipes disk).
- **Epochs:** each shelf counts account generations. Pending edits/timers carry
  the epoch they started under; an Undo or write from the previous account can
  never land on the next one.

### Mutations: optimistic, undoable, written late

- Unfavouriting (and removing rows from a playlist) applies **locally at once**,
  shows a toast with Undo, and only writes to the provider **when the toast
  expires** (`held_back`, staged `Shown → Waiting → Writing` for playlist rows).
  Undo therefore never round-trips a re-add that would jump the item to the top
  of the favourites list.
- Removals in one turn are gathered into one toast per **Family**
  (favourite tracks/albums/artists, library tracks/albums, playlists) with a
  count — not a toast per row.
- Reorders are debounced (`PendingOrder` + timer): many drags, one write.
- After an external change, a targeted **relist** (`pending_relist`) refreshes
  just the playlist list instead of reloading the shelf.

### UI shape

One `LibraryView`, a table per section, default sort **Recently added**
(`AddedAt` desc; Playlists by `Modified`), sort/search applied **per section**
only, per-section view modes remembered in settings. Folders exist: the outline
comes from the gateway (`playlist_outline`) and playlists file into folders —
Trosic has no folders at all today.

## 3. Trosic today (post Step 5) vs Sonora

Already Sonora-grade (Steps 3–5): per-section failures named with previous lists
kept (≈ `Problem`), error envelopes throw, `nb=2000` paging by rows listed,
loved-playlist favourites, disk snapshot on cold start, account-switch/sign-out
cache clears, create-errors-without-id, honest labels.

The remaining gaps are **engine**, not features — which is why the page still
feels like things get "dumped" onto it:

| # | Sonora idea | Trosic now | Verdict |
|---|---|---|---|
| 1 | Parts land independently, page by page (`extend`) | `loadLibrarySections` awaits **all four** sections, then publishes once — the slowest section gates the whole page | **Adopt (Phase A)** — biggest perceived-speed win |
| 2 | Snapshot prime + per-part shed/keep; never expires; totals up front | One combined snapshot, cold-start only, **discarded after 3 days** (`isStale`); a partially-failed load re-saves fallbacks with a fresh timestamp | **Adopt (Phase B)** |
| 3 | `lay_over`: in-flight favourite edits replay onto landed rows | A load finishing after a heart-toggle overwrites the toggle | **Adopt (Phase C)** |
| 4 | Undo-toast delayed writes for removals, grouped by family | Immediate writes; confirm dialog only for owned-playlist delete | **Adopt (Phase C)** for unfavourite / remove-from-library; keep confirm for delete |
| 5 | Debounced reorder writes; targeted relist | Immediate writes; forced whole-library reload after create | **Adopt (Phase C)** — scope reloads to the changed section (dialog already force-reloads all) |
| 6 | `gw` retry skips token refresh when "busy" | Refresh-retry unconditional on the gw path | Adopt micro-fix with Phase A |
| 7 | Playlist folders from `playlist_outline` | Flat list | **Phase D candidate** — the one real *feature* worth taking |
| 8 | Last-used sort remembered per section; default Recently-added | A–Z default, sort resets per visit | **Phase D** — remember last sort; keep A–Z default (our Step 5 choice) |
| 9 | Warming: read playlist contents ahead of opening | Loads on open | Skip for now (battery/data); revisit if opening feels slow |
| 10 | `Catalog` shape + starred overlay, smart-playlist rules editor, pins system, multi-provider shelves | Deezer-only | **Skip** — wrong shape for Trosic; shortcuts already cover the pins use case |

## 4. Proposed build (phases, each shippable alone)

- **Phase A — per-part landing.** Replace await-all-then-publish with per-section
  state published as each lands (pure `place/settle`-style functions in Kotlin,
  unit-tested like Sonora's logic crate). Page = `Failed` only when the fatal
  sections all fail. + busy-skip token refresh.
- **Phase B — per-part snapshots.** Key the disk cache by section with totals;
  prime from them on every entry (not just cold start); shed a part when its real
  rows land; keep only on success; drop the 3-day library expiry (keep it for the
  home snapshot); header counts from totals immediately.
- **Phase C — mutation discipline.** Pending-edits overlay replayed on landing;
  Undo toast with delayed write for unfavourite/remove (one toast per burst);
  debounced reorders; section-scoped reloads instead of whole-library.
- **Phase D — chosen features only.** Playlist folders (gateway outline, local
  grouping state) and remember-last-sort. Nothing else until A–C prove out.

Explicit non-goals: no new library *features* dumped onto the page during A–C;
no Catalog/starred machinery; no smart-playlist rules editor; the Step 5 UI
(chips, banners, long-press sheet, pull-to-refresh) stays as the presentation
layer — A–C change the machine underneath it.

## Implementation status (2026-12-27, Phases A–C)

Implemented in `BrowsePresenter` / `MetadataCache` / `DesignScreens`, covered by
`LibrarySonoraEngineTest`:

- **Phase A** — `loadLibrarySections` lands each section as it answers (per-part publish
  under a landing mutex, request order unchanged); `LibrarySettle` holds the pure settle
  rule (failed shelf only when all fatal parts failed with nothing to show). The
  "skip token refresh when busy" item needed no change: Trosic's `callGwApi` already
  refreshes only on `VALID_TOKEN_REQUIRED`, narrower than Sonora's refresh-on-any-error —
  deliberately kept, since the gateway carries writes here too.
- **Phase B** — per-section disk keeping (`saveLibrarySectionDiskCache`, stamps in
  `librarySavedAt`): a section is rewritten only when it loads successfully, the 3-day
  expiry no longer gates library priming (home keeps its staleness), and the home writer
  preserves the stamps it carries rows through.
- **Phase C** — `landedTracks` lays pending favourite edits over every landing and hides
  tracks whose delayed removal is pending; unfavourite and grid removals are optimistic
  with a 5 s Undo toast (`REMOVAL_UNDO_WINDOW_MS`, extended `TrosicToast`) and write only
  when the window closes, restoring the row on refusal; playlist reorders debounce to one
  write per pause; create/rename/delete reload only the playlists section
  (`reloadLibrarySection`). Account switches/sign-out cancel all pending work
  (`forgetPendingLibraryWork`, epoch-guarded).
- **Phase D** not yet taken: playlist folders and remember-last-sort remain candidates.

- **Sections root (2026-12-27, 193 / 1.10.142).** The Library page stopped dumping every
  kind into one grid behind filter chips: the root is now Sonora's clean outline —
  Songs / Albums / Artists / Playlists rows with counts (plus Downloads below), each
  category opening its own pushed page with scoped search, the same sort cycle,
  long-press actions and a section-only pull-to-refresh. Root search answers grouped by
  section. Playlist **folders** (the gateway outline) remain the unbuilt Phase D item.

- **Phase D (2026-12-27, 194 / 1.10.143) — playlist folders + remembered sorts.** Deezer lists no
  folders (Sonora's Deezer client has no outline either), so folders are local grouping state:
  `PlaylistOutline`/`PlaylistFolderStore` in core (Sonora's `logic::outline` semantics —
  dissolve leaves contents to the parent, a folder never files into itself, forgotten
  playlists leave their folder) persisted as one atomic JSON file in filesDir, owned by the
  presenter, pruned whenever a gateway playlist list lands and forgotten when a removal is
  confirmed or an owned playlist deleted. The Playlists page shows subfolder rows over the
  directly-filed playlists (search still reaches the whole subtree), long-press menus file,
  rename, move and dissolve folders, and the + offers New playlist / New folder. Sorts are
  remembered per section (`LibrarySortStore`, default A–Z kept); the root-search pill cycles
  all three together. The outline survives sign-out by design - it organises this device,
  keyed by playlist id, and account switches only change which filings render.
